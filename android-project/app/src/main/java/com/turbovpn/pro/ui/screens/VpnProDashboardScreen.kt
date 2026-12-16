package com.turbovpn.pro.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.turbovpn.pro.data.model.ConnectionStatus
import com.turbovpn.pro.data.model.SpeedSample
import com.turbovpn.pro.data.model.VpnProtocol
import com.turbovpn.pro.data.model.VpnServer
import com.turbovpn.pro.ui.VpnUiState
import com.turbovpn.pro.ui.theme.TurboColors
import java.util.Locale

private enum class BottomTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    SERVERS("Servers", Icons.Outlined.Dns),
    MAP("Map", Icons.Outlined.LocationOn),
    SPLIT("Split Tunnel", Icons.AutoMirrored.Outlined.AltRoute),
    SETTINGS("Settings", Icons.Outlined.Settings)
}

@Composable
fun VpnProRootScreen(
    uiState: VpnUiState,
    onToggleConnect: () -> Unit,
    onSelectServer: (VpnServer, Boolean) -> Unit,
    onSelectAutoFastest: () -> Unit,
    onRefreshServers: () -> Unit,
    onToggleSplitTunnel: (Boolean) -> Unit,
    onToggleAppExclusion: (String) -> Unit,
    onSelectProtocol: (VpnProtocol) -> Unit,
    onToggleKillSwitch: (Boolean) -> Unit,
    onDismissError: () -> Unit,
    onSaveControlPlaneUrl: (String) -> Unit,
    onAddManualNode: (String, String, Int, String, String, String, String?) -> Unit,
    onImportWireGuardConfig: (String, String?) -> Unit,
    onDeleteManualNode: (String) -> Unit
) {
    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var showBackendUrlDialog by remember { mutableStateOf(false) }
    var showAddNodeDialog by remember { mutableStateOf(false) }
    val tabs = BottomTab.entries

    Scaffold(
        containerColor = TurboColors.DeepObsidian,
        topBar = {
            VpnTopBar(
                onNavigateServers = { selectedTabIndex = 1 },
                onNavigateSettings = { selectedTabIndex = 4 },
                onRefresh = onRefreshServers
            )
        },
        bottomBar = {
            VpnBottomNavBar(
                tabs = tabs,
                selectedIndex = selectedTabIndex,
                onSelect = { selectedTabIndex = it }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF10242F), TurboColors.DeepObsidian),
                        radius = 1200f
                    )
                )
                .padding(innerPadding)
        ) {
            when (tabs[selectedTabIndex]) {
                BottomTab.HOME -> HomeDashboardTab(
                    uiState = uiState,
                    onToggleConnect = onToggleConnect,
                    onOpenServers = { selectedTabIndex = 1 },
                    onToggleSplitTunnel = onToggleSplitTunnel,
                    onRetryRefresh = onRefreshServers,
                    onDismissError = onDismissError
                )
                BottomTab.SERVERS -> ServersListTab(
                    uiState = uiState,
                    onSelectServer = { server ->
                        onSelectServer(server, false)
                        selectedTabIndex = 0
                    },
                    onSelectAutoFastest = {
                        onSelectAutoFastest()
                        selectedTabIndex = 0
                    },
                    onRefreshServers = onRefreshServers,
                    onOpenBackendDialog = { showBackendUrlDialog = true },
                    onOpenAddNodeDialog = { showAddNodeDialog = true },
                    onDeleteManualNode = onDeleteManualNode,
                    onDismissError = onDismissError
                )
                BottomTab.MAP -> GlobalMapTab(
                    uiState = uiState,
                    onSelectServer = { server -> onSelectServer(server, false) }
                )
                BottomTab.SPLIT -> SplitTunnelTab(
                    uiState = uiState,
                    onToggleSplitTunnel = onToggleSplitTunnel,
                    onToggleAppExclusion = onToggleAppExclusion
                )
                BottomTab.SETTINGS -> SettingsTab(
                    uiState = uiState,
                    onSelectProtocol = onSelectProtocol,
                    onToggleKillSwitch = onToggleKillSwitch,
                    onOpenBackendDialog = { showBackendUrlDialog = true },
                    onOpenAddNodeDialog = { showAddNodeDialog = true }
                )
            }
        }
    }

    if (showBackendUrlDialog) {
        ConfigureBackendUrlDialog(
            initialUrl = uiState.controlPlaneUrl,
            onDismiss = { showBackendUrlDialog = false },
            onSave = { url ->
                onSaveControlPlaneUrl(url)
                showBackendUrlDialog = false
            }
        )
    }

    if (showAddNodeDialog) {
        AddManualWireGuardNodeDialog(
            clientPublicKey = uiState.clientPublicKey,
            onDismiss = { showAddNodeDialog = false },
            onSave = { label, ip, port, pubKey, clientAddr, dns, agentUrl ->
                onAddManualNode(label, ip, port, pubKey, clientAddr, dns, agentUrl)
                showAddNodeDialog = false
            },
            onImportConf = { rawConf, label ->
                onImportWireGuardConfig(rawConf, label)
                showAddNodeDialog = false
            }
        )
    }
}

@Composable
private fun VpnTopBar(
    onNavigateServers: () -> Unit,
    onNavigateSettings: () -> Unit,
    onRefresh: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.clickable(onClick = onNavigateServers)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .border(1.dp, TurboColors.CyanGlow.copy(alpha = 0.55f), CircleShape)
                    .background(TurboColors.CardSurface),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.AccountCircle,
                    contentDescription = "Profile",
                    tint = TurboColors.CyanGlow,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(
                    text = "VPN PRO",
                    color = TurboColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Dns,
                        contentDescription = null,
                        tint = TurboColors.TextSecondary,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Servers",
                        color = TurboColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Outlined.Notifications,
                    contentDescription = "Refresh Probes",
                    tint = TurboColors.TextPrimary
                )
            }
            IconButton(onClick = onNavigateSettings) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Settings",
                    tint = TurboColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun HomeDashboardTab(
    uiState: VpnUiState,
    onToggleConnect: () -> Unit,
    onOpenServers: () -> Unit,
    onToggleSplitTunnel: (Boolean) -> Unit,
    onRetryRefresh: () -> Unit,
    onDismissError: () -> Unit
) {
    val active = uiState.activeServer
    val optimal = uiState.optimalServer ?: active
    val isConnected = uiState.connectionStatus == ConnectionStatus.CONNECTED
    val isConnecting = uiState.isConnecting ||
        uiState.connectionStatus == ConnectionStatus.CONNECTING ||
        uiState.connectionStatus == ConnectionStatus.SWITCHING

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        uiState.errorBanner?.let { message ->
            ErrorBannerCard(
                message = message,
                onRetry = onRetryRefresh,
                onConfigure = onOpenServers,
                onDismiss = onDismissError
            )
        }

        // 1. Live Status Header Card
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TurboColors.CardSurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, TurboColors.CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val indicatorColor = when (uiState.connectionStatus) {
                    ConnectionStatus.CONNECTED -> TurboColors.EmeraldActive
                    ConnectionStatus.CONNECTING, ConnectionStatus.SWITCHING -> TurboColors.CyanGlow
                    ConnectionStatus.KILL_SWITCH_LOCKED -> TurboColors.AmberWarn
                    ConnectionStatus.DISCONNECTED -> if (uiState.isConnecting) TurboColors.CyanGlow else TurboColors.TextMuted
                }
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(indicatorColor)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val headerText = when {
                            uiState.connectionStatus == ConnectionStatus.CONNECTED -> "SECURE · CONNECTED"
                            uiState.connectionStatus == ConnectionStatus.SWITCHING -> "ROTATING · ZERO-LEAK SWITCH"
                            uiState.connectionStatus == ConnectionStatus.CONNECTING || uiState.isConnecting -> "HANDSHAKE · CONNECTING"
                            uiState.connectionStatus == ConnectionStatus.KILL_SWITCH_LOCKED -> "KILL SWITCH · TRAFFIC BLOCKED"
                            else -> "UNPROTECTED · STANDBY"
                        }
                        Text(
                            text = headerText,
                            color = indicatorColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (isConnected) "DISCONNECT" else "READY",
                            color = TurboColors.TextSecondary,
                            fontSize = 10.sp,
                            modifier = Modifier.clickable(onClick = onToggleConnect)
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = active?.displayTitle ?: if (uiState.isProbingServers) "Probing global nodes..." else "No server configured",
                        color = TurboColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val liveIp = uiState.publicIpTelemetry?.ip?.takeIf { it.isNotBlank() } ?: "Resolving IP..."
                    val loadText = active?.let { "${it.capacityScore}%" } ?: "--"
                    Text(
                        text = "IP: $liveIp · Server Load: $loadText",
                        color = TurboColors.TextSecondary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // 2. Interactive World Map & Optimal Server Floating Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF0B141F))
                .border(1.dp, TurboColors.CardBorder.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
        ) {
            WorldTunnelCanvas(
                servers = uiState.servers,
                activeServer = active,
                isConnected = isConnected,
                modifier = Modifier.fillMaxSize()
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TurboColors.CardSurface.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, TurboColors.CardBorder),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(
                        text = "Optimal Server:",
                        color = TurboColors.TextSecondary,
                        fontSize = 11.sp
                    )
                    Text(
                        text = optimal?.shortTitle ?: "Measuring...",
                        color = TurboColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    val pingStr = optimal?.measuredLatencyMs?.let { "${it}ms" } ?: "--"
                    val loadStr = optimal?.let { "${it.capacityScore}%" } ?: "--"
                    Text(
                        text = "Ping: $pingStr | Load: $loadStr",
                        color = TurboColors.EmeraldActive,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // 3. Central Shield Connection Orb + Monotonic Timer
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ShieldConnectionOrb(
                isConnected = isConnected,
                isTransitioning = isConnecting,
                onClick = onToggleConnect
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = when {
                    isConnected -> "TAP TO DISCONNECT"
                    isConnecting -> "NEGOTIATING TUNNEL..."
                    else -> "TAP TO CONNECT"
                },
                color = TurboColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            Spacer(modifier = Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formatDurationHms(uiState.elapsedDurationSeconds),
                    color = TurboColors.TextSecondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = " · ",
                    color = TurboColors.TextMuted,
                    fontSize = 12.sp
                )
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isConnected) TurboColors.EmeraldActive else TurboColors.TextMuted)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = if (isConnected) "Connected" else "Disconnected",
                    color = if (isConnected) TurboColors.EmeraldActive else TurboColors.TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // 4. Real-Time Speed Chart Card (TrafficStats sampled every 1000ms)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TurboColors.CardSurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, TurboColors.CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "↓ DL: ${formatSpeed(uiState.tunnelMetrics.downloadBytesPerSec)}",
                            color = TurboColors.CyanGlow,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "↑ UL: ${formatSpeed(uiState.tunnelMetrics.uploadBytesPerSec)}",
                            color = TurboColors.EmeraldActive,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Text(
                        text = "Real-time Speed",
                        color = TurboColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                SpeedSplineChart(
                    samples = uiState.tunnelMetrics.history,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                )
            }
        }

        // 5. Three-Column Telemetry Strip (Latency | Protocol | Data Used)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TurboColors.CardSurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, TurboColors.CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pingMs = active?.measuredLatencyMs
                val pingLabel = if (pingMs != null) {
                    val quality = if (pingMs < 60) "Excellent" else if (pingMs < 130) "Good" else "Fair"
                    "${pingMs}ms ($quality)"
                } else {
                    "--"
                }
                TelemetryColumn(
                    title = "Latency:",
                    value = pingLabel,
                    valueColor = TurboColors.EmeraldActive,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(TurboColors.CardBorder)
                )
                TelemetryColumn(
                    title = "Protocol:",
                    value = uiState.selectedProtocol.displayName,
                    valueColor = TurboColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(TurboColors.CardBorder)
                )
                TelemetryColumn(
                    title = "Data Used:",
                    value = formatBytes(uiState.tunnelMetrics.sessionTotalBytes),
                    valueColor = TurboColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 6. Split Tunneling Row
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TurboColors.CardSurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, TurboColors.CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.AltRoute,
                        contentDescription = null,
                        tint = TurboColors.CyanGlow,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Split Tunneling (${if (uiState.splitTunnelEnabled) "Active" else "Off"}: ${uiState.excludedPackageCount} Apps)",
                        color = TurboColors.TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Switch(
                    checked = uiState.splitTunnelEnabled,
                    onCheckedChange = onToggleSplitTunnel,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = TurboColors.EmeraldActive,
                        uncheckedThumbColor = TurboColors.TextSecondary,
                        uncheckedTrackColor = TurboColors.DeepObsidian
                    )
                )
            }
        }

        // 7. Quick Server Selector Row
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TurboColors.CardSurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, TurboColors.CardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenServers)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = countryCodeToFlag(active?.countryCode ?: "UN"),
                        fontSize = 18.sp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = active?.let { "${it.city}, ${it.countryName}" } ?: "Select Server",
                        color = TurboColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val latencyStr = active?.measuredLatencyMs?.let { "$it ms" } ?: "-- ms"
                    val loadStr = active?.let { "${it.capacityScore}%" } ?: "--%"
                    Text(
                        text = "$latencyStr · $loadStr",
                        color = TurboColors.EmeraldActive,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = "Choose server",
                        tint = TurboColors.TextSecondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun TelemetryColumn(
    title: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            color = TurboColors.TextSecondary,
            fontSize = 11.sp
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ShieldConnectionOrb(
    isConnected: Boolean,
    isTransitioning: Boolean,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "orbPulse")
    val pulse by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isTransitioning) 650 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orbScale"
    )

    Box(
        modifier = Modifier
            .size(134.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension / 2.4f
            val ringBrush = if (isConnected) {
                Brush.linearGradient(listOf(TurboColors.CyanGlow, TurboColors.EmeraldActive))
            } else {
                Brush.linearGradient(listOf(Color(0xFF334B63), Color(0xFF47647E)))
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        (if (isConnected) TurboColors.EmeraldActive else TurboColors.CyanGlow).copy(alpha = 0.20f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = baseRadius * 1.45f * pulse
                ),
                radius = baseRadius * 1.45f * pulse,
                center = center
            )

            drawCircle(
                brush = ringBrush,
                radius = baseRadius * 1.15f,
                center = center,
                style = Stroke(width = 3.dp.toPx())
            )
            drawCircle(
                brush = ringBrush,
                radius = baseRadius * 0.92f,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
        }

        Box(
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color(0xFF1A3A4A),
                            Color(0xFF0E202B)
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    color = if (isConnected) TurboColors.EmeraldActive.copy(alpha = 0.65f) else TurboColors.CardBorder,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Shield,
                contentDescription = "VPN Shield",
                tint = if (isConnected) TurboColors.EmeraldActive else TurboColors.CyanGlow,
                modifier = Modifier.size(38.dp)
            )
        }
    }
}

@Composable
private fun WorldTunnelCanvas(
    servers: List<VpnServer>,
    activeServer: VpnServer?,
    isConnected: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Subtle latitude/longitude technical grid
        val gridColor = Color(0xFF192B3D)
        for (i in 1..5) {
            val y = h * i / 6f
            drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        for (i in 1..8) {
            val x = w * i / 9f
            drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
        }

        fun project(lat: Double, lon: Double): Offset {
            val x = ((lon + 180.0) / 360.0).toFloat() * w
            val y = ((90.0 - lat) / 180.0).toFloat() * h
            return Offset(x.coerceIn(12f, w - 12f), y.coerceIn(12f, h - 12f))
        }

        val activePos = activeServer?.let { project(it.latitude, it.longitude) } ?: Offset(w * 0.52f, h * 0.36f)

        servers.forEach { server ->
            val pos = project(server.latitude, server.longitude)
            val isSelected = server.serverId == activeServer?.serverId

            if (!isSelected) {
                drawLine(
                    color = if (isConnected) TurboColors.CyanGlow.copy(alpha = 0.30f) else Color(0xFF284359),
                    start = activePos,
                    end = pos,
                    strokeWidth = 1.4f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                )
            }

            drawCircle(
                color = if (isSelected) TurboColors.EmeraldActive else TurboColors.CyanGlow.copy(alpha = 0.85f),
                radius = if (isSelected) 6.dp.toPx() else 3.5.dp.toPx(),
                center = pos
            )
        }
    }
}

@Composable
private fun SpeedSplineChart(
    samples: List<SpeedSample>,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        for (i in 1..3) {
            val y = h * i / 4f
            drawLine(Color(0xFF1D2D3E), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }

        if (samples.size < 2) {
            drawLine(
                color = TurboColors.CyanGlow.copy(alpha = 0.45f),
                start = Offset(0f, h - 4f),
                end = Offset(w, h - 4f),
                strokeWidth = 2f
            )
            return@Canvas
        }

        val maxSpeed = samples.maxOf { maxOf(it.downloadBytesPerSec, it.uploadBytesPerSec) }.coerceAtLeast(10_000.0)
        val dlPath = Path()
        val ulPath = Path()

        samples.forEachIndexed { idx, sample ->
            val x = (idx.toFloat() / (samples.size - 1)) * w
            val dlY = h - ((sample.downloadBytesPerSec / maxSpeed).toFloat() * (h - 8f)) - 4f
            val ulY = h - ((sample.uploadBytesPerSec / maxSpeed).toFloat() * (h - 8f)) - 4f
            if (idx == 0) {
                dlPath.moveTo(x, dlY)
                ulPath.moveTo(x, ulY)
            } else {
                dlPath.lineTo(x, dlY)
                ulPath.lineTo(x, ulY)
            }
        }

        drawPath(
            path = dlPath,
            color = TurboColors.CyanGlow,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            path = ulPath,
            color = TurboColors.EmeraldActive,
            style = Stroke(width = 2.0.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun ErrorBannerCard(
    message: String,
    onRetry: () -> Unit,
    onConfigure: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF2B151B),
        border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = "Error",
                        tint = Color(0xFFFCA5A5),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = message,
                        color = Color(0xFFFEE2E2),
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Dismiss error",
                        tint = Color(0xFFFCA5A5),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Retry",
                    color = TurboColors.CyanGlow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = onRetry)
                )
                Text(
                    text = "Configure Server",
                    color = TurboColors.EmeraldActive,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = onConfigure)
                )
            }
        }
    }
}

@Composable
private fun ServersListTab(
    uiState: VpnUiState,
    onSelectServer: (VpnServer) -> Unit,
    onSelectAutoFastest: () -> Unit,
    onRefreshServers: () -> Unit,
    onOpenBackendDialog: () -> Unit,
    onOpenAddNodeDialog: () -> Unit,
    onDeleteManualNode: (String) -> Unit,
    onDismissError: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "WireGuard Nodes",
                        color = TurboColors.TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    val backendLabel = uiState.controlPlaneUrl.ifBlank { "No Control Plane URL set" }
                    Text(
                        text = backendLabel,
                        color = TurboColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onOpenAddNodeDialog) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Add WireGuard node",
                            tint = TurboColors.EmeraldActive
                        )
                    }
                    IconButton(onClick = onOpenBackendDialog) {
                        Icon(
                            imageVector = Icons.Outlined.Link,
                            contentDescription = "Configure Backend URL",
                            tint = TurboColors.CyanGlow
                        )
                    }
                    IconButton(onClick = onRefreshServers) {
                        if (uiState.isProbingServers) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = TurboColors.CyanGlow
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Re-probe all servers",
                                tint = TurboColors.CyanGlow
                            )
                        }
                    }
                }
            }
        }

        uiState.errorBanner?.let { message ->
            item {
                ErrorBannerCard(
                    message = message,
                    onRetry = onRefreshServers,
                    onConfigure = onOpenBackendDialog,
                    onDismiss = onDismissError
                )
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF122C34),
                border = BorderStroke(1.dp, TurboColors.EmeraldActive.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onSelectAutoFastest)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto / Fastest Smart-Connect",
                            color = TurboColors.EmeraldActive,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Weighted rank: (Latency × 0.7) + (Load × 0.3)",
                            color = TurboColors.TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    Text(
                        text = uiState.optimalServer?.shortTitle ?: if (uiState.isProbingServers) "Probing..." else "None",
                        color = TurboColors.TextPrimary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        if (uiState.servers.isEmpty() && !uiState.isProbingServers) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = TurboColors.CardSurface,
                    border = BorderStroke(1.dp, TurboColors.CardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "No VPN Servers Loaded",
                            color = TurboColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Connect an HTTPS Control Plane URL (/api/servers) or add your WireGuard VPS node directly using its public IP, UDP port, and public key.",
                            color = TurboColors.TextSecondary,
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onOpenAddNodeDialog,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TurboColors.EmeraldActive,
                                    contentColor = TurboColors.DeepObsidian
                                )
                            ) {
                                Text("Add WireGuard Node", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = onOpenBackendDialog,
                                border = BorderStroke(1.dp, TurboColors.CyanGlow)
                            ) {
                                Text("Set Backend URL", color = TurboColors.CyanGlow, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        items(uiState.servers, key = { it.serverId }) { server ->
            val isSelected = server.serverId == uiState.activeServer?.serverId
            val isOperable = server.isOperational || server.isManualNode
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = TurboColors.CardSurface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) TurboColors.CyanGlow else TurboColors.CardBorder
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectServer(server) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = countryCodeToFlag(server.countryCode), fontSize = 20.sp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = server.displayTitle,
                                color = TurboColors.TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${server.endpointIp}:${server.port}" + if (!isOperable) " · No agent" else "",
                                color = if (isOperable) TurboColors.TextSecondary else TurboColors.AmberWarn,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = server.measuredLatencyMs?.let { "${it} ms" } ?: if (server.isManualNode) "Manual" else "Timeout",
                                color = if ((server.measuredLatencyMs ?: 999) < 80 || server.isManualNode) TurboColors.EmeraldActive else TurboColors.AmberWarn,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = "Load: ${server.capacityScore}%",
                                color = TurboColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        if (server.isManualNode) {
                            IconButton(onClick = { onDeleteManualNode(server.serverId) }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete custom node",
                                    tint = TurboColors.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalMapTab(
    uiState: VpnUiState,
    onSelectServer: (VpnServer) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Live Mesh Topology",
            color = TurboColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0A141E))
                .border(1.dp, TurboColors.CardBorder, RoundedCornerShape(16.dp))
        ) {
            WorldTunnelCanvas(
                servers = uiState.servers,
                activeServer = uiState.activeServer,
                isConnected = uiState.connectionStatus == ConnectionStatus.CONNECTED,
                modifier = Modifier.fillMaxSize()
            )
        }
        uiState.activeServer?.let { server ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = TurboColors.CardSurface,
                border = BorderStroke(1.dp, TurboColors.CardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectServer(server) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(text = server.displayTitle, color = TurboColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Coords: ${server.latitude}, ${server.longitude}",
                            color = TurboColors.TextSecondary,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Text(
                        text = server.measuredLatencyMs?.let { "${it}ms" } ?: "--",
                        color = TurboColors.EmeraldActive,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun SplitTunnelTab(
    uiState: VpnUiState,
    onToggleSplitTunnel: (Boolean) -> Unit,
    onToggleAppExclusion: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = TurboColors.CardSurface,
                border = BorderStroke(1.dp, TurboColors.CardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Per-App Split Tunneling",
                            color = TurboColors.TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Excluded apps bypass VPN via VpnService.Builder.addDisallowedApplication()",
                            color = TurboColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = uiState.splitTunnelEnabled,
                        onCheckedChange = onToggleSplitTunnel
                    )
                }
            }
        }

        items(uiState.installedApps, key = { it.packageName }) { app ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = TurboColors.CardSurface,
                border = BorderStroke(1.dp, TurboColors.CardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleAppExclusion(app.packageName) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = app.appName, color = TurboColors.TextPrimary, fontSize = 14.sp)
                        Text(
                            text = app.packageName,
                            color = TurboColors.TextMuted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Switch(
                        checked = app.isExcluded,
                        onCheckedChange = { onToggleAppExclusion(app.packageName) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    uiState: VpnUiState,
    onSelectProtocol: (VpnProtocol) -> Unit,
    onToggleKillSwitch: (Boolean) -> Unit,
    onOpenBackendDialog: () -> Unit,
    onOpenAddNodeDialog: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var copiedKey by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Security & Tunnel Engine",
            color = TurboColors.TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TurboColors.CardSurface,
            border = BorderStroke(1.dp, TurboColors.CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(text = "VPN Tunnel Protocol", color = TurboColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(8.dp))
                VpnProtocol.entries.forEach { protocol ->
                    val selected = uiState.selectedProtocol == protocol
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) Color(0xFF173142) else Color.Transparent)
                            .clickable { onSelectProtocol(protocol) }
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(text = protocol.displayName, color = TurboColors.TextPrimary, fontWeight = FontWeight.Medium)
                            Text(
                                text = "ChaCha20-Poly1305 · GoBackend (Supported)",
                                color = TurboColors.TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Text(
                            text = if (selected) "Active" else "Supported",
                            color = TurboColors.EmeraldActive,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TurboColors.CardSurface,
            border = BorderStroke(1.dp, TurboColors.CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "System-Level Kill Switch",
                        color = TurboColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Engages blackhole TUN lockdown if an active tunnel drops during server rotation.",
                        color = TurboColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = uiState.killSwitchEnabled,
                    onCheckedChange = onToggleKillSwitch
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TurboColors.CardSurface,
            border = BorderStroke(1.dp, TurboColors.CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Control Plane & Node Setup",
                    color = TurboColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Backend URL: " + uiState.controlPlaneUrl.ifBlank { "Not configured" },
                    color = TurboColors.TextSecondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onOpenBackendDialog,
                        border = BorderStroke(1.dp, TurboColors.CyanGlow)
                    ) {
                        Text("Configure URL", color = TurboColors.CyanGlow, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = onOpenAddNodeDialog,
                        border = BorderStroke(1.dp, TurboColors.EmeraldActive)
                    ) {
                        Text("+ WireGuard Node", color = TurboColors.EmeraldActive, fontSize = 12.sp)
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = TurboColors.CardSurface,
            border = BorderStroke(1.dp, TurboColors.CardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Device WireGuard Public Key",
                        color = TurboColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    IconButton(
                        onClick = {
                            if (uiState.clientPublicKey.isNotBlank()) {
                                clipboard.setText(AnnotatedString(uiState.clientPublicKey))
                                copiedKey = true
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = "Copy WireGuard public key",
                            tint = TurboColors.CyanGlow,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    text = uiState.clientPublicKey.ifBlank { "Generating..." },
                    color = TurboColors.CyanGlow,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = if (copiedKey) "Public key copied! Authorize on your VPS with: wg set wg0 peer <key> allowed-ips 10.66.66.2/32" else "Share only this public key with your WireGuard server or node agent.",
                    color = if (copiedKey) TurboColors.EmeraldActive else TurboColors.TextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun ConfigureBackendUrlDialog(
    initialUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var urlInput by remember { mutableStateOf(initialUrl) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TurboColors.CardSurface,
        titleContentColor = TurboColors.TextPrimary,
        textContentColor = TurboColors.TextSecondary,
        title = { Text("Configure Control Plane URL", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter the public HTTPS base URL serving GET /api/servers and POST /api/v1/peer (for example https://vpn.example.com).",
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    label = { Text("HTTPS Base URL") },
                    placeholder = { Text("https://vpn.yourdomain.com") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TurboColors.TextPrimary,
                        unfocusedTextColor = TurboColors.TextPrimary,
                        focusedBorderColor = TurboColors.CyanGlow,
                        unfocusedBorderColor = TurboColors.CardBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(urlInput) }) {
                Text("Save", color = TurboColors.EmeraldActive, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row {
                if (initialUrl.isNotBlank()) {
                    TextButton(onClick = { onSave("") }) {
                        Text("Clear", color = TurboColors.AmberWarn)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = TurboColors.TextSecondary)
                }
            }
        }
    )
}

@Composable
private fun AddManualWireGuardNodeDialog(
    clientPublicKey: String,
    onDismiss: () -> Unit,
    onSave: (String, String, Int, String, String, String, String?) -> Unit,
    onImportConf: (String, String?) -> Unit
) {
    var pasteConfMode by remember { mutableStateOf(false) }
    var confText by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var endpointIp by remember { mutableStateOf("") }
    var portStr by remember { mutableStateOf("51820") }
    var serverPubKey by remember { mutableStateOf("") }
    var clientAddress by remember { mutableStateOf("10.66.66.2/32") }
    var dns by remember { mutableStateOf("1.1.1.1") }
    var agentUrl by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TurboColors.CardSurface,
        titleContentColor = TurboColors.TextPrimary,
        textContentColor = TurboColors.TextSecondary,
        title = { Text("Add WireGuard Server", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { pasteConfMode = false },
                        border = BorderStroke(
                            1.dp,
                            if (!pasteConfMode) TurboColors.EmeraldActive else TurboColors.CardBorder
                        )
                    ) {
                        Text(
                            "Manual Fields",
                            fontSize = 11.sp,
                            color = if (!pasteConfMode) TurboColors.EmeraldActive else TurboColors.TextSecondary
                        )
                    }
                    OutlinedButton(
                        onClick = { pasteConfMode = true },
                        border = BorderStroke(
                            1.dp,
                            if (pasteConfMode) TurboColors.CyanGlow else TurboColors.CardBorder
                        )
                    ) {
                        Text(
                            "Paste .conf",
                            fontSize = 11.sp,
                            color = if (pasteConfMode) TurboColors.CyanGlow else TurboColors.TextSecondary
                        )
                    }
                }

                Text(
                    text = "Device Public Key: ${clientPublicKey.take(18)}...",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TurboColors.CyanGlow
                )

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    singleLine = true,
                    label = { Text("Node Name (e.g. Frankfurt VPS)") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TurboColors.TextPrimary,
                        unfocusedTextColor = TurboColors.TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                if (pasteConfMode) {
                    OutlinedTextField(
                        value = confText,
                        onValueChange = { confText = it },
                        minLines = 6,
                        maxLines = 10,
                        label = { Text("Paste [Interface] & [Peer] .conf") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TurboColors.TextPrimary,
                            unfocusedTextColor = TurboColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = endpointIp,
                        onValueChange = { endpointIp = it },
                        singleLine = true,
                        label = { Text("Server Public IP or Hostname") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TurboColors.TextPrimary,
                            unfocusedTextColor = TurboColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = portStr,
                        onValueChange = { portStr = it },
                        singleLine = true,
                        label = { Text("WireGuard UDP Port (default 51820)") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TurboColors.TextPrimary,
                            unfocusedTextColor = TurboColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = serverPubKey,
                        onValueChange = { serverPubKey = it },
                        singleLine = true,
                        label = { Text("Server WireGuard Public Key (44 chars)") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TurboColors.TextPrimary,
                            unfocusedTextColor = TurboColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = clientAddress,
                        onValueChange = { clientAddress = it },
                        singleLine = true,
                        label = { Text("Client Tunnel IP CIDR") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TurboColors.TextPrimary,
                            unfocusedTextColor = TurboColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = dns,
                        onValueChange = { dns = it },
                        singleLine = true,
                        label = { Text("Tunnel DNS") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TurboColors.TextPrimary,
                            unfocusedTextColor = TurboColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = agentUrl,
                        onValueChange = { agentUrl = it },
                        singleLine = true,
                        label = { Text("Optional Node Agent HTTPS URL") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TurboColors.TextPrimary,
                            unfocusedTextColor = TurboColors.TextPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (pasteConfMode) {
                        onImportConf(confText, label.ifBlank { null })
                    } else {
                        val port = portStr.trim().toIntOrNull() ?: 51820
                        onSave(label, endpointIp, port, serverPubKey, clientAddress, dns, agentUrl.ifBlank { null })
                    }
                }
            ) {
                Text(
                    if (pasteConfMode) "Import .conf" else "Save Node",
                    color = TurboColors.EmeraldActive,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TurboColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun VpnBottomNavBar(
    tabs: List<BottomTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(TurboColors.MidnightSurface)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(color = TurboColors.CardBorder, thickness = 1.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == selectedIndex
                val tint = if (selected) TurboColors.CyanGlow else TurboColors.TextSecondary
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelect(index) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = tint,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = tint,
                        fontSize = 10.sp,
                        maxLines = 1,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

private fun formatDurationHms(totalSeconds: Long): String {
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
}

private fun formatSpeed(bytesPerSec: Double): String {
    val mbps = (bytesPerSec * 8.0) / 1_000_000.0
    return if (mbps >= 1.0) {
        String.format(Locale.US, "%.1f Mbps", mbps)
    } else {
        String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1000.0)
    }
}

private fun formatBytes(bytes: Long): String {
    val gb = bytes / 1_073_741_824.0
    if (gb >= 1.0) return String.format(Locale.US, "%.2 GB", gb)
    val mb = bytes / 1_048_576.0
    if (mb >= 1.0) return String.format(Locale.US, "%.1f MB", mb)
    val kb = bytes / 1024.0
    return String.format(Locale.US, "%.0f KB", kb)
}

private fun countryCodeToFlag(code: String): String {
    if (code.length != 2) return "🌐"
    val first = Character.codePointAt(code.uppercase(Locale.US), 0) - 0x41 + 0x1F1E6
    val second = Character.codePointAt(code.uppercase(Locale.US), 1) - 0x41 + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}
