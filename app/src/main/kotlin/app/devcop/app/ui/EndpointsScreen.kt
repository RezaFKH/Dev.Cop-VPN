package app.devcop.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import app.devcop.app.R
import app.devcop.app.engine.EngineFactory
import app.devcop.app.tunnel.TunnelController

private val DEFAULT_CANDIDATES = listOf(
    "162.159.198.1",
    "162.159.198.2",
    "162.159.192.1",
    "162.159.193.1",
    "162.159.195.1",
    "162.159.197.1",
    "188.114.96.1",
    "188.114.97.1",
)

@Composable
fun EndpointsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val results by TunnelController.scanResults.collectAsState()
    var candidatesText by remember { mutableStateOf(DEFAULT_CANDIDATES.joinToString(", ")) }
    var inputError by remember { mutableStateOf<String?>(null) }
    val engineAvailable = EngineFactory.isAvailable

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
            Text(stringResource(R.string.scan_title), style = MaterialTheme.typography.headlineSmall)
        }

        Text(
            stringResource(R.string.scan_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
        )

        androidx.compose.material3.OutlinedTextField(
            value = candidatesText,
            onValueChange = { candidatesText = it },
            label = { Text(stringResource(R.string.scan_candidates)) },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )

        if (!engineAvailable) {
            Text(
                stringResource(R.string.scan_engine_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        inputError?.let { error ->
            val message = when (error) {
                "scan_no_candidates" -> stringResource(R.string.scan_no_candidates)
                "scan_too_many_candidates" -> stringResource(R.string.scan_too_many_candidates)
                else -> stringResource(R.string.scan_invalid_candidate)
            }
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Button(
            onClick = {
                val candidates = runCatching { EndpointInput.parse(candidatesText) }
                    .onFailure { inputError = it.message ?: "scan_invalid_candidate" }
                    .getOrNull()
                if (candidates != null) {
                    inputError = null
                    TunnelController.scanEndpoints(context, candidates)
                }
            },
            enabled = engineAvailable,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.scan_start))
        }

        HorizontalDivider()

        val current = results
        if (current != null) {
            val best = current.filter { it.reachable }.minByOrNull { it.rttMs ?: Double.MAX_VALUE }
            if (best != null) {
                Text(
                    stringResource(R.string.scan_best, best.endpoint),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            current.forEach { result ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (result.reachable) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                        },
                    ),
                ) {
                    Text(
                        text = if (result.reachable) {
                            stringResource(R.string.scan_result_ok, result.endpoint, result.rttMs ?: 0.0)
                        } else {
                            stringResource(R.string.scan_result_fail, result.endpoint, result.error ?: "?")
                        },
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
    }
}
