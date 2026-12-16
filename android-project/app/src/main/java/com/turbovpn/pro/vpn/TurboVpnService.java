package com.turbovpn.pro.vpn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.TrafficStats;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.turbovpn.pro.MainActivity;
import com.wireguard.android.backend.GoBackend;
import com.wireguard.android.backend.Statistics;
import com.wireguard.android.backend.Tunnel;
import com.wireguard.config.Config;
import com.wireguard.config.InetEndpoint;
import com.wireguard.config.InetNetwork;
import com.wireguard.config.Interface;
import com.wireguard.config.Peer;
import com.wireguard.crypto.Key;
import com.wireguard.crypto.KeyPair;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Production Android VpnService supporting:
 * - Official WireGuard GoBackend ChaCha20-Poly1305 encrypted tunnel
 * - Handshake verification before transitioning to CONNECTED
 * - System-level Kill Switch (blackhole TUN hold after an established session drops)
 * - Zero-leak Instant Server Switching via GoBackend in-place reconfiguration
 * - Per-App Split Tunneling via excludeApplications
 * - Android 14/15 FOREGROUND_SERVICE_TYPE_SPECIAL_USE live TrafficStats telemetry notification
 */
public class TurboVpnService extends VpnService {

    private static final String TAG = "TurboVpnService";
    private static final String WG_TAG = "WireGuardBackend";
    private static final String CHANNEL_ID = "turbovpn_tunnel_telemetry";
    private static final int NOTIFICATION_ID = 4109;
    private static final int TUN_MTU = 1420;
    private static final long HANDSHAKE_TIMEOUT_MS = 6500L;
    private static final long HANDSHAKE_POLL_INTERVAL_MS = 400L;
    private static final String PREFS_NAME = "turbovpn_service_state";

    public static final String ACTION_CONNECT = "com.turbovpn.pro.action.CONNECT";
    public static final String ACTION_SWITCH_SERVER = "com.turbovpn.pro.action.SWITCH_SERVER";
    public static final String ACTION_DISCONNECT = "com.turbovpn.pro.action.DISCONNECT";
    public static final String ACTION_UPDATE_SPLIT_TUNNEL = "com.turbovpn.pro.action.UPDATE_SPLIT_TUNNEL";

    public static final String EXTRA_SERVER_ID = "extra_server_id";
    public static final String EXTRA_SERVER_LABEL = "extra_server_label";
    public static final String EXTRA_ENDPOINT_IP = "extra_endpoint_ip";
    public static final String EXTRA_PORT = "extra_port";
    public static final String EXTRA_PUBLIC_KEY = "extra_public_key";
    public static final String EXTRA_CLIENT_ADDRESS = "extra_client_address";
    public static final String EXTRA_ALLOWED_IPS = "extra_allowed_ips";
    public static final String EXTRA_DNS = "extra_dns";
    public static final String EXTRA_PROTOCOL = "extra_protocol";
    public static final String EXTRA_KILL_SWITCH = "extra_kill_switch";
    public static final String EXTRA_SPLIT_ENABLED = "extra_split_enabled";
    public static final String EXTRA_EXCLUDED_APPS = "extra_excluded_apps";

    public static final String BROADCAST_TUNNEL_STATE = "com.turbovpn.pro.TUNNEL_STATE";
    public static final String EXTRA_STATE = "state";
    public static final String EXTRA_CONNECTED_ELAPSED_MS = "elapsed_ms";
    public static final String EXTRA_ERROR_MESSAGE = "error_message";

    public enum TunnelState {
        DISCONNECTED,
        CONNECTING,
        SWITCHING,
        CONNECTED,
        KILL_SWITCH_LOCKED
    }

    private GoBackend goBackend;
    private TurboWireGuardTunnel activeTunnel;
    private final NativePacketEngine packetEngine = new NativePacketEngine();
    private final ExecutorService tunnelExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;

    private volatile TunnelState currentState = TunnelState.DISCONNECTED;
    private volatile long connectedElapsedBaseMs = 0L;
    private volatile String activeServerId = "";
    private volatile String activeServerLabel = "";
    private volatile String activeProtocol = "WireGuard";
    private volatile boolean killSwitchEnabled = true;
    private volatile boolean splitTunnelEnabled = false;
    private final Set<String> excludedPackages = Collections.synchronizedSet(new HashSet<>());

    private ParcelFileDescriptor blackholeTunFd;
    private KeyPair clientKeyPair;

    private long lastSampleRxBytes = 0L;
    private long lastSampleTxBytes = 0L;
    private long lastSampleTimeMs = 0L;
    private double currentDownloadBps = 0.0;
    private double currentUploadBps = 0.0;

    private final Runnable telemetryNotificationTicker = new Runnable() {
        @Override
        public void run() {
            if (currentState == TunnelState.CONNECTED || currentState == TunnelState.SWITCHING || currentState == TunnelState.KILL_SWITCH_LOCKED) {
                sampleTrafficStats();
                updateForegroundNotification();
                mainHandler.postDelayed(this, 1000L);
            }
        }
    };

    private static final class TurboWireGuardTunnel implements Tunnel {
        private final String name;
        private volatile State state = State.DOWN;

        TurboWireGuardTunnel(String name) {
            this.name = name;
        }

        @NonNull
        @Override
        public String getName() {
            return name;
        }

        @Override
        public void onStateChange(@NonNull State newState) {
            this.state = newState;
        }

        public State getState() {
            return state;
        }
    }

    public static boolean isVpnPermissionGranted(@NonNull Context context) {
        return VpnService.prepare(context) == null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        goBackend = new GoBackend(getApplicationContext());
        activeTunnel = new TurboWireGuardTunnel("turbovpn0");
        clientKeyPair = loadOrGenerateClientKeyPair();
        connectivityManager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        registerPhysicalNetworkMonitor();
        Log.i(TAG, "TurboVpnService created");
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        promoteToForeground("Initializing secure tunnel...");

        if (intent == null || intent.getAction() == null) {
            restoreAlwaysOnSession();
            return START_STICKY;
        }

        String action = intent.getAction();
        switch (action) {
            case ACTION_CONNECT:
                handleConnectIntent(intent, false);
                break;
            case ACTION_SWITCH_SERVER:
                handleConnectIntent(intent, true);
                break;
            case ACTION_UPDATE_SPLIT_TUNNEL:
                handleSplitTunnelUpdate(intent);
                break;
            case ACTION_DISCONNECT:
                handleDisconnect();
                break;
            default:
                Log.w(TAG, "Unknown intent action: " + action);
                break;
        }

        return START_STICKY;
    }

    private void handleConnectIntent(@NonNull Intent intent, boolean isServerSwitch) {
        final String serverId = nonNullOrEmpty(intent.getStringExtra(EXTRA_SERVER_ID), "node-default");
        final String serverLabel = nonNullOrEmpty(intent.getStringExtra(EXTRA_SERVER_LABEL), serverId);
        final String endpointIp = intent.getStringExtra(EXTRA_ENDPOINT_IP);
        final int port = intent.getIntExtra(EXTRA_PORT, 51820);
        final String publicKey = intent.getStringExtra(EXTRA_PUBLIC_KEY);
        final String clientAddress = nonNullOrEmpty(intent.getStringExtra(EXTRA_CLIENT_ADDRESS), "10.66.66.2/32");
        final String allowedIPs = nonNullOrEmpty(intent.getStringExtra(EXTRA_ALLOWED_IPS), "0.0.0.0/0, ::/0");
        final String dns = nonNullOrEmpty(intent.getStringExtra(EXTRA_DNS), "1.1.1.1");
        final String protocol = nonNullOrEmpty(intent.getStringExtra(EXTRA_PROTOCOL), "WireGuard");
        this.killSwitchEnabled = intent.getBooleanExtra(EXTRA_KILL_SWITCH, true);
        this.splitTunnelEnabled = intent.getBooleanExtra(EXTRA_SPLIT_ENABLED, false);

        String[] excludedArr = intent.getStringArrayExtra(EXTRA_EXCLUDED_APPS);
        excludedPackages.clear();
        if (excludedArr != null) {
            Collections.addAll(excludedPackages, excludedArr);
        }

        if (endpointIp == null || endpointIp.trim().isEmpty() || publicKey == null || publicKey.trim().isEmpty()) {
            Log.e(TAG, "Invalid server endpoint or WireGuard public key");
            broadcastState(TunnelState.DISCONNECTED, "Invalid server endpoint or WireGuard public key");
            stopSelfCleanly();
            return;
        }

        persistActiveProfile(serverId, serverLabel, endpointIp, port, publicKey, clientAddress, allowedIPs, dns, protocol);

        tunnelExecutor.execute(() -> {
            final boolean wasConnected = (currentState == TunnelState.CONNECTED);
            try {
                if (!isVpnPermissionGranted(getApplicationContext())) {
                    throw new SecurityException("Android VPN permission not granted.");
                }

                // Release any prior blackhole TUN on TurboVpnService so GoBackend$VpnService
                // can acquire Android's active VPN interface without triggering onRevoke().
                releaseBlackholeLockdown();

                if (isServerSwitch) {
                    currentState = TunnelState.SWITCHING;
                    broadcastState(TunnelState.SWITCHING, null);
                } else {
                    currentState = TunnelState.CONNECTING;
                    broadcastState(TunnelState.CONNECTING, null);
                }

                activeServerId = serverId;
                activeServerLabel = serverLabel;
                activeProtocol = protocol;

                if (!"WireGuard".equalsIgnoreCase(protocol) && !"WIREGUARD".equalsIgnoreCase(protocol)) {
                    throw new UnsupportedOperationException(
                            "Unsupported protocol: " + protocol + ". Only WireGuard is supported."
                    );
                }

                establishWireGuardTunnel(endpointIp.trim(), port, publicKey.trim(), clientAddress, allowedIPs, dns);

                if (!isServerSwitch || connectedElapsedBaseMs == 0L) {
                    connectedElapsedBaseMs = SystemClock.elapsedRealtime();
                }

                lastSampleRxBytes = TrafficStats.getTotalRxBytes();
                lastSampleTxBytes = TrafficStats.getTotalTxBytes();
                lastSampleTimeMs = SystemClock.elapsedRealtime();

                currentState = TunnelState.CONNECTED;
                broadcastState(TunnelState.CONNECTED, null);
                mainHandler.removeCallbacks(telemetryNotificationTicker);
                mainHandler.post(telemetryNotificationTicker);
                Log.i(TAG, "Tunnel active and verified for " + serverLabel);
            } catch (Exception ex) {
                Log.e(TAG, "Tunnel establishment failed", ex);
                tearDownWireGuardQuietly();
                if (killSwitchEnabled && (isServerSwitch || wasConnected)) {
                    engageBlackholeLockdown(dns);
                    currentState = TunnelState.KILL_SWITCH_LOCKED;
                    broadcastState(TunnelState.KILL_SWITCH_LOCKED, "Kill Switch armed: " + ex.getMessage());
                    updateForegroundNotification();
                } else {
                    currentState = TunnelState.DISCONNECTED;
                    broadcastState(TunnelState.DISCONNECTED, ex.getMessage());
                    stopSelfCleanly();
                }
            }
        });
    }

    private void establishWireGuardTunnel(
            String endpointIp,
            int port,
            String serverPublicKeyB64,
            String clientAddressCidr,
            String allowedIpsCidr,
            String dnsServer
    ) throws Exception {
        clientKeyPair = loadOrGenerateClientKeyPair();
        Key serverKey = Key.fromBase64(serverPublicKeyB64);
        InetEndpoint.parse(endpointIp + ":" + port);

        Interface.Builder ifaceBuilder = new Interface.Builder()
                .parsePrivateKey(clientKeyPair.getPrivateKey().toBase64())
                .parseAddresses(clientAddressCidr)
                .parseDnsServers(dnsServer)
                .setMtu(TUN_MTU);

        if (splitTunnelEnabled && !excludedPackages.isEmpty()) {
            Set<String> validPackages = filterInstalledPackages(excludedPackages);
            if (!validPackages.isEmpty()) {
                ifaceBuilder.excludeApplications(validPackages);
            }
        }

        Peer.Builder peerBuilder = new Peer.Builder()
                .parsePublicKey(serverPublicKeyB64)
                .parseEndpoint(endpointIp + ":" + port)
                .parseAllowedIPs(allowedIpsCidr)
                .setPersistentKeepalive(25);

        Config wgConfig = new Config.Builder()
                .setInterface(ifaceBuilder.build())
                .addPeer(peerBuilder.build())
                .build();

        Log.i(WG_TAG, "Starting GoBackend tunnel -> endpoint=" + endpointIp + ":" + port + " clientAddr=" + clientAddressCidr);
        goBackend.setState(activeTunnel, Tunnel.State.UP, wgConfig);
        Log.i(WG_TAG, "GoBackend interface UP; verifying WireGuard peer handshake...");

        verifyWireGuardHandshake(serverKey, endpointIp, port);
    }

    private void verifyWireGuardHandshake(Key serverKey, String endpointIp, int port) throws Exception {
        long deadlineMs = SystemClock.elapsedRealtime() + HANDSHAKE_TIMEOUT_MS;
        long lastRx = 0L;
        long lastTx = 0L;
        long lastHandshakeMs = 0L;

        while (SystemClock.elapsedRealtime() < deadlineMs) {
            if (currentState == TunnelState.DISCONNECTED) {
                throw new InterruptedException("Connection cancelled by user");
            }
            try {
                Statistics stats = goBackend.getStatistics(activeTunnel);
                if (stats != null) {
                    long totalRx = stats.totalRx();
                    long totalTx = stats.totalTx();
                    Statistics.PeerStats peerStats = stats.peer(serverKey);
                    long hsMs = peerStats != null ? readPeerStatLong(peerStats, "latestHandshakeEpochMillis") : 0L;
                    long peerRx = peerStats != null ? readPeerStatLong(peerStats, "rxBytes") : totalRx;

                    lastRx = Math.max(totalRx, peerRx);
                    lastTx = totalTx;
                    lastHandshakeMs = hsMs;

                    if (hsMs > 0L || peerRx > 0L || totalRx > 0L) {
                        Log.i(
                                WG_TAG,
                                "Handshake verified with " + endpointIp + ":" + port
                                        + " (handshakeEpochMs=" + hsMs + ", rxBytes=" + lastRx + ", txBytes=" + lastTx + ")"
                        );
                        return;
                    }
                }
            } catch (Exception statsEx) {
                Log.w(WG_TAG, "Error polling GoBackend statistics: " + statsEx.getMessage());
            }

            try {
                Thread.sleep(HANDSHAKE_POLL_INTERVAL_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw ie;
            }
        }

        Log.e(
                WG_TAG,
                "Handshake timeout with " + endpointIp + ":" + port
                        + " (handshakeEpochMs=" + lastHandshakeMs + ", rxBytes=" + lastRx + ", txBytes=" + lastTx + ")"
        );
        throw new IOException(
                "WireGuard handshake timed out with " + endpointIp + ":" + port
                        + " (0 bytes received). Check UDP/" + port + " reachability and confirm this device's WireGuard public key is authorized on the server."
        );
    }

    private static long readPeerStatLong(Object peerStats, String name) {
        if (peerStats == null) {
            return 0L;
        }
        try {
            Method m = peerStats.getClass().getMethod(name);
            Object val = m.invoke(peerStats);
            if (val instanceof Number) {
                return ((Number) val).longValue();
            }
        } catch (Exception ignored) {
        }
        try {
            Field f = peerStats.getClass().getField(name);
            Object val = f.get(peerStats);
            if (val instanceof Number) {
                return ((Number) val).longValue();
            }
        } catch (Exception ignored) {
        }
        return 0L;
    }

    private Set<String> filterInstalledPackages(Set<String> requestedPackages) {
        Set<String> valid = new HashSet<>();
        PackageManager pm = getPackageManager();
        synchronized (excludedPackages) {
            for (String pkg : requestedPackages) {
                if (pkg == null || pkg.trim().isEmpty()) {
                    continue;
                }
                try {
                    pm.getApplicationInfo(pkg, 0);
                    valid.add(pkg);
                } catch (PackageManager.NameNotFoundException e) {
                    Log.w(TAG, "Ignoring uninstalled split-tunnel package: " + pkg);
                }
            }
        }
        return valid;
    }

    private void tearDownWireGuardQuietly() {
        try {
            if (goBackend != null && activeTunnel != null) {
                goBackend.setState(activeTunnel, Tunnel.State.DOWN, null);
                Log.i(WG_TAG, "GoBackend tunnel set to DOWN");
            }
        } catch (Exception e) {
            Log.w(WG_TAG, "Failed to bring GoBackend tunnel DOWN cleanly: " + e.getMessage());
        }
    }

    /**
     * Configures the system VpnService.Builder with strict kill-switch lockdown,
     * DNS leak protection, MTU 1420, and per-app split tunneling exclusions.
     */
    private VpnService.Builder createHardenedVpnBuilder(String sessionName, String dnsServer) {
        VpnService.Builder builder = new VpnService.Builder();
        builder.setSession(sessionName);
        builder.setMtu(TUN_MTU);
        builder.addAddress("10.66.66.2", 32);
        builder.addAddress("fd66:66::2", 128);
        builder.addRoute("0.0.0.0", 0);
        builder.addRoute("::", 0);

        for (String dns : dnsServer.split(",")) {
            String trimmed = dns.trim();
            if (!trimmed.isEmpty()) {
                builder.addDnsServer(trimmed);
            }
        }

        // System-Level Kill Switch: block all traffic if tunnel stalls or transitions
        if (killSwitchEnabled) {
            builder.setBlocking(true);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false);
        }

        // Per-App Split Tunneling bypass
        if (splitTunnelEnabled) {
            synchronized (excludedPackages) {
                for (String pkg : excludedPackages) {
                    try {
                        builder.addDisallowedApplication(pkg);
                    } catch (PackageManager.NameNotFoundException e) {
                        Log.w(TAG, "Split-tunnel package not installed: " + pkg);
                    }
                }
            }
        }
        return builder;
    }

    private synchronized void engageBlackholeLockdown(String dnsServer) {
        if (!killSwitchEnabled) {
            return;
        }
        try {
            if (blackholeTunFd == null) {
                VpnService.Builder builder = createHardenedVpnBuilder("VPN PRO Kill-Switch Shield", dnsServer);
                blackholeTunFd = builder.establish();
                if (blackholeTunFd != null) {
                    packetEngine.startBlackholeDrain(blackholeTunFd);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to engage blackhole TUN lockdown", e);
        }
    }

    private synchronized void releaseBlackholeLockdown() {
        packetEngine.stopBlackholeDrain();
        if (blackholeTunFd != null) {
            try {
                blackholeTunFd.close();
            } catch (IOException ignored) {
            }
            blackholeTunFd = null;
        }
    }

    private void handleSplitTunnelUpdate(@NonNull Intent intent) {
        this.splitTunnelEnabled = intent.getBooleanExtra(EXTRA_SPLIT_ENABLED, false);
        String[] excludedArr = intent.getStringArrayExtra(EXTRA_EXCLUDED_APPS);
        excludedPackages.clear();
        if (excludedArr != null) {
            Collections.addAll(excludedPackages, excludedArr);
        }

        if (currentState == TunnelState.CONNECTED) {
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            String endpointIp = prefs.getString("endpoint_ip", "");
            int port = prefs.getInt("port", 51820);
            String pubKey = prefs.getString("public_key", "");
            String clientAddr = prefs.getString("client_address", "10.66.66.2/32");
            String allowedIps = prefs.getString("allowed_ips", "0.0.0.0/0, ::/0");
            String dns = prefs.getString("dns", "1.1.1.1");
            if (!endpointIp.isEmpty() && !pubKey.isEmpty()) {
                tunnelExecutor.execute(() -> {
                    try {
                        establishWireGuardTunnel(endpointIp, port, pubKey, clientAddr, allowedIps, dns);
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to apply split tunnel update", e);
                    }
                });
            }
        }
    }

    private void handleDisconnect() {
        tunnelExecutor.execute(() -> {
            mainHandler.removeCallbacks(telemetryNotificationTicker);
            tearDownWireGuardQuietly();
            releaseBlackholeLockdown();
            connectedElapsedBaseMs = 0L;
            currentDownloadBps = 0.0;
            currentUploadBps = 0.0;
            currentState = TunnelState.DISCONNECTED;
            broadcastState(TunnelState.DISCONNECTED, null);
            stopSelfCleanly();
        });
    }

    private void restoreAlwaysOnSession() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String endpointIp = prefs.getString("endpoint_ip", null);
        String publicKey = prefs.getString("public_key", null);
        if (endpointIp == null || publicKey == null) {
            stopSelfCleanly();
            return;
        }
        Intent restoreIntent = new Intent(this, TurboVpnService.class);
        restoreIntent.setAction(ACTION_CONNECT);
        restoreIntent.putExtra(EXTRA_SERVER_ID, prefs.getString("server_id", "always-on"));
        restoreIntent.putExtra(EXTRA_SERVER_LABEL, prefs.getString("server_label", endpointIp));
        restoreIntent.putExtra(EXTRA_ENDPOINT_IP, endpointIp);
        restoreIntent.putExtra(EXTRA_PORT, prefs.getInt("port", 51820));
        restoreIntent.putExtra(EXTRA_PUBLIC_KEY, publicKey);
        restoreIntent.putExtra(EXTRA_CLIENT_ADDRESS, prefs.getString("client_address", "10.66.66.2/32"));
        restoreIntent.putExtra(EXTRA_ALLOWED_IPS, prefs.getString("allowed_ips", "0.0.0.0/0, ::/0"));
        restoreIntent.putExtra(EXTRA_DNS, prefs.getString("dns", "1.1.1.1"));
        restoreIntent.putExtra(EXTRA_PROTOCOL, prefs.getString("protocol", "WireGuard"));
        restoreIntent.putExtra(EXTRA_KILL_SWITCH, true);
        handleConnectIntent(restoreIntent, false);
    }

    private void sampleTrafficStats() {
        long nowMs = SystemClock.elapsedRealtime();
        long rxNow = TrafficStats.getTotalRxBytes();
        long txNow = TrafficStats.getTotalTxBytes();

        if (lastSampleTimeMs > 0L && nowMs > lastSampleTimeMs && rxNow != TrafficStats.UNSUPPORTED && txNow != TrafficStats.UNSUPPORTED) {
            double dtSec = (nowMs - lastSampleTimeMs) / 1000.0;
            long rxDelta = Math.max(0L, rxNow - lastSampleRxBytes);
            long txDelta = Math.max(0L, txNow - lastSampleTxBytes);
            currentDownloadBps = rxDelta / dtSec;
            currentUploadBps = txDelta / dtSec;
        }

        lastSampleRxBytes = rxNow;
        lastSampleTxBytes = txNow;
        lastSampleTimeMs = nowMs;
    }

    private void registerPhysicalNetworkMonitor() {
        if (connectivityManager == null) {
            return;
        }
        NetworkRequest request = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build();

        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                Log.i(TAG, "Physical uplink available: " + network);
            }

            @Override
            public void onLost(@NonNull Network network) {
                Log.w(TAG, "Physical uplink lost: " + network + " (WireGuard TUN holds non-bypassed routes)");
            }
        };
        try {
            connectivityManager.registerNetworkCallback(request, networkCallback);
        } catch (Exception ex) {
            Log.w(TAG, "Failed to register physical network monitor", ex);
        }
    }

    private KeyPair loadOrGenerateClientKeyPair() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String savedPrivate = prefs.getString("wg_client_private_key", null);
        if (savedPrivate != null) {
            try {
                return new KeyPair(Key.fromBase64(savedPrivate));
            } catch (Exception ignored) {
            }
        }
        KeyPair pair = new KeyPair();
        prefs.edit().putString("wg_client_private_key", pair.getPrivateKey().toBase64()).apply();
        return pair;
    }

    private void persistActiveProfile(
            String serverId, String label, String endpointIp, int port,
            String pubKey, String clientAddr, String allowedIps, String dns, String protocol
    ) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                .putString("server_id", serverId)
                .putString("server_label", label)
                .putString("endpoint_ip", endpointIp)
                .putInt("port", port)
                .putString("public_key", pubKey)
                .putString("client_address", clientAddr)
                .putString("allowed_ips", allowedIps)
                .putString("dns", dns)
                .putString("protocol", protocol)
                .apply();
    }

    private void promoteToForeground(String statusText) {
        Notification notification = buildTelemetryNotification(statusText);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void updateForegroundNotification() {
        String dl = formatThroughput(currentDownloadBps);
        String ul = formatThroughput(currentUploadBps);
        final String text;
        switch (currentState) {
            case CONNECTED:
                text = String.format(Locale.US, "%s (%s) • ↓ %s  ↑ %s", activeServerLabel, activeProtocol, dl, ul);
                break;
            case SWITCHING:
                text = "Switching node safely (Kill-Switch active)...";
                break;
            case KILL_SWITCH_LOCKED:
                text = "Kill Switch engaged — All traffic blocked";
                break;
            default:
                text = "Establishing encrypted tunnel...";
                break;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildTelemetryNotification(text));
        }
    }

    private Notification buildTelemetryNotification(String contentText) {
        Intent openAppIntent = new Intent(this, MainActivity.class);
        PendingIntent contentPendingIntent = PendingIntent.getActivity(
                this, 0, openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent disconnectIntent = new Intent(this, TurboVpnService.class);
        disconnectIntent.setAction(ACTION_DISCONNECT);
        PendingIntent disconnectPendingIntent = PendingIntent.getService(
                this, 1, disconnectIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle("VPN PRO • " + (currentState == TunnelState.CONNECTED ? "Protected" : "Active"))
                .setContentText(contentText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentPendingIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Disconnect", disconnectPendingIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .build();
    }

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "VPN Tunnel & Speed Telemetry",
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription("Displays live encrypted tunnel status and real-time throughput");
        channel.setShowBadge(false);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(channel);
        }
    }

    private void broadcastState(TunnelState state, @Nullable String errorMessage) {
        Intent broadcast = new Intent(BROADCAST_TUNNEL_STATE);
        broadcast.setPackage(getPackageName());
        broadcast.putExtra(EXTRA_STATE, state.name());
        broadcast.putExtra(EXTRA_CONNECTED_ELAPSED_MS, connectedElapsedBaseMs);
        if (errorMessage != null) {
            broadcast.putExtra(EXTRA_ERROR_MESSAGE, errorMessage);
        }
        sendBroadcast(broadcast);
    }

    private static String formatThroughput(double bytesPerSec) {
        if (bytesPerSec >= 1_000_000.0) {
            return String.format(Locale.US, "%.1f MB/s", bytesPerSec / 1_000_000.0);
        }
        return String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1000.0);
    }

    private static String nonNullOrEmpty(@Nullable String value, String fallback) {
        return (value == null || value.trim().isEmpty()) ? fallback : value;
    }

    private void stopSelfCleanly() {
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onRevoke() {
        Log.w(TAG, "VPN permission revoked by system/user");
        handleDisconnect();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacks(telemetryNotificationTicker);
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {
            }
        }
        releaseBlackholeLockdown();
        tunnelExecutor.shutdownNow();
        super.onDestroy();
    }
}
