package com.devcop.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devcop.app.R
import com.devcop.app.ui.theme.getStrings
import com.devcop.app.ui.viewmodel.TrafficStats

@Composable
fun MainVpnScreen(
    isConnected: Boolean,
    isConnecting: Boolean,
    connectionTime: String,
    trafficStats: TrafficStats,
    currentPing: Int,
    protocolVersion: String,
    activeProtocolUsed: String,
    activeEndpoint: String,
    statusError: String?,
    language: String,
    onToggleConnection: () -> Unit,
    onProtocolChange: (String) -> Unit,
    onDismissError: () -> Unit
) {
    val strings = getStrings(language)

    // Redesigned Turn Off / Disconnect button color (modern vibrant crimson)
    val disconnectButtonColor = Color(0xFFE11D48)
    val buttonColor by animateColorAsState(
        targetValue = if (isConnected || isConnecting) disconnectButtonColor else MaterialTheme.colorScheme.primary,
        label = "buttonColor"
    )

    val statusColor = when {
        isConnected -> MaterialTheme.colorScheme.secondary
        isConnecting -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }
    var showProtocolOptions by remember { mutableStateOf(false) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary

    // Rolling real throughput history derived from live traffic deltas
    val downHistory = remember { mutableStateListOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f) }
    val upHistory = remember { mutableStateListOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f) }
    var prevDown by remember { mutableDoubleStateOf(0.0) }
    var prevUp by remember { mutableDoubleStateOf(0.0) }

    LaunchedEffect(isConnected, trafficStats) {
        if (!isConnected) {
            prevDown = 0.0
            prevUp = 0.0
            for (i in 0 until downHistory.size) {
                downHistory[i] = 0f
                upHistory[i] = 0f
            }
        } else {
            val deltaDown = ((trafficStats.downloadMB - prevDown).coerceAtLeast(0.0) * 1024.0).toFloat()
            val deltaUp = ((trafficStats.uploadMB - prevUp).coerceAtLeast(0.0) * 1024.0).toFloat()
            prevDown = trafficStats.downloadMB
            prevUp = trafficStats.uploadMB
            downHistory.removeAt(0)
            downHistory.add(deltaDown)
            upHistory.removeAt(0)
            upHistory.add(deltaUp)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground_asset),
                    contentDescription = strings.appName,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = strings.appName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                modifier = Modifier.testTag("status_indicator"),
                shape = RoundedCornerShape(50.dp),
                color = when {
                    isConnected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                    isConnecting -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                    else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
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
                            isConnected -> MaterialTheme.colorScheme.onSecondaryContainer
                            isConnecting -> MaterialTheme.colorScheme.onTertiaryContainer
                            else -> MaterialTheme.colorScheme.onErrorContainer
                        }
                    )
                }
            }

            if (!statusError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().testTag("vpn_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = statusError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissError,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Dismiss",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // Center Toggle & Traffic Chart / Ping Card
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier.size(148.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(148.dp),
                        color = buttonColor,
                        strokeWidth = 4.dp
                    )
                }
                Box(
                    modifier = Modifier
                        .size(136.dp)
                        .clip(CircleShape)
                        .background(buttonColor),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(
                        onClick = onToggleConnection,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("btn_connect_toggle")
                    ) {
                        Icon(
                            Icons.Default.PowerSettingsNew,
                            contentDescription = "Connect / Disconnect",
                            tint = Color.White,
                            modifier = Modifier.size(56.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (isConnected) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${strings.duration}: $connectionTime",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = primaryColor
                        )

                        // Real-time Latency (Ping) Display
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.NetworkPing,
                                contentDescription = "Ping",
                                tint = secondaryColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (currentPing > 0) "Ping: $currentPing ms" else "Ping: -- ms",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = secondaryColor
                            )
                        }
                    }

                    if (activeProtocolUsed.isNotBlank() || activeEndpoint.isNotBlank()) {
                        Text(
                            text = listOf(activeProtocolUsed, activeEndpoint).filter { it.isNotBlank() }.joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Live Traffic Usage Visualizer (Canvas Chart)
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(90.dp)
                            .testTag("traffic_chart"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.ArrowDownward, contentDescription = null, tint = secondaryColor, modifier = Modifier.size(14.dp))
                                    Text(text = " ${strings.download}: ${String.format("%.2f", trafficStats.downloadMB)} MB", style = MaterialTheme.typography.labelSmall)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.ArrowUpward, contentDescription = null, tint = primaryColor, modifier = Modifier.size(14.dp))
                                    Text(text = " ${strings.upload}: ${String.format("%.2f", trafficStats.uploadMB)} MB", style = MaterialTheme.typography.labelSmall)
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val width = size.width
                                val height = size.height
                                val maxVal = maxOf(
                                    downHistory.maxOrNull() ?: 1f,
                                    upHistory.maxOrNull() ?: 1f,
                                    1f
                                )

                                val pathDown = Path()
                                val pathUp = Path()
                                val points = downHistory.size
                                val stepX = width / (points - 1).coerceAtLeast(1)

                                for (i in 0 until points) {
                                    val x = i * stepX
                                    val normDown = (downHistory[i] / maxVal).coerceIn(0f, 1f)
                                    val normUp = (upHistory[i] / maxVal).coerceIn(0f, 1f)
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

                                drawPath(pathDown, color = secondaryColor, style = Stroke(width = 3.dp.toPx()))
                                drawPath(pathUp, color = primaryColor, style = Stroke(width = 3.dp.toPx()))
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = if (isConnecting) strings.connecting else strings.tapToConnect,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Tunnel Protocol Card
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
                    Column {
                        Text(text = strings.tunnelProtocol, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(text = protocolVersion, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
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
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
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
