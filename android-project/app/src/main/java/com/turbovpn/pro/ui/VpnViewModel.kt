package com.turbovpn.pro.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.turbovpn.pro.data.model.AppSplitInfo
import com.turbovpn.pro.data.model.ConnectionStatus
import com.turbovpn.pro.data.model.IpTelemetryResponse
import com.turbovpn.pro.data.model.TunnelMetrics
import com.turbovpn.pro.data.model.VpnProtocol
import com.turbovpn.pro.data.model.VpnServer
import com.turbovpn.pro.data.repository.ServerRepository
import com.turbovpn.pro.split.SplitTunnelManager
import com.turbovpn.pro.telemetry.LiveTelemetryCollector
import com.turbovpn.pro.vpn.TurboVpnService
import com.turbovpn.pro.vpn.VpnConnectionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class VpnUiState(
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val selectedProtocol: VpnProtocol = VpnProtocol.WIREGUARD,
    val killSwitchEnabled: Boolean = true,
    val autoFastestMode: Boolean = true,
    val servers: List<VpnServer> = emptyList(),
    val activeServer: VpnServer? = null,
    val optimalServer: VpnServer? = null,
    val publicIpTelemetry: IpTelemetryResponse? = null,
    val tunnelMetrics: TunnelMetrics = TunnelMetrics(),
    val elapsedDurationSeconds: Long = 0L,
    val splitTunnelEnabled: Boolean = false,
    val installedApps: List<AppSplitInfo> = emptyList(),
    val excludedPackageCount: Int = 0,
    val isProbingServers: Boolean = false,
    val isConnecting: Boolean = false,
    val isLoadingIp: Boolean = false,
    val needsVpnPermissionIntent: Boolean = false,
    val controlPlaneUrl: String = "",
    val clientPublicKey: String = "",
    val errorBanner: String? = null
)

@HiltViewModel
class VpnViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val serverRepository: ServerRepository,
    private val vpnConnectionManager: VpnConnectionManager,
    private val telemetryCollector: LiveTelemetryCollector,
    private val splitTunnelManager: SplitTunnelManager
) : ViewModel() {

    companion object {
        private const val TAG = "ServerViewModel"
    }

    private val _uiState = MutableStateFlow(
        VpnUiState(
            splitTunnelEnabled = splitTunnelManager.isSplitTunnelEnabled(),
            excludedPackageCount = splitTunnelManager.getExcludedPackages().size,
            controlPlaneUrl = serverRepository.getControlPlaneUrl(),
            clientPublicKey = vpnConnectionManager.getClientPublicKeyBase64()
        )
    )
    val uiState: StateFlow<VpnUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null
    private var connectedElapsedBaseMs: Long = 0L

    private val tunnelBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action != TurboVpnService.BROADCAST_TUNNEL_STATE) return
            val stateName = intent.getStringExtra(TurboVpnService.EXTRA_STATE) ?: return
            val status = when (stateName) {
                TurboVpnService.TunnelState.CONNECTING.name -> ConnectionStatus.CONNECTING
                TurboVpnService.TunnelState.SWITCHING.name -> ConnectionStatus.SWITCHING
                TurboVpnService.TunnelState.CONNECTED.name -> ConnectionStatus.CONNECTED
                TurboVpnService.TunnelState.KILL_SWITCH_LOCKED.name -> ConnectionStatus.KILL_SWITCH_LOCKED
                else -> ConnectionStatus.DISCONNECTED
            }
            val elapsedBase = intent.getLongExtra(TurboVpnService.EXTRA_CONNECTED_ELAPSED_MS, 0L)
            val err = intent.getStringExtra(TurboVpnService.EXTRA_ERROR_MESSAGE)

            Log.i(TAG, "Tunnel state broadcast received: status=$status error=$err")

            val transitioning = status == ConnectionStatus.CONNECTING || status == ConnectionStatus.SWITCHING
            _uiState.update {
                it.copy(
                    connectionStatus = status,
                    isConnecting = transitioning,
                    errorBanner = err ?: if (status == ConnectionStatus.CONNECTED) null else it.errorBanner
                )
            }

            when (status) {
                ConnectionStatus.CONNECTED -> {
                    connectedElapsedBaseMs = if (elapsedBase > 0L) elapsedBase else SystemClock.elapsedRealtime()
                    startMonotonicTimer()
                    telemetryCollector.startSampling(viewModelScope)
                    refreshPublicIp()
                }
                ConnectionStatus.DISCONNECTED -> {
                    stopMonotonicTimer()
                    telemetryCollector.stopSampling()
                    refreshPublicIp()
                }
                else -> Unit
            }
        }
    }

    init {
        val filter = IntentFilter(TurboVpnService.BROADCAST_TUNNEL_STATE)
        ContextCompat.registerReceiver(
            context,
            tunnelBroadcastReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        viewModelScope.launch {
            telemetryCollector.metrics.collect { metrics ->
                _uiState.update { it.copy(tunnelMetrics = metrics) }
            }
        }

        refreshPublicIp()
        refreshAndProbeServers()
        loadInstalledApps()
    }

    fun clearError() {
        _uiState.update { it.copy(errorBanner = null) }
    }

    fun saveControlPlaneUrl(rawUrl: String) {
        serverRepository.setControlPlaneUrl(rawUrl)
            .onSuccess { normalized ->
                _uiState.update { it.copy(controlPlaneUrl = normalized, errorBanner = null) }
                refreshAndProbeServers()
            }
            .onFailure { err ->
                Log.w(TAG, "Invalid Control Plane URL: ${err.message}")
                _uiState.update { it.copy(errorBanner = err.message ?: "Invalid Control Plane URL") }
            }
    }

    fun addManualWireGuardNode(
        label: String,
        endpointIp: String,
        port: Int,
        serverPublicKey: String,
        clientAddress: String,
        dns: String,
        agentUrl: String?
    ) {
        serverRepository.addManualNode(
            label = label,
            endpointIp = endpointIp,
            port = port,
            serverPublicKey = serverPublicKey,
            clientAddress = clientAddress,
            dns = dns,
            agentUrl = agentUrl
        ).onSuccess { created ->
            Log.i(TAG, "Manual WireGuard node added: ${created.serverId}")
            _uiState.update {
                it.copy(
                    activeServer = created,
                    autoFastestMode = false,
                    errorBanner = null
                )
            }
            refreshAndProbeServers()
        }.onFailure { err ->
            Log.w(TAG, "Failed adding manual WireGuard node: ${err.message}")
            _uiState.update { it.copy(errorBanner = err.message ?: "Failed to save WireGuard node") }
        }
    }

    fun importWireGuardConfig(rawConfig: String, label: String?) {
        serverRepository.importWireGuardConfig(
            rawConfig = rawConfig,
            label = label,
            context = context
        ).onSuccess { created ->
            Log.i(TAG, "Imported WireGuard .conf node: ${created.serverId}")
            _uiState.update {
                it.copy(
                    activeServer = created,
                    autoFastestMode = false,
                    clientPublicKey = vpnConnectionManager.getClientPublicKeyBase64(),
                    errorBanner = null
                )
            }
            refreshAndProbeServers()
        }.onFailure { err ->
            Log.w(TAG, "Failed importing WireGuard config: ${err.message}")
            _uiState.update { it.copy(errorBanner = err.message ?: "Failed to import WireGuard config") }
        }
    }

    fun deleteManualNode(serverId: String) {
        serverRepository.removeManualNode(serverId)
        _uiState.update { state ->
            val remaining = state.servers.filterNot { it.serverId == serverId }
            state.copy(
                servers = remaining,
                activeServer = if (state.activeServer?.serverId == serverId) remaining.firstOrNull() else state.activeServer
            )
        }
        refreshAndProbeServers()
    }

    fun refreshPublicIp() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingIp = true) }
            serverRepository.fetchLivePublicIp()
                .onSuccess { ip ->
                    _uiState.update { it.copy(publicIpTelemetry = ip, isLoadingIp = false) }
                }
                .onFailure { err ->
                    Log.w(TAG, "Public IP refresh failed: ${err.message}")
                    _uiState.update { it.copy(isLoadingIp = false) }
                }
        }
    }

    fun refreshAndProbeServers() {
        viewModelScope.launch {
            Log.i(TAG, "Starting server refresh and latency probe")
            _uiState.update { it.copy(isProbingServers = true, errorBanner = null) }
            serverRepository.fetchAndProbeServers()
                .onSuccess { rankedServers ->
                    val fastest = serverRepository.selectFastestServer(rankedServers)
                    Log.i(TAG, "Server refresh succeeded: count=${rankedServers.size} optimal=${fastest?.serverId}")
                    _uiState.update { state ->
                        val currentSelected = state.activeServer?.let { curr ->
                            rankedServers.find { it.serverId == curr.serverId }
                        }
                        state.copy(
                            servers = rankedServers,
                            optimalServer = fastest,
                            activeServer = if (state.autoFastestMode) fastest else (currentSelected ?: fastest),
                            isProbingServers = false,
                            errorBanner = null
                        )
                    }
                }
                .onFailure { err ->
                    val message = err.localizedMessage ?: "Failed to load VPN servers"
                    Log.e(TAG, "Server refresh failed: $message", err)
                    _uiState.update {
                        it.copy(
                            isProbingServers = false,
                            errorBanner = message
                        )
                    }
                }
        }
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            val apps = splitTunnelManager.loadInstalledUserApps()
            _uiState.update {
                it.copy(
                    installedApps = apps,
                    excludedPackageCount = apps.count { app -> app.isExcluded }
                )
            }
        }
    }

    fun onConnectOrbTapped() {
        when (_uiState.value.connectionStatus) {
            ConnectionStatus.CONNECTED,
            ConnectionStatus.CONNECTING,
            ConnectionStatus.SWITCHING,
            ConnectionStatus.KILL_SWITCH_LOCKED -> disconnectTunnel()
            ConnectionStatus.DISCONNECTED -> connectToTargetServer()
        }
    }

    fun onVpnPermissionGranted() {
        Log.i(TAG, "Android VPN permission granted by user")
        _uiState.update { it.copy(needsVpnPermissionIntent = false) }
        connectToTargetServer()
    }

    fun onVpnPermissionDenied() {
        Log.w(TAG, "Android VPN permission denied by user")
        _uiState.update {
            it.copy(
                needsVpnPermissionIntent = false,
                isConnecting = false,
                errorBanner = "Android VPN permission is required to establish an encrypted tunnel."
            )
        }
    }

    private fun connectToTargetServer() {
        if (!vpnConnectionManager.hasVpnPermission()) {
            Log.i(TAG, "Requesting Android VPN consent dialog")
            _uiState.update { it.copy(needsVpnPermissionIntent = true) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isConnecting = true, errorBanner = null) }

            val state = _uiState.value
            val currentList = if (state.servers.isNotEmpty()) {
                state.servers
            } else {
                serverRepository.fetchAndProbeServers().getOrElse { err ->
                    val msg = err.localizedMessage ?: "No VPN servers loaded. Configure your server URL or add a WireGuard node."
                    Log.e(TAG, "Cannot connect: server list unavailable ($msg)")
                    _uiState.update { it.copy(isConnecting = false, errorBanner = msg) }
                    return@launch
                }
            }

            val target = if (state.autoFastestMode) {
                val reProbed = serverRepository.probeAllServersConcurrently(currentList)
                val fastest = serverRepository.selectFastestServer(reProbed) ?: state.activeServer
                _uiState.update { it.copy(servers = reProbed, optimalServer = fastest) }
                fastest
            } else {
                state.activeServer ?: serverRepository.selectFastestServer(currentList)
            }

            if (target == null) {
                val msg = "No VPN servers available. Open Servers -> Configure Server to connect your backend or add a WireGuard node."
                Log.w(TAG, msg)
                _uiState.update { it.copy(isConnecting = false, errorBanner = msg) }
                return@launch
            }

            startOrSwitchTunnel(target, isSwitch = false)
        }
    }

    private suspend fun startOrSwitchTunnel(target: VpnServer, isSwitch: Boolean) {
        val state = _uiState.value
        val result = vpnConnectionManager.connectOrSwitch(
            server = target,
            isSwitch = isSwitch,
            protocol = state.selectedProtocol,
            killSwitchEnabled = state.killSwitchEnabled,
            splitTunnelEnabled = state.splitTunnelEnabled,
            excludedPackages = splitTunnelManager.getExcludedPackages().toTypedArray()
        )
        result.onSuccess { resolvedServer ->
            _uiState.update { it.copy(activeServer = resolvedServer, errorBanner = null) }
        }.onFailure { err ->
            val msg = err.localizedMessage ?: "Failed to initiate WireGuard connection"
            Log.e(TAG, "startOrSwitchTunnel failed: $msg", err)
            _uiState.update { it.copy(isConnecting = false, errorBanner = msg) }
        }
    }

    fun selectServer(server: VpnServer, autoMode: Boolean = false) {
        val currentStatus = _uiState.value.connectionStatus
        _uiState.update {
            it.copy(
                activeServer = server,
                autoFastestMode = autoMode,
                errorBanner = null
            )
        }
        if (currentStatus == ConnectionStatus.CONNECTED) {
            if (!vpnConnectionManager.hasVpnPermission()) {
                _uiState.update { it.copy(needsVpnPermissionIntent = true) }
                return
            }
            viewModelScope.launch {
                _uiState.update { it.copy(isConnecting = true) }
                startOrSwitchTunnel(server, isSwitch = true)
            }
        }
    }

    fun selectFastestAutoServer() {
        viewModelScope.launch {
            _uiState.update { it.copy(autoFastestMode = true, isProbingServers = true, errorBanner = null) }
            val currentList = _uiState.value.servers
            val probed = if (currentList.isNotEmpty()) {
                serverRepository.probeAllServersConcurrently(currentList)
            } else {
                serverRepository.fetchAndProbeServers().getOrElse { err ->
                    _uiState.update {
                        it.copy(
                            isProbingServers = false,
                            errorBanner = err.localizedMessage ?: "Failed to probe servers"
                        )
                    }
                    return@launch
                }
            }
            val fastest = serverRepository.selectFastestServer(probed)
            _uiState.update {
                it.copy(
                    servers = probed,
                    optimalServer = fastest,
                    activeServer = fastest,
                    isProbingServers = false
                )
            }
            if (fastest != null && _uiState.value.connectionStatus == ConnectionStatus.CONNECTED) {
                startOrSwitchTunnel(fastest, isSwitch = true)
            }
        }
    }

    fun toggleSplitTunnelEnabled(enabled: Boolean) {
        splitTunnelManager.setSplitTunnelEnabled(enabled)
        _uiState.update { it.copy(splitTunnelEnabled = enabled) }
        if (_uiState.value.connectionStatus == ConnectionStatus.CONNECTED) {
            vpnConnectionManager.updateSplitTunnel(
                enabled = enabled,
                excludedPackages = splitTunnelManager.getExcludedPackages().toTypedArray()
            )
        }
    }

    fun toggleAppExclusion(packageName: String) {
        val updated = splitTunnelManager.toggleAppExclusion(packageName)
        _uiState.update { state ->
            state.copy(
                installedApps = state.installedApps.map { app ->
                    if (app.packageName == packageName) app.copy(isExcluded = updated.contains(packageName)) else app
                },
                excludedPackageCount = updated.size
            )
        }
        if (_uiState.value.splitTunnelEnabled && _uiState.value.connectionStatus == ConnectionStatus.CONNECTED) {
            vpnConnectionManager.updateSplitTunnel(
                enabled = true,
                excludedPackages = updated.toTypedArray()
            )
        }
    }

    fun setProtocol(protocol: VpnProtocol) {
        _uiState.update { it.copy(selectedProtocol = protocol) }
        val active = _uiState.value.activeServer
        if (_uiState.value.connectionStatus == ConnectionStatus.CONNECTED && active != null) {
            viewModelScope.launch {
                startOrSwitchTunnel(active, isSwitch = true)
            }
        }
    }

    fun setKillSwitchEnabled(enabled: Boolean) {
        _uiState.update { it.copy(killSwitchEnabled = enabled) }
    }

    private fun disconnectTunnel() {
        vpnConnectionManager.disconnect()
    }

    private fun startMonotonicTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (isActive) {
                val elapsedSec = ((SystemClock.elapsedRealtime() - connectedElapsedBaseMs).coerceAtLeast(0L)) / 1000L
                _uiState.update { it.copy(elapsedDurationSeconds = elapsedSec) }
                delay(1000L)
            }
        }
    }

    private fun stopMonotonicTimer() {
        timerJob?.cancel()
        timerJob = null
        connectedElapsedBaseMs = 0L
        _uiState.update { it.copy(elapsedDurationSeconds = 0L) }
    }

    override fun onCleared() {
        try {
            context.unregisterReceiver(tunnelBroadcastReceiver)
        } catch (_: IllegalArgumentException) {
        }
        super.onCleared()
    }
}
