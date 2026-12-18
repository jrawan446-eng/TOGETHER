package com.example.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import com.example.core.CountryCodes
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import com.example.data.local.AccountDao
import com.example.data.local.AppSettingsEntity
import com.example.data.local.LocalAccountEntity
import com.example.data.local.SettingsDao
import kotlinx.coroutines.CancellationException
import java.util.UUID

private const val TAG = "AuthManager"

enum class TogetherAuthMode(val label: String) {
    TESTING("P2P Zero-OTP Identity"),
    PRODUCTION("P2P Encrypted Identity")
}

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun normalizeUsernameInput(raw: String): String =
    raw.trim().removePrefix("@").lowercase().filter { it.isLetterOrDigit() || it == '_' }

fun validateRegistrationInputs(
    displayName: String,
    username: String,
    countryCode: String,
    phoneNumber: String,
    password: String
): String? {
    if (displayName.trim().length < 2) return "Enter a display name (at least 2 characters)."
    val cleanUser = normalizeUsernameInput(username)
    if (cleanUser.length < 3) return "Username must be at least 3 letters, digits, or underscores."
    val e164 = CountryCodes.toE164(countryCode, phoneNumber)
    val digits = CountryCodes.normalizeDigits(phoneNumber)
    if (digits.length < 7 || e164.isBlank()) return "Enter a valid phone number with country code."
    if (password.length < 6) return "Password must be at least 6 characters."
    return null
}

class AuthRepository(
    private val context: Context,
    private val accountDao: AccountDao,
    private val settingsDao: SettingsDao
) {
    suspend fun restoreActiveSessionUid(): String? {
        val settings = settingsDao.getSettings()
        val settingsUid = settings?.activeUserId?.takeIf { it.isNotBlank() }
        val keystoreUid = KeystoreCryptoManager.readEncryptedSessionUid(context)
        val candidate = keystoreUid ?: settingsUid ?: return null
        val account = accountDao.getAccount(candidate)
        return if (account != null && account.activeSession) {
            if (settings == null || settings.activeUserId != account.uid) {
                settingsDao.upsert((settings ?: AppSettingsEntity()).copy(activeUserId = account.uid))
            }
            account.uid
        } else {
            null
        }
    }

    suspend fun registerAccount(
        displayName: String,
        username: String,
        countryCode: String,
        phoneNumber: String,
        password: String,
        bio: String,
        photoUri: String?,
        authMode: TogetherAuthMode = TogetherAuthMode.TESTING
    ): Result<LocalAccountEntity> {
        val validationError = validateRegistrationInputs(displayName, username, countryCode, phoneNumber, password)
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }
        return try {
            val cleanUser = normalizeUsernameInput(username)
            val e164 = CountryCodes.toE164(countryCode, phoneNumber)
            val digits = CountryCodes.normalizeDigits(phoneNumber)
            val existingByUser = accountDao.getByUsername(cleanUser)
            if (existingByUser != null) {
                return Result.failure(IllegalStateException("Username @$cleanUser is already registered on this device. Switch to Login tab."))
            }
            val existingByPhone = accountDao.getByPhone(e164)
            if (existingByPhone != null) {
                return Result.failure(IllegalStateException("Phone $e164 is already registered on this device. Switch to Login tab."))
            }

            val uid = KeystoreCryptoManager.deriveGlobalUserId(e164)
            val salt = KeystoreCryptoManager.generateSaltBase64()
            val passwordHash = KeystoreCryptoManager.hashPassword(password, salt)
            val keyPair = KeystoreCryptoManager.generateEcdhKeyPair()
            val encryptedPrivateKey = KeystoreCryptoManager.sealWithKeystore(keyPair.privateKeyBase64)
            val now = System.currentTimeMillis()
            val palette = listOf("#6366F1", "#14B8A6", "#F43F5E", "#F59E0B", "#8B5CF6", "#10B981")
            val avatarColor = palette[(uid.hashCode() and 0x7FFFFFFF) % palette.size]

            val account = LocalAccountEntity(
                uid = uid,
                username = cleanUser,
                usernameLower = cleanUser,
                displayName = displayName.trim().take(48),
                countryCode = countryCode,
                phoneNumber = digits,
                e164Phone = e164,
                phoneHash = CryptoManager.sha256Hex(e164),
                bio = bio.trim().ifBlank { "Experiencing Together" }.take(140),
                avatarColorHex = avatarColor,
                photoUri = photoUri,
                passwordHash = passwordHash,
                passwordSalt = salt,
                ecdhPublicKey = keyPair.publicKeyBase64,
                ecdhPrivateKeyEnc = encryptedPrivateKey,
                onlineStatus = true,
                discoverableByPhone = true,
                authMode = authMode.name,
                activeSession = true,
                createdAtMs = now,
                updatedAtMs = now
            )
            accountDao.upsert(account)
            val currentSettings = settingsDao.getSettings() ?: AppSettingsEntity()
            settingsDao.upsert(currentSettings.copy(activeUserId = uid, authMode = authMode.name))
            KeystoreCryptoManager.saveEncryptedSession(context, uid, UUID.randomUUID().toString())
            Result.success(account)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Registration failed", e)
            Result.failure(e)
        }
    }

    suspend fun loginWithUsernameOrPhone(
        identifier: String,
        countryCode: String,
        password: String,
        usePhoneMode: Boolean,
        authMode: TogetherAuthMode = TogetherAuthMode.TESTING
    ): Result<LocalAccountEntity> {
        if (identifier.isBlank()) {
            return Result.failure(IllegalArgumentException(if (usePhoneMode) "Enter your phone number." else "Enter your @username."))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }
        return try {
            val account = if (usePhoneMode) {
                val e164 = CountryCodes.toE164(countryCode, identifier)
                accountDao.getByPhone(e164)
            } else {
                accountDao.getByUsername(normalizeUsernameInput(identifier))
            }

            if (account == null) {
                return Result.failure(
                    IllegalStateException(
                        "No local account found for this ${if (usePhoneMode) "phone number" else "@username"} on this phone. Tap Create Account to register."
                    )
                )
            }

            if (!KeystoreCryptoManager.verifyPassword(password, account.passwordSalt, account.passwordHash)) {
                return Result.failure(IllegalArgumentException("Incorrect password. Please try again."))
            }

            val updated = account.copy(
                activeSession = true,
                onlineStatus = true,
                authMode = authMode.name,
                updatedAtMs = System.currentTimeMillis()
            )
            accountDao.upsert(updated)
            val currentSettings = settingsDao.getSettings() ?: AppSettingsEntity()
            settingsDao.upsert(currentSettings.copy(activeUserId = updated.uid, authMode = authMode.name))
            KeystoreCryptoManager.saveEncryptedSession(context, updated.uid, UUID.randomUUID().toString())
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Login failed", e)
            Result.failure(e)
        }
    }

    suspend fun quickSwitchSavedAccount(uid: String): Result<LocalAccountEntity> {
        return try {
            val account = accountDao.getAccount(uid)
                ?: return Result.failure(IllegalStateException("Account not found"))
            val updated = account.copy(activeSession = true, onlineStatus = true, updatedAtMs = System.currentTimeMillis())
            accountDao.upsert(updated)
            val currentSettings = settingsDao.getSettings() ?: AppSettingsEntity()
            settingsDao.upsert(currentSettings.copy(activeUserId = updated.uid))
            KeystoreCryptoManager.saveEncryptedSession(context, updated.uid, UUID.randomUUID().toString())
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun logout(uid: String) {
        val account = accountDao.getAccount(uid)
        if (account != null) {
            accountDao.upsert(account.copy(activeSession = false, onlineStatus = false))
        }
        val currentSettings = settingsDao.getSettings() ?: AppSettingsEntity()
        settingsDao.upsert(currentSettings.copy(activeUserId = null))
        KeystoreCryptoManager.clearEncryptedSession(context)
    }
}
