import React from 'react';
import type { VpnConnectionState, VpnServerNode } from '../types/vpn';

interface WorldMapSvgProps {
  servers: VpnServerNode[];
  activeServer: VpnServerNode | null;
  optimalServer: VpnServerNode | null;
  connectionState: VpnConnectionState;
  onSelectServer?: (server: VpnServerNode) => void;
  tall?: boolean;
}

function projectLatLon(lat: number, lon: number, width: number, height: number) {
  const x = ((lon + 180) / 360) * width;
  const y = ((90 - lat) / 180) * height;
  return {
    x: Math.max(14, Math.min(width - 14, x)),
    y: Math.max(14, Math.min(height - 14, y)),
  };
}

export const WorldMapSvg: React.FC<WorldMapSvgProps> = ({
  servers,
  activeServer,
  optimalServer,
  connectionState,
  onSelectServer,
  tall = false,
}) => {
  const W = 400;
  const H = tall ? 240 : 168;
  const isConnected = connectionState === 'CONNECTED';
  const target = activeServer ?? optimalServer;
  const targetPt = target ? projectLatLon(target.latitude, target.longitude, W, H) : { x: 208, y: 54 };

  return (
    <div
      className={`relative w-full overflow-hidden rounded-2xl border border-[#223344] bg-[#0B141F] ${
        tall ? 'h-64' : 'h-[168px]'
      }`}
    >
      <svg
        viewBox={`0 0 ${W} ${H}`}
        className="h-full w-full select-none"
        preserveAspectRatio="xMidYMid slice"
        role="img"
        aria-label="Global WireGuard server mesh topology map"
      >
        <defs>
          <radialGradient id="nodeGlowEmerald" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="#2FE59B" stopOpacity="0.8" />
            <stop offset="100%" stopColor="#2FE59B" stopOpacity="0" />
          </radialGradient>
          <radialGradient id="nodeGlowCyan" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="#2CC8F2" stopOpacity="0.65" />
            <stop offset="100%" stopColor="#2CC8F2" stopOpacity="0" />
          </radialGradient>
        </defs>

        {/* Technical lat/lon grid */}
        {[1, 2, 3, 4, 5].map((i) => (
          <line
            key={`h-${i}`}
            x1={0}
            y1={(H * i) / 6}
            x2={W}
            y2={(H * i) / 6}
            stroke="#162535"
            strokeWidth="0.75"
          />
        ))}
        {[1, 2, 3, 4, 5, 6, 7, 8].map((i) => (
          <line
            key={`v-${i}`}
            x1={(W * i) / 9}
            y1={0}
            x2={(W * i) / 9}
            y2={H}
            stroke="#162535"
            strokeWidth="0.75"
          />
        ))}

        {/* Stylized continent silhouettes matching equirectangular projection */}
        <g fill="#22364A" fillOpacity="0.62" stroke="#314C66" strokeWidth="0.6">
          {/* North America */}
          <path d="M42,26 L98,20 L124,36 L112,56 L92,64 L82,78 L66,68 L48,50 Z" />
          {/* Greenland */}
          <path d="M132,14 L156,12 L162,24 L142,28 Z" />
          {/* South America */}
          <path d="M96,86 L124,92 L134,114 L118,148 L104,150 L98,118 Z" />
          {/* Europe */}
          <path d="M180,26 L224,22 L236,38 L216,52 L184,50 L176,38 Z" />
          {/* Africa */}
          <path d="M178,58 L224,58 L238,84 L222,126 L200,128 L184,96 L172,74 Z" />
          {/* Asia */}
          <path d="M226,22 L338,24 L354,48 L334,74 L298,82 L264,78 L236,60 Z" />
          {/* India */}
          <path d="M268,66 L286,68 L278,92 L266,80 Z" />
          {/* SE Asia / Indonesia */}
          <path d="M298,88 L322,90 L328,100 L302,98 Z" />
          {/* Australia */}
          <path d="M314,112 L354,110 L362,134 L334,142 L316,130 Z" />
        </g>

        {/* Curved mesh links from global nodes to active/optimal server */}
        {servers.map((node) => {
          if (target && node.serverId === target.serverId) return null;
          const pt = projectLatLon(node.latitude, node.longitude, W, H);
          const midX = (pt.x + targetPt.x) / 2;
          const midY = Math.min(pt.y, targetPt.y) - 18;
          return (
            <path
              key={`arc-${node.serverId}`}
              d={`M ${pt.x} ${pt.y} Q ${midX} ${midY} ${targetPt.x} ${targetPt.y}`}
              fill="none"
              stroke={isConnected ? '#2FE59B' : '#2CC8F2'}
              strokeOpacity={isConnected ? 0.55 : 0.28}
              strokeWidth={isConnected ? 1.35 : 0.9}
              strokeDasharray={isConnected ? undefined : '3 3'}
            />
          );
        })}

        {/* Server coordinate nodes */}
        {servers.map((node) => {
          const pt = projectLatLon(node.latitude, node.longitude, W, H);
          const isTarget = target?.serverId === node.serverId;
          return (
            <g
              key={node.serverId}
              className={onSelectServer ? 'cursor-pointer' : undefined}
              onClick={() => onSelectServer?.(node)}
            >
              <circle
                cx={pt.x}
                cy={pt.y}
                r={isTarget ? 14 : 8}
                fill={isTarget ? 'url(#nodeGlowEmerald)' : 'url(#nodeGlowCyan)'}
              />
              <circle
                cx={pt.x}
                cy={pt.y}
                r={isTarget ? 4.2 : 2.6}
                fill={isTarget ? '#2FE59B' : '#2CC8F2'}
                stroke="#071019"
                strokeWidth="1"
              />
            </g>
          );
        })}
      </svg>

      {/* Floating Optimal Server Card matching attached reference layout */}
      <div className="pointer-events-none absolute bottom-2.5 left-2.5 rounded-xl border border-[#26384B] bg-[#111C28]/90 px-3 py-2 backdrop-blur-md">
        <div className="text-[10px] font-medium text-slate-400">Optimal Server:</div>
        <div className="text-xs font-semibold text-slate-100">
          {optimalServer ? `${optimalServer.city} ${optimalServer.nodeTag}` : 'Probing nodes...'}
        </div>
        <div className="mt-0.5 font-mono text-[10px] text-[#2FE59B] tabular-nums">
          Ping: {optimalServer?.measuredLatencyMs != null ? `${optimalServer.measuredLatencyMs}ms` : '--'} | Load:{' '}
          {optimalServer ? `${optimalServer.capacityScore}%` : '--'}
        </div>
      </div>
    </div>
  );
};
