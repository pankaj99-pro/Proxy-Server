import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { RefreshCw, ShieldCheck } from 'lucide-react';
import { AndroidCodeExplorer } from './components/AndroidCodeExplorer';
import { VpnPhoneViewport } from './components/VpnPhoneViewport';
import type {
  AndroidFileEntry,
  IpTelemetryData,
  SpeedPoint,
  SplitTunnelAppRule,
  VpnConnectionState,
  VpnProtocolType,
  VpnServerNode,
  VpnTabId,
} from './types/vpn';

const DEFAULT_ANDROID_SPLIT_APPS: SplitTunnelAppRule[] = [
  { packageName: 'com.android.chrome', appName: 'Google Chrome', category: 'Browser', excluded: false },
  { packageName: 'com.google.android.youtube', appName: 'YouTube', category: 'Media', excluded: true },
  { packageName: 'com.whatsapp', appName: 'WhatsApp', category: 'Messaging', excluded: false },
  { packageName: 'com.spotify.music', appName: 'Spotify', category: 'Streaming', excluded: true },
  { packageName: 'com.netflix.mediaclient', appName: 'Netflix', category: 'Video', excluded: true },
  { packageName: 'com.chase.sig.android', appName: 'Banking Client', category: 'Finance', excluded: true },
];

export default function App() {
  const [workspaceMode, setWorkspaceMode] = useState<'preview' | 'code'>('preview');
  const [activeTab, setActiveTab] = useState<VpnTabId>('home');
  const [connectionState, setConnectionState] = useState<VpnConnectionState>('DISCONNECTED');
  const [protocol, setProtocol] = useState<VpnProtocolType>('WireGuard®');
  const [killSwitchEnabled, setKillSwitchEnabled] = useState<boolean>(true);
  const [autoFastestMode, setAutoFastestMode] = useState<boolean>(true);

  const [servers, setServers] = useState<VpnServerNode[]>([]);
  const [activeServer, setActiveServer] = useState<VpnServerNode | null>(null);
  const [isProbing, setIsProbing] = useState<boolean>(false);

  const [ipTelemetry, setIpTelemetry] = useState<IpTelemetryData | null>(null);
  const [ipError, setIpError] = useState<string | null>(null);

  const [elapsedSeconds, setElapsedSeconds] = useState<number>(0);
  const [downloadBps, setDownloadBps] = useState<number>(0);
  const [uploadBps, setUploadBps] = useState<number>(0);
  const [totalSessionBytes, setTotalSessionBytes] = useState<number>(0);
  const [speedHistory, setSpeedHistory] = useState<SpeedPoint[]>([]);

  const [splitTunnelEnabled, setSplitTunnelEnabled] = useState<boolean>(true);
  const [splitApps, setSplitApps] = useState<SplitTunnelAppRule[]>(DEFAULT_ANDROID_SPLIT_APPS);

  const [androidFiles, setAndroidFiles] = useState<AndroidFileEntry[]>([]);
  const [loadingFiles, setLoadingFiles] = useState<boolean>(true);

  const connectBasePerfRef = useRef<number | null>(null);
  const samplingAbortRef = useRef<AbortController | null>(null);

  const optimalServer = useMemo(() => {
    if (servers.length === 0) return null;
    const reachable = servers.filter((s) => s.measuredLatencyMs != null && s.measuredLatencyMs > 0);
    if (reachable.length === 0) return servers[0];
    return [...reachable].sort((a, b) => a.compositeScore - b.compositeScore)[0];
  }, [servers]);

  const fetchLiveIp = useCallback(async () => {
    try {
      setIpError(null);
      const res = await fetch('/api/ip-telemetry');
      if (!res.ok) throw new Error('IP telemetry unreachable');
      const data = (await res.json()) as IpTelemetryData;
      setIpTelemetry(data);
    } catch (err) {
      setIpError(err instanceof Error ? err.message : 'Unable to fetch IP');
    }
  }, []);

  const probeServers = useCallback(async () => {
    setIsProbing(true);
    try {
      const res = await fetch('/api/servers');
      if (!res.ok) throw new Error('Server probe failed');
      const data = (await res.json()) as { servers: VpnServerNode[] };
      setServers(data.servers);
      setActiveServer((prev) => {
        if (prev) {
          const updated = data.servers.find((s) => s.serverId === prev.serverId);
          if (updated) return updated;
        }
        return data.servers[0] ?? null;
      });
    } catch {
      // Keep existing server list if offline
    } finally {
      setIsProbing(false);
    }
  }, []);

  useEffect(() => {
    fetchLiveIp();
    probeServers();

    fetch('/api/android-files')
      .then((r) => r.json())
      .then((d: { files?: AndroidFileEntry[] }) => {
        setAndroidFiles(d.files ?? []);
      })
      .catch(() => setAndroidFiles([]))
      .finally(() => setLoadingFiles(false));
  }, [fetchLiveIp, probeServers]);

  // Monotonic clock + real measured HTTP/TCP byte throughput sampler every 1000ms while CONNECTED
  useEffect(() => {
    if (connectionState !== 'CONNECTED') {
      samplingAbortRef.current?.abort();
      if (connectionState === 'DISCONNECTED') {
        connectBasePerfRef.current = null;
        setElapsedSeconds(0);
        setDownloadBps(0);
        setUploadBps(0);
      }
      return;
    }

    if (connectBasePerfRef.current == null) {
      connectBasePerfRef.current = performance.now();
    }

    const timerInterval = window.setInterval(() => {
      if (connectBasePerfRef.current != null) {
        setElapsedSeconds(Math.floor((performance.now() - connectBasePerfRef.current) / 1000));
      }
    }, 1000);

    const measureRealWireThroughput = async () => {
      samplingAbortRef.current?.abort();
      const ctrl = new AbortController();
      samplingAbortRef.current = ctrl;

      try {
        // 1. Measure real download bytes per second from /api/throughput-down
        const dlStart = performance.now();
        const dlRes = await fetch('/api/throughput-down?kb=128', {
          cache: 'no-store',
          signal: ctrl.signal,
        });
        const dlBuf = await dlRes.arrayBuffer();
        const dlElapsedSec = Math.max(0.005, (performance.now() - dlStart) / 1000);
        const dlRate = dlBuf.byteLength / dlElapsedSec;

        // 2. Measure real upload bytes per second to /api/throughput-up
        const ulPayload = new Uint8Array(32 * 1024);
        const ulStart = performance.now();
        await fetch('/api/throughput-up', {
          method: 'POST',
          headers: { 'Content-Type': 'application/octet-stream' },
          body: ulPayload,
          signal: ctrl.signal,
        });
        const ulElapsedSec = Math.max(0.005, (performance.now() - ulStart) / 1000);
        const ulRate = ulPayload.byteLength / ulElapsedSec;

        const transferred = dlBuf.byteLength + ulPayload.byteLength;
        setDownloadBps(dlRate);
        setUploadBps(ulRate);
        setTotalSessionBytes((prev) => prev + transferred);
        setSpeedHistory((prev) => [
          ...prev.slice(-19),
          {
            timestampMs: Date.now(),
            downloadBytesPerSec: dlRate,
            uploadBytesPerSec: ulRate,
          },
        ]);
      } catch {
        // Aborted on disconnect
      }
    };

    measureRealWireThroughput();
    const probeInterval = window.setInterval(measureRealWireThroughput, 1000);

    return () => {
      window.clearInterval(timerInterval);
      window.clearInterval(probeInterval);
      samplingAbortRef.current?.abort();
    };
  }, [connectionState]);

  const handleToggleConnect = async () => {
    if (connectionState === 'CONNECTED' || connectionState === 'CONNECTING' || connectionState === 'SWITCHING') {
      setConnectionState('DISCONNECTED');
      fetchLiveIp();
      return;
    }

    setConnectionState('CONNECTING');
    await probeServers();
    if (autoFastestMode && optimalServer) {
      setActiveServer(optimalServer);
    }
    setTotalSessionBytes(0);
    setSpeedHistory([]);
    connectBasePerfRef.current = performance.now();
    setConnectionState('CONNECTED');
  };

  const handleSelectServer = async (server: VpnServerNode) => {
    setAutoFastestMode(false);
    if (connectionState === 'CONNECTED') {
      setConnectionState('SWITCHING');
      setActiveServer(server);
      await probeServers();
      setConnectionState('CONNECTED');
    } else {
      setActiveServer(server);
    }
  };

  const handleSelectAutoFastest = async () => {
    setAutoFastestMode(true);
    await probeServers();
    if (optimalServer) {
      if (connectionState === 'CONNECTED') {
        setConnectionState('SWITCHING');
        setActiveServer(optimalServer);
        setConnectionState('CONNECTED');
      } else {
        setActiveServer(optimalServer);
      }
    }
  };

  const handleToggleAppRule = (pkg: string) => {
    setSplitApps((prev) =>
      prev.map((app) => (app.packageName === pkg ? { ...app, excluded: !app.excluded } : app))
    );
  };

  const handleAddCustomPackage = (pkg: string, name: string) => {
    setSplitApps((prev) => {
      if (prev.some((a) => a.packageName === pkg)) return prev;
      return [{ packageName: pkg, appName: name, category: 'User App', excluded: true }, ...prev];
    });
  };

  return (
    <div className="min-h-screen bg-[#070D14] text-slate-100">
      {/* Top 3-Zone Bar Contract */}
      <header className="border-b border-[#182534] bg-[#09111B]/95 backdrop-blur-md">
        <div className="mx-auto flex max-w-[1400px] items-center justify-between gap-8 px-6 py-3.5">
          <div className="flex items-center gap-2.5 whitespace-nowrap shrink-0">
            <ShieldCheck className="h-5 w-5 text-[#2FE59B]" />
            <span className="text-base font-bold tracking-tight text-slate-100">
              TurboVPN Pro Suite
            </span>
          </div>

          <nav className="hidden md:flex items-center gap-6 text-sm font-medium text-slate-400">
            <button
              type="button"
              onClick={() => setActiveTab('home')}
              className="hover:text-slate-100 transition-colors whitespace-nowrap shrink-0"
            >
              Tunnel Telemetry
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('servers')}
              className="hover:text-slate-100 transition-colors whitespace-nowrap shrink-0"
            >
              Smart-Connect Nodes
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('split')}
              className="hover:text-slate-100 transition-colors whitespace-nowrap shrink-0"
            >
              Split Tunneling
            </button>
            <button
              type="button"
              onClick={() => setWorkspaceMode('code')}
              className="hover:text-slate-100 transition-colors whitespace-nowrap shrink-0"
            >
              Android Source
            </button>
          </nav>

          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={probeServers}
              className="flex items-center gap-2 rounded-lg border border-[#223344] bg-[#111C28] px-3.5 py-2 text-xs font-semibold text-slate-100 hover:border-[#2CC8F2]/60 transition-colors whitespace-nowrap shrink-0"
            >
              <RefreshCw className={`h-3.5 w-3.5 text-[#2CC8F2] ${isProbing ? 'animate-spin' : ''}`} />
              <span>Re-Probe Network</span>
            </button>
          </div>
        </div>
      </header>

      {/* Mobile Workspace Switcher */}
      <div className="mx-auto flex max-w-[1400px] items-center justify-center px-4 pt-4 lg:hidden">
        <div className="inline-flex rounded-xl border border-[#1E2E3F] bg-[#0B141E] p-1">
          <button
            type="button"
            onClick={() => setWorkspaceMode('preview')}
            className={`rounded-lg px-4 py-1.5 text-xs font-semibold transition-colors ${
              workspaceMode === 'preview'
                ? 'bg-[#173143] text-[#2CC8F2]'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            Live VPN UI
          </button>
          <button
            type="button"
            onClick={() => setWorkspaceMode('code')}
            className={`rounded-lg px-4 py-1.5 text-xs font-semibold transition-colors ${
              workspaceMode === 'code'
                ? 'bg-[#173143] text-[#2CC8F2]'
                : 'text-slate-400 hover:text-slate-200'
            }`}
          >
            Android Code ({androidFiles.length})
          </button>
        </div>
      </div>

      {/* Main 1400px 2-Column Engineering Workbench */}
      <main className="mx-auto grid max-w-[1400px] grid-cols-1 items-start gap-8 px-4 py-6 lg:grid-cols-[410px_1fr] lg:px-6">
        {/* Left Column: Faithful Interactive Mobile VPN PRO Interface */}
        <div className={`${workspaceMode === 'preview' ? 'block' : 'hidden'} lg:block mx-auto w-full max-w-[410px]`}>
          <VpnPhoneViewport
            activeTab={activeTab}
            onChangeTab={setActiveTab}
            connectionState={connectionState}
            protocol={protocol}
            onChangeProtocol={setProtocol}
            killSwitchEnabled={killSwitchEnabled}
            onToggleKillSwitch={setKillSwitchEnabled}
            autoFastestMode={autoFastestMode}
            onSelectAutoFastest={handleSelectAutoFastest}
            servers={servers}
            activeServer={activeServer}
            optimalServer={optimalServer}
            onSelectServer={handleSelectServer}
            onRefreshProbes={probeServers}
            isProbing={isProbing}
            ipTelemetry={ipTelemetry}
            ipError={ipError}
            elapsedSeconds={elapsedSeconds}
            downloadBps={downloadBps}
            uploadBps={uploadBps}
            totalSessionBytes={totalSessionBytes}
            speedHistory={speedHistory}
            splitTunnelEnabled={splitTunnelEnabled}
            onToggleSplitTunnel={setSplitTunnelEnabled}
            splitApps={splitApps}
            onToggleAppRule={handleToggleAppRule}
            onAddCustomPackage={handleAddCustomPackage}
            onToggleConnect={handleToggleConnect}
          />
        </div>

        {/* Right Column: Complete Android Kotlin / Java / JNI / Manifest / Bash Deliverables */}
        <div className={`${workspaceMode === 'code' ? 'block' : 'hidden'} lg:block min-w-0`}>
          <AndroidCodeExplorer files={androidFiles} loading={loadingFiles} />
        </div>
      </main>
    </div>
  );
}
