package com.devcop.app.ui.dialogs

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
fun AddUserDialog(
    onDismiss: () -> Unit,
    onAddUser: (name: String, email: String, traffic: Double, expiry: String, protocol: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var trafficLimit by remember { mutableStateOf("100.0") }
    var expiryDate by remember { mutableStateOf("2027-01-01") }
    var protocol by remember { mutableStateOf("VLESS Reality") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add New Proxy User") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Full Name") },
                    modifier = Modifier.fillMaxWidth().testTag("input_user_name")
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email Address") },
                    modifier = Modifier.fillMaxWidth().testTag("input_user_email")
                )
                OutlinedTextField(
                    value = trafficLimit,
                    onValueChange = { trafficLimit = it },
                    label = { Text("Traffic Limit (GB)") },
                    modifier = Modifier.fillMaxWidth().testTag("input_user_traffic")
                )
                OutlinedTextField(
                    value = expiryDate,
                    onValueChange = { expiryDate = it },
                    label = { Text("Expiry Date (YYYY-MM-DD)") },
                    modifier = Modifier.fillMaxWidth().testTag("input_user_expiry")
                )
                OutlinedTextField(
                    value = protocol,
                    onValueChange = { protocol = it },
                    label = { Text("Protocol (VLESS Reality / Trojan)") },
                    modifier = Modifier.fillMaxWidth().testTag("input_user_protocol")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank() && email.isNotBlank()) {
                        val limit = trafficLimit.toDoubleOrNull() ?: 100.0
                        onAddUser(name, email, limit, expiryDate, protocol)
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("confirm_add_user_btn")
            ) {
                Text("Add User")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("cancel_add_user_btn")
            ) {
                Text("Cancel")
            }
        }
    )
}
