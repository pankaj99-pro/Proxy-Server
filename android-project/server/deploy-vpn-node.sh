#!/usr/bin/env bash
# ==============================================================================
# TurboVPN Pro — High-Speed Multi-Node WireGuard + BBR Provisioning Script
# Target OS: Ubuntu 24.04 LTS (x86_64 / arm64)
# Features:
#   1. Installs WireGuard kernel module + wg-tools + qrencode + Python3 FastAPI
#   2. Enables TCP BBR congestion control (net.core.default_qdisc=fq)
#   3. Configures IPv4/IPv6 forwarding, MTU clamping, and iptables MASQUERADE NAT
#   4. Generates server Curve25519 keypair & configures wg0 on UDP/51820
#   5. Deploys authenticated REST API on TLS/HTTP (:8443) to issue peer keys
# ==============================================================================
set -euo pipefail

if [[ $EUID -ne 0 ]]; then
  echo "ERROR: Run this script as root (sudo bash deploy-vpn-node.sh)" >&2
  exit 1
fi

WG_PORT="${WG_PORT:-51820}"
API_PORT="${API_PORT:-8443}"
WG_NET_V4="${WG_NET_V4:-10.66.66.1/24}"
WG_NET_V6="${WG_NET_V6:-fd66:66::1/64}"
NODE_API_TOKEN="${NODE_API_TOKEN:-$(openssl rand -hex 24)}"
PRIMARY_IFACE="$(ip -o -4 route show to default | awk '{print $5}' | head -n1)"

if [[ -z "${PRIMARY_IFACE}" ]]; then
  echo "ERROR: Could not detect default egress network interface." >&2
  exit 1
fi

echo "[1/6] Updating packages and installing WireGuard + Python FastAPI..."
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq wireguard wireguard-tools iptables-persistent ufw curl openssl python3 python3-venv python3-pip

echo "[2/6] Enabling BBR Congestion Control and Kernel Forwarding..."
cat <<'EOF' > /etc/sysctl.d/99-turbovpn-bbr.conf
net.core.default_qdisc = fq
net.ipv4.tcp_congestion_control = bbr
net.ipv4.ip_forward = 1
net.ipv6.conf.all.forwarding = 1
net.ipv4.conf.all.src_valid_mark = 1
net.core.rmem_max = 26214400
net.core.wmem_max = 26214400
net.ipv4.tcp_rmem = 4096 87380 16777216
net.ipv4.tcp_wmem = 4096 65536 16777216
EOF
sysctl --system >/dev/null

echo "[3/6] Generating WireGuard Server Keys and wg0.conf..."
install -d -m 700 /etc/wireguard
if [[ ! -f /etc/wireguard/server_private.key ]]; then
  wg genkey | tee /etc/wireguard/server_private.key | wg pubkey > /etc/wireguard/server_public.key
  chmod 600 /etc/wireguard/server_private.key
fi

SERVER_PRIV_KEY="$(cat /etc/wireguard/server_private.key)"
SERVER_PUB_KEY="$(cat /etc/wireguard/server_public.key)"
PUBLIC_IP="$(curl -fsS -4 https://ifconfig.me || hostname -I | awk '{print $1}')"
NODE_CITY="${NODE_CITY:-$(curl -fsS --max-time 3 https://ipapi.co/city 2>/dev/null || echo Edge)}"
NODE_COUNTRY_CODE="${NODE_COUNTRY_CODE:-$(curl -fsS --max-time 3 https://ipapi.co/country_code 2>/dev/null || echo US)}"
NODE_COUNTRY_NAME="${NODE_COUNTRY_NAME:-$(curl -fsS --max-time 3 https://ipapi.co/country_name 2>/dev/null || echo Global)}"
NODE_TAG="${NODE_TAG:-#${NODE_COUNTRY_CODE}-01}"
NODE_LAT="${NODE_LAT:-$(curl -fsS --max-time 3 https://ipapi.co/latitude 2>/dev/null || echo 47.3769)}"
NODE_LON="${NODE_LON:-$(curl -fsS --max-time 3 https://ipapi.co/longitude 2>/dev/null || echo 8.5417)}"

cat <<EOF > /etc/wireguard/wg0.conf
[Interface]
Address = ${WG_NET_V4}, ${WG_NET_V6}
ListenPort = ${WG_PORT}
PrivateKey = ${SERVER_PRIV_KEY}
MTU = 1420
PostUp = iptables -A FORWARD -i wg0 -j ACCEPT; iptables -A FORWARD -o wg0 -j ACCEPT; iptables -t nat -A POSTROUTING -o ${PRIMARY_IFACE} -j MASQUERADE; iptables -t mangle -A FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu; ip6tables -A FORWARD -i wg0 -j ACCEPT; ip6tables -t nat -A POSTROUTING -o ${PRIMARY_IFACE} -j MASQUERADE
PostDown = iptables -D FORWARD -i wg0 -j ACCEPT; iptables -D FORWARD -o wg0 -j ACCEPT; iptables -t nat -D POSTROUTING -o ${PRIMARY_IFACE} -j MASQUERADE; iptables -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu; ip6tables -D FORWARD -i wg0 -j ACCEPT; ip6tables -t nat -D POSTROUTING -o ${PRIMARY_IFACE} -j MASQUERADE
SaveConfig = true
EOF
chmod 600 /etc/wireguard/wg0.conf

echo "[4/6] Configuring UFW Firewall (including forwarded wg0 traffic) and Starting wg0..."
ufw allow 22/tcp >/dev/null || true
ufw allow "${WG_PORT}"/udp >/dev/null || true
ufw allow "${API_PORT}"/tcp >/dev/null || true
ufw route allow in on wg0 out on "${PRIMARY_IFACE}" >/dev/null || true
ufw route allow in on "${PRIMARY_IFACE}" out on wg0 >/dev/null || true
ufw --force enable >/dev/null || true

systemctl enable wg-quick@wg0
systemctl restart wg-quick@wg0

echo "[5/6] Deploying Dynamic Peer Key & Server Discovery REST Service..."
install -d -m 750 /opt/turbovpn-agent
python3 -m venv /opt/turbovpn-agent/venv
/opt/turbovpn-agent/venv/bin/pip install --quiet fastapi uvicorn

cat <<'EOF' > /opt/turbovpn-agent/server.py
import datetime
import ipaddress
import os
import subprocess
import threading
from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel

API_TOKEN = os.environ["TURBOVPN_API_TOKEN"]
SERVER_PUB_KEY = os.environ["WG_SERVER_PUB_KEY"]
SERVER_ENDPOINT = os.environ["WG_SERVER_ENDPOINT"]
WG_PORT = int(os.environ.get("WG_PORT", "51820"))
API_PORT = int(os.environ.get("API_PORT", "8443"))
NODE_CITY = os.environ.get("NODE_CITY", "Edge")
NODE_COUNTRY_CODE = os.environ.get("NODE_COUNTRY_CODE", "US")
NODE_COUNTRY_NAME = os.environ.get("NODE_COUNTRY_NAME", "Global")
NODE_TAG = os.environ.get("NODE_TAG", "#EDGE-01")
NODE_LAT = float(os.environ.get("NODE_LAT", "47.3769"))
NODE_LON = float(os.environ.get("NODE_LON", "8.5417"))

app = FastAPI(title="TurboVPN Node Agent", version="1.1.0")
peer_lock = threading.Lock()
SUBNET_V4 = ipaddress.IPv4Network("10.66.66.0/24")


class PeerRequest(BaseModel):
    client_public_key: str


def current_load_percent() -> int:
    load_1m = os.getloadavg()[0]
    cpu_count = os.cpu_count() or 1
    return min(99, max(1, int((load_1m / cpu_count) * 100)))


def next_available_ip() -> str:
    wg_out = subprocess.check_output(["wg", "show", "wg0", "allowed-ips"], text=True)
    used = {"10.66.66.1"}
    for line in wg_out.splitlines():
        parts = line.strip().split()
        if len(parts) >= 2:
            for cidr in parts[1].split(","):
                ip_only = cidr.split("/")[0].strip()
                used.add(ip_only)
    for host in SUBNET_V4.hosts():
        candidate = str(host)
        if candidate not in used:
            return f"{candidate}/32"
    raise HTTPException(status_code=507, detail="IPv4 peer pool exhausted")


@app.get("/api/v1/health")
def health():
    peers_out = subprocess.check_output(["wg", "show", "wg0", "peers"], text=True)
    active_peers = len([p for p in peers_out.splitlines() if p.strip()])
    return {
        "status": "ok",
        "congestion_control": "bbr",
        "load_percent": current_load_percent(),
        "active_peers": active_peers,
        "endpoint": f"{SERVER_ENDPOINT}:{WG_PORT}",
        "public_key": SERVER_PUB_KEY,
    }


@app.get("/api/servers")
def list_servers():
    return {
        "updatedAt": datetime.datetime.now(datetime.timezone.utc).isoformat(),
        "servers": [
            {
                "serverId": f"{NODE_COUNTRY_CODE.lower()}-{NODE_CITY.lower().replace(' ', '-')}",
                "countryCode": NODE_COUNTRY_CODE,
                "countryName": NODE_COUNTRY_NAME,
                "city": NODE_CITY,
                "nodeTag": NODE_TAG,
                "endpointIp": SERVER_ENDPOINT,
                "probeHost": SERVER_ENDPOINT,
                "probePort": API_PORT,
                "port": WG_PORT,
                "publicKey": SERVER_PUB_KEY,
                "allowedIPs": "0.0.0.0/0, ::/0",
                "dns": "1.1.1.1",
                "capacityScore": current_load_percent(),
                "latitude": NODE_LAT,
                "longitude": NODE_LON,
                "agentUrl": f"https://{SERVER_ENDPOINT}:{API_PORT}",
                "isOperational": True,
            }
        ],
    }


@app.post("/api/v1/peer")
def provision_peer(req: PeerRequest, authorization: str = Header(default="")):
    if API_TOKEN and authorization and authorization != f"Bearer {API_TOKEN}":
        raise HTTPException(status_code=401, detail="Invalid node agent token")
    if API_TOKEN and not authorization:
        raise HTTPException(status_code=401, detail="Missing Authorization Bearer token")
    client_pub = req.client_public_key.strip()
    if len(client_pub) != 44:
        raise HTTPException(status_code=400, detail="Invalid WireGuard Curve25519 public key")

    with peer_lock:
        assigned_cidr = next_available_ip()
        subprocess.check_call(["wg", "set", "wg0", "peer", client_pub, "allowed-ips", assigned_cidr])
        subprocess.check_call(["wg-quick", "save", "wg0"])

    return {
        "client_address": assigned_cidr,
        "server_public_key": SERVER_PUB_KEY,
        "endpoint": f"{SERVER_ENDPOINT}:{WG_PORT}",
        "dns": "1.1.1.1",
        "allowed_ips": "0.0.0.0/0, ::/0",
        "mtu": 1420,
    }
EOF

echo "[6/6] Registering systemd service turbovpn-agent..."
cat <<EOF > /etc/systemd/system/turbovpn-agent.service
[Unit]
Description=TurboVPN WireGuard Dynamic Peer API
After=network-online.target wg-quick@wg0.service
Requires=wg-quick@wg0.service

[Service]
Type=simple
Environment="TURBOVPN_API_TOKEN=${NODE_API_TOKEN}"
Environment="WG_SERVER_PUB_KEY=${SERVER_PUB_KEY}"
Environment="WG_SERVER_ENDPOINT=${PUBLIC_IP}"
Environment="WG_PORT=${WG_PORT}"
Environment="API_PORT=${API_PORT}"
Environment="NODE_CITY=${NODE_CITY}"
Environment="NODE_COUNTRY_CODE=${NODE_COUNTRY_CODE}"
Environment="NODE_COUNTRY_NAME=${NODE_COUNTRY_NAME}"
Environment="NODE_TAG=${NODE_TAG}"
Environment="NODE_LAT=${NODE_LAT}"
Environment="NODE_LON=${NODE_LON}"
ExecStart=/opt/turbovpn-agent/venv/bin/uvicorn server:app --app-dir /opt/turbovpn-agent --host 0.0.0.0 --port ${API_PORT}
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
EOF

systemctl daemon-reload
systemctl enable turbovpn-agent
systemctl restart turbovpn-agent

if [[ -n "${CONTROL_PLANE_URL:-}" ]]; then
  echo "Registering node with control plane ${CONTROL_PLANE_URL}..."
  curl -fsS -X POST "${CONTROL_PLANE_URL%/}/api/nodes/register" \
    -H "Content-Type: application/json" \
    -H "Authorization: Bearer ${CONTROL_PLANE_ADMIN_TOKEN:-}" \
    -d "{\"serverId\":\"${NODE_COUNTRY_CODE,,}-${NODE_CITY,,}\",\"countryCode\":\"${NODE_COUNTRY_CODE}\",\"countryName\":\"${NODE_COUNTRY_NAME}\",\"city\":\"${NODE_CITY}\",\"nodeTag\":\"${NODE_TAG}\",\"endpointIp\":\"${PUBLIC_IP}\",\"port\":${WG_PORT},\"publicKey\":\"${SERVER_PUB_KEY}\",\"agentUrl\":\"http://${PUBLIC_IP}:${API_PORT}\",\"agentToken\":\"${NODE_API_TOKEN}\",\"latitude\":${NODE_LAT},\"longitude\":${NODE_LON}}" || true
fi

echo "================================================================="
echo "TurboVPN Node Ready"
echo "  Public Endpoint : ${PUBLIC_IP}:${WG_PORT}"
echo "  Server PubKey   : ${SERVER_PUB_KEY}"
echo "  TCP Congestion  : $(sysctl -n net.ipv4.tcp_congestion_control)"
echo "  Server List API : http://${PUBLIC_IP}:${API_PORT}/api/servers"
echo "  Peer Agent API  : http://${PUBLIC_IP}:${API_PORT}/api/v1/peer"
echo "  Bearer Token    : ${NODE_API_TOKEN}"
echo "  NOTE: Put Caddy/Nginx TLS in front of :${API_PORT} for HTTPS Android access."
echo "================================================================="
