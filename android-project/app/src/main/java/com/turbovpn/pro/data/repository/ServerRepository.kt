package com.turbovpn.pro.data.repository

import com.turbovpn.pro.data.model.IpTelemetryResponse
import com.turbovpn.pro.data.model.VpnServer
import com.turbovpn.pro.data.remote.VpnApiService
import com.turbovpn.pro.vpn.NativePacketEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches dynamic global WireGuard nodes and executes concurrent TCP RTT probes
 * to determine the highest-speed server via weighted score:
 * score = (Latency_ms * 0.7) + (Server_Load_% * 0.3)
 */
@Singleton
class ServerRepository @Inject constructor(
    private val apiService: VpnApiService,
    private val packetEngine: NativePacketEngine
) {

    suspend fun fetchLivePublicIp(): Result<IpTelemetryResponse> = withContext(Dispatchers.IO) {
        runCatching {
            apiService.fetchPublicIpTelemetry()
        }
    }

    suspend fun fetchAndProbeServers(): Result<List<VpnServer>> = withContext(Dispatchers.IO) {
        runCatching {
            val remoteServers = apiService.fetchServers().servers
            probeAllServersConcurrently(remoteServers)
        }
    }

    suspend fun probeAllServersConcurrently(servers: List<VpnServer>): List<VpnServer> = coroutineScope {
        servers.map { server ->
            async(Dispatchers.IO) {
                val measuredRtt = withTimeoutOrNull(1500L) {
                    val primary = packetEngine.measureTcpHandshakeLatencyMs(
                        host = server.endpointIp,
                        port = server.port,
                        timeoutMs = 1400,
                        vpnService = null
                    )
                    if (primary > 0) primary else packetEngine.measureTcpHandshakeLatencyMs(
                        host = server.endpointIp,
                        port = 443,
                        timeoutMs = 1400,
                        vpnService = null
                    )
                }

                if (measuredRtt != null && measuredRtt > 0) {
                    server.copy(
                        measuredLatencyMs = measuredRtt,
                        compositeScore = server.computeWeightedScore(measuredRtt)
                    )
                } else {
                    server.copy(
                        measuredLatencyMs = null,
                        compositeScore = Double.MAX_VALUE
                    )
                }
            }
        }.awaitAll().sortedBy { it.compositeScore }
    }

    fun selectFastestServer(probedServers: List<VpnServer>): VpnServer? {
        return probedServers
            .filter { it.measuredLatencyMs != null && it.measuredLatencyMs > 0 }
            .minByOrNull { it.computeWeightedScore(it.measuredLatencyMs!!) }
            ?: probedServers.minByOrNull { it.capacityScore }
    }
}
