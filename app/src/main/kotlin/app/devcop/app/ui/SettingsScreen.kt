package app.devcop.app.ui

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import app.devcop.app.R
import app.devcop.app.data.Prefs
import app.devcop.app.engine.EngineFactory
import app.devcop.app.tunnel.TunnelController

@Composable
fun SettingsScreen(onBack: () -> Unit, onMenu: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs.get(context) }

    var deviceName by remember { mutableStateOf(prefs.deviceName) }
    var endpointOverride by remember { mutableStateOf(prefs.endpointOverride) }
    var language by remember { mutableStateOf(prefs.language) }
    var showResetDialog by remember { mutableStateOf(false) }
    var endpointError by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                )
            }
            Text(
                stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onMenu) {
                Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.open_menu))
            }
        }

        Text(stringResource(R.string.language_label), style = MaterialTheme.typography.titleMedium)
        AppLanguage.values().forEach { option ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                RadioButton(
                    selected = language == option,
                    onClick = {
                        language = option
                        prefs.language = option
                        LocaleHelper.apply(context, option)
                        (context as? Activity)?.recreate()
                    },
                )
                Text(
                    when (option) {
                        AppLanguage.SYSTEM -> stringResource(R.string.language_system)
                        AppLanguage.EN -> stringResource(R.string.language_en)
                        AppLanguage.FA -> stringResource(R.string.language_fa)
                    },
                )
            }
        }

        HorizontalDivider()

        OutlinedTextField(
            value = deviceName,
            onValueChange = { deviceName = it },
            label = { Text(stringResource(R.string.device_name_label)) },
            placeholder = { Text(stringResource(R.string.device_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = endpointOverride,
            onValueChange = {
                endpointOverride = it
                endpointError = false
                saved = false
            },
            label = { Text(stringResource(R.string.endpoint_override_label)) },
            placeholder = { Text(stringResource(R.string.endpoint_override_hint)) },
            supportingText = { Text(stringResource(R.string.endpoint_override_helper)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (endpointError) {
            Text(
                stringResource(R.string.endpoint_override_invalid),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (saved) {
            Text(stringResource(R.string.settings_saved), color = MaterialTheme.colorScheme.primary)
        }

        Button(
            onClick = {
                val normalizedEndpoint = if (endpointOverride.isBlank()) {
                    ""
                } else {
                    runCatching { EndpointInput.parse(endpointOverride).single() }.getOrNull()
                }
                if (normalizedEndpoint == null) {
                    endpointError = true
                    saved = false
                } else {
                    prefs.deviceName = deviceName
                    prefs.endpointOverride = normalizedEndpoint
                    endpointOverride = normalizedEndpoint
                    endpointError = false
                    saved = true
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.action_save))
        }

        HorizontalDivider()

        Text(
            stringResource(if (EngineFactory.isAvailable) R.string.engine_available_line else R.string.engine_unavailable_line),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )

        Button(
            onClick = { showResetDialog = true },
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.reset_identity))
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(stringResource(R.string.reset_identity)) },
            text = { Text(stringResource(R.string.reset_identity_body)) },
            confirmButton = {
                TextButton(onClick = {
                    TunnelController.resetIdentity(context)
                    showResetDialog = false
                }) {
                    Text(stringResource(R.string.reset_identity_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.reset_identity_cancel))
                }
            },
        )
    }
}
