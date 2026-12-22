package com.devcop.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.devcop.app.R
import com.devcop.app.masque.ProtocolConflict
import com.devcop.app.masque.ProtocolConflictResolver
import com.devcop.app.ui.theme.AppStrings
import com.devcop.app.ui.theme.formatLocalized
import com.devcop.app.ui.theme.getStrings
import com.devcop.app.ui.viewmodel.TrafficStats
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainVpnScreen(
    isConnected: Boolean,
    isConnecting: Boolean,
    isPageVisible: Boolean = true,
    connectionTimeFlow: StateFlow<String>,
    trafficStatsFlow: StateFlow<TrafficStats>,
    currentPingFlow: StateFlow<Int>,
    protocolVersion: String,
    activeProtocolUsed: String,
    activeEndpoint: String,
    connectedEndpoint: String = "",
    statusError: String?,
    language: String,
    protocolConflict: ProtocolConflict? = null,
    onToggleConnection: () -> Unit,
    onProtocolChange: (String) -> Unit,
    onSwitchProtocolAndConnect: (String) -> Unit = {},
    onDismissError: () -> Unit
) {
    val strings = getStrings(language)

    val disconnectButtonColor = Color(0xFFE11D48)
    val buttonColor by animateColorAsState(
        targetValue = if (isConnected || isConnecting) disconnectButtonColor else MaterialTheme.colorScheme.primary,
        label = "buttonColor"
    )

    val connectedGreen = Color(0xFF10B981)
    val connectingAmber = Color(0xFFF59E0B)
    val statusColor = when {
        isConnected -> connectedGreen
        isConnecting -> connectingAmber
        else -> MaterialTheme.colorScheme.error
    }
    var showProtocolOptions by remember { mutableStateOf(false) }
    var showConflictDialog by remember { mutableStateOf(false) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val downloadColor = connectedGreen
    val uploadColor = if (primaryColor == Color(0xFF10B981) || primaryColor == Color(0xFF059669)) {
        Color(0xFF3B82F6)
    } else {
        primaryColor
    }

    if (showConflictDialog && protocolConflict != null) {
        AlertDialog(
            onDismissRequest = { showConflictDialog = false },
            modifier = Modifier.testTag("dialog_protocol_conflict"),
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = Color(0xFFF59E0B)
                )
            },
            title = {
                Text(
                    text = strings.protocolConflictTitle,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = formatLocalized(
                            language,
                            strings.protocolConflictDesc,
                            activeEndpoint,
                            protocolConflict.endpointProtocol,
                            protocolConflict.selectedTunnelProtocol
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                showConflictDialog = false
                                onSwitchProtocolAndConnect(protocolConflict.recommendedTunnelProtocol)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dialog_btn_use_recommended")
                        ) {
                            Text(
                                text = formatLocalized(
                                    language,
                                    strings.switchToRecommendedFormat,
                                    protocolConflict.recommendedTunnelProtocol
                                ),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                showConflictDialog = false
                                onSwitchProtocolAndConnect(ProtocolConflictResolver.TUNNEL_AUTO)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("dialog_btn_use_auto")
                        ) {
                            Text(text = strings.switchToAuto)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConflictDialog = false
                        onToggleConnection()
                    },
                    modifier = Modifier.testTag("dialog_btn_try_anyway")
                ) {
                    Text(strings.tryAnyway)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConflictDialog = false }) {
                    Text(strings.scanCancel)
                }
            }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isCompactWidth = maxWidth < 360.dp
        val isCompactHeight = maxHeight < 580.dp
        val horizontalPadding = if (isCompactWidth) 14.dp else 20.dp
        val verticalPadding = if (isCompactHeight) 12.dp else 16.dp
        val minBodyHeight = (maxHeight - verticalPadding * 2).coerceAtLeast(0.dp)
        val buttonOuterSize = if (isCompactHeight) 124.dp else 148.dp
        val buttonInnerSize = if (isCompactHeight) 114.dp else 136.dp
        val powerIconSize = if (isCompactHeight) 48.dp else 56.dp

        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .heightIn(min = minBodyHeight),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
            ) {
                // Top Header: App icon and name aligned to the start
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_foreground_asset),
                            contentDescription = strings.appName,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.appName,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = strings.homeSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (!statusError.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vpn_error_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = statusError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onDismissError,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Dismiss",
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.weight(1f, fill = !isCompactHeight))

                // Center Area: Connect action + status + telemetry
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = when {
                            isConnected -> strings.tapToDisconnect
                            isConnecting -> strings.connecting
                            else -> strings.tapToConnect
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(if (isCompactHeight) 10.dp else 14.dp))

                    Box(
                        modifier = Modifier.size(buttonOuterSize),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isConnecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(buttonOuterSize),
                                color = buttonColor,
                                strokeWidth = 4.dp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(buttonInnerSize)
                                .clip(CircleShape)
                                .background(buttonColor),
                            contentAlignment = Alignment.Center
                        ) {
                            IconButton(
                                onClick = {
                                    if (!isConnected && !isConnecting && protocolConflict != null) {
                                        showConflictDialog = true
                                    } else {
                                        onToggleConnection()
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("btn_connect_toggle")
                            ) {
                                Icon(
                                    Icons.Default.PowerSettingsNew,
                                    contentDescription = "Connect / Disconnect",
                                    tint = Color.White,
                                    modifier = Modifier.size(powerIconSize)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Surface(
                        modifier = Modifier.testTag("status_indicator"),
                        shape = RoundedCornerShape(50.dp),
                        color = when {
                            isConnected -> connectedGreen.copy(alpha = 0.16f)
                            isConnecting -> connectingAmber.copy(alpha = 0.18f)
                            else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Text(
                                text = when {
                                    isConnected -> strings.connected
                                    isConnecting -> strings.connecting
                                    else -> strings.disconnected
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    isConnected -> connectedGreen
                                    isConnecting -> connectingAmber
                                    else -> MaterialTheme.colorScheme.onErrorContainer
                                },
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (isConnected) {
                        Spacer(modifier = Modifier.height(14.dp))
                        ConnectedTelemetrySection(
                            isPageVisible = isPageVisible,
                            connectionTimeFlow = connectionTimeFlow,
                            trafficStatsFlow = trafficStatsFlow,
                            currentPingFlow = currentPingFlow,
                            activeProtocolUsed = activeProtocolUsed,
                            activeEndpoint = connectedEndpoint.ifBlank { activeEndpoint },
                            primaryColor = primaryColor,
                            downloadColor = downloadColor,
                            uploadColor = uploadColor,
                            language = language,
                            strings = strings
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f, fill = !isCompactHeight))

                // Bottom Section: Protocol Conflict Banner (if any) + Tunnel Protocol Card
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (protocolConflict != null && !isConnected && !isConnecting) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("card_protocol_conflict"),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xFFF59E0B).copy(alpha = 0.14f)
                            ),
                            border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.6f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                                val conflictAccent = if (isDarkSurface) Color(0xFFFBBF24) else Color(0xFFB45309)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = conflictAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = strings.protocolConflictTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = conflictAccent
                                    )
                                }
                                Text(
                                    text = formatLocalized(
                                        language,
                                        strings.protocolConflictDesc,
                                        activeEndpoint,
                                        protocolConflict.endpointProtocol,
                                        protocolConflict.selectedTunnelProtocol
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilledTonalButton(
                                        onClick = { onProtocolChange(protocolConflict.recommendedTunnelProtocol) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 36.dp)
                                            .testTag("btn_fix_conflict_recommended")
                                    ) {
                                        Text(
                                            text = formatLocalized(
                                                language,
                                                strings.switchToRecommendedFormat,
                                                protocolConflict.recommendedTunnelProtocol
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    TextButton(
                                        onClick = { onProtocolChange(ProtocolConflictResolver.TUNNEL_AUTO) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 36.dp)
                                            .testTag("btn_fix_conflict_auto")
                                    ) {
                                        Text(
                                            text = strings.switchToAuto,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("card_vpn_status"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showProtocolOptions = !showProtocolOptions }
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = strings.tunnelProtocol,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = protocolVersion,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Expand")
                            }

                            AnimatedVisibility(
                                visible = showProtocolOptions,
                                enter = fadeIn() + expandVertically(),
                                exit = fadeOut() + shrinkVertically()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    HorizontalDivider()
                                    Spacer(modifier = Modifier.height(2.dp))
                                    listOf("HTTP/3 MASQUE", "HTTP/2 MASQUE", "HTTP/3 & HTTP/2").forEach { proto ->
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    onProtocolChange(proto)
                                                    showProtocolOptions = false
                                                },
                                            color = if (protocolVersion == proto) primaryColor.copy(alpha = 0.2f) else Color.Transparent,
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                text = proto,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                fontWeight = if (protocolVersion == proto) FontWeight.Bold else FontWeight.Normal,
                                                color = if (protocolVersion == proto) primaryColor else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectedTelemetrySection(
    isPageVisible: Boolean,
    connectionTimeFlow: StateFlow<String>,
    trafficStatsFlow: StateFlow<TrafficStats>,
    currentPingFlow: StateFlow<Int>,
    activeProtocolUsed: String,
    activeEndpoint: String,
    primaryColor: Color,
    downloadColor: Color,
    uploadColor: Color,
    language: String,
    strings: AppStrings
) {
    val connectionTime by connectionTimeFlow.collectAsStateWithLifecycle()
    val trafficStats by trafficStatsFlow.collectAsStateWithLifecycle()
    val currentPing by currentPingFlow.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    val latestTrafficStats by rememberUpdatedState(trafficStats)
    val prevDownPoints = remember { FloatArray(8) }
    val currDownPoints = remember { FloatArray(8) }
    val prevUpPoints = remember { FloatArray(8) }
    val currUpPoints = remember { FloatArray(8) }
    val transitionProgress = remember { Animatable(1f) }
    val pathDown = remember { Path() }
    val pathUp = remember { Path() }

    LaunchedEffect(isPageVisible, lifecycleOwner) {
        if (!isPageVisible) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var prevDown = latestTrafficStats.downloadMB
            var prevUp = latestTrafficStats.uploadMB
            while (isActive) {
                delay(1000L)
                val currentDown = latestTrafficStats.downloadMB
                val currentUp = latestTrafficStats.uploadMB
                val deltaDown = ((currentDown - prevDown).coerceAtLeast(0.0) * 1024.0).toFloat()
                val deltaUp = ((currentUp - prevUp).coerceAtLeast(0.0) * 1024.0).toFloat()
                prevDown = currentDown
                prevUp = currentUp

                System.arraycopy(currDownPoints, 0, prevDownPoints, 0, 8)
                System.arraycopy(currUpPoints, 0, prevUpPoints, 0, 8)
                for (i in 0 until 7) {
                    currDownPoints[i] = currDownPoints[i + 1]
                    currUpPoints[i] = currUpPoints[i + 1]
                }
                currDownPoints[7] = deltaDown
                currUpPoints[7] = deltaUp

                val hasMotion = (0 until 8).any { idx ->
                    prevDownPoints[idx] != currDownPoints[idx] || prevUpPoints[idx] != currUpPoints[idx]
                }
                if (hasMotion) {
                    launch {
                        transitionProgress.snapTo(0f)
                        transitionProgress.animateTo(1f, animationSpec = tween(durationMillis = 450))
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "${strings.duration}: $connectionTime",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = primaryColor,
                modifier = Modifier.align(Alignment.CenterVertically)
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.CenterVertically)
            ) {
                Icon(
                    Icons.Default.NetworkPing,
                    contentDescription = "Ping",
                    tint = downloadColor,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (currentPing > 0) "Ping: $currentPing ms" else "Ping: -- ms",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = downloadColor
                )
            }
        }

        if (activeProtocolUsed.isNotBlank() || activeEndpoint.isNotBlank()) {
            Text(
                text = listOf(activeProtocolUsed, activeEndpoint).filter { it.isNotBlank() }.joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp)
                .testTag("traffic_chart"),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.ArrowDownward, contentDescription = null, tint = downloadColor, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = "${strings.download}: ${formatLocalized(language, "%.2f", trafficStats.downloadMB)} MB",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.ArrowUpward, contentDescription = null, tint = uploadColor, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(
                            text = "${strings.upload}: ${formatLocalized(language, "%.2f", trafficStats.uploadMB)} MB",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    val width = size.width
                    val height = size.height
                    val t = transitionProgress.value

                    var maxVal = 1f
                    for (i in 0 until 8) {
                        val d = prevDownPoints[i] + (currDownPoints[i] - prevDownPoints[i]) * t
                        val u = prevUpPoints[i] + (currUpPoints[i] - prevUpPoints[i]) * t
                        if (d > maxVal) maxVal = d
                        if (u > maxVal) maxVal = u
                    }

                    pathDown.reset()
                    pathUp.reset()
                    val stepX = width / 7f

                    for (i in 0 until 8) {
                        val d = prevDownPoints[i] + (currDownPoints[i] - prevDownPoints[i]) * t
                        val u = prevUpPoints[i] + (currUpPoints[i] - prevUpPoints[i]) * t
                        val x = i * stepX
                        val normDown = (d / maxVal).coerceIn(0f, 1f)
                        val normUp = (u / maxVal).coerceIn(0f, 1f)
                        val yDown = height - (height * 0.1f + normDown * height * 0.8f)
                        val yUp = height - (height * 0.1f + normUp * height * 0.8f)

                        if (i == 0) {
                            pathDown.moveTo(x, yDown)
                            pathUp.moveTo(x, yUp)
                        } else {
                            pathDown.lineTo(x, yDown)
                            pathUp.lineTo(x, yUp)
                        }
                    }

                    drawPath(pathDown, color = downloadColor, style = Stroke(width = 3.dp.toPx()))
                    drawPath(pathUp, color = uploadColor, style = Stroke(width = 3.dp.toPx()))
                }
            }
        }
    }
}
