package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.UserPrivate
import com.example.ui.theme.AquaTeal

/**
 * Profile editor dialog for updating display name, @username, bio, and photo URI.
 * Identity is anchored exclusively to Google Account + unique Together Number (no mobile numbers).
 */
@Composable
fun ProfileRegistrationDialog(
    initialProfile: UserPrivate?,
    isDismissible: Boolean = true,
    onSave: (
        displayName: String,
        username: String,
        statusText: String,
        photoUri: String?
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var displayName by remember(initialProfile) {
        mutableStateOf(initialProfile?.displayName?.ifBlank { "Together User" } ?: "Together User")
    }
    var username by remember(initialProfile) {
        mutableStateOf(initialProfile?.username.orEmpty())
    }
    var statusText by remember(initialProfile) {
        mutableStateOf(initialProfile?.statusText?.ifBlank { "Experiencing Together" } ?: "Experiencing Together")
    }
    var photoUri by remember(initialProfile) {
        mutableStateOf(initialProfile?.photoUri)
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) photoUri = uri.toString()
    }

    AlertDialog(
        onDismissRequest = { if (isDismissible) onDismiss() },
        title = {
            Text(if (initialProfile == null) "Create Profile" else "Edit Profile & Identity")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (initialProfile != null) {
                    Text(
                        text = "Together Number: #${initialProfile.togetherNumber} (${initialProfile.togetherNumberCategory})\nGoogle Account: ${initialProfile.email.ifBlank { "Linked" }}",
                        style = MaterialTheme.typography.labelMedium,
                        color = AquaTeal
                    )
                }

                OutlinedButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Image, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (photoUri != null) "Change Profile Photo (Selected)" else "Choose Profile Photo")
                }

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it.take(48) },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_display_name_input")
                )

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '_' }.take(24) },
                    label = { Text("Username") },
                    prefix = { Text("@") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_username_input")
                )

                OutlinedTextField(
                    value = statusText,
                    onValueChange = { statusText = it.take(140) },
                    label = { Text("Bio / Status") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_status_input")
                )

                if (!errorMsg.isNullOrBlank()) {
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (displayName.trim().length < 2) {
                        errorMsg = "Display name must be at least 2 characters."
                        return@Button
                    }
                    if (username.length < 3) {
                        errorMsg = "Username must be at least 3 characters."
                        return@Button
                    }
                    onSave(
                        displayName.trim(),
                        username,
                        statusText.trim(),
                        photoUri
                    )
                },
                modifier = Modifier.testTag("save_profile_button")
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Save")
            }
        },
        dismissButton = {
            if (isDismissible) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
