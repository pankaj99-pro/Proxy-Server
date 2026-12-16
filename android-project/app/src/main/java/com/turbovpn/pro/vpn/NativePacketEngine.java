package com.turbovpn.pro.vpn;

import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Low-level Java + JNI packet and socket telemetry engine.
 * Handles VpnService socket protection, real TCP handshake RTT probing,
 * and native socket buffer optimization for WireGuard / OpenVPN tunnels.
 */
public final class NativePacketEngine {

    private static final String TAG = "NativePacketEngine";
    private static final int SOCKET_BUFFER_BYTES = 4 * 1024 * 1024;
    private static volatile boolean nativeLoaded = false;

    static {
        try {
            System.loadLibrary("turbovpn_native");
            nativeLoaded = true;
        } catch (UnsatisfiedLinkError err) {
            Log.w(TAG, "Native library turbovpn_native unavailable, falling back to pure Java path", err);
            nativeLoaded = false;
        }
    }

    private final AtomicBoolean blackholeActive = new AtomicBoolean(false);
    private Thread blackholeDrainThread;

    public native int nativeTuneSocket(int fd, int sndBufBytes, int rcvBufBytes);

    public native boolean nativeVerifyIpv4Packet(byte[] packet, int length);

    public native int nativeDrainTunBlackhole(int tunFd, byte[] scratchBuffer);

    /**
     * Measures true TCP handshake round-trip latency to a VPN server endpoint.
     * Uses SystemClock.elapsedRealtimeNanos() for monotonic sub-millisecond accuracy.
     *
     * @return Latency in milliseconds, or -1 if unreachable within timeoutMs.
     */
    public int measureTcpHandshakeLatencyMs(String host, int port, int timeoutMs, VpnService vpnService) {
        Socket socket = null;
        try {
            socket = new Socket();
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(timeoutMs);

            if (vpnService != null) {
                vpnService.protect(socket);
            }

            long startNs = SystemClock.elapsedRealtimeNanos();
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            long elapsedNs = SystemClock.elapsedRealtimeNanos() - startNs;

            int rttMs = (int) Math.max(1L, elapsedNs / 1_000_000L);
            return rttMs;
        } catch (IOException ex) {
            Log.d(TAG, "TCP probe failed for " + host + ":" + port + " -> " + ex.getMessage());
            return -1;
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /**
     * Protects an outbound control-plane or tunnel socket from routing back into the TUN loop
     * and applies high-throughput kernel send/receive buffer sizing via JNI.
     */
    public boolean protectAndTuneSocket(VpnService vpnService, Socket socket, int nativeFd) {
        boolean protectedOk = vpnService.protect(socket);
        if (nativeLoaded && nativeFd >= 0) {
            nativeTuneSocket(nativeFd, SOCKET_BUFFER_BYTES, SOCKET_BUFFER_BYTES);
        }
        return protectedOk;
    }

    public boolean verifyPacketChecksum(byte[] ipPacket, int length) {
        if (nativeLoaded) {
            return nativeVerifyIpv4Packet(ipPacket, length);
        }
        if (ipPacket == null || length < 20) {
            return false;
        }
        int version = (ipPacket[0] >> 4) & 0x0F;
        int ihl = (ipPacket[0] & 0x0F) * 4;
        if (version != 4 || ihl < 20 || ihl > length) {
            return false;
        }
        long sum = 0;
        for (int i = 0; i + 1 < ihl; i += 2) {
            if (i == 10) {
                continue;
            }
            int word = ((ipPacket[i] & 0xFF) << 8) | (ipPacket[i + 1] & 0xFF);
            sum += word;
        }
        while ((sum >> 16) != 0) {
            sum = (sum & 0xFFFFL) + (sum >> 16);
        }
        int calculated = (int) (~sum & 0xFFFFL);
        int packetChecksum = ((ipPacket[10] & 0xFF) << 8) | (ipPacket[11] & 0xFF);
        return calculated == packetChecksum;
    }

    /**
     * Starts draining packets from a held blackhole TUN interface during kill-switch lockdown
     * or zero-leak server switching so no unencrypted packet escapes onto the physical NIC.
     */
    public synchronized void startBlackholeDrain(ParcelFileDescriptor tunPfd) {
        stopBlackholeDrain();
        if (tunPfd == null) {
            return;
        }
        blackholeActive.set(true);
        final int fd = tunPfd.getFd();
        blackholeDrainThread = new Thread(() -> {
            byte[] discardBuffer = new byte[1500];
            while (blackholeActive.get() && !Thread.currentThread().isInterrupted()) {
                if (nativeLoaded) {
                    int n = nativeDrainTunBlackhole(fd, discardBuffer);
                    if (n < 0) {
                        try {
                            Thread.sleep(25);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                } else {
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }, "TurboVpn-KillSwitch-Drain");
        blackholeDrainThread.setDaemon(true);
        blackholeDrainThread.start();
    }

    public synchronized void stopBlackholeDrain() {
        blackholeActive.set(false);
        if (blackholeDrainThread != null) {
            blackholeDrainThread.interrupt();
            blackholeDrainThread = null;
        }
    }
}
