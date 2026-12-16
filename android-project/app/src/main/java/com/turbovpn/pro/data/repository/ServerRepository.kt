package com.turbovpn.pro.data.repository

import android.content.SharedPreferences
import android.util.Log
import com.turbovpn.pro.BuildConfig
import com.turbovpn.pro.data.model.IpTelemetryResponse
import com.turbovpn.pro.data.model.PeerProvisionRequest
import com.turbovpn.pro.data.model.PeerProvisionResponse
import com.turbovpn.pro.data.model.VpnServer
import com.turbovpn.pro.data.remote.VpnApiService
import com.turbovpn.pro.vpn.NativePacketEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLHandshakeException

/**
 * Fetches dynamic global WireGuard nodes from a configurable HTTPS Control Plane
 * and/or user-configured manual WireGuard nodes, probes live TCP latency, and
 * provisions client Curve25519 public keys onto node agents.
 */
@Singleton
class ServerRepository @Inject constructor(
    private val apiService: VpnApiService,
    private val packetEngine: NativePacketEngine,
    private val prefs: SharedPreferences,
    private val json: Json
) {

    companion object {
        private const val TAG = "ServerRepository"
        private const val KEY_CONTROL_PLANE_URL = "control_plane_url"
        private const val KEY_MANUAL_NODES_JSON = "manual_wireguard_nodes_json"
    }

    fun getControlPlaneUrl(): String {
        val stored = prefs.getString(KEY_CONTROL_PLANE_URL, null)?.trim()
        if (!stored.isNullOrEmpty()) {
            return stored.trimEnd('/')
        }
        return BuildConfig.CONTROL_PLANE_BASE_URL.trim().trimEnd('/')
    }

    fun setControlPlaneUrl(rawUrl: String): Result<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_CONTROL_PLANE_URL).apply()
            Log.i(TAG, "Cleared custom Control Plane URL")
            return Result.success("")
        }
        val normalized = if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        if (normalized.startsWith("http://") &&
            !normalized.startsWith("http://127.0.0.1") &&
            !normalized.startsWith("http://localhost")
        ) {
            return Result.failure(
                IllegalArgumentException("Control Plane URL must use HTTPS (Android blocks cleartext HTTP).")
            )
        }
        prefs.edit().putString(KEY_CONTROL_PLANE_URL, normalized).apply()
        Log.i(TAG, "Saved Control Plane URL: $normalized")
        return Result.success(normalized)
    }

    fun getManualNodes(): List<VpnServer> {
        val raw = prefs.getString(KEY_MANUAL_NODES_JSON, null) ?: return emptyList()
        return try {
            json.decodeFromString<List<VpnServer>>(raw)
        } catch (ex: Exception) {
            Log.e(TAG, "Failed to decode saved manual WireGuard nodes", ex)
            emptyList()
        }
    }

    fun addManualNode(
        label: String,
        endpointIp: String,
        port: Int,
        serverPublicKey: String,
        clientAddress: String,
        dns: String,
        agentUrl: String?
    ): Result<VpnServer> {
        val cleanHost = endpointIp.trim()
        val cleanPubKey = serverPublicKey.trim()
        val cleanClientAddr = clientAddress.trim().ifEmpty { "10.66.66.2/32" }
        val cleanDns = dns.trim().ifEmpty { "1.1.1.1" }
        val cleanLabel = label.trim().ifEmpty { cleanHost }
        val cleanAgent = agentUrl?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }

        if (cleanHost.isEmpty()) {
            return Result.failure(IllegalArgumentException("Server Endpoint IP or hostname is required."))
        }
        if (port !in 1..65535) {
            return Result.failure(IllegalArgumentException("WireGuard UDP port must be between 1 and 65535."))
        }
        if (cleanPubKey.length != 44) {
            return Result.failure(IllegalArgumentException("Server WireGuard Public Key must be a 44-character Base64 Curve25519 key."))
        }
        if (cleanAgent != null && !cleanAgent.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Optional Node Agent URL must start with https://"))
        }

        val node = VpnServer(
            serverId = "manual-${cleanHost.lowercase().replace(Regex("[^a-z0-9]"), "-")}-$port",
            countryCode = "UN",
            countryName = "Custom",
            city = cleanLabel,
            nodeTag = "#WG",
            endpointIp = cleanHost,
            probeHost = cleanHost,
            probePort = if (port != 51820) port else 443,
            port = port,
            publicKey = cleanPubKey,
            clientAddress = cleanClientAddr,
            allowedIPs = "0.0.0.0/0, ::/0",
            dns = cleanDns,
            capacityScore = 10,
            latitude = 0.0,
            longitude = 0.0,
            agentUrl = cleanAgent,
            isOperational = true,
            isManualNode = true
        )

        val updated = getManualNodes().filterNot { it.serverId == node.serverId } + node
        prefs.edit().putString(KEY_MANUAL_NODES_JSON, json.encodeToString(updated)).apply()
        Log.i(TAG, "Saved manual WireGuard node id=${node.serverId} endpoint=${node.endpointIp}:${node.port}")
        return Result.success(node)
    }

    fun removeManualNode(serverId: String) {
        val updated = getManualNodes().filterNot { it.serverId == serverId }
        prefs.edit().putString(KEY_MANUAL_NODES_JSON, json.encodeToString(updated)).apply()
        Log.i(TAG, "Removed manual WireGuard node id=$serverId")
    }

    suspend fun fetchLivePublicIp(): Result<IpTelemetryResponse> = withContext(Dispatchers.IO) {
        try {
            val primary = apiService.fetchPublicIpTelemetry()
            val body = primary.body()
            if (primary.isSuccessful && body != null && body.ip.isNotBlank()) {
                Log.i(TAG, "Public IP telemetry via ipapi.co: ${body.ip} (${body.countryCode})")
                return@withContext Result.success(body)
            }
            Log.w(TAG, "ipapi.co returned HTTP ${primary.code()}, falling back to ipwho.is")
        } catch (ex: Exception) {
            Log.w(TAG, "ipapi.co telemetry failed: ${ex.javaClass.simpleName}: ${ex.message}")
        }

        try {
            val fallback = apiService.fetchIpWhoIsTelemetry()
            val body = fallback.body()
            if (fallback.isSuccessful && body != null && body.success && body.ip.isNotBlank()) {
                val mapped = IpTelemetryResponse(
                    ip = body.ip,
                    city = body.city,
                    region = body.region,
                    countryName = body.country,
                    countryCode = body.countryCode,
                    org = body.connection?.isp?.ifBlank { body.connection.org } ?: "",
                    latitude = body.latitude,
                    longitude = body.longitude
                )
                Log.i(TAG, "Public IP telemetry via ipwho.is: ${mapped.ip} (${mapped.countryCode})")
                return@withContext Result.success(mapped)
            }
            val errMsg = "IP telemetry providers failed (HTTP ${fallback.code()})"
            Log.w(TAG, errMsg)
            Result.failure(IllegalStateException(errMsg))
        } catch (ex: Exception) {
            Log.e(TAG, "All IP telemetry lookups failed", ex)
            Result.failure(ex)
        }
    }

    suspend fun fetchAndProbeServers(): Result<List<VpnServer>> = withContext(Dispatchers.IO) {
        val manualNodes = getManualNodes()
        val baseUrl = getControlPlaneUrl()

        if (baseUrl.isBlank()) {
            if (manualNodes.isNotEmpty()) {
                Log.i(TAG, "No Control Plane URL configured; probing ${manualNodes.size} manual node(s)")
                return@withContext Result.success(probeAllServersConcurrently(manualNodes))
            }
            val msg = "No Control Plane URL or WireGuard node configured. Open Servers -> Configure Server to connect your backend or add a WireGuard node."
            Log.w(TAG, msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }

        val requestUrl = "$baseUrl/api/servers"
        Log.i(TAG, "Fetching VPN servers from $requestUrl")

        try {
            val response = apiService.fetchServers(requestUrl)
            Log.i(TAG, "GET $requestUrl -> HTTP ${response.code()}")

            if (!response.isSuccessful) {
                val errBody = response.errorBody()?.string()?.take(200).orEmpty()
                val errMsg = when (response.code()) {
                    302, 401, 403 -> "Backend URL rejected unauthenticated access (HTTP ${response.code()}). Ensure your API endpoint is publicly reachable without browser login."
                    404 -> "Endpoint /api/servers not found (HTTP 404) at $baseUrl."
                    else -> "Server API error HTTP ${response.code()}: ${errBody.ifBlank { response.message() }}"
                }
                Log.e(TAG, errMsg)
                return@withContext if (manualNodes.isNotEmpty()) {
                    Log.w(TAG, "Returning ${manualNodes.size} manual node(s) after remote fetch error")
                    Result.success(probeAllServersConcurrently(manualNodes))
                } else {
                    Result.failure(IllegalStateException(errMsg))
                }
            }

            val remoteServers = response.body()?.servers.orEmpty()
            Log.i(TAG, "Parsed ${remoteServers.size} remote server(s) from $requestUrl")

            val combined = (manualNodes + remoteServers).distinctBy { it.serverId }
            if (combined.isEmpty()) {
                val emptyMsg = "Server directory at $baseUrl returned 0 nodes."
                Log.w(TAG, emptyMsg)
                return@withContext Result.failure(IllegalStateException(emptyMsg))
            }

            Result.success(probeAllServersConcurrently(combined))
        } catch (ex: Exception) {
            val friendly = when (ex) {
                is UnknownHostException -> "Cannot resolve server host '$baseUrl'. Check DNS, internet connection, or Control Plane URL."
                is SSLHandshakeException -> "TLS/SSL handshake failed for '$baseUrl'. Ensure valid HTTPS certificate."
                is ConnectException -> "Connection refused by '$baseUrl'."
                is SocketTimeoutException -> "Timed out connecting to '$baseUrl'."
                is SerializationException -> "Invalid server list JSON from '$baseUrl': ${ex.message}"
                else -> "Failed to load servers from '$baseUrl': ${ex.message ?: ex.javaClass.simpleName}"
            }
            Log.e(TAG, friendly, ex)
            if (manualNodes.isNotEmpty()) {
                Log.w(TAG, "Returning ${manualNodes.size} manual node(s) while remote backend is unreachable")
                Result.success(probeAllServersConcurrently(manualNodes))
            } else {
                Result.failure(IllegalStateException(friendly, ex))
            }
        }
    }

    suspend fun probeAllServersConcurrently(servers: List<VpnServer>): List<VpnServer> = coroutineScope {
        servers.map { server ->
            async(Dispatchers.IO) {
                val probeTargetHost = server.probeHost?.takeIf { it.isNotBlank() } ?: server.endpointIp
                val probeTargetPort = server.probePort?.takeIf { it in 1..65535 }
                    ?: if (server.port != 51820) server.port else 443

                val measuredRtt = withTimeoutOrNull(1500L) {
                    packetEngine.measureTcpHandshakeLatencyMs(
                        probeTargetHost,
                        probeTargetPort,
                        1400,
                        null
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
                        compositeScore = if (server.isManualNode || server.isOperational) {
                            10_000.0 + server.capacityScore
                        } else {
                            Double.MAX_VALUE
                        }
                    )
                }
            }
        }.awaitAll().sortedWith(compareByDescending<VpnServer> { it.isOperational || it.isManualNode }.thenBy { it.compositeScore })
    }

    suspend fun provisionClientPeer(
        server: VpnServer,
        clientPublicKey: String,
        bearerToken: String? = null
    ): Result<PeerProvisionResponse?> = withContext(Dispatchers.IO) {
        val targetUrl = when {
            !server.agentUrl.isNullOrBlank() -> "${server.agentUrl.trimEnd('/')}/api/v1/peer"
            !server.isManualNode && getControlPlaneUrl().isNotBlank() -> "${getControlPlaneUrl()}/api/v1/peer"
            else -> null
        }

        if (targetUrl == null) {
            Log.i(TAG, "No peer provisioning agent URL for ${server.serverId}; using configured clientAddress=${server.clientAddress}")
            return@withContext Result.success(null)
        }

        Log.i(TAG, "Provisioning client public key against $targetUrl for serverId=${server.serverId}")
        try {
            val authHeader = bearerToken?.trim()?.takeIf { it.isNotEmpty() }?.let { "Bearer $it" }
            val response = apiService.provisionPeer(
                url = targetUrl,
                authorization = authHeader,
                request = PeerProvisionRequest(
                    serverId = server.serverId,
                    clientPublicKey = clientPublicKey
                )
            )
            Log.i(TAG, "POST $targetUrl -> HTTP ${response.code()}")
            if (response.isSuccessful && response.body() != null) {
                return@withContext Result.success(response.body())
            }
            val errBody = response.errorBody()?.string()?.take(200).orEmpty()
            val msg = "Peer provisioning rejected (HTTP ${response.code()}): ${errBody.ifBlank { response.message() }}"
            Log.e(TAG, msg)
            Result.failure(IllegalStateException(msg))
        } catch (ex: Exception) {
            val msg = "Failed to provision WireGuard peer at $targetUrl: ${ex.message ?: ex.javaClass.simpleName}"
            Log.e(TAG, msg, ex)
            Result.failure(IllegalStateException(msg, ex))
        }
    }

    fun selectFastestServer(probedServers: List<VpnServer>): VpnServer? {
        val candidates = probedServers.filter { it.isOperational || it.isManualNode }.ifEmpty { probedServers }
        return candidates
            .filter { it.measuredLatencyMs != null && it.measuredLatencyMs > 0 }
            .minByOrNull { it.computeWeightedScore(it.measuredLatencyMs!!) }
            ?: candidates.minByOrNull { it.capacityScore }
    }
}
