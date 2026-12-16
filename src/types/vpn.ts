export type VpnConnectionState =
  | 'DISCONNECTED'
  | 'CONNECTING'
  | 'SWITCHING'
  | 'CONNECTED'
  | 'KILL_SWITCH_LOCKED';

export type VpnProtocolType = 'WireGuard®' | 'OpenVPN';

export type VpnTabId = 'home' | 'servers' | 'map' | 'split' | 'settings';

export interface VpnServerNode {
  serverId: string;
  countryCode: string;
  countryName: string;
  city: string;
  nodeTag: string;
  endpointIp: string;
  probeHost: string;
  probePort: number;
  port: number;
  publicKey: string;
  allowedIPs: string;
  dns: string;
  latitude: number;
  longitude: number;
  capacityScore: number;
  measuredLatencyMs: number | null;
  compositeScore: number;
}

export interface IpTelemetryData {
  ip: string;
  city: string;
  region: string;
  country_name: string;
  country_code: string;
  org: string;
  latitude: number;
  longitude: number;
  source?: string;
  fetchedAt?: string;
}

export interface SpeedPoint {
  timestampMs: number;
  downloadBytesPerSec: number;
  uploadBytesPerSec: number;
}

export interface SplitTunnelAppRule {
  packageName: string;
  appName: string;
  category: string;
  excluded: boolean;
}

export interface AndroidFileEntry {
  path: string;
  name: string;
  language: string;
  sizeBytes: number;
  content: string;
}
