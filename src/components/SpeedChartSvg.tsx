import React from 'react';
import type { SpeedPoint } from '../types/vpn';

interface SpeedChartSvgProps {
  samples: SpeedPoint[];
}

function buildSmoothPath(points: Array<{ x: number; y: number }>): string {
  if (points.length === 0) return '';
  if (points.length === 1) return `M ${points[0].x} ${points[0].y}`;
  let d = `M ${points[0].x} ${points[0].y}`;
  for (let i = 0; i < points.length - 1; i++) {
    const p0 = points[i];
    const p1 = points[i + 1];
    const cx = (p0.x + p1.x) / 2;
    d += ` C ${cx} ${p0.y}, ${cx} ${p1.y}, ${p1.x} ${p1.y}`;
  }
  return d;
}

export const SpeedChartSvg: React.FC<SpeedChartSvgProps> = ({ samples }) => {
  const W = 340;
  const H = 68;

  const maxBps = Math.max(
    12_000,
    ...samples.map((s) => Math.max(s.downloadBytesPerSec, s.uploadBytesPerSec))
  );

  const dlPoints = samples.map((s, idx) => ({
    x: samples.length > 1 ? (idx / (samples.length - 1)) * W : W,
    y: H - 6 - (s.downloadBytesPerSec / maxBps) * (H - 14),
  }));

  const ulPoints = samples.map((s, idx) => ({
    x: samples.length > 1 ? (idx / (samples.length - 1)) * W : W,
    y: H - 6 - (s.uploadBytesPerSec / maxBps) * (H - 14),
  }));

  const dlLine = buildSmoothPath(dlPoints);
  const ulLine = buildSmoothPath(ulPoints);
  const dlArea = dlPoints.length > 1 ? `${dlLine} L ${W} ${H} L 0 ${H} Z` : '';
  const ulArea = ulPoints.length > 1 ? `${ulLine} L ${W} ${H} L 0 ${H} Z` : '';

  return (
    <svg
      viewBox={`0 0 ${W} ${H}`}
      className="h-[68px] w-full overflow-visible"
      preserveAspectRatio="none"
      role="img"
      aria-label="Real-time download and upload throughput chart"
    >
      <defs>
        <linearGradient id="dlAreaGrad" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stopColor="#2CC8F2" stopOpacity="0.28" />
          <stop offset="100%" stopColor="#2CC8F2" stopOpacity="0.0" />
        </linearGradient>
        <linearGradient id="ulAreaGrad" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stopColor="#2FE59B" stopOpacity="0.24" />
          <stop offset="100%" stopColor="#2FE59B" stopOpacity="0.0" />
        </linearGradient>
      </defs>

      {[1, 2, 3].map((row) => (
        <line
          key={`grid-h-${row}`}
          x1={0}
          y1={(H * row) / 4}
          x2={W}
          y2={(H * row) / 4}
          stroke="#1D2E40"
          strokeWidth="0.75"
        />
      ))}
      {[1, 2, 3, 4, 5].map((col) => (
        <line
          key={`grid-v-${col}`}
          x1={(W * col) / 6}
          y1={0}
          x2={(W * col) / 6}
          y2={H}
          stroke="#1D2E40"
          strokeWidth="0.6"
        />
      ))}

      {samples.length < 2 ? (
        <line
          x1={0}
          y1={H - 6}
          x2={W}
          y2={H - 6}
          stroke="#263B50"
          strokeWidth="1.5"
        />
      ) : (
        <>
          <path d={dlArea} fill="url(#dlAreaGrad)" />
          <path d={ulArea} fill="url(#ulAreaGrad)" />
          <path d={dlLine} fill="none" stroke="#2CC8F2" strokeWidth="2" strokeLinecap="round" />
          <path d={ulLine} fill="none" stroke="#2FE59B" strokeWidth="1.8" strokeLinecap="round" />
        </>
      )}
    </svg>
  );
};
