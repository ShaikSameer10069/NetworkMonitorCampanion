package com.networkmonitor.companion

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * "Change Firebase configuration" dialog. Lets the person point the app at a
 * different Firebase Realtime Database at runtime without rebuilding /
 * swapping google-services.json. Pre-filled with whatever is active now (a
 * saved override, or the built-in project's values). For a public-read
 * database the Database URL is the field that actually matters; API key and
 * App ID are required to construct a valid Firebase configuration.
 */
@Composable
fun FirebaseConfigDialog(
    current: FirebaseConfig,
    onDismiss: () -> Unit,
    onSave: (FirebaseConfig) -> Unit,
    onReset: () -> Unit
) {
    var databaseUrl by rememberSaveable { mutableStateOf(current.databaseUrl) }
    var projectId by rememberSaveable { mutableStateOf(current.projectId) }
    var apiKey by rememberSaveable { mutableStateOf(current.apiKey) }
    var appId by rememberSaveable { mutableStateOf(current.appId) }

    val canSave = databaseUrl.isNotBlank() && apiKey.isNotBlank() && appId.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Firebase configuration") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Point the app at a different Realtime Database. " +
                        "The Database URL is what matters most; API key and App ID " +
                        "are needed to build a valid config.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))

                OutlinedTextField(
                    value = databaseUrl,
                    onValueChange = { databaseUrl = it },
                    label = { Text("Database URL") },
                    placeholder = { Text("https://your-db.firebaseio.com") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = projectId,
                    onValueChange = { projectId = it },
                    label = { Text("Project ID") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API key") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = appId,
                    onValueChange = { appId = it },
                    label = { Text("App ID") },
                    placeholder = { Text("1:1234567890:android:abc123") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        FirebaseConfig(
                            apiKey = apiKey.trim(),
                            appId = appId.trim(),
                            projectId = projectId.trim(),
                            databaseUrl = databaseUrl.trim()
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onReset) { Text("Reset to built-in") }
        }
    )
}
