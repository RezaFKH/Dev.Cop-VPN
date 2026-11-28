package app.devcop.app.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import app.devcop.app.R
import app.devcop.app.data.Prefs
import app.devcop.app.engine.EngineFactory
import app.devcop.app.tunnel.TunnelController
import app.devcop.app.tunnel.TunnelState
import app.devcop.app.tunnel.TunnelStats

@Composable
fun HomeScreen(onMenu: () -> Unit) {
    val context = LocalContext.current
    val state by TunnelController.state.collectAsState()
    val stats by TunnelController.stats.collectAsState()
    val engineAvailable = EngineFactory.isAvailable

    var hasIdentity by remember { mutableStateOf(TunnelController.isRegistered(context)) }
    var tosChecked by remember { mutableStateOf(Prefs.get(context).tosAccepted) }
    var registerError by remember { mutableStateOf<String?>(null) }
    var registering by remember { mutableStateOf(false) }

    val vpnConsent = remember { VpnService.prepare(context) }
    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            TunnelController.connect(context)
        }
    }

    val launchConnect: () -> Unit = {
        if (vpnConsent == null) {
            TunnelController.connect(context)
        } else {
            consentLauncher.launch(vpnConsent)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ---- top row: name + actions
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
            IconButton(onClick = onMenu) {
                Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.open_menu))
            }
        }

        // ---- status card
        StatusCard(state = state, stats = stats)

        // ---- identity / connect actions
        if (!hasIdentity) {
            RegisterCard(
                engineAvailable = engineAvailable,
                engineDiagnostic = EngineFactory.availabilityDiagnostic,
                tosChecked = tosChecked,
                onTosChanged = { checked ->
                    tosChecked = checked
                    Prefs.get(context).tosAccepted = checked
                },
                registering = registering || state is TunnelState.Registering,
                registerError = registerError,
                onRegister = {
                    registering = true
                    registerError = null
                    TunnelController.register(context) { result ->
                        registering = false
                        result.onSuccess {
                            hasIdentity = true
                        }.onFailure {
                            registerError = it.message ?: "registration_failed"
                        }
                    }
                },
            )
        } else {
            val busy = state is TunnelState.Disconnecting || state is TunnelState.Registering
            val connected = state is TunnelState.Connected
            val failClosed = (state as? TunnelState.Error)?.canDisconnect == true
            val showDisconnect = connected || failClosed ||
                state is TunnelState.Connecting || state is TunnelState.Reconnecting
            Button(
                onClick = {
                    when {
                        showDisconnect -> TunnelController.disconnect(context)
                        !EngineFactory.isAvailable -> TunnelController.connect(context)
                        else -> launchConnect()
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (showDisconnect) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.primary,
                ),
            ) {
                if (state is TunnelState.Connecting || state is TunnelState.Disconnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp).padding(end = 8.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text(stringResource(if (showDisconnect) R.string.action_disconnect else R.string.action_connect))
            }

            if (state is TunnelState.Error) {
                val message = when ((state as TunnelState.Error).message) {
                    "engine_not_embedded" -> stringResource(R.string.err_engine_not_embedded)
                    "not_registered" -> stringResource(R.string.err_not_registered)
                    "tun_establish_failed" -> stringResource(R.string.err_tun_establish_failed)
                    "vpn_revoked" -> stringResource(R.string.err_vpn_revoked)
                    "engine_start_failed", "engine_disconnected" -> stringResource(R.string.err_engine_failed_closed)
                    else -> stringResource(R.string.err_generic, (state as TunnelState.Error).message)
                }
                Text(text = message, color = MaterialTheme.colorScheme.error)
            }
        }

        val engineVersion = remember { EngineFactory.create().version() }
        Text(
            text = engineVersion,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
        )
    }
}

@Composable
private fun StatusCard(state: TunnelState, stats: TunnelStats) {
    val (statusText, detail) = when (state) {
        TunnelState.Idle -> stringResource(R.string.state_idle) to null
        TunnelState.Registering -> stringResource(R.string.state_registering) to null
        is TunnelState.Connecting -> stringResource(R.string.state_connecting) to
            stringResource(R.string.connected_to, state.endpoint)
        is TunnelState.Connected -> stringResource(R.string.state_connected) to
            stringResource(R.string.connected_to, state.endpoint)
        is TunnelState.Reconnecting -> stringResource(R.string.state_reconnecting) to state.reason
        TunnelState.Disconnecting -> stringResource(R.string.state_disconnecting) to null
        is TunnelState.Error -> stringResource(R.string.err_generic, state.message) to null
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = statusText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (detail != null) {
                Text(text = detail, style = MaterialTheme.typography.bodyMedium)
            }
            if (state is TunnelState.Connected) {
                Text(
                    text = stringResource(
                        R.string.stats_up_down,
                        formatBytes(stats.bytesUp),
                        formatBytes(stats.bytesDown),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                )
            }
        }
    }
}

@Composable
private fun RegisterCard(
    engineAvailable: Boolean,
    engineDiagnostic: String?,
    tosChecked: Boolean,
    onTosChanged: (Boolean) -> Unit,
    registering: Boolean,
    registerError: String?,
    onRegister: () -> Unit,
) {
    val context = LocalContext.current
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.register_card_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.register_card_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            )
            if (!engineAvailable) {
                Text(
                    stringResource(R.string.err_engine_not_embedded),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(R.string.scan_engine_diagnostic, engineDiagnostic ?: "unknown"),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = tosChecked, onCheckedChange = onTosChanged)
                Text(
                    stringResource(R.string.tos_accept),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.width(260.dp),
                )
            }
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://www.cloudflare.com/application/terms/"),
                        ),
                    )
                },
            ) {
                Text(stringResource(R.string.tos_view))
            }
            Button(
                onClick = onRegister,
                enabled = engineAvailable && tosChecked && !registering,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (registering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp).padding(end = 8.dp),
                        strokeWidth = 2.dp,
                    )
                }
                Text(stringResource(R.string.action_register))
            }
            if (registerError != null) {
                Text(
                    text = stringResource(R.string.err_generic, registerError),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    do {
        value /= 1024.0
        unit += 1
    } while (value >= 1024.0 && unit < units.lastIndex)
    return String.format("%.1f %s", value, units[unit])
}
