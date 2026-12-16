import React from 'react';
import {
  Bell,
  ChevronRight,
  GitFork,
  Home,
  MapPin,
  RefreshCw,
  Server,
  Settings,
  Shield,
  Signal,
  User,
} from 'lucide-react';
import type {
  IpTelemetryData,
  SpeedPoint,
  SplitTunnelAppRule,
  VpnConnectionState,
  VpnProtocolType,
  VpnServerNode,
  VpnTabId,
} from '../types/vpn';
import { SpeedChartSvg } from './SpeedChartSvg';
import { WorldMapSvg } from './WorldMapSvg';

interface VpnPhoneViewportProps {
  activeTab: VpnTabId;
  onChangeTab: (tab: VpnTabId) => void;
  connectionState: VpnConnectionState;
  protocol: VpnProtocolType;
  onChangeProtocol: (p: VpnProtocolType) => void;
  killSwitchEnabled: boolean;
  onToggleKillSwitch: (val: boolean) => void;
  autoFastestMode: boolean;
  onSelectAutoFastest: () => void;
  servers: VpnServerNode[];
  activeServer: VpnServerNode | null;
  optimalServer: VpnServerNode | null;
  onSelectServer: (server: VpnServerNode) => void;
  onRefreshProbes: () => void;
  isProbing: boolean;
  ipTelemetry: IpTelemetryData | null;
  ipError: string | null;
  elapsedSeconds: number;
  downloadBps: number;
  uploadBps: number;
  totalSessionBytes: number;
  speedHistory: SpeedPoint[];
  splitTunnelEnabled: boolean;
  onToggleSplitTunnel: (val: boolean) => void;
  splitApps: SplitTunnelAppRule[];
  onToggleAppRule: (pkg: string) => void;
  onAddCustomPackage: (pkg: string, name: string) => void;
  onToggleConnect: () => void;
}

function formatHms(totalSeconds: number): string {
  const h = Math.floor(totalSeconds / 3600);
  const m = Math.floor((totalSeconds % 3600) / 60);
  const s = totalSeconds % 60;
  return [h, m, s].map((v) => String(v).padStart(2, '0')).join(':');
}

function formatSpeed(bytesPerSec: number): string {
  const mbps = (bytesPerSec * 8) / 1_000_000;
  if (mbps >= 1) return `${mbps.toFixed(1)} Mbps`;
  return `${(bytesPerSec / 1000).toFixed(0)} KB/s`;
}

function formatDataUsed(bytes: number): string {
  if (bytes >= 1_073_741_824) return `${(bytes / 1_073_741_824).toFixed(2)} GB`;
  if (bytes >= 1_048_576) return `${(bytes / 1_048_576).toFixed(2)} MB`;
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${bytes} B`;
}

function countryFlagEmoji(code: string): string {
  if (!code || code.length !== 2) return '🌐';
  const upper = code.toUpperCase();
  return String.fromCodePoint(
    0x1f1e6 + upper.charCodeAt(0) - 65,
    0x1f1e6 + upper.charCodeAt(1) - 65
  );
}

function latencyQualityLabel(ms: number | null | undefined): string {
  if (ms == null) return 'Probing';
  if (ms < 60) return 'Excellent';
  if (ms < 130) return 'Good';
  return 'Fair';
}

export const VpnPhoneViewport: React.FC<VpnPhoneViewportProps> = ({
  activeTab,
  onChangeTab,
  connectionState,
  protocol,
  onChangeProtocol,
  killSwitchEnabled,
  onToggleKillSwitch,
  autoFastestMode,
  onSelectAutoFastest,
  servers,
  activeServer,
  optimalServer,
  onSelectServer,
  onRefreshProbes,
  isProbing,
  ipTelemetry,
  ipError,
  elapsedSeconds,
  downloadBps,
  uploadBps,
  totalSessionBytes,
  speedHistory,
  splitTunnelEnabled,
  onToggleSplitTunnel,
  splitApps,
  onToggleAppRule,
  onAddCustomPackage,
  onToggleConnect,
}) => {
  const [customPkg, setCustomPkg] = React.useState('');
  const [customAppName, setCustomAppName] = React.useState('');

  const isConnected = connectionState === 'CONNECTED';
  const isTransitioning = connectionState === 'CONNECTING' || connectionState === 'SWITCHING';
  const excludedCount = splitApps.filter((a) => a.excluded).length;

  const displayedIp = isConnected && activeServer
    ? activeServer.endpointIp
    : ipTelemetry?.ip ?? (ipError ? 'Unavailable' : 'Resolving...');

  const statusHeadline =
    connectionState === 'CONNECTED'
      ? 'SECURE · CONNECTED'
      : connectionState === 'CONNECTING'
        ? 'HANDSHAKE · CONNECTING'
        : connectionState === 'SWITCHING'
          ? 'ZERO-LEAK · SWITCHING'
          : connectionState === 'KILL_SWITCH_LOCKED'
            ? 'KILL SWITCH · BLOCKED'
            : 'STANDBY · UNPROTECTED';

  const statusTextColor =
    connectionState === 'CONNECTED'
      ? 'text-[#2FE59B]'
      : isTransitioning
        ? 'text-[#2CC8F2]'
        : connectionState === 'KILL_SWITCH_LOCKED'
          ? 'text-amber-400'
          : 'text-slate-400';

  const navItems: Array<{ id: VpnTabId; label: string; icon: React.ReactNode }> = [
    { id: 'home', label: 'Home', icon: <Home className="h-[18px] w-[18px]" /> },
    { id: 'servers', label: 'Servers', icon: <Server className="h-[18px] w-[18px]" /> },
    { id: 'map', label: 'Map', icon: <MapPin className="h-[18px] w-[18px]" /> },
    { id: 'split', label: 'Split Tunnel', icon: <GitFork className="h-[18px] w-[18px]" /> },
    { id: 'settings', label: 'Settings', icon: <Settings className="h-[18px] w-[18px]" /> },
  ];

  return (
    <div className="relative flex w-full flex-col overflow-hidden rounded-[32px] border border-[#243447] bg-gradient-to-b from-[#0D1723] via-[#09121B] to-[#081018] shadow-[0_24px_80px_rgba(0,0,0,0.65)]">
      {/* Ambient radial glow behind central shield */}
      <div
        aria-hidden="true"
        className={`pointer-events-none absolute left-1/2 top-[44%] h-72 w-72 -translate-x-1/2 -translate-y-1/2 rounded-full blur-3xl transition-opacity duration-500 ${
          isConnected ? 'bg-[#2FE59B]/15 opacity-100' : 'bg-[#2CC8F2]/10 opacity-70'
        }`}
      />

      {/* Top App Bar */}
      <div className="relative z-10 flex items-center justify-between px-4 pb-2.5 pt-4">
        <button
          type="button"
          onClick={() => onChangeTab('servers')}
          className="flex items-center gap-2.5 text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#2CC8F2] rounded-xl pr-2"
        >
          <span className="flex h-9 w-9 items-center justify-center rounded-full border border-[#2CC8F2]/50 bg-[#12202E]">
            <User className="h-4 w-4 text-[#2CC8F2]" />
          </span>
          <span className="flex flex-col">
            <span className="text-sm font-bold tracking-wide text-slate-100">VPN PRO</span>
            <span className="flex items-center gap-1 text-[11px] text-slate-400">
              <Server className="h-3 w-3" />
              <span>Servers</span>
            </span>
          </span>
        </button>

        <div className="flex items-center gap-1">
          <button
            type="button"
            onClick={onRefreshProbes}
            title="Re-probe live node latencies & IP telemetry"
            aria-label="Re-probe live node latencies"
            className="flex h-10 w-10 items-center justify-center rounded-full text-slate-200 transition-colors hover:bg-white/5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#2CC8F2]"
          >
            {isProbing ? (
              <RefreshCw className="h-[18px] w-[18px] animate-spin text-[#2CC8F2]" />
            ) : (
              <Bell className="h-[18px] w-[18px]" />
            )}
          </button>
          <button
            type="button"
            onClick={() => onChangeTab('settings')}
            aria-label="Open VPN Settings"
            className="flex h-10 w-10 items-center justify-center rounded-full text-slate-200 transition-colors hover:bg-white/5 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#2CC8F2]"
          >
            <Settings className="h-[18px] w-[18px]" />
          </button>
        </div>
      </div>

      {/* Main Content Body */}
      <div className="relative z-10 flex-1 space-y-2.5 overflow-y-auto px-4 pb-3">
        {activeTab === 'home' && (
          <>
            {/* Status Header Card */}
            <div className="rounded-2xl border border-[#223344] bg-[#111C28]/90 px-3.5 py-2.5 backdrop-blur-md">
              <div className="flex items-center gap-3">
                <div className="relative flex h-6 w-6 shrink-0 items-center justify-center">
                  <span
                    className={`h-3 w-3 rounded-full ${
                      isConnected
                        ? 'bg-[#2FE59B] shadow-[0_0_12px_#2FE59B]'
                        : isTransitioning
                          ? 'bg-[#2CC8F2] shadow-[0_0_12px_#2CC8F2]'
                          : 'bg-slate-500'
                    }`}
                  />
                </div>
                <div className="min-w-0 flex-1">
                  <div className="flex items-center justify-between gap-2">
                    <span className={`text-[10px] font-semibold tracking-wider ${statusTextColor}`}>
                      {statusHeadline}
                    </span>
                    <button
                      type="button"
                      onClick={onToggleConnect}
                      className="text-[10px] font-medium tracking-wider text-slate-400 hover:text-slate-200 whitespace-nowrap"
                    >
                      {isConnected ? 'DISCONNECT' : 'DISCONNECTED'}
                    </button>
                  </div>
                  <div className="truncate text-[14px] font-semibold text-slate-100">
                    {activeServer
                      ? `${activeServer.city}, ${activeServer.countryName} - ${activeServer.nodeTag}`
                      : 'Discovering WireGuard nodes...'}
                  </div>
                  <div className="truncate font-mono text-[11px] text-slate-400 tabular-nums">
                    IP: {displayedIp} · Server Load:{' '}
                    {activeServer ? `${activeServer.capacityScore}%` : '--'}
                  </div>
                </div>
              </div>
            </div>

            {/* World Map + Optimal Server Overlay */}
            <WorldMapSvg
              servers={servers}
              activeServer={activeServer}
              optimalServer={optimalServer}
              connectionState={connectionState}
              onSelectServer={(node) => onSelectServer(node)}
            />

            {/* Central Concentric Shield Orb */}
            <div className="relative flex flex-col items-center py-1">
              <div
                aria-hidden="true"
                className="pointer-events-none absolute left-0 right-0 top-[42%] h-px bg-gradient-to-r from-transparent via-[#2CC8F2]/40 to-transparent"
              />
              <button
                type="button"
                onClick={onToggleConnect}
                aria-label={isConnected ? 'Tap to disconnect VPN' : 'Tap to connect VPN'}
                className="group relative flex h-[124px] w-[124px] items-center justify-center rounded-full focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#2CC8F2]"
              >
                {/* Outer Ring */}
                <span
                  className={`absolute inset-0 rounded-full border-2 transition-all duration-300 ${
                    isConnected
                      ? 'border-[#2FE59B]/80 shadow-[0_0_32px_rgba(47,229,155,0.35)]'
                      : isTransitioning
                        ? 'border-[#2CC8F2]/80 animate-pulse shadow-[0_0_24px_rgba(44,200,242,0.35)]'
                        : 'border-[#2B4358] group-hover:border-[#2CC8F2]/70'
                  }`}
                />
                {/* Inner Ring */}
                <span
                  className={`absolute inset-[10px] rounded-full border transition-all duration-300 ${
                    isConnected
                      ? 'border-[#2CC8F2]/75'
                      : 'border-[#23374B] group-hover:border-[#2CC8F2]/50'
                  }`}
                />
                {/* Frosted Core */}
                <span
                  className={`relative flex h-[82px] w-[82px] items-center justify-center rounded-full border transition-transform duration-200 group-active:scale-95 ${
                    isConnected
                      ? 'border-[#2FE59B]/60 bg-gradient-to-br from-[#1B4250] to-[#0D212C]'
                      : 'border-[#2B4055] bg-gradient-to-br from-[#172838] to-[#0C1622]'
                  }`}
                >
                  <Shield
                    className={`h-9 w-9 transition-colors duration-300 ${
                      isConnected ? 'text-[#2FE59B]' : 'text-[#2CC8F2]'
                    }`}
                    strokeWidth={1.8}
                  />
                </span>
              </button>

              <div className="mt-1.5 text-[14px] font-bold tracking-wider text-slate-100">
                {isConnected
                  ? 'TAP TO DISCONNECT'
                  : isTransitioning
                    ? 'ESTABLISHING TUNNEL'
                    : 'TAP TO CONNECT'}
              </div>
              <div className="mt-0.5 flex items-center gap-1.5 font-mono text-[11px] tabular-nums">
                <span className="text-slate-300">{formatHms(elapsedSeconds)}</span>
                <span className="text-slate-600">·</span>
                <span
                  className={`inline-block h-1.5 w-1.5 rounded-full ${
                    isConnected ? 'bg-[#2FE59B]' : 'bg-slate-500'
                  }`}
                />
                <span className={isConnected ? 'text-[#2FE59B]' : 'text-slate-400'}>
                  {isConnected ? 'Connected' : 'Disconnected'}
                </span>
              </div>
            </div>

            {/* Real-Time Speed Graph Card */}
            <div className="rounded-2xl border border-[#223344] bg-[#111C28]/90 px-3.5 py-2.5">
              <div className="mb-1.5 flex items-center justify-between gap-2">
                <div className="flex items-center gap-3 font-mono text-[11px] font-semibold tabular-nums">
                  <span className="text-[#2CC8F2]">↓ DL: {formatSpeed(downloadBps)}</span>
                  <span className="text-[#2FE59B]">↑ UL: {formatSpeed(uploadBps)}</span>
                </div>
                <span className="text-[11px] text-slate-400">Real-time Speed</span>
              </div>
              <SpeedChartSvg samples={speedHistory} />
            </div>

            {/* 3-Column Telemetry Strip */}
            <div className="grid grid-cols-3 divide-x divide-[#223344] rounded-2xl border border-[#223344] bg-[#111C28]/90 py-2.5 text-center">
              <div className="px-1.5">
                <div className="text-[10px] text-slate-400">Latency:</div>
                <div className="mt-0.5 truncate font-mono text-[11px] font-semibold text-[#2FE59B] tabular-nums">
                  {activeServer?.measuredLatencyMs != null
                    ? `${activeServer.measuredLatencyMs}ms (${latencyQualityLabel(activeServer.measuredLatencyMs)})`
                    : '--'}
                </div>
              </div>
              <div className="px-1.5">
                <div className="text-[10px] text-slate-400">Protocol:</div>
                <div className="mt-0.5 truncate font-mono text-[11px] font-semibold text-slate-100">
                  {protocol}
                </div>
              </div>
              <div className="px-1.5">
                <div className="text-[10px] text-slate-400">Data Used:</div>
                <div className="mt-0.5 truncate font-mono text-[11px] font-semibold text-slate-100 tabular-nums">
                  {formatDataUsed(totalSessionBytes)}
                </div>
              </div>
            </div>

            {/* Split Tunneling Toggle Row */}
            <div className="flex items-center justify-between rounded-2xl border border-[#223344] bg-[#111C28]/90 px-3.5 py-2.5">
              <button
                type="button"
                onClick={() => onChangeTab('split')}
                className="flex items-center gap-2.5 text-left"
              >
                <GitFork className="h-4 w-4 text-[#2CC8F2]" />
                <span className="text-[12.5px] font-medium text-slate-100">
                  Split Tunneling ({splitTunnelEnabled ? 'Active' : 'Off'}: {excludedCount} Apps)
                </span>
              </button>
              <button
                type="button"
                role="switch"
                aria-checked={splitTunnelEnabled}
                aria-label="Toggle split tunneling"
                onClick={() => onToggleSplitTunnel(!splitTunnelEnabled)}
                className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#2CC8F2] ${
                  splitTunnelEnabled ? 'bg-[#2FE59B]' : 'bg-[#233447]'
                }`}
              >
                <span
                  className={`inline-block h-4.5 w-4.5 transform rounded-full bg-white shadow transition-transform ${
                    splitTunnelEnabled ? 'translate-x-[22px]' : 'translate-x-[3px]'
                  }`}
                />
              </button>
            </div>

            {/* Quick Server Selector Row */}
            <button
              type="button"
              onClick={() => onChangeTab('servers')}
              className="flex w-full items-center justify-between rounded-2xl border border-[#223344] bg-[#111C28]/90 px-3.5 py-2.5 text-left transition-colors hover:border-[#2CC8F2]/50"
            >
              <div className="flex items-center gap-2.5 min-w-0">
                <span className="text-base leading-none">
                  {countryFlagEmoji(activeServer?.countryCode ?? '')}
                </span>
                <span className="truncate text-[13px] font-medium text-slate-100">
                  {activeServer
                    ? `${activeServer.city}, ${activeServer.countryName}`
                    : 'Choose Server Node'}
                </span>
              </div>
              <div className="flex shrink-0 items-center gap-2.5 font-mono text-[11px] tabular-nums">
                <span className="flex items-center gap-1 text-[#2FE59B]">
                  <Signal className="h-3.5 w-3.5" />
                  {activeServer?.measuredLatencyMs != null
                    ? `${activeServer.measuredLatencyMs} ms`
                    : '--'}
                </span>
                <span className="text-slate-300">
                  {activeServer ? `${activeServer.capacityScore}%` : '--'}
                </span>
                <ChevronRight className="h-4 w-4 text-slate-400" />
              </div>
            </button>
          </>
        )}

        {activeTab === 'servers' && (
          <div className="space-y-2.5 py-1">
            <div className="flex items-center justify-between">
              <div>
                <h2 className="text-sm font-bold text-slate-100">Global Edge Nodes</h2>
                <p className="text-[11px] text-slate-400">
                  Live TCP handshake RTT + Smart-Connect ranking
                </p>
              </div>
              <button
                type="button"
                onClick={onRefreshProbes}
                className="flex items-center gap-1.5 rounded-lg border border-[#223344] bg-[#111C28] px-2.5 py-1.5 text-[11px] font-medium text-[#2CC8F2] hover:border-[#2CC8F2]/60"
              >
                <RefreshCw className={`h-3 w-3 ${isProbing ? 'animate-spin' : ''}`} />
                Probe All
              </button>
            </div>

            <button
              type="button"
              onClick={() => {
                onSelectAutoFastest();
                onChangeTab('home');
              }}
              className={`flex w-full items-center justify-between rounded-2xl border p-3 text-left transition-colors ${
                autoFastestMode
                  ? 'border-[#2FE59B]/70 bg-[#112A2B]'
                  : 'border-[#223344] bg-[#111C28] hover:border-[#2FE59B]/40'
              }`}
            >
              <div>
                <div className="text-xs font-bold text-[#2FE59B]">Auto / Fastest Smart-Connect</div>
                <div className="mt-0.5 text-[10.5px] text-slate-400">
                  Score = (Latency × 0.7) + (Server Load × 0.3)
                </div>
              </div>
              <div className="text-right font-mono text-[11px] text-slate-200 tabular-nums">
                {optimalServer ? `${optimalServer.city} ${optimalServer.nodeTag}` : '--'}
              </div>
            </button>

            <div className="space-y-2">
              {servers.map((node) => {
                const selected = activeServer?.serverId === node.serverId;
                return (
                  <button
                    key={node.serverId}
                    type="button"
                    onClick={() => {
                      onSelectServer(node);
                      onChangeTab('home');
                    }}
                    className={`flex w-full items-center justify-between rounded-2xl border px-3.5 py-2.5 text-left transition-colors ${
                      selected
                        ? 'border-[#2CC8F2] bg-[#132535]'
                        : 'border-[#223344] bg-[#111C28] hover:border-[#344C66]'
                    }`}
                  >
                    <div className="flex items-center gap-2.5 min-w-0">
                      <span className="text-lg">{countryFlagEmoji(node.countryCode)}</span>
                      <div className="min-w-0">
                        <div className="truncate text-[13px] font-semibold text-slate-100">
                          {node.city}, {node.countryName}
                        </div>
                        <div className="font-mono text-[10.5px] text-slate-400">
                          {node.nodeTag} · {node.endpointIp}:{node.port}
                        </div>
                      </div>
                    </div>
                    <div className="text-right font-mono tabular-nums">
                      <div
                        className={`text-xs font-semibold ${
                          node.measuredLatencyMs != null && node.measuredLatencyMs < 80
                            ? 'text-[#2FE59B]'
                            : 'text-amber-300'
                        }`}
                      >
                        {node.measuredLatencyMs != null ? `${node.measuredLatencyMs} ms` : 'Timeout'}
                      </div>
                      <div className="text-[10.5px] text-slate-400">
                        Load {node.capacityScore}%
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>
          </div>
        )}

        {activeTab === 'map' && (
          <div className="space-y-3 py-1">
            <div>
              <h2 className="text-sm font-bold text-slate-100">Live WireGuard Mesh Topology</h2>
              <p className="text-[11px] text-slate-400">
                Tap any node coordinate to initiate zero-leak server switching
              </p>
            </div>
            <WorldMapSvg
              servers={servers}
              activeServer={activeServer}
              optimalServer={optimalServer}
              connectionState={connectionState}
              onSelectServer={(node) => onSelectServer(node)}
              tall
            />
            {activeServer && (
              <div className="rounded-2xl border border-[#223344] bg-[#111C28] p-3 text-xs">
                <div className="font-semibold text-slate-100">
                  Active Target: {activeServer.city}, {activeServer.countryName} ({activeServer.nodeTag})
                </div>
                <div className="mt-1 font-mono text-[11px] text-slate-400 tabular-nums">
                  Endpoint: {activeServer.endpointIp}:{activeServer.port} · DNS: {activeServer.dns}
                </div>
                <div className="mt-1 truncate font-mono text-[10.5px] text-[#2CC8F2]">
                  PubKey: {activeServer.publicKey}
                </div>
              </div>
            )}
          </div>
        )}

        {activeTab === 'split' && (
          <div className="space-y-2.5 py-1">
            <div className="flex items-center justify-between rounded-2xl border border-[#223344] bg-[#111C28] p-3">
              <div>
                <div className="text-xs font-bold text-slate-100">Per-App Split Tunneling</div>
                <div className="text-[10.5px] text-slate-400">
                  Calls VpnService.Builder.addDisallowedApplication(pkg)
                </div>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={splitTunnelEnabled}
                onClick={() => onToggleSplitTunnel(!splitTunnelEnabled)}
                className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors ${
                  splitTunnelEnabled ? 'bg-[#2FE59B]' : 'bg-[#233447]'
                }`}
              >
                <span
                  className={`inline-block h-4.5 w-4.5 transform rounded-full bg-white transition-transform ${
                    splitTunnelEnabled ? 'translate-x-[22px]' : 'translate-x-[3px]'
                  }`}
                />
              </button>
            </div>

            <form
              onSubmit={(e) => {
                e.preventDefault();
                if (customPkg.trim()) {
                  onAddCustomPackage(customPkg.trim(), customAppName.trim() || customPkg.trim());
                  setCustomPkg('');
                  setCustomAppName('');
                }
              }}
              className="flex gap-1.5"
            >
              <input
                type="text"
                value={customPkg}
                onChange={(e) => setCustomPkg(e.target.value)}
                placeholder="com.example.app"
                className="flex-1 rounded-xl border border-[#223344] bg-[#0B141E] px-2.5 py-1.5 font-mono text-[11px] text-slate-100 placeholder:text-slate-500 focus:border-[#2CC8F2] focus:outline-none"
              />
              <button
                type="submit"
                className="rounded-xl bg-[#1A3346] px-3 py-1.5 text-[11px] font-semibold text-[#2CC8F2] hover:bg-[#22435C]"
              >
                Bypass
              </button>
            </form>

            <div className="space-y-1.5">
              {splitApps.map((app) => (
                <div
                  key={app.packageName}
                  className="flex items-center justify-between rounded-xl border border-[#223344] bg-[#111C28] px-3 py-2"
                >
                  <div className="min-w-0 pr-2">
                    <div className="truncate text-xs font-medium text-slate-100">{app.appName}</div>
                    <div className="truncate font-mono text-[10px] text-slate-400">
                      {app.packageName} · {app.category}
                    </div>
                  </div>
                  <button
                    type="button"
                    role="switch"
                    aria-checked={app.excluded}
                    onClick={() => onToggleAppRule(app.packageName)}
                    className={`relative inline-flex h-5 w-9 shrink-0 items-center rounded-full transition-colors ${
                      app.excluded ? 'bg-[#2FE59B]' : 'bg-[#233447]'
                    }`}
                  >
                    <span
                      className={`inline-block h-3.5 w-3.5 transform rounded-full bg-white transition-transform ${
                        app.excluded ? 'translate-x-[18px]' : 'translate-x-[3px]'
                      }`}
                    />
                  </button>
                </div>
              ))}
            </div>
          </div>
        )}

        {activeTab === 'settings' && (
          <div className="space-y-3 py-1">
            <h2 className="text-sm font-bold text-slate-100">Tunnel & Security Engine</h2>
            <div className="rounded-2xl border border-[#223344] bg-[#111C28] p-3 space-y-2">
              <div className="text-xs font-semibold text-slate-200">VPN Protocol</div>
              {(['WireGuard®', 'OpenVPN'] as VpnProtocolType[]).map((p) => (
                <button
                  key={p}
                  type="button"
                  onClick={() => onChangeProtocol(p)}
                  className={`flex w-full items-center justify-between rounded-xl px-3 py-2 text-xs transition-colors ${
                    protocol === p
                      ? 'border border-[#2CC8F2]/60 bg-[#163042] text-slate-100'
                      : 'border border-transparent bg-[#0D1621] text-slate-400 hover:text-slate-200'
                  }`}
                >
                  <span>
                    {p === 'WireGuard®'
                      ? 'WireGuard® (ChaCha20-Poly1305 · GoBackend)'
                      : 'OpenVPN (ICS-OpenVPN TCP Fallback)'}
                  </span>
                  <span className={protocol === p ? 'text-[#2FE59B] font-semibold' : ''}>
                    {protocol === p ? 'Active' : 'Standby'}
                  </span>
                </button>
              ))}
            </div>

            <div className="flex items-center justify-between rounded-2xl border border-[#223344] bg-[#111C28] p-3">
              <div className="pr-3">
                <div className="text-xs font-semibold text-slate-100">System-Level Kill Switch</div>
                <div className="mt-0.5 text-[10.5px] text-slate-400">
                  Enforces Builder.setBlocking(true) and blackhole TUN lockdown during node drops.
                </div>
              </div>
              <button
                type="button"
                role="switch"
                aria-checked={killSwitchEnabled}
                onClick={() => onToggleKillSwitch(!killSwitchEnabled)}
                className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors ${
                  killSwitchEnabled ? 'bg-[#2FE59B]' : 'bg-[#233447]'
                }`}
              >
                <span
                  className={`inline-block h-4.5 w-4.5 transform rounded-full bg-white transition-transform ${
                    killSwitchEnabled ? 'translate-x-[22px]' : 'translate-x-[3px]'
                  }`}
                />
              </button>
            </div>

            <div className="rounded-2xl border border-[#223344] bg-[#111C28] p-3 text-[11px] space-y-1">
              <div className="font-semibold text-slate-200">Live Public Network Identity</div>
              <div className="font-mono text-slate-400">
                IP: {ipTelemetry?.ip ?? '--'} ({ipTelemetry?.source ?? 'live API'})
              </div>
              <div className="text-slate-400">
                ISP/ASN: {ipTelemetry?.org || '--'} · {ipTelemetry?.city || '--'},{' '}
                {ipTelemetry?.country_name || '--'}
              </div>
            </div>
          </div>
        )}
      </div>

      {/* Bottom 5-Tab Navigation Bar */}
      <nav
        aria-label="VPN Pro Primary Navigation"
        className="relative z-10 grid grid-cols-5 border-t border-[#1E2E3F] bg-[#0B141F]/95 px-1 pb-2.5 pt-1.5 backdrop-blur-md"
      >
        {navItems.map((item) => {
          const isActive = activeTab === item.id;
          return (
            <button
              key={item.id}
              type="button"
              onClick={() => onChangeTab(item.id)}
              className={`relative flex min-h-[44px] flex-col items-center justify-center gap-0.5 text-[10px] font-medium transition-colors whitespace-nowrap ${
                isActive ? 'text-[#2CC8F2]' : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              {isActive && (
                <span className="absolute -top-1.5 h-[2px] w-7 rounded-full bg-[#2CC8F2]" />
              )}
              {item.icon}
              <span>{item.label}</span>
            </button>
          );
        })}
      </nav>
    </div>
  );
};
