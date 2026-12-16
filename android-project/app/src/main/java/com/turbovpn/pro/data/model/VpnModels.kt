package com.turbovpn.pro.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class VpnProtocol(val displayName: String) {
    WIREGUARD("WireGuard®"),
    OPENVPN("OpenVPN")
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
    val port: Int,
    val publicKey: String,
    val allowedIPs: String = "0.0.0.0/0, ::/0",
    val dns: String = "1.1.1.1",
    val capacityScore: Int,
    val latitude: Double,
    val longitude: Double,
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
    val updatedAt: String,
    val servers: List<VpnServer>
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
