package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.EmeraldLive

@Composable
fun ProfileRegistrationDialog(
    initialProfile: UserPrivate?,
    googleDisplayName: String,
    isDismissible: Boolean,
    onSave: (
        displayName: String,
        username: String,
        countryCode: String,
        phoneNumber: String,
        phoneVerified: Boolean,
        statusText: String,
        discoverableByPhone: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    var displayName by remember(initialProfile) {
        mutableStateOf(initialProfile?.displayName?.ifBlank { googleDisplayName } ?: googleDisplayName.ifBlank { "Together User" })
    }
    var username by remember(initialProfile) {
        mutableStateOf(initialProfile?.username.orEmpty())
    }
    var countryCode by remember(initialProfile) {
        mutableStateOf(initialProfile?.countryCode?.ifBlank { "+1" } ?: "+1")
    }
    var countryFlag by remember(initialProfile) {
        val matched = CountryCodes.all.firstOrNull { it.dialCode == (initialProfile?.countryCode ?: "+1") }
        mutableStateOf(matched?.flag ?: "🇺🇸")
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
    var showCountryPicker by remember { mutableStateOf(false) }
    var otpStepActive by remember { mutableStateOf(false) }
    var otpInput by remember { mutableStateOf("") }
    var generatedCode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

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
            Text(
                if (initialProfile == null) "Complete Global Profile" else "Edit Profile & Phone"
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Register your international phone number and @username so contacts worldwide can find and connect with you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_display_name_input")
                )

                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '_' } },
                    label = { Text("Username (e.g. alex_studio)") },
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
                        label = { Text("Mobile Number") },
                        leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("profile_phone_input")
                    )
                }

                if (otpStepActive) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = AquaTeal.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Verification Check (Demo OTP: $generatedCode — configure SMS provider in Firebase Auth for live carrier SMS)",
                                style = MaterialTheme.typography.bodySmall,
                                color = AquaTeal
                            )
                            OutlinedTextField(
                                value = otpInput,
                                onValueChange = { otpInput = it.filter { ch -> ch.isDigit() }.take(6) },
                                label = { Text("Enter 6-digit code") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("profile_otp_input")
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = statusText,
                    onValueChange = { statusText = it.take(140) },
                    label = { Text("Personal Status") },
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
                            "Stored as a SHA-256 hash; raw number stays private.",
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
                    if (displayName.isBlank()) {
                        errorMsg = "Display name is required."
                        return@Button
                    }
                    if (username.length < 3) {
                        errorMsg = "Username must be at least 3 characters."
                        return@Button
                    }
                    if (digits.length < 7) {
                        errorMsg = "Enter a valid international phone number (at least 7 digits)."
                        return@Button
                    }
                    if (!otpStepActive && initialProfile?.e164Phone != CountryCodes.toE164(countryCode, digits)) {
                        generatedCode = (100000..999999).random().toString()
                        otpStepActive = true
                        errorMsg = null
                        return@Button
                    }
                    if (otpStepActive && otpInput != generatedCode) {
                        errorMsg = "Please enter the 6-digit verification code shown above."
                        return@Button
                    }
                    onSave(
                        displayName,
                        username,
                        countryCode,
                        digits,
                        true,
                        statusText,
                        discoverableByPhone
                    )
                },
                modifier = Modifier.testTag("save_profile_button")
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (otpStepActive) "Verify & Save" else "Continue")
            }
        },
        dismissButton = {
            if (isDismissible) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
