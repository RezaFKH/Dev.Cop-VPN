package app.devcop.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.devcop.app.R
import app.devcop.app.engine.EngineFactory
import app.devcop.app.tunnel.TunnelController

private val SCAN_MODES = listOf("balanced", "verified", "thorough", "ironclad")

@Composable
fun EndpointsScreen(onBack: () -> Unit, onMenu: () -> Unit) {
    val context = LocalContext.current
    val results by TunnelController.scanResults.collectAsState()
    val scanning by TunnelController.scanRunning.collectAsState()
    var mode by remember { mutableStateOf("balanced") }
    var ipFamily by remember { mutableStateOf("both") }
    var masqueTransport by remember { mutableStateOf("auto") }
    var menuExpanded by remember { mutableStateOf(false) }
    var familyMenuExpanded by remember { mutableStateOf(false) }
    var transportMenuExpanded by remember { mutableStateOf(false) }
    val engineAvailable = EngineFactory.isAvailable
    val registered = TunnelController.isRegistered(context)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
            Text(
                stringResource(R.string.scan_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onMenu) {
                Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.open_menu))
            }
        }

        Text(
            stringResource(R.string.scan_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
        )
        Text(
            stringResource(R.string.scan_range_info),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
        )

        if (!engineAvailable) {
            Text(
                stringResource(R.string.scan_engine_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                stringResource(
                    R.string.scan_engine_diagnostic,
                    EngineFactory.availabilityDiagnostic ?: "unknown",
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (!registered) {
            Text(
                stringResource(R.string.scan_requires_registration),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Column {
            OutlinedButton(
                onClick = { menuExpanded = true },
                enabled = engineAvailable && registered && !scanning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.scan_mode, mode))
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                SCAN_MODES.forEach { scanMode ->
                    DropdownMenuItem(
                        text = { Text(stringResource(modeLabel(scanMode))) },
                        onClick = {
                            mode = scanMode
                            menuExpanded = false
                        },
                    )
                }
            }
        }

        Column {
            OutlinedButton(
                onClick = { familyMenuExpanded = true },
                enabled = engineAvailable && registered && !scanning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.scan_ip_family, stringResource(familyLabel(ipFamily))))
            }
            DropdownMenu(expanded = familyMenuExpanded, onDismissRequest = { familyMenuExpanded = false }) {
                listOf("v4", "v6", "both").forEach { family ->
                    DropdownMenuItem(
                        text = { Text(stringResource(familyLabel(family))) },
                        onClick = {
                            ipFamily = family
                            familyMenuExpanded = false
                        },
                    )
                }
            }
        }

        Column {
            OutlinedButton(
                onClick = { transportMenuExpanded = true },
                enabled = engineAvailable && registered && !scanning,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.scan_transport, stringResource(transportLabel(masqueTransport))))
            }
            DropdownMenu(expanded = transportMenuExpanded, onDismissRequest = { transportMenuExpanded = false }) {
                listOf("auto", "h2", "h3").forEach { carrier ->
                    DropdownMenuItem(
                        text = { Text(stringResource(transportLabel(carrier))) },
                        onClick = {
                            masqueTransport = carrier
                            transportMenuExpanded = false
                        },
                    )
                }
            }
        }

        Button(
            onClick = {
                if (scanning) TunnelController.cancelEndpointScan()
                else TunnelController.scanEndpoints(context, mode, ipFamily, masqueTransport)
            },
            enabled = engineAvailable && registered,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (scanning) R.string.scan_cancel else R.string.scan_start))
        }

        HorizontalDivider()

        if (scanning) {
            Text(
                stringResource(R.string.scan_progress),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            )
        }

        val current = results
        if (!current.isNullOrEmpty()) {
            val best = current.firstOrNull { it.reachable }
            if (best != null) {
                Text(stringResource(R.string.scan_best, best.endpoint), style = MaterialTheme.typography.titleMedium)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.scan_result_ok, best.endpoint, best.rttMs ?: 0.0))
                        best.masqueTransport?.let { carrier ->
                            Text(
                                stringResource(R.string.scan_result_carrier, stringResource(transportLabel(carrier))),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            } else {
                val failure = current.firstOrNull()?.error.orEmpty()
                Text(
                    stringResource(R.string.scan_result_fail, stringResource(R.string.scan_title), friendlyError(failure)),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun modeLabel(mode: String): Int = when (mode) {
    "verified" -> R.string.scan_mode_verified
    "thorough" -> R.string.scan_mode_thorough
    "ironclad" -> R.string.scan_mode_ironclad
    else -> R.string.scan_mode_balanced
}

@Composable
private fun familyLabel(family: String): Int = when (family) {
    "v4" -> R.string.scan_ipv4
    "v6" -> R.string.scan_ipv6
    else -> R.string.scan_dual_stack
}

@Composable
private fun transportLabel(transport: String): Int = when (transport) {
    "h2" -> R.string.scan_transport_h2
    "h3" -> R.string.scan_transport_h3
    else -> R.string.scan_transport_auto
}

@Composable
private fun friendlyError(code: String): String = when (code) {
    "not_registered" -> stringResource(R.string.scan_requires_registration)
    "engine_not_embedded" -> stringResource(R.string.scan_engine_unavailable)
    "core_job_timeout" -> stringResource(R.string.scan_timeout)
    else -> stringResource(R.string.scan_failed)
}
