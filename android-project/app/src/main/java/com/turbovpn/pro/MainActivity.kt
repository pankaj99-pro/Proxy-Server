package com.turbovpn.pro

import android.Manifest
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.turbovpn.pro.ui.VpnViewModel
import com.turbovpn.pro.ui.screens.VpnProRootScreen
import com.turbovpn.pro.ui.theme.TurboVpnTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            TurboVpnTheme {
                val viewModel: VpnViewModel = hiltViewModel()
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()

                val vpnPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode == RESULT_OK) {
                        viewModel.onVpnPermissionGranted()
                    } else {
                        viewModel.onVpnPermissionDenied()
                    }
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { /* Foreground notification continues cleanly regardless */ }

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val granted = ContextCompat.checkSelfPermission(
                            this@MainActivity,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!granted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }

                LaunchedEffect(uiState.needsVpnPermissionIntent) {
                    if (uiState.needsVpnPermissionIntent) {
                        val prepareIntent = VpnService.prepare(this@MainActivity)
                        if (prepareIntent != null) {
                            vpnPermissionLauncher.launch(prepareIntent)
                        } else {
                            viewModel.onVpnPermissionGranted()
                        }
                    }
                }

                VpnProRootScreen(
                    uiState = uiState,
                    onToggleConnect = viewModel::onConnectOrbTapped,
                    onSelectServer = viewModel::selectServer,
                    onSelectAutoFastest = viewModel::selectFastestAutoServer,
                    onRefreshServers = viewModel::refreshAndProbeServers,
                    onToggleSplitTunnel = viewModel::toggleSplitTunnelEnabled,
                    onToggleAppExclusion = viewModel::toggleAppExclusion,
                    onSelectProtocol = viewModel::setProtocol,
                    onToggleKillSwitch = viewModel::setKillSwitchEnabled,
                    onDismissError = viewModel::clearError,
                    onSaveControlPlaneUrl = viewModel::saveControlPlaneUrl,
                    onAddManualNode = viewModel::addManualWireGuardNode,
                    onImportWireGuardConfig = viewModel::importWireGuardConfig,
                    onDeleteManualNode = viewModel::deleteManualNode
                )
            }
        }
    }
}
