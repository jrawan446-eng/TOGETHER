package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AuthRepository
import com.example.data.TotpEnrollmentData
import com.example.data.local.LocalAccountEntity
import com.example.data.local.LoginActivityEntity
import com.example.data.local.RecoveryCodeEntity
import com.example.data.local.UserSessionEntity
import com.example.ui.components.GlassCard
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AquaTeal
import com.example.ui.theme.CoralRose
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.EmeraldLive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TwoFactorSecuritySection(
    account: LocalAccountEntity,
    authRepository: AuthRepository,
    recoveryCodes: List<RecoveryCodeEntity>,
    activeSessions: List<UserSessionEntity>,
    loginActivity: List<LoginActivityEntity>,
    onStatusMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    var enrollment by remember { mutableStateOf<TotpEnrollmentData?>(null) }
    var enrollmentVerifyCode by remember { mutableStateOf("") }
    var enrollmentError by remember { mutableStateOf<String?>(null) }

    var newlyGeneratedCodes by remember { mutableStateOf<List<String>?>(null) }
    var showDisableDialog by remember { mutableStateOf(false) }
    var showRegenerateDialog by remember { mutableStateOf(false) }

    val unusedCount = recoveryCodes.count { !it.used }
    val dateFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }

    // Newly generated recovery codes one-time modal
    if (newlyGeneratedCodes != null) {
        val codes = newlyGeneratedCodes!!
        AlertDialog(
            onDismissRequest = { newlyGeneratedCodes = null },
            title = { Text("Save Your Backup Recovery Codes") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Each code works once if you lose access to Google Authenticator. They are hashed securely and will NOT be shown again.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AmberGold
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            codes.chunked(2).forEach { pair ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    pair.forEach { code ->
                                        Text(
                                            text = code,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(codes.joinToString("\n")))
                            onStatusMessage("Copied ${codes.size} backup recovery codes.")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy All Codes")
                    }
                }
            },
            confirmButton = {
                Button(onClick = { newlyGeneratedCodes = null }) {
                    Text("I Saved Them")
                }
            }
        )
    }

    // Identity-verified Disable 2FA dialog
    if (showDisableDialog) {
        SensitiveActionVerificationDialog(
            title = "Disable Two-Step Verification",
            description = "Confirm your password and a Google Authenticator code (or unused backup code) to turn off 2FA.",
            confirmLabel = "Disable 2FA",
            isDestructive = true,
            onDismiss = { showDisableDialog = false },
            onConfirm = { pass, totp, onErr ->
                scope.launch {
                    authRepository.disableTwoFactor(account.uid, pass, totp)
                        .onSuccess {
                            showDisableDialog = false
                            onStatusMessage("Two-Step Verification disabled.")
                        }
                        .onFailure { onErr(it.localizedMessage ?: "Verification failed.") }
                }
            }
        )
    }

    // Identity-verified Regenerate Recovery Codes dialog
    if (showRegenerateDialog) {
        SensitiveActionVerificationDialog(
            title = "Regenerate Backup Codes",
            description = "Old unused recovery codes will stop working immediately. Verify your identity first.",
            confirmLabel = "Regenerate",
            isDestructive = false,
            onDismiss = { showRegenerateDialog = false },
            onConfirm = { pass, totp, onErr ->
                scope.launch {
                    authRepository.regenerateRecoveryCodes(account.uid, pass, totp)
                        .onSuccess { fresh ->
                            showRegenerateDialog = false
                            newlyGeneratedCodes = fresh
                            onStatusMessage("Generated ${fresh.size} new backup recovery codes.")
                        }
                        .onFailure { onErr(it.localizedMessage ?: "Verification failed.") }
                }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // 1. Two-Step Verification (TOTP Google Authenticator)
        GlassCard(accentBorder = if (account.totpEnabled) EmeraldLive else ElectricIndigo.copy(alpha = 0.55f)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    imageVector = if (account.totpEnabled) Icons.Default.VerifiedUser else Icons.Default.Security,
                    contentDescription = null,
                    tint = if (account.totpEnabled) EmeraldLive else ElectricIndigo
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Two-Step Verification (2FA)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = if (account.totpEnabled) "ACTIVE • Protects Gmail, Username & Together Number logins" else "OPTIONAL • Disabled",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (account.totpEnabled) EmeraldLive else AmberGold
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (account.totpEnabled) {
                Text(
                    text = "Unused backup recovery codes: $unusedCount",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (unusedCount <= 2) AmberGold else AquaTeal
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showRegenerateDialog = true },
                        modifier = Modifier.weight(1f).testTag("security_regen_codes_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New Codes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Button(
                        onClick = { showDisableDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = CoralRose, contentColor = Color.White),
                        modifier = Modifier.weight(1f).testTag("security_disable_2fa_button")
                    ) {
                        Text("Disable 2FA", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else if (enrollment == null) {
                Text(
                    text = "Connect Google Authenticator (standard TOTP) and receive 8 one-time backup recovery codes. Secret is sealed inside Android Keystore.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        scope.launch {
                            authRepository.beginTotpEnrollment(account.uid)
                                .onSuccess {
                                    enrollment = it
                                    enrollmentVerifyCode = ""
                                    enrollmentError = null
                                }
                                .onFailure { onStatusMessage(it.localizedMessage ?: "Failed to start 2FA setup.") }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("security_enable_2fa_button")
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Connect Google Authenticator")
                }
            } else {
                val enroll = enrollment!!
                val qrBmp = remember(enroll.otpAuthUri) { generateQrBitmap(enroll.otpAuthUri, 420) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1. Scan QR code in Google Authenticator", style = MaterialTheme.typography.labelLarge, color = AquaTeal)
                    if (qrBmp != null) {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Image(
                                bitmap = qrBmp.asImageBitmap(),
                                contentDescription = "Google Authenticator setup QR code",
                                modifier = Modifier.size(190.dp).padding(10.dp)
                            )
                        }
                    }
                    Text("Or enter manual setup key:", style = MaterialTheme.typography.labelMedium)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = enroll.formattedSecret,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                clipboard.setText(AnnotatedString(enroll.secretBase32))
                                onStatusMessage("Copied manual TOTP setup key.")
                            }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy setup key", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Text("2. Enter the 6-digit code to activate:", style = MaterialTheme.typography.labelLarge, color = AquaTeal)
                    OutlinedTextField(
                        value = enrollmentVerifyCode,
                        onValueChange = { enrollmentVerifyCode = it.filter(Char::isDigit).take(6) },
                        label = { Text("Verification Code") },
                        placeholder = { Text("123456") },
                        leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("security_2fa_setup_code_input")
                    )
                    if (!enrollmentError.isNullOrBlank()) {
                        Text(enrollmentError.orEmpty(), color = CoralRose, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                enrollment = null
                                enrollmentVerifyCode = ""
                                enrollmentError = null
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Cancel") }
                        Button(
                            enabled = enrollmentVerifyCode.length == 6,
                            onClick = {
                                scope.launch {
                                    authRepository.confirmEnableTotp(account.uid, enroll.secretBase32, enrollmentVerifyCode)
                                        .onSuccess { res ->
                                            enrollment = null
                                            enrollmentVerifyCode = ""
                                            enrollmentError = null
                                            newlyGeneratedCodes = res.plainRecoveryCodes
                                            onStatusMessage("Two-Step Verification enabled!")
                                        }
                                        .onFailure { enrollmentError = it.localizedMessage ?: "Invalid code." }
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("security_confirm_enable_2fa_button")
                        ) { Text("Verify & Enable") }
                    }
                }
            }
        }

        // 2. Trusted Devices & Active Sessions
        GlassCard {
            val currentSession = activeSessions.firstOrNull { it.isCurrentDevice }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Devices, contentDescription = null, tint = AquaTeal)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Active Sessions & Trusted Devices (${activeSessions.size})", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (activeSessions.isEmpty()) {
                Text("No active sessions recorded.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                activeSessions.forEach { session ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = session.deviceName + if (session.isCurrentDevice) " (This Device)" else "",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (session.isCurrentDevice) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${session.loginMethod.replace('_', ' ')} • ${dateFmt.format(Date(session.lastActiveMs))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Trusted", style = MaterialTheme.typography.labelSmall)
                            Switch(
                                checked = session.trusted,
                                onCheckedChange = { trusted ->
                                    scope.launch {
                                        authRepository.setSessionTrusted(account.uid, session.sessionId, trusted)
                                    }
                                }
                            )
                        }
                        if (!session.isCurrentDevice) {
                            IconButton(onClick = {
                                scope.launch {
                                    authRepository.revokeSession(account.uid, session.sessionId)
                                    onStatusMessage("Session revoked.")
                                }
                            }) {
                                Icon(Icons.Default.Logout, contentDescription = "Revoke session", tint = CoralRose)
                            }
                        }
                    }
                    HorizontalDivider(alpha = 0.2f)
                }
                if (currentSession != null && activeSessions.size > 1) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                authRepository.logoutOtherDevices(account.uid, currentSession.sessionId)
                                onStatusMessage("Logged out of all other devices.")
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("security_logout_others_button")
                    ) {
                        Icon(Icons.Default.Logout, contentDescription = null, tint = CoralRose, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Log Out of Other Devices", color = CoralRose)
                    }
                }
            }
        }

        // 3. Recent Login Activity
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.History, contentDescription = null, tint = ElectricIndigo)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Recent Login Activity", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
            if (loginActivity.isEmpty()) {
                Text("No login activity recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                loginActivity.take(15).forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.detail.ifBlank { entry.method },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (entry.success) MaterialTheme.colorScheme.onSurface else CoralRose
                            )
                            Text(
                                text = "${entry.deviceName} • ${dateFmt.format(Date(entry.createdAtMs))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = if (entry.success) "OK" else "BLOCKED",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (entry.success) EmeraldLive else CoralRose
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SensitiveActionVerificationDialog(
    title: String,
    description: String,
    confirmLabel: String,
    isDestructive: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (password: String, totpOrRecovery: String, onError: (String) -> Unit) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var totpOrRecovery by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(description, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(64) },
                    label = { Text("Account Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = totpOrRecovery,
                    onValueChange = { totpOrRecovery = it.uppercase(Locale.US).take(12) },
                    label = { Text("Authenticator or Backup Code") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg.orEmpty(), color = CoralRose, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = password.length >= 6 && totpOrRecovery.length >= 6,
                colors = if (isDestructive) ButtonDefaults.buttonColors(containerColor = CoralRose, contentColor = Color.White) else ButtonDefaults.buttonColors(),
                onClick = {
                    errorMsg = null
                    onConfirm(password, totpOrRecovery) { errorMsg = it }
                }
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun HorizontalDivider(alpha: Float) {
    androidx.compose.material3.HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = alpha)
    )
}
