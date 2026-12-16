package com.turbovpn.pro.data.repository

import android.content.Context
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
 * Fetches dynamic global WireGuard nodes from a configurable HTTPS Control Plane,
 * local ADB/Emulator bridge fallbacks, or user-configured manual / .conf WireGuard nodes,
 * probes live TCP latency, and provisions client Curve25519 public keys onto node agents.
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
        private const val SERVICE_PREFS = "turbovpn_service_state"
        private const val KEY_WG_PRIVATE = "wg_client_private_key"
        val DEFAULT_LOCAL_FALLBACK_URLS = listOf(
            "http://127.0.0.1:3000",
            "http://10.0.2.2:3000"
        )
    }

    internal var fallbackDiscoveryUrls: List<String> = DEFAULT_LOCAL_FALLBACK_URLS
    internal var defaultControlPlaneOverride: String? = null

    private fun configuredDefaultUrl(): String {
        val override = defaultControlPlaneOverride
        val raw = if (override != null) override else BuildConfig.CONTROL_PLANE_BASE_URL
        return raw.trim().trimEnd('/')
    }

    fun getControlPlaneUrl(): String {
        val stored = prefs.getString(KEY_CONTROL_PLANE_URL, null)?.trim()
        if (!stored.isNullOrEmpty()) {
            return stored.trimEnd('/')
        }
        return configuredDefaultUrl()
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
        val isLocalLoopback = normalized.startsWith("http://127.0.0.1") ||
            normalized.startsWith("http://localhost") ||
            normalized.startsWith("http://10.0.2.2")
        if (normalized.startsWith("http://") && !isLocalLoopback) {
            return Result.failure(
                IllegalArgumentException("Control Plane URL must use HTTPS (cleartext HTTP is only allowed for localhost/127.0.0.1/10.0.2.2).")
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

    fun importWireGuardConfig(
        rawConfig: String,
        label: String? = null,
        context: Context? = null
    ): Result<VpnServer> {
        var section = ""
        var clientPrivateKey = ""
        var clientAddress = "10.66.66.2/32"
        var dns = "1.1.1.1"
        var serverPublicKey = ""
        var endpointRaw = ""
        var allowedIps = "0.0.0.0/0, ::/0"

        for (rawLine in rawConfig.lines()) {
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.lowercase()
                continue
            }
            val eqIndex = line.indexOf('=')
            if (eqIndex <= 0) continue
            val key = line.substring(0, eqIndex).trim().lowercase()
            val value = line.substring(eqIndex + 1).trim()
            when (section) {
                "[interface]" -> when (key) {
                    "privatekey" -> clientPrivateKey = value
                    "address" -> clientAddress = value.split(',').firstOrNull()?.trim().orEmpty().ifEmpty { "10.66.66.2/32" }
                    "dns" -> dns = value
                }
                "[peer]" -> when (key) {
                    "publickey" -> serverPublicKey = value
                    "endpoint" -> endpointRaw = value
                    "allowedips" -> allowedIps = value.ifEmpty { "0.0.0.0/0, ::/0" }
                }
            }
        }

        if (endpointRaw.isEmpty() || !endpointRaw.contains(':')) {
            return Result.failure(IllegalArgumentException("WireGuard config missing valid [Peer] Endpoint (host:port)."))
        }
        val lastColon = endpointRaw.lastIndexOf(':')
        val host = endpointRaw.substring(0, lastColon).trim().removePrefix("[").removeSuffix("]")
        val port = endpointRaw.substring(lastColon + 1).trim().toIntOrNull()
            ?: return Result.failure(IllegalArgumentException("WireGuard config has invalid Endpoint port."))

        if (clientPrivateKey.isNotEmpty()) {
            if (clientPrivateKey.length != 44) {
                return Result.failure(IllegalArgumentException("WireGuard config [Interface] PrivateKey must be 44 characters."))
            }
            context?.getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE)
                ?.edit()
                ?.putString(KEY_WG_PRIVATE, clientPrivateKey)
                ?.apply()
        }

        return addManualNode(
            label = label?.trim()?.takeIf { it.isNotEmpty() } ?: host,
            endpointIp = host,
            port = port,
            serverPublicKey = serverPublicKey,
            clientAddress = clientAddress,
            dns = dns,
            agentUrl = null
        ).map { saved ->
            val withAllowed = saved.copy(allowedIPs = allowedIps)
            val updated = getManualNodes().filterNot { it.serverId == withAllowed.serverId } + withAllowed
            prefs.edit().putString(KEY_MANUAL_NODES_JSON, json.encodeToString(updated)).apply()
            withAllowed
        }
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

    private fun buildDiscoveryCandidates(): List<String> {
        val customSaved = prefs.getString(KEY_CONTROL_PLANE_URL, null)?.trim()?.trimEnd('/')
        if (!customSaved.isNullOrEmpty()) {
            return listOf(customSaved)
        }
        val candidates = mutableListOf<String>()
        val builtInDefault = configuredDefaultUrl()
        if (builtInDefault.isNotEmpty()) {
            candidates.add(builtInDefault)
        }
        for (fallback in fallbackDiscoveryUrls) {
            val normalized = fallback.trim().trimEnd('/')
            if (normalized.isNotEmpty() && !candidates.contains(normalized)) {
                candidates.add(normalized)
            }
        }
        return candidates
    }

    suspend fun fetchAndProbeServers(): Result<List<VpnServer>> = withContext(Dispatchers.IO) {
        val manualNodes = getManualNodes()
        val candidates = buildDiscoveryCandidates()

        if (candidates.isEmpty()) {
            if (manualNodes.isNotEmpty()) {
                Log.i(TAG, "No Control Plane URL configured; probing ${manualNodes.size} manual node(s)")
                return@withContext Result.success(probeAllServersConcurrently(manualNodes))
            }
            val msg = "No server detected: no Control Plane URL or WireGuard node configured. Open Servers -> Add WireGuard Node or Configure URL."
            Log.w(TAG, msg)
            return@withContext Result.failure(IllegalStateException(msg))
        }

        val attemptErrors = mutableListOf<String>()
        for (baseUrl in candidates) {
            val requestUrl = "$baseUrl/api/servers"
            Log.i(TAG, "Probing server directory: $requestUrl")
            try {
                val response = apiService.fetchServers(requestUrl)
                Log.i(TAG, "GET $requestUrl -> HTTP ${response.code()}")

                if (!response.isSuccessful) {
                    val errBody = response.errorBody()?.string()?.take(120).orEmpty()
                    val reason = when (response.code()) {
                        302, 401, 403 -> "$baseUrl auth/login required (HTTP ${response.code()})"
                        404 -> "$baseUrl /api/servers not found (HTTP 404)"
                        else -> "$baseUrl HTTP ${response.code()} ${errBody.ifBlank { response.message() }}".trim()
                    }
                    Log.w(TAG, reason)
                    attemptErrors.add(reason)
                    continue
                }

                val remoteServers = response.body()?.servers.orEmpty()
                if (remoteServers.isEmpty()) {
                    val reason = "$baseUrl returned 0 servers"
                    Log.w(TAG, reason)
                    attemptErrors.add(reason)
                    continue
                }

                Log.i(TAG, "Detected ${remoteServers.size} server(s) from $requestUrl")
                val combined = (manualNodes + remoteServers).distinctBy { it.serverId }
                return@withContext Result.success(probeAllServersConcurrently(combined))
            } catch (ex: Exception) {
                val reason = when (ex) {
                    is UnknownHostException -> "$baseUrl DNS resolution failed"
                    is SSLHandshakeException -> "$baseUrl TLS handshake failed"
                    is ConnectException -> "$baseUrl connection refused"
                    is SocketTimeoutException -> "$baseUrl timed out"
                    is SerializationException -> "$baseUrl invalid JSON (${ex.message})"
                    else -> "$baseUrl error (${ex.message ?: ex.javaClass.simpleName})"
                }
                Log.w(TAG, reason)
                attemptErrors.add(reason)
            }
        }

        if (manualNodes.isNotEmpty()) {
            Log.w(TAG, "Remote discovery failed (${attemptErrors.joinToString()}); using ${manualNodes.size} manual node(s)")
            return@withContext Result.success(probeAllServersConcurrently(manualNodes))
        }

        val finalError = "No server detected. Tried: ${attemptErrors.joinToString("; ")}. Configure a reachable HTTPS Control Plane URL, run 'adb reverse tcp:3000 tcp:3000', or add/import a WireGuard node."
        Log.e(TAG, finalError)
        Result.failure(IllegalStateException(finalError))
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
