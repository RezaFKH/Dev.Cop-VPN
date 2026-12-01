package com.devcop.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devcop.app.data.MasqueKey
import com.devcop.app.ui.theme.getStrings

@Composable
fun KeyGeneratorScreen(
    currentKey: MasqueKey,
    isGenerating: Boolean,
    errorMessage: String?,
    language: String,
    onGenerateKey: () -> Unit
) {
    val strings = getStrings(language)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.VpnKey, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = strings.keyGen,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = strings.aboutSubDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (!errorMessage.isNullOrBlank()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("card_key_details"),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(text = strings.publicKey, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = currentKey.publicKey.ifBlank { strings.notEnrolledHint },
                        onValueChange = {},
                        readOnly = true,
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth().testTag("input_public_key")
                    )

                    Text(text = strings.privateKey, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = currentKey.privateKey.ifBlank { "-" },
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_private_key")
                    )

                    if (currentKey.ipv4.isNotBlank() || currentKey.ipv6.isNotBlank()) {
                        Text(text = strings.assignedIp, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = listOf(currentKey.ipv4, currentKey.ipv6).filter { it.isNotBlank() }.joinToString(" / "),
                            onValueChange = {},
                            readOnly = true,
                            modifier = Modifier.fillMaxWidth().testTag("input_assigned_ip")
                        )
                    }

                    Text(text = strings.defaultEndpoint, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = currentKey.endpoint,
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth().testTag("input_endpoint")
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Button(
                        onClick = onGenerateKey,
                        enabled = !isGenerating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_generate_key")
                    ) {
                        if (isGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.generatingKey)
                        } else {
                            Text(strings.generateKey)
                        }
                    }
                }
            }
        }
    }
}
