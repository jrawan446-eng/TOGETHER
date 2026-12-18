package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.CountryCodes
import com.example.model.UserPrivate
import com.example.ui.components.CountryCodePickerDialog

/**
 * Zero-OTP profile editor dialog for updating local display name, @username,
 * phone number + country code, bio, profile photo URI, and phone discoverability.
 */
@Composable
fun ProfileRegistrationDialog(
    initialProfile: UserPrivate?,
    isDismissible: Boolean = true,
    onSave: (
        displayName: String,
        username: String,
        countryCode: String,
        phoneNumber: String,
        statusText: String,
        discoverableByPhone: Boolean,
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
    var countryCode by remember(initialProfile) {
        mutableStateOf(initialProfile?.countryCode?.ifBlank { "+92" } ?: "+92")
    }
    var countryFlag by remember(initialProfile) {
        val matched = CountryCodes.all.firstOrNull { it.dialCode == (initialProfile?.countryCode ?: "+92") }
        mutableStateOf(matched?.flag ?: "🇵🇰")
    }
    var phoneNumber by remember(initialProfile) {
        mutableStateOf(initialProfile?.phoneNumber.orEmpty())
    }
    var statusText by remember(initialProfile) {
        mutableStateOf(initialProfile?.statusText?.ifBlank { "Experiencing Together" } ?: "Experiencing Together")
    }
    var discoverableByPhone by remember(initialProfile) {
        mutableStateOf(initialProfile?.discoverableByPhone ?: true)
    }
    var photoUri by remember(initialProfile) {
        mutableStateOf(initialProfile?.photoUri)
    }
    var showCountryPicker by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) photoUri = uri.toString()
    }

    if (showCountryPicker) {
        CountryCodePickerDialog(
            onSelect = { selected ->
                countryCode = selected.dialCode
                countryFlag = selected.flag
                showCountryPicker = false
            },
            onDismiss = { showCountryPicker = false }
        )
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
                Text(
                    text = "Profile data stays stored locally on your device. Only your @username, SHA-256 phone hash, and E2EE public key are shared for P2P discovery.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { showCountryPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(56.dp)
                            .testTag("country_code_picker_button")
                    ) {
                        Text("$countryFlag $countryCode")
                        Icon(Icons.Default.ArrowDropDown, contentDescription = "Select country")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedTextField(
                        value = phoneNumber,
                        onValueChange = { phoneNumber = it.filter { ch -> ch.isDigit() }.take(15) },
                        label = { Text("Phone Number") },
                        leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("profile_phone_input")
                    )
                }

                OutlinedTextField(
                    value = statusText,
                    onValueChange = { statusText = it.take(140) },
                    label = { Text("Bio / Status") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_status_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Discoverable by Phone", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Hashed via SHA-256; raw number never uploaded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = discoverableByPhone,
                        onCheckedChange = { discoverableByPhone = it }
                    )
                }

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
                    val digits = CountryCodes.normalizeDigits(phoneNumber)
                    if (displayName.trim().length < 2) {
                        errorMsg = "Display name must be at least 2 characters."
                        return@Button
                    }
                    if (username.length < 3) {
                        errorMsg = "Username must be at least 3 characters."
                        return@Button
                    }
                    if (digits.length < 7) {
                        errorMsg = "Enter a valid phone number (at least 7 digits)."
                        return@Button
                    }
                    onSave(
                        displayName.trim(),
                        username,
                        countryCode,
                        digits,
                        statusText.trim(),
                        discoverableByPhone,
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
