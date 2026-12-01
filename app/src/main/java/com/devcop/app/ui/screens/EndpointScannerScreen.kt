package com.devcop.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devcop.app.data.ScannedEndpoint
import com.devcop.app.masque.AetherEndpoint
import com.devcop.app.masque.IpScan
import com.devcop.app.masque.MasqueEndpointScanner
import com.devcop.app.masque.MasqueTlsConfig
import com.devcop.app.masque.ScanMode
import com.devcop.app.ui.theme.getStrings

private const val TRANSPORT_H2 = "HTTP/2 MASQUE"
private const val TRANSPORT_H3 = "HTTP/3 MASQUE"
private const val TRANSPORT_AUTO = "HTTP/3 & HTTP/2"

@Composable
fun EndpointScannerScreen(
    endpoints: List<ScannedEndpoint>,
    selectedEndpoint: String,
    isScanning: Boolean,
    scanProgress: MasqueEndpointScanner.ScanProgress?,
    scanMode: String,
    scanIpVersion: String,
    scanTransport: String,
    scanAddress: String,
    scanPort: String,
    masqueSni: String,
    scanLog: List<String>,
    errorMessage: String?,
    language: String,
    onStartScan: () -> Unit,
    onCancelScan: () -> Unit,
    onSelectEndpoint: (ScannedEndpoint) -> Unit,
    onScanModeChange: (String) -> Unit,
    onScanIpVersionChange: (String) -> Unit,
    onScanTransportChange: (String) -> Unit,
    onScanAddressChange: (String) -> Unit,
    onScanPortChange: (String) -> Unit,
    onMasqueSniChange: (String) -> Unit
) {
    val strings = getStrings(language)
    val clipboard = LocalClipboardManager.current
    val activeScanMode = ScanMode.parse(scanMode)
    val activeIpScan = IpScan.parse(scanIpVersion)
    var sniText by remember(masqueSni) { mutableStateOf(masqueSni) }
    var otherSettingsExpanded by remember { mutableStateOf(false) }
    val preferredPeer = AetherEndpoint.of(scanAddress, scanPort)?.toString()
    val validatedSni = MasqueTlsConfig.masqueSniOf(sniText)
    val validSni = validatedSni.isSuccess
    val command = buildScanCommand(
        scanMode = activeScanMode.type,
        ip = activeIpScan.type,
        transport = scanTransport,
        sni = sniText,
        peer = preferredPeer.orEmpty()
    )

    val modeOptions = listOf(
        ScanMode.BALANCED to "Balanced",
        ScanMode.TURBO to "Turbo",
        ScanMode.VERIFIED to "Verified",
        ScanMode.THOROUGH to "Thorough",
        ScanMode.IRONCLAD to "Ironclad"
    )
    val ipOptions = listOf(
        IpScan.V4 to "IPv4",
        IpScan.V6 to "IPv6",
        IpScan.BOTH to "IPv4 + IPv6"
    )
    val transportOptions = listOf(
        TRANSPORT_H2 to strings.scanTransportH2,
        TRANSPORT_H3 to strings.scanTransportH3,
        TRANSPORT_AUTO to strings.scanTransportAuto
    )

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = { if (isScanning) onCancelScan() else if (preferredPeer != null && validSni) onStartScan() },
                modifier = Modifier.testTag("fab_start_scan"),
                containerColor = if (isScanning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            ) {
                Icon(if (isScanning) Icons.Default.Close else Icons.Default.Refresh, contentDescription = if (isScanning) strings.scanCancel else strings.scanEndpoints)
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.NetworkCheck, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = strings.endpoints, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings.scanModeLabel, style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        modeOptions.forEach { (mode, label) ->
                            FilterChip(
                                selected = activeScanMode == mode,
                                enabled = !isScanning,
                                onClick = { onScanModeChange(mode.type) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("scanner_chip_mode_${mode.type}")
                            )
                        }
                    }

                    Text(strings.scanIpVersionLabel, style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ipOptions.forEach { (ipOpt, label) ->
                            FilterChip(
                                selected = activeIpScan == ipOpt,
                                enabled = !isScanning,
                                onClick = { onScanIpVersionChange(ipOpt.type) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("scanner_chip_ip_${ipOpt.type}")
                            )
                        }
                    }

                    Text(strings.scanTransportLabel, style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        transportOptions.forEach { (transport, label) ->
                            FilterChip(
                                selected = scanTransport == transport,
                                enabled = !isScanning,
                                onClick = { onScanTransportChange(transport) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("scanner_chip_transport_${transport}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = sniText,
                        onValueChange = { raw ->
                            sniText = raw
                            MasqueTlsConfig.masqueSniOf(raw).onSuccess(onMasqueSniChange)
                        },
                        enabled = !isScanning,
                        singleLine = true,
                        isError = !validSni,
                        label = { Text(strings.masqueSniLabel) },
                        supportingText = { Text(if (validSni) strings.masqueSniHint else strings.masqueSniInvalid) },
                        modifier = Modifier.fillMaxWidth().testTag("scanner_sni")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        OutlinedTextField(
                            value = scanAddress,
                            onValueChange = onScanAddressChange,
                            enabled = !isScanning,
                            singleLine = true,
                            isError = preferredPeer == null,
                            label = { Text(strings.scanAddressLabel) },
                            modifier = Modifier.weight(1f).testTag("scanner_address")
                        )
                        OutlinedTextField(
                            value = scanPort,
                            onValueChange = { raw -> onScanPortChange(raw.filter(Char::isDigit).take(5)) },
                            enabled = !isScanning,
                            singleLine = true,
                            isError = preferredPeer == null,
                            label = { Text(strings.scanPortLabel) },
                            modifier = Modifier.weight(0.42f).testTag("scanner_port")
                        )
                    }
                    Text(strings.scanPeerHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (isScanning) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val progress = scanProgress
                        if (progress != null && progress.total > 0) {
                            LinearProgressIndicator(
                                progress = { (progress.probed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().testTag("scan_progress_bar")
                            )
                            val summary = String.format(strings.scanProgressFormat, progress.probed, progress.total, progress.found) +
                                (progress.bestPingMs?.let { " • ${it}ms" } ?: "")
                            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("scan_progress_text"))
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("scan_progress_bar"))
                        }
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Text(errorMessage, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                    }
                }
            }

            if (endpoints.isEmpty() && !isScanning) {
                item {
                    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Text(strings.noEndpointsHint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                }
            }

            items(endpoints) { ep ->
                val epString = ep.formattedEndpoint()
                val isSelected = selectedEndpoint == epString
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onSelectEndpoint(ep) }.testTag("endpoint_item_${ep.ipAddress}_${ep.port}"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
                ) {
                    Row(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(epString, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("${ep.protocol} • Loss: ${ep.packetLoss}% • Est: ${ep.speedMbps} Mbps", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Badge(containerColor = if (ep.isOptimal) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                                Text("${ep.pingMs} ms")
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            if (isSelected) {
                                Text(strings.selected, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            } else if (ep.isOptimal) {
                                Text(strings.optimal, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            item {
                OutlinedButton(onClick = { otherSettingsExpanded = !otherSettingsExpanded }, modifier = Modifier.fillMaxWidth()) {
                    Text(strings.scanOtherSettings)
                }
            }
            if (otherSettingsExpanded) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(strings.scanTlsNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(strings.scanCommandLabel, style = MaterialTheme.typography.titleSmall)
                        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Text(command, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(strings.scanCopyCommand, modifier = Modifier.weight(1f))
                            IconButton(onClick = { clipboard.setText(AnnotatedString(command)) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = strings.scanCopyCommand)
                            }
                        }
                        Text(strings.scanActivityLog, style = MaterialTheme.typography.titleSmall)
                        Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                            Text(
                                text = if (scanLog.isEmpty()) strings.noEndpointsHint else scanLog.takeLast(250).joinToString("\n"),
                                modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(strings.scanCopyLog, modifier = Modifier.weight(1f))
                            IconButton(onClick = { clipboard.setText(AnnotatedString(scanLog.joinToString("\n"))) }, enabled = scanLog.isNotEmpty()) {
                                Icon(Icons.Default.ContentCopy, contentDescription = strings.scanCopyLog)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildScanCommand(scanMode: String, ip: String, transport: String, sni: String, peer: String): String {
    val transportFlag = when (transport) {
        TRANSPORT_H2 -> "--h2"
        TRANSPORT_H3 -> "--h3"
        else -> "--h3"
    }
    return "aether --bind 127.0.0.1:10819 --protocol masque --scan $scanMode --ip $ip --masque-sni ${sni.trim()} $transportFlag --peer $peer"
}
