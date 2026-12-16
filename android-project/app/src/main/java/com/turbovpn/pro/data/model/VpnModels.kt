package com.turbovpn.pro.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class VpnProtocol(val displayName: String) {
    WIREGUARD("WireGuard®")
}

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    SWITCHING,
    CONNECTED,
    KILL_SWITCH_LOCKED
}

@Serializable
data class VpnServer(
    val serverId: String,
    val countryCode: String,
    val countryName: String,
    val city: String,
    val nodeTag: String,
    val endpointIp: String,
    val probeHost: String? = null,
    val probePort: Int? = null,
    val port: Int,
    val publicKey: String,
    val clientAddress: String = "10.66.66.2/32",
    val allowedIPs: String = "0.0.0.0/0, ::/0",
    val dns: String = "1.1.1.1",
    val capacityScore: Int = 25,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val agentUrl: String? = null,
    val isOperational: Boolean = true,
    val isManualNode: Boolean = false,
    val measuredLatencyMs: Int? = null,
    val compositeScore: Double = Double.MAX_VALUE
) {
    val displayTitle: String
        get() = "$city, $countryName - $nodeTag"

    val shortTitle: String
        get() = "$city $nodeTag"

    fun computeWeightedScore(latencyMs: Int): Double {
        return (latencyMs * 0.7) + (capacityScore * 0.3)
    }
}

@Serializable
data class ServerListResponse(
    val updatedAt: String = "",
    val servers: List<VpnServer> = emptyList()
)

@Serializable
data class PeerProvisionRequest(
    val serverId: String? = null,
    @SerialName("client_public_key") val clientPublicKey: String
)

@Serializable
data class PeerProvisionResponse(
    @SerialName("client_address") val clientAddress: String,
    @SerialName("server_public_key") val serverPublicKey: String = "",
    val endpoint: String = "",
    val dns: String = "1.1.1.1",
    @SerialName("allowed_ips") val allowedIps: String = "0.0.0.0/0, ::/0",
    val mtu: Int = 1420
)

@Serializable
data class IpTelemetryResponse(
    val ip: String = "",
    val city: String = "",
    val region: String = "",
    @SerialName("country_name") val countryName: String = "",
    @SerialName("country_code") val countryCode: String = "",
    val org: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0
)

@Serializable
data class IpWhoIsConnection(
    val org: String = "",
    val isp: String = ""
)

@Serializable
data class IpWhoIsResponse(
    val success: Boolean = true,
    val ip: String = "",
    val city: String = "",
    val region: String = "",
    val country: String = "",
    @SerialName("country_code") val countryCode: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val connection: IpWhoIsConnection? = null
)

data class SpeedSample(
    val timestampMs: Long,
    val downloadBytesPerSec: Double,
    val uploadBytesPerSec: Double
)

data class TunnelMetrics(
    val downloadBytesPerSec: Double = 0.0,
    val uploadBytesPerSec: Double = 0.0,
    val sessionTotalBytes: Long = 0L,
    val history: List<SpeedSample> = emptyList()
)

data class AppSplitInfo(
    val packageName: String,
    val appName: String,
    val isExcluded: Boolean
)
