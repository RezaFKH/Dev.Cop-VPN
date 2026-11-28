package app.devcop.app.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.unit.dp
import app.devcop.app.R
import app.devcop.app.data.Prefs
import app.devcop.app.engine.EngineFactory
import app.devcop.app.tunnel.TunnelController
import app.devcop.app.tunnel.TunnelState

/** MASQUE key acquisition uses the same native Aether registration path as PattNG's --register masque. */
@Composable
fun KeysScreen(onBack: () -> Unit, onMenu: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }
    val tunnelState by TunnelController.state.collectAsState()
    var registered by remember { mutableStateOf(TunnelController.isRegistered(context)) }
    var tosChecked by remember { mutableStateOf(prefs.tosAccepted) }
    var error by remember { mutableStateOf<String?>(null) }
    var registering by remember { mutableStateOf(false) }
    val engineAvailable = EngineFactory.isAvailable
    val isBusy = registering || tunnelState is TunnelState.Registering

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
                stringResource(R.string.keys_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onMenu) {
                Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.open_menu))
            }
        }

        Text(stringResource(R.string.keys_body), style = MaterialTheme.typography.bodyMedium)

        if (registered) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.keys_ready_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.keys_ready_body), style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            if (!engineAvailable) {
                Text(
                    stringResource(R.string.scan_engine_unavailable),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(
                        R.string.scan_engine_diagnostic,
                        EngineFactory.availabilityDiagnostic ?: "unknown",
                    ),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = tosChecked,
                    onCheckedChange = {
                        tosChecked = it
                        prefs.tosAccepted = it
                    },
                )
                Text(
                    stringResource(R.string.tos_accept),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
            }
            TextButton(
                onClick = {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.cloudflare.com/application/terms/")),
                    )
                },
            ) {
                Text(stringResource(R.string.tos_view))
            }
            Button(
                onClick = {
                    registering = true
                    error = null
                    TunnelController.register(context) { result ->
                        registering = false
                        result.onSuccess { registered = true }
                            .onFailure { error = it.message ?: "registration_failed" }
                    }
                },
                enabled = engineAvailable && tosChecked && !isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isBusy) CircularProgressIndicator()
                else Text(stringResource(R.string.keys_get_button))
            }
            if (error != null) {
                Text(
                    stringResource(R.string.err_generic, error!!),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
