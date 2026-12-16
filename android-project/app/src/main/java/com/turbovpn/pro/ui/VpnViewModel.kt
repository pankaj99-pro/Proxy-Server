package com.turbovpn.pro.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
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
    val isLoadingIp: Boolean = false,
    val needsVpnPermissionIntent: Boolean = false,
    val errorBanner: String? = null
)

@HiltViewModel
class VpnViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val serverRepository: ServerRepository,
    private val telemetryCollector: LiveTelemetryCollector,
    private val splitTunnelManager: SplitTunnelManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VpnUiState(
            splitTunnelEnabled = splitTunnelManager.isSplitTunnelEnabled(),
            excludedPackageCount = splitTunnelManager.getExcludedPackages().size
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

            _uiState.update { it.copy(connectionStatus = status, errorBanner = err) }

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

    fun refreshPublicIp() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingIp = true) }
            serverRepository.fetchLivePublicIp()
                .onSuccess { ip ->
                    _uiState.update { it.copy(publicIpTelemetry = ip, isLoadingIp = false) }
                }
                .onFailure {
                    _uiState.update { it.copy(isLoadingIp = false) }
                }
        }
    }

    fun refreshAndProbeServers() {
        viewModelScope.launch {
            _uiState.update { it.copy(isProbingServers = true, errorBanner = null) }
            serverRepository.fetchAndProbeServers()
                .onSuccess { rankedServers ->
                    val fastest = serverRepository.selectFastestServer(rankedServers)
                    _uiState.update { state ->
                        val currentSelected = state.activeServer?.let { curr ->
                            rankedServers.find { it.serverId == curr.serverId }
                        }
                        state.copy(
                            servers = rankedServers,
                            optimalServer = fastest,
                            activeServer = if (state.autoFastestMode) fastest else (currentSelected ?: fastest),
                            isProbingServers = false
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isProbingServers = false,
                            errorBanner = err.localizedMessage ?: "Failed to probe global VPN nodes"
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
        _uiState.update { it.copy(needsVpnPermissionIntent = false) }
        connectToTargetServer()
    }

    fun onVpnPermissionDenied() {
        _uiState.update {
            it.copy(
                needsVpnPermissionIntent = false,
                errorBanner = "Android VPN permission is required to establish an encrypted tunnel."
            )
        }
    }

    private fun connectToTargetServer() {
        if (!TurboVpnService.isVpnPermissionGranted(context)) {
            _uiState.update { it.copy(needsVpnPermissionIntent = true) }
            return
        }

        viewModelScope.launch {
            val state = _uiState.value
            val target = if (state.autoFastestMode) {
                val reProbed = if (state.servers.isNotEmpty()) {
                    serverRepository.probeAllServersConcurrently(state.servers)
                } else {
                    emptyList()
                }
                serverRepository.selectFastestServer(reProbed) ?: state.activeServer
            } else {
                state.activeServer ?: state.optimalServer
            }

            if (target == null) {
                _uiState.update { it.copy(errorBanner = "No reachable VPN servers available.") }
                return@launch
            }

            _uiState.update { it.copy(activeServer = target, errorBanner = null) }
            dispatchServiceIntent(TurboVpnService.ACTION_CONNECT, target)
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
            if (!TurboVpnService.isVpnPermissionGranted(context)) {
                _uiState.update { it.copy(needsVpnPermissionIntent = true) }
                return
            }
            dispatchServiceIntent(TurboVpnService.ACTION_SWITCH_SERVER, server)
        }
    }

    fun selectFastestAutoServer() {
        viewModelScope.launch {
            _uiState.update { it.copy(autoFastestMode = true, isProbingServers = true) }
            val currentList = _uiState.value.servers
            val probed = if (currentList.isNotEmpty()) {
                serverRepository.probeAllServersConcurrently(currentList)
            } else {
                serverRepository.fetchAndProbeServers().getOrDefault(emptyList())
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
                dispatchServiceIntent(TurboVpnService.ACTION_SWITCH_SERVER, fastest)
            }
        }
    }

    fun toggleSplitTunnelEnabled(enabled: Boolean) {
        splitTunnelManager.setSplitTunnelEnabled(enabled)
        _uiState.update { it.copy(splitTunnelEnabled = enabled) }
        if (_uiState.value.connectionStatus == ConnectionStatus.CONNECTED) {
            val intent = Intent(context, TurboVpnService::class.java).apply {
                action = TurboVpnService.ACTION_UPDATE_SPLIT_TUNNEL
                putExtra(TurboVpnService.EXTRA_SPLIT_ENABLED, enabled)
                putExtra(
                    TurboVpnService.EXTRA_EXCLUDED_APPS,
                    splitTunnelManager.getExcludedPackages().toTypedArray()
                )
            }
            ContextCompat.startForegroundService(context, intent)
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
            toggleSplitTunnelEnabled(true)
        }
    }

    fun setProtocol(protocol: VpnProtocol) {
        _uiState.update { it.copy(selectedProtocol = protocol) }
        val active = _uiState.value.activeServer
        if (_uiState.value.connectionStatus == ConnectionStatus.CONNECTED && active != null) {
            dispatchServiceIntent(TurboVpnService.ACTION_SWITCH_SERVER, active)
        }
    }

    fun setKillSwitchEnabled(enabled: Boolean) {
        _uiState.update { it.copy(killSwitchEnabled = enabled) }
    }

    private fun dispatchServiceIntent(actionName: String, server: VpnServer) {
        val state = _uiState.value
        val intent = Intent(context, TurboVpnService::class.java).apply {
            action = actionName
            putExtra(TurboVpnService.EXTRA_SERVER_ID, server.serverId)
            putExtra(TurboVpnService.EXTRA_SERVER_LABEL, server.displayTitle)
            putExtra(TurboVpnService.EXTRA_ENDPOINT_IP, server.endpointIp)
            putExtra(TurboVpnService.EXTRA_PORT, server.port)
            putExtra(TurboVpnService.EXTRA_PUBLIC_KEY, server.publicKey)
            putExtra(TurboVpnService.EXTRA_ALLOWED_IPS, server.allowedIPs)
            putExtra(TurboVpnService.EXTRA_DNS, server.dns)
            putExtra(TurboVpnService.EXTRA_PROTOCOL, state.selectedProtocol.name)
            putExtra(TurboVpnService.EXTRA_KILL_SWITCH, state.killSwitchEnabled)
            putExtra(TurboVpnService.EXTRA_SPLIT_ENABLED, state.splitTunnelEnabled)
            putExtra(
                TurboVpnService.EXTRA_EXCLUDED_APPS,
                splitTunnelManager.getExcludedPackages().toTypedArray()
            )
        }
        ContextCompat.startForegroundService(context, intent)
    }

    private fun disconnectTunnel() {
        val intent = Intent(context, TurboVpnService::class.java).apply {
            action = TurboVpnService.ACTION_DISCONNECT
        }
        context.startService(intent)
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
