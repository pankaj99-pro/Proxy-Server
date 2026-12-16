package com.turbovpn.pro.vpn

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.turbovpn.pro.data.model.VpnProtocol
import com.turbovpn.pro.data.model.VpnServer
import com.turbovpn.pro.data.repository.ServerRepository
import com.wireguard.crypto.Key
import com.wireguard.crypto.KeyPair
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates WireGuard keypair management, peer provisioning against active
 * node agents, input validation, and TurboVpnService intent dispatch.
 */
@Singleton
class VpnConnectionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val serverRepository: ServerRepository
) {

    companion object {
        private const val TAG = "VpnConnectionManager"
        private const val SERVICE_PREFS = "turbovpn_service_state"
        private const val KEY_WG_PRIVATE = "wg_client_private_key"
    }

    fun hasVpnPermission(): Boolean = TurboVpnService.isVpnPermissionGranted(context)

    fun getClientPublicKeyBase64(): String {
        val prefs = context.getSharedPreferences(SERVICE_PREFS, Context.MODE_PRIVATE)
        val savedPrivate = prefs.getString(KEY_WG_PRIVATE, null)
        if (!savedPrivate.isNullOrBlank()) {
            try {
                return KeyPair(Key.fromBase64(savedPrivate)).publicKey.toBase64()
            } catch (ex: Exception) {
                Log.w(TAG, "Stored client private key invalid; regenerating Curve25519 keypair", ex)
            }
        }
        val pair = KeyPair()
        prefs.edit().putString(KEY_WG_PRIVATE, pair.privateKey.toBase64()).apply()
        Log.i(TAG, "Generated new device Curve25519 WireGuard keypair")
        return pair.publicKey.toBase64()
    }

    suspend fun connectOrSwitch(
        server: VpnServer,
        isSwitch: Boolean,
        protocol: VpnProtocol,
        killSwitchEnabled: Boolean,
        splitTunnelEnabled: Boolean,
        excludedPackages: Array<String>,
        agentBearerToken: String? = null
    ): Result<VpnServer> {
        if (!hasVpnPermission()) {
            val msg = "Android VPN permission has not been granted."
            Log.w(TAG, msg)
            return Result.failure(SecurityException(msg))
        }

        val cleanEndpoint = server.endpointIp.trim()
        val cleanPubKey = server.publicKey.trim()
        if (cleanEndpoint.isEmpty() || server.port !in 1..65535) {
            val msg = "Invalid server endpoint '${server.endpointIp}:${server.port}'."
            Log.e(TAG, msg)
            return Result.failure(IllegalArgumentException(msg))
        }

        try {
            Key.fromBase64(cleanPubKey)
        } catch (ex: Exception) {
            val msg = "Server '${server.displayTitle}' has an invalid WireGuard public key."
            Log.e(TAG, msg, ex)
            return Result.failure(IllegalArgumentException(msg, ex))
        }

        if (!server.isOperational && !server.isManualNode) {
            val msg = "Server '${server.displayTitle}' has no active WireGuard daemon registered. Deploy a node or add your WireGuard server in Servers -> Configure Server."
            Log.e(TAG, msg)
            return Result.failure(IllegalStateException(msg))
        }

        val clientPubKey = getClientPublicKeyBase64()
        val provisionResult = serverRepository.provisionClientPeer(
            server = server,
            clientPublicKey = clientPubKey,
            bearerToken = agentBearerToken
        )

        val provisioned = provisionResult.getOrElse { err ->
            Log.e(TAG, "Peer provisioning failed prior to tunnel start: ${err.message}", err)
            return Result.failure(err)
        }

        val resolvedServer = if (provisioned != null) {
            val parsedHostPort = provisioned.endpoint.split(":")
            val parsedHost = parsedHostPort.firstOrNull()?.takeIf { it.isNotBlank() } ?: cleanEndpoint
            val parsedPort = parsedHostPort.getOrNull(1)?.toIntOrNull() ?: server.port
            server.copy(
                endpointIp = parsedHost,
                port = parsedPort,
                publicKey = provisioned.serverPublicKey.ifBlank { cleanPubKey },
                clientAddress = provisioned.clientAddress.ifBlank { server.clientAddress },
                dns = provisioned.dns.ifBlank { server.dns },
                allowedIPs = provisioned.allowedIps.ifBlank { server.allowedIPs }
            )
        } else {
            server.copy(endpointIp = cleanEndpoint, publicKey = cleanPubKey)
        }

        val actionName = if (isSwitch) TurboVpnService.ACTION_SWITCH_SERVER else TurboVpnService.ACTION_CONNECT
        Log.i(
            TAG,
            "Dispatching $actionName -> serverId=${resolvedServer.serverId} endpoint=${resolvedServer.endpointIp}:${resolvedServer.port} clientAddr=${resolvedServer.clientAddress}"
        )

        val intent = Intent(context, TurboVpnService::class.java).apply {
            action = actionName
            putExtra(TurboVpnService.EXTRA_SERVER_ID, resolvedServer.serverId)
            putExtra(TurboVpnService.EXTRA_SERVER_LABEL, resolvedServer.displayTitle)
            putExtra(TurboVpnService.EXTRA_ENDPOINT_IP, resolvedServer.endpointIp)
            putExtra(TurboVpnService.EXTRA_PORT, resolvedServer.port)
            putExtra(TurboVpnService.EXTRA_PUBLIC_KEY, resolvedServer.publicKey)
            putExtra(TurboVpnService.EXTRA_CLIENT_ADDRESS, resolvedServer.clientAddress)
            putExtra(TurboVpnService.EXTRA_ALLOWED_IPS, resolvedServer.allowedIPs)
            putExtra(TurboVpnService.EXTRA_DNS, resolvedServer.dns)
            putExtra(TurboVpnService.EXTRA_PROTOCOL, protocol.name)
            putExtra(TurboVpnService.EXTRA_KILL_SWITCH, killSwitchEnabled)
            putExtra(TurboVpnService.EXTRA_SPLIT_ENABLED, splitTunnelEnabled)
            putExtra(TurboVpnService.EXTRA_EXCLUDED_APPS, excludedPackages)
        }

        return try {
            ContextCompat.startForegroundService(context, intent)
            Result.success(resolvedServer)
        } catch (ex: Exception) {
            val msg = "Unable to start VPN service: ${ex.message ?: ex.javaClass.simpleName}"
            Log.e(TAG, msg, ex)
            Result.failure(IllegalStateException(msg, ex))
        }
    }

    fun updateSplitTunnel(enabled: Boolean, excludedPackages: Array<String>) {
        Log.i(TAG, "Updating split tunnel enabled=$enabled excludedCount=${excludedPackages.size}")
        val intent = Intent(context, TurboVpnService::class.java).apply {
            action = TurboVpnService.ACTION_UPDATE_SPLIT_TUNNEL
            putExtra(TurboVpnService.EXTRA_SPLIT_ENABLED, enabled)
            putExtra(TurboVpnService.EXTRA_EXCLUDED_APPS, excludedPackages)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun disconnect() {
        Log.i(TAG, "Requesting TurboVpnService disconnect")
        val intent = Intent(context, TurboVpnService::class.java).apply {
            action = TurboVpnService.ACTION_DISCONNECT
        }
        try {
            context.startService(intent)
        } catch (ex: Exception) {
            Log.w(TAG, "startService disconnect fallback via startForegroundService", ex)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
