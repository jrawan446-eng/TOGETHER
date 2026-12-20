package com.example.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.core.CryptoManager
import com.example.core.KeystoreCryptoManager
import com.example.core.TogetherNumberCategory
import com.example.core.TogetherNumberEngine
import com.example.core.TotpAndSecurityManager
import com.example.data.local.AccountDao
import com.example.data.local.AppSettingsEntity
import com.example.data.local.LocalAccountEntity
import com.example.data.local.LoginActivityEntity
import com.example.data.local.NumberMarketplaceDao
import com.example.data.local.NumberOrderEntity
import com.example.data.local.RecoveryCodeEntity
import com.example.data.local.SecurityDao
import com.example.data.local.SettingsDao
import com.example.data.local.UserSessionEntity
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

private const val TAG = "AuthManager"

enum class TogetherAuthMode(val label: String) {
    GOOGLE_AUTH("Google Auth + Together Number"),
    TESTING("Local Security Verification")
}

enum class LoginMethod(val label: String) {
    GMAIL("Gmail ID"),
    USERNAME("Username"),
    TOGETHER_NUMBER("Together Number")
}

data class GoogleAuthIdentity(
    val googleSub: String,
    val email: String,
    val displayName: String,
    val photoUri: String? = null,
    val firebaseUid: String? = null
)

data class PendingTwoFactorChallenge(
    val accountUid: String,
    val displayName: String,
    val emailMasked: String,
    val togetherNumber: String,
    val loginMethod: LoginMethod,
    val challengeIssuedAtMs: Long = System.currentTimeMillis()
)

sealed interface LoginOutcome {
    data class Success(val account: LocalAccountEntity, val session: UserSessionEntity) : LoginOutcome
    data class RequiresTwoFactor(val challenge: PendingTwoFactorChallenge) : LoginOutcome
    data class Failure(val message: String, val lockedUntilMs: Long = 0L) : LoginOutcome
}

data class TotpEnrollmentData(
    val secretBase32: String,
    val formattedSecret: String,
    val otpAuthUri: String
)

data class TwoFactorActivationResult(
    val account: LocalAccountEntity,
    val plainRecoveryCodes: List<String>
)

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun normalizeUsernameInput(raw: String): String =
    raw.trim().removePrefix("@").lowercase(Locale.US).filter { it.isLetterOrDigit() || it == '_' }

fun normalizeEmailInput(raw: String): String =
    raw.trim().lowercase(Locale.US)

fun isValidEmailAddress(raw: String): Boolean {
    val clean = normalizeEmailInput(raw)
    if (clean.length < 6 || clean.length > 160) return false
    val at = clean.indexOf('@')
    if (at <= 0 || at != clean.lastIndexOf('@')) return false
    val domain = clean.substring(at + 1)
    return domain.contains('.') && !domain.startsWith('.') && !domain.endsWith('.') && !clean.contains(' ')
}

fun maskEmailForDisplay(email: String): String {
    val parts = email.split("@")
    if (parts.size != 2) return email
    val local = parts[0]
    val shown = if (local.length <= 2) local.take(1) else local.take(2)
    return "$shown***@${parts[1]}"
}

/**
 * Interactive Google Sign-In powered by Jetpack Credential Manager + Firebase Auth.
 * Uses `R.string.default_web_client_id` generated from `app/google-services.json`.
 */
object GoogleCredentialSignInHelper {

    private fun readSigningSha1(context: Context): String {
        return runCatching {
            val pm = context.packageManager
            val pkg = context.packageName
            val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo
                val sig = if (signingInfo?.hasMultipleSigners() == true) {
                    signingInfo.apkContentsSigners.firstOrNull()
                } else {
                    signingInfo?.signingCertificateHistory?.firstOrNull()
                }
                sig?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            } ?: return@runCatching "unavailable"

            MessageDigest.getInstance("SHA-1")
                .digest(certBytes)
                .joinToString(":") { "%02X".format(it) }
        }.getOrDefault("unavailable")
    }

    private fun looksLikeSystemRejection(rawMessage: String): Boolean {
        val m = rawMessage.lowercase(Locale.US)
        return m.contains("reauth") ||
            m.contains("16") ||
            m.contains("10") ||
            m.contains("developer") ||
            m.contains("failed") ||
            m.contains("error") ||
            m.contains("config") ||
            m.contains("matching") ||
            m.contains("token") ||
            m.contains("service")
    }

    private suspend fun exchangeCredentialResponse(
        responseCredential: androidx.credentials.Credential,
        expectedEmail: String?
    ): Result<GoogleAuthIdentity> {
        if (responseCredential !is CustomCredential ||
            responseCredential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            return Result.failure(IllegalStateException("Unexpected credential type returned by Google Sign-In."))
        }

        val googleCred = GoogleIdTokenCredential.createFrom(responseCredential.data)
        val idToken = googleCred.idToken
        val email = normalizeEmailInput(googleCred.id)
        if (!expectedEmail.isNullOrBlank() && email != normalizeEmailInput(expectedEmail)) {
            return Result.failure(
                IllegalArgumentException(
                    "Selected Google account ($email) does not match ${normalizeEmailInput(expectedEmail)}."
                )
            )
        }

        // Exchange ID token with Firebase Authentication so backend UID & security rules match 1:1.
        val firebaseResult = runCatching {
            val authCred = GoogleAuthProvider.getCredential(idToken, null)
            Firebase.auth.signInWithCredential(authCred).await()
        }
        val firebaseUser = firebaseResult.getOrNull()?.user
        if (firebaseResult.isFailure || firebaseUser == null || firebaseUser.uid.isBlank()) {
            val ex = firebaseResult.exceptionOrNull()
            if (ex is CancellationException) throw ex
            Log.e(TAG, "Firebase Google credential exchange failed", ex)
            val code = (ex as? FirebaseAuthException)?.errorCode.orEmpty()
            val msg = ex?.localizedMessage.orEmpty()
            if (msg.contains("API key not valid", ignoreCase = true)) {
                return Result.failure(
                    IllegalStateException(
                        "Firebase rejected the Android API key for Google Sign-In. Check app/google-services.json and API key restrictions in Google Cloud Console."
                    )
                )
            }
            if (code == "ERROR_OPERATION_NOT_ALLOWED") {
                return Result.failure(
                    IllegalStateException(
                        "Google Sign-In provider is disabled in Firebase Console. Enable it under Authentication → Sign-in method."
                    )
                )
            }
            val detail = if (code.isNotBlank()) "[$code] $msg" else msg.ifBlank { "Firebase Google authentication failed." }
            return Result.failure(IllegalStateException(detail))
        }

        val display = googleCred.displayName?.trim().orEmpty()
            .ifBlank { firebaseUser.displayName?.trim().orEmpty() }
            .ifBlank { email.substringBefore('@').replaceFirstChar(Char::uppercase) }

        return Result.success(
            GoogleAuthIdentity(
                googleSub = firebaseUser.uid,
                email = email,
                displayName = display,
                photoUri = googleCred.profilePictureUri?.toString() ?: firebaseUser.photoUrl?.toString(),
                firebaseUid = firebaseUser.uid
            )
        )
    }

    suspend fun signInWithGoogle(
        context: Context,
        expectedEmail: String? = null
    ): Result<GoogleAuthIdentity> {
        val activity = context.findActivity()
            ?: return Result.failure(IllegalStateException("Unable to open Google account picker from this context."))
        val webClientId = runCatching { context.getString(R.string.default_web_client_id) }.getOrNull().orEmpty()
        if (webClientId.isBlank()) {
            return Result.failure(
                IllegalStateException("Google Sign-In is missing default_web_client_id from google-services.json.")
            )
        }
        if (webClientId.contains("placeholder", ignoreCase = true) || webClientId.startsWith("000000000000")) {
            return Result.failure(
                IllegalStateException(
                    "This APK was built with a placeholder google-services.json (no real OAuth client). Replace app/google-services.json and rebuild."
                )
            )
        }

        val credentialManager = CredentialManager.create(activity)
        val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
        val primaryRequest = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val response = credentialManager.getCredential(activity, primaryRequest)
            exchangeCredentialResponse(response.credential, expectedEmail)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            val rawMsg = e.message.orEmpty().trim()
            Log.w(TAG, "GetSignInWithGoogleOption cancelled (type=${e.type}, msg=$rawMsg)", e)

            // Retry once with GetGoogleIdOption in a separate single-option request if Play Services rejected the first flow.
            if (looksLikeSystemRejection(rawMsg)) {
                try {
                    val googleIdOption = GetGoogleIdOption.Builder()
                        .setFilterByAuthorizedAccounts(false)
                        .setServerClientId(webClientId)
                        .setAutoSelectEnabled(false)
                        .build()
                    val fallbackRequest = GetCredentialRequest.Builder()
                        .addCredentialOption(googleIdOption)
                        .build()
                    val fallbackResponse = credentialManager.getCredential(activity, fallbackRequest)
                    return exchangeCredentialResponse(fallbackResponse.credential, expectedEmail)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (fe: Exception) {
                    Log.w(TAG, "GetGoogleIdOption fallback also failed: ${fe.message}", fe)
                }
            }

            val sha1 = readSigningSha1(context)
            val detail = if (rawMsg.isNotBlank()) " ($rawMsg)" else ""
            Result.failure(
                IllegalStateException(
                    "Google Sign-In was cancelled$detail. Check that Google Sign-In is enabled in Firebase Console, this account is listed under OAuth Consent Screen test users (if in Testing mode), and SHA-1 matches:\n$sha1"
                )
            )
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google account available on device", e)
            Result.failure(
                IllegalStateException("No Google account found on this device. Add a Google account in Android Settings and try again.")
            )
        } catch (e: GoogleIdTokenParsingException) {
            Log.e(TAG, "Invalid Google ID token", e)
            Result.failure(IllegalStateException("Could not verify Google account token. Please try signing in again."))
        } catch (e: GetCredentialException) {
            val sha1 = readSigningSha1(context)
            Log.e(TAG, "Credential Manager error (type=${e.type})", e)
            Result.failure(
                IllegalStateException(
                    "${e.localizedMessage ?: "Google Sign-In failed."}\nAPK SHA-1: $sha1"
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected Google Sign-In error", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Google Sign-In failed."))
        }
    }

    suspend fun signOutFirebase() {
        withContext(NonCancellable) {
            runCatching { Firebase.auth.signOut() }
        }
    }
}

class AuthRepository(
    private val context: Context,
    private val accountDao: AccountDao,
    private val settingsDao: SettingsDao,
    private val securityDao: SecurityDao,
    private val marketplaceDao: NumberMarketplaceDao? = null
) {
    suspend fun restoreActiveSessionUid(): String? {
        val settings = settingsDao.getSettings()
        val settingsUid = settings?.activeUserId?.takeIf { it.isNotBlank() }
        val keystoreUid = KeystoreCryptoManager.readEncryptedSessionUid(context)
        val candidate = keystoreUid ?: settingsUid ?: return null
        val account = accountDao.getAccount(candidate)
        return if (account != null && account.activeSession && account.togetherNumber.isNotBlank()) {
            if (settings == null || settings.activeUserId != account.uid) {
                settingsDao.upsert((settings ?: AppSettingsEntity()).copy(activeUserId = account.uid))
            }
            account.uid
        } else {
            null
        }
    }

    fun observeRecoveryCodes(accountUid: String): Flow<List<RecoveryCodeEntity>> =
        securityDao.observeRecoveryCodes(accountUid)

    fun observeActiveSessions(accountUid: String): Flow<List<UserSessionEntity>> =
        securityDao.observeActiveSessions(accountUid)

    fun observeLoginActivity(accountUid: String): Flow<List<LoginActivityEntity>> =
        securityDao.observeLoginActivity(accountUid)

    suspend fun findAccountByGoogle(googleIdentity: GoogleAuthIdentity): LocalAccountEntity? {
        val bySub = if (googleIdentity.googleSub.isNotBlank()) {
            accountDao.getByGoogleSub(googleIdentity.googleSub)
        } else null
        return bySub ?: accountDao.getByEmail(normalizeEmailInput(googleIdentity.email))
    }

    suspend fun isUsernameAvailable(rawUsername: String): Boolean {
        val clean = normalizeUsernameInput(rawUsername)
        if (clean.length < 3) return false
        return accountDao.getByUsername(clean) == null
    }

    suspend fun isTogetherNumberAvailable(rawNumber: String): Boolean {
        val clean = TogetherNumberEngine.normalizeDigits(rawNumber)
        if (!TogetherNumberEngine.isValidTenDigitNumber(clean)) return false
        if (accountDao.getByTogetherNumber(clean) != null) return false
        val listing = marketplaceDao?.getListing(clean)
        return listing == null || listing.status == "AVAILABLE"
    }

    suspend fun checkNumberAvailability(rawNumber: String, countryIso: String = "PK"): NumberAvailabilityResult? {
        val dao = marketplaceDao ?: return null
        return TogetherNumberRepository(accountDao, dao, context).checkLiveAvailability(rawNumber, countryIso)
    }

    suspend fun refreshNumberCatalog(countryIso: String = "PK") {
        val dao = marketplaceDao ?: return
        val repo = TogetherNumberRepository(accountDao, dao, context)
        repo.ensureCountryCatalog(countryIso)
        repo.refreshRemoteCatalogStatuses(countryIso)
    }

    /**
     * Completes registration for a Google-authenticated user with a mandatory unique Together Number
     * (Free Normal OR Paid Premium Silver/Gold/Platinum/Diamond) plus username & password so all
     * three login options (Gmail ID, Username, Together Number) access the SAME account.
     */
    suspend fun completeGoogleRegistration(
        googleIdentity: GoogleAuthIdentity,
        displayName: String,
        username: String,
        password: String,
        selectedTogetherNumber: String,
        selectedCategory: TogetherNumberCategory,
        premiumPriceUsd: Double = 0.0,
        bio: String = "Experiencing Together",
        selectedCountryIso: String = "PK"
    ): Result<LocalAccountEntity> {
        val cleanEmail = normalizeEmailInput(googleIdentity.email)
        if (!isValidEmailAddress(cleanEmail)) {
            return Result.failure(IllegalArgumentException("A verified Google email address is required to register."))
        }
        val cleanName = displayName.trim().ifBlank { googleIdentity.displayName.trim() }
        if (cleanName.length < 2) {
            return Result.failure(IllegalArgumentException("Display name must be at least 2 characters."))
        }
        val cleanUser = normalizeUsernameInput(username)
        if (cleanUser.length < 3) {
            return Result.failure(IllegalArgumentException("Username must be at least 3 letters, digits, or underscores."))
        }
        if (password.length < 6) {
            return Result.failure(IllegalArgumentException("Password must be at least 6 characters."))
        }
        val cleanNumber = TogetherNumberEngine.normalizeDigits(selectedTogetherNumber)
        if (!TogetherNumberEngine.isValidTenDigitNumber(cleanNumber)) {
            return Result.failure(IllegalArgumentException("Selecting a valid 10-digit Together Number is mandatory to complete registration."))
        }

        return try {
            if (accountDao.getByEmail(cleanEmail) != null ||
                (googleIdentity.googleSub.isNotBlank() && accountDao.getByGoogleSub(googleIdentity.googleSub) != null)
            ) {
                return Result.failure(IllegalStateException("This Gmail account is already registered. Use 'Continue with Gmail ID' to log in."))
            }
            if (accountDao.getByUsername(cleanUser) != null) {
                return Result.failure(IllegalStateException("Username @$cleanUser is already taken. Choose another."))
            }
            val country = com.example.core.CountryCodes.findByIso(selectedCountryIso) ?: com.example.core.CountryCodes.defaultCountry
            val qualifiedId = com.example.core.CountryCodes.buildRegistryKey(country.iso, cleanNumber)
            val qualifiedDisplay = com.example.core.CountryCodes.formatQualified(country.iso, country.dialCode, cleanNumber)
            if (accountDao.getByQualifiedTogetherNumber(qualifiedId) != null) {
                return Result.failure(IllegalStateException("Together Number $qualifiedDisplay is already assigned. Choose another."))
            }

            // Use Firebase UID when available so Firestore ownership rules match 1:1.
            val uid = googleIdentity.firebaseUid?.takeIf { it.isNotBlank() }
                ?: ("tg_" + CryptoManager.sha256Hex("TOGETHER_GOOGLE_V2:$cleanEmail").take(16))

            val salt = KeystoreCryptoManager.generateSaltBase64()
            val passwordHash = KeystoreCryptoManager.hashPassword(password, salt)
            val keyPair = KeystoreCryptoManager.generateEcdhKeyPair()
            val encryptedPrivateKey = KeystoreCryptoManager.sealWithKeystore(keyPair.privateKeyBase64)
            val now = System.currentTimeMillis()
            val resolvedCategory = TogetherNumberEngine.classify(cleanNumber, forcePremiumTier = false).category
            val existingListing = marketplaceDao?.getListingByQualifiedId(qualifiedId)
            val targetStatus = if (resolvedCategory == TogetherNumberCategory.FREE) "SOLD" else "RESERVED"
            if (existingListing != null) {
                if (existingListing.status != "AVAILABLE") {
                    return Result.failure(IllegalStateException("Together Number $qualifiedDisplay is no longer available (${existingListing.status}). Choose another."))
                }
                val claimedRows = marketplaceDao!!.claimIfAvailable(
                    qualifiedId = qualifiedId,
                    newStatus = targetStatus,
                    ownerUid = uid,
                    assignmentType = if (resolvedCategory == TogetherNumberCategory.FREE) "FREE_CLAIM" else "PURCHASE",
                    paymentVerified = resolvedCategory == TogetherNumberCategory.FREE,
                    nowMs = now
                )
                if (claimedRows != 1) {
                    return Result.failure(IllegalStateException("Together Number $qualifiedDisplay was just claimed by another user. Choose another."))
                }
            }

            val palette = listOf("#6366F1", "#14B8A6", "#F43F5E", "#F59E0B", "#8B5CF6", "#10B981")
            val avatarColor = palette[(uid.hashCode() and 0x7FFFFFFF) % palette.size]

            val account = LocalAccountEntity(
                uid = uid,
                username = cleanUser,
                usernameLower = cleanUser,
                displayName = cleanName.take(48),
                email = cleanEmail,
                emailLower = cleanEmail,
                googleSub = googleIdentity.googleSub,
                countryCode = country.dialCode,
                phoneNumber = "",
                e164Phone = "",
                phoneHash = "",
                bio = bio.trim().ifBlank { "Experiencing Together" }.take(140),
                avatarColorHex = avatarColor,
                photoUri = googleIdentity.photoUri,
                passwordHash = passwordHash,
                passwordSalt = salt,
                ecdhPublicKey = keyPair.publicKeyBase64,
                ecdhPrivateKeyEnc = encryptedPrivateKey,
                onlineStatus = true,
                discoverableByPhone = false,
                authMode = TogetherAuthMode.GOOGLE_AUTH.name,
                activeSession = true,
                togetherNumber = cleanNumber,
                togetherNumberCategory = resolvedCategory.name,
                togetherCountryIso = country.iso,
                togetherCountryDialCode = country.dialCode,
                togetherQualifiedNumber = qualifiedId,
                isAdmin = false,
                totpEnabled = false,
                totpSecretEnc = "",
                lastUsedTotpCounter = -1L,
                createdAtMs = now,
                updatedAtMs = now
            )
            try {
                accountDao.upsert(account)
            } catch (upsertError: Exception) {
                // Roll back the reservation if persisting the account fails
                if (existingListing != null) {
                    marketplaceDao?.syncRemoteStatus(qualifiedId, "AVAILABLE", "", existingListing.priceUsd, existingListing.pricePkr, System.currentTimeMillis())
                }
                throw upsertError
            }

            // If user selected a Paid Premium number during registration, record a PENDING_VERIFICATION
            // Play Billing order instead of faking payment approval.
            if (resolvedCategory != TogetherNumberCategory.FREE && marketplaceDao != null) {
                val cfg = marketplaceDao.getPricing(resolvedCategory.name)
                val resolvedPrice = cfg?.priceUsd
                    ?: premiumPriceUsd.takeIf { it > 0.0 }
                    ?: resolvedCategory.defaultPriceUsd
                val resolvedPkr = cfg?.pricePkr?.takeIf { it > 0L } ?: resolvedCategory.defaultPricePkr
                val order = NumberOrderEntity(
                    orderId = "ord_" + UUID.randomUUID().toString().replace("-", "").take(14),
                    qualifiedId = qualifiedId,
                    number = cleanNumber,
                    countryIso = country.iso,
                    countryDialCode = country.dialCode,
                    category = resolvedCategory.name,
                    priceUsd = resolvedPrice,
                    pricePkr = resolvedPkr,
                    buyerUid = uid,
                    buyerUsername = cleanUser,
                    status = "PENDING_VERIFICATION",
                    paymentMethod = "GOOGLE_PLAY_BILLING",
                    verificationNote = "Selected at registration • ${TogetherNumberEngine.formatPkr(resolvedPkr)} • Awaiting backend payment verification",
                    createdAtMs = now,
                    updatedAtMs = now
                )
                marketplaceDao.upsertOrder(order)
            }

            createActiveSessionAndLog(account, LoginMethod.GMAIL, trusted = true, detail = "Account registered with Together Number $qualifiedDisplay")
            Result.success(account)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Registration failed", e)
            Result.failure(e)
        }
    }

    /**
     * Option 1: Continue with Gmail ID (authenticated via Google Sign-In + Firebase Auth).
     * Safely links an existing legacy account when its registered email matches the verified Google
     * account — preserving all existing chats, contacts, and Together Number without data loss.
     * Checks 2FA if enabled — returns [LoginOutcome.RequiresTwoFactor] before issuing a session.
     */
    suspend fun authenticateWithGmail(googleIdentity: GoogleAuthIdentity): LoginOutcome {
        val now = System.currentTimeMillis()
        val existing = findAccountByGoogle(googleIdentity)
            ?: return LoginOutcome.Failure("No TOGETHER account is linked to ${googleIdentity.email}. Switch to Create Account to register.")

        if (existing.lockedUntilMs > now) {
            return LoginOutcome.Failure(
                "Account temporarily locked after repeated failed attempts. Try again in ${TotpAndSecurityManager.formatLockoutRemaining(existing.lockedUntilMs, now)}.",
                lockedUntilMs = existing.lockedUntilMs
            )
        }
        val needsLink = (googleIdentity.googleSub.isNotBlank() && existing.googleSub != googleIdentity.googleSub) ||
            existing.authMode != TogetherAuthMode.GOOGLE_AUTH.name ||
            (!googleIdentity.photoUri.isNullOrBlank() && existing.photoUri != googleIdentity.photoUri)
        val account = if (needsLink) {
            val linked = existing.copy(
                googleSub = googleIdentity.googleSub.ifBlank { existing.googleSub },
                photoUri = googleIdentity.photoUri ?: existing.photoUri,
                authMode = TogetherAuthMode.GOOGLE_AUTH.name,
                updatedAtMs = now
            )
            accountDao.upsert(linked)
            logActivity(linked.uid, LoginMethod.GMAIL.name, true, "Linked verified Google/Firebase identity")
            linked
        } else {
            existing
        }
        return finishPrimaryAuth(account, LoginMethod.GMAIL)
    }

    /**
     * Option 2: Login with TOGETHER Username + Password.
     */
    suspend fun authenticateWithUsername(username: String, password: String): LoginOutcome {
        val cleanUser = normalizeUsernameInput(username)
        if (cleanUser.length < 3) {
            return LoginOutcome.Failure("Enter your registered TOGETHER username.")
        }
        if (password.length < 6) {
            return LoginOutcome.Failure("Password must be at least 6 characters.")
        }
        val account = accountDao.getByUsername(cleanUser)
            ?: return LoginOutcome.Failure("No account found with username @$cleanUser.")

        return verifyPasswordAndContinue(account, password, LoginMethod.USERNAME)
    }

    /**
     * Option 3: Login with 10-digit Together Number + Password.
     */
    suspend fun authenticateWithTogetherNumber(togetherNumber: String, password: String): LoginOutcome {
        val cleanNumber = TogetherNumberEngine.normalizeDigits(togetherNumber)
        if (!TogetherNumberEngine.isValidTenDigitNumber(cleanNumber)) {
            return LoginOutcome.Failure("Enter a valid 10-digit Together Number.")
        }
        if (password.length < 6) {
            return LoginOutcome.Failure("Password must be at least 6 characters.")
        }
        val account = accountDao.getByTogetherNumber(cleanNumber)
            ?: return LoginOutcome.Failure("No account found for Together Number $cleanNumber.")

        return verifyPasswordAndContinue(account, password, LoginMethod.TOGETHER_NUMBER)
    }

    private suspend fun verifyPasswordAndContinue(
        account: LocalAccountEntity,
        password: String,
        method: LoginMethod
    ): LoginOutcome {
        val now = System.currentTimeMillis()
        if (account.lockedUntilMs > now) {
            return LoginOutcome.Failure(
                "Too many failed attempts. Try again in ${TotpAndSecurityManager.formatLockoutRemaining(account.lockedUntilMs, now)}.",
                lockedUntilMs = account.lockedUntilMs
            )
        }

        if (!KeystoreCryptoManager.verifyPassword(password, account.passwordSalt, account.passwordHash)) {
            val attempts = account.failedLoginAttempts + 1
            val lockUntil = TotpAndSecurityManager.computeLockoutUntilMs(attempts, now)
            accountDao.upsert(
                account.copy(
                    failedLoginAttempts = attempts,
                    lockedUntilMs = lockUntil,
                    updatedAtMs = now
                )
            )
            logActivity(account.uid, method.name, false, "Incorrect password (attempt $attempts)")
            return if (lockUntil > now) {
                LoginOutcome.Failure(
                    "Too many failed attempts. Account locked for ${TotpAndSecurityManager.formatLockoutRemaining(lockUntil, now)}.",
                    lockedUntilMs = lockUntil
                )
            } else {
                val left = (TotpAndSecurityManager.MAX_FAILED_ATTEMPTS - attempts).coerceAtLeast(1)
                LoginOutcome.Failure("Incorrect password. $left attempt${if (left == 1) "" else "s"} left before temporary lockout.")
            }
        }

        return finishPrimaryAuth(account, method)
    }

    private suspend fun finishPrimaryAuth(
        account: LocalAccountEntity,
        method: LoginMethod
    ): LoginOutcome {
        val now = System.currentTimeMillis()
        val cleared = account.copy(
            failedLoginAttempts = 0,
            lockedUntilMs = 0L,
            updatedAtMs = now
        )
        accountDao.upsert(cleared)

        if (cleared.totpEnabled && cleared.totpSecretEnc.isNotBlank()) {
            logActivity(cleared.uid, method.name, true, "Primary credentials verified • Awaiting 2FA")
            return LoginOutcome.RequiresTwoFactor(
                PendingTwoFactorChallenge(
                    accountUid = cleared.uid,
                    displayName = cleared.displayName,
                    emailMasked = maskEmailForDisplay(cleared.email),
                    togetherNumber = cleared.togetherNumber,
                    loginMethod = method,
                    challengeIssuedAtMs = now
                )
            )
        }

        val session = createActiveSessionAndLog(
            cleared,
            method,
            trusted = true,
            detail = "Signed in via ${method.label}"
        )
        return LoginOutcome.Success(cleared.copy(activeSession = true, onlineStatus = true), session)
    }

    /**
     * Completes second-step verification for all three login methods.
     * Supports Google Authenticator (6-digit TOTP with replay prevention) OR unused one-time backup recovery code.
     */
    suspend fun verifyTwoFactorLogin(
        challenge: PendingTwoFactorChallenge,
        codeOrRecovery: String,
        useRecoveryCode: Boolean,
        trustDevice: Boolean
    ): LoginOutcome {
        val now = System.currentTimeMillis()
        // Reject stale 2FA challenges after 5 minutes
        if (now - challenge.challengeIssuedAtMs > 300_000L) {
            return LoginOutcome.Failure("Verification session expired. Please sign in again.")
        }
        val account = accountDao.getAccount(challenge.accountUid)
            ?: return LoginOutcome.Failure("Account not found.")

        if (account.twoFactorLockedUntilMs > now) {
            return LoginOutcome.Failure(
                "2FA locked after repeated failed attempts. Try again in ${TotpAndSecurityManager.formatLockoutRemaining(account.twoFactorLockedUntilMs, now)}.",
                lockedUntilMs = account.twoFactorLockedUntilMs
            )
        }

        if (useRecoveryCode) {
            val unused = securityDao.getUnusedRecoveryCodes(account.uid)
            val matched = unused.firstOrNull {
                TotpAndSecurityManager.verifyRecoveryCode(codeOrRecovery, it.salt, it.codeHash)
            }
            if (matched == null) {
                return recordTwoFactorFailure(account, "2FA_RECOVERY", "Invalid or already used backup recovery code.")
            }
            securityDao.markRecoveryCodeUsed(matched.id, now)
            val cleared = account.copy(failedTwoFactorAttempts = 0, twoFactorLockedUntilMs = 0L, updatedAtMs = now)
            accountDao.upsert(cleared)
            val session = createActiveSessionAndLog(
                cleared,
                challenge.loginMethod,
                trusted = trustDevice,
                detail = "Verified with one-time backup recovery code (via ${challenge.loginMethod.label})"
            )
            logActivity(account.uid, "2FA_RECOVERY", true, "Backup recovery code consumed")
            return LoginOutcome.Success(cleared.copy(activeSession = true, onlineStatus = true), session)
        } else {
            val secret = KeystoreCryptoManager.unsealWithKeystore(account.totpSecretEnc)
            if (secret.isBlank()) {
                return LoginOutcome.Failure("Unable to decrypt 2FA secret on this device.")
            }
            val matchedCounter = TotpAndSecurityManager.verifyTotpCode(
                secretBase32 = secret,
                inputCode = codeOrRecovery,
                lastUsedCounter = account.lastUsedTotpCounter,
                epochMillis = now
            )
            if (matchedCounter == null) {
                return recordTwoFactorFailure(account, "2FA_TOTP", "Invalid, expired, or already used authenticator code.")
            }
            val cleared = account.copy(
                lastUsedTotpCounter = matchedCounter,
                failedTwoFactorAttempts = 0,
                twoFactorLockedUntilMs = 0L,
                updatedAtMs = now
            )
            accountDao.upsert(cleared)
            val session = createActiveSessionAndLog(
                cleared,
                challenge.loginMethod,
                trusted = trustDevice,
                detail = "Verified with Google Authenticator (via ${challenge.loginMethod.label})"
            )
            logActivity(account.uid, "2FA_TOTP", true, "Google Authenticator code verified")
            return LoginOutcome.Success(cleared.copy(activeSession = true, onlineStatus = true), session)
        }
    }

    private suspend fun recordTwoFactorFailure(
        account: LocalAccountEntity,
        methodTag: String,
        baseMessage: String
    ): LoginOutcome.Failure {
        val now = System.currentTimeMillis()
        val attempts = account.failedTwoFactorAttempts + 1
        val lockUntil = TotpAndSecurityManager.computeLockoutUntilMs(attempts, now)
        accountDao.upsert(
            account.copy(
                failedTwoFactorAttempts = attempts,
                twoFactorLockedUntilMs = lockUntil,
                updatedAtMs = now
            )
        )
        logActivity(account.uid, methodTag, false, "$baseMessage (attempt $attempts)")
        return if (lockUntil > now) {
            LoginOutcome.Failure(
                "Too many invalid 2FA codes. Locked for ${TotpAndSecurityManager.formatLockoutRemaining(lockUntil, now)}.",
                lockedUntilMs = lockUntil
            )
        } else {
            LoginOutcome.Failure(baseMessage)
        }
    }

    /**
     * Google-verified password reset (NO mobile number or SMS OTP involved).
     */
    suspend fun resetPasswordWithGoogleIdentity(
        googleIdentity: GoogleAuthIdentity,
        newPassword: String
    ): Result<LocalAccountEntity> {
        if (newPassword.length < 6) {
            return Result.failure(IllegalArgumentException("New password must be at least 6 characters."))
        }
        val account = findAccountByGoogle(googleIdentity)
            ?: return Result.failure(IllegalStateException("No account is linked to ${googleIdentity.email}."))
        val salt = KeystoreCryptoManager.generateSaltBase64()
        val hash = KeystoreCryptoManager.hashPassword(newPassword, salt)
        val updated = account.copy(
            passwordSalt = salt,
            passwordHash = hash,
            failedLoginAttempts = 0,
            lockedUntilMs = 0L,
            updatedAtMs = System.currentTimeMillis()
        )
        accountDao.upsert(updated)
        logActivity(updated.uid, "SECURITY_CHANGE", true, "Password reset via verified Google Account")
        return Result.success(updated)
    }

    // --- 2FA Enrollment & Sensitive Security Settings ---

    suspend fun beginTotpEnrollment(accountUid: String): Result<TotpEnrollmentData> {
        val account = accountDao.getAccount(accountUid)
            ?: return Result.failure(IllegalStateException("Account not found."))
        val secret = TotpAndSecurityManager.generateTotpSecretBase32()
        val label = account.togetherNumber.ifBlank { account.email.ifBlank { account.username } }
        val uri = TotpAndSecurityManager.buildOtpAuthUri(label, secret)
        return Result.success(
            TotpEnrollmentData(
                secretBase32 = secret,
                formattedSecret = TotpAndSecurityManager.formatSecretForDisplay(secret),
                otpAuthUri = uri
            )
        )
    }

    suspend fun confirmEnableTotp(
        accountUid: String,
        pendingSecretBase32: String,
        verificationCode: String
    ): Result<TwoFactorActivationResult> {
        val now = System.currentTimeMillis()
        val account = accountDao.getAccount(accountUid)
            ?: return Result.failure(IllegalStateException("Account not found."))
        val matchedStep = TotpAndSecurityManager.verifyTotpCode(
            secretBase32 = pendingSecretBase32,
            inputCode = verificationCode,
            lastUsedCounter = -1L,
            epochMillis = now
        ) ?: return Result.failure(IllegalArgumentException("Invalid 6-digit code. Check your Google Authenticator clock and try again."))

        val sealedSecret = KeystoreCryptoManager.sealWithKeystore(pendingSecretBase32)
        if (sealedSecret.isBlank()) {
            return Result.failure(IllegalStateException("Failed to encrypt TOTP secret with Android Keystore."))
        }

        val updated = account.copy(
            totpEnabled = true,
            totpSecretEnc = sealedSecret,
            lastUsedTotpCounter = matchedStep,
            twoFactorEnabledAtMs = now,
            failedTwoFactorAttempts = 0,
            twoFactorLockedUntilMs = 0L,
            updatedAtMs = now
        )
        accountDao.upsert(updated)
        val plainCodes = replaceRecoveryCodes(accountUid, now)
        logActivity(accountUid, "SECURITY_CHANGE", true, "Two-Step Verification (Google Authenticator) enabled")
        return Result.success(TwoFactorActivationResult(updated, plainCodes))
    }

    /**
     * Verifies the user's identity via current password OR active TOTP code (for sensitive security changes).
     */
    suspend fun verifyIdentityForSensitiveAction(
        accountUid: String,
        password: String,
        totpOrRecoveryCode: String = ""
    ): Result<LocalAccountEntity> {
        val now = System.currentTimeMillis()
        val account = accountDao.getAccount(accountUid)
            ?: return Result.failure(IllegalStateException("Account not found."))
        val passwordOk = password.isNotBlank() &&
            KeystoreCryptoManager.verifyPassword(password, account.passwordSalt, account.passwordHash)
        if (!passwordOk) {
            logActivity(accountUid, "SECURITY_CHANGE", false, "Sensitive action denied: incorrect password")
            return Result.failure(IllegalArgumentException("Incorrect account password."))
        }
        if (account.totpEnabled && totpOrRecoveryCode.isNotBlank()) {
            val secret = KeystoreCryptoManager.unsealWithKeystore(account.totpSecretEnc)
            val step = TotpAndSecurityManager.verifyTotpCode(secret, totpOrRecoveryCode, account.lastUsedTotpCounter, now)
            if (step != null) {
                val updated = account.copy(lastUsedTotpCounter = step, updatedAtMs = now)
                accountDao.upsert(updated)
                return Result.success(updated)
            }
            val unused = securityDao.getUnusedRecoveryCodes(accountUid)
            val matchedRec = unused.firstOrNull { TotpAndSecurityManager.verifyRecoveryCode(totpOrRecoveryCode, it.salt, it.codeHash) }
            if (matchedRec != null) {
                securityDao.markRecoveryCodeUsed(matchedRec.id, now)
                return Result.success(account)
            }
            return Result.failure(IllegalArgumentException("Invalid authenticator or backup recovery code."))
        }
        return Result.success(account)
    }

    suspend fun disableTwoFactor(
        accountUid: String,
        currentPassword: String,
        totpOrRecoveryCode: String
    ): Result<LocalAccountEntity> {
        val account = accountDao.getAccount(accountUid)
            ?: return Result.failure(IllegalStateException("Account not found."))
        if (account.totpEnabled && totpOrRecoveryCode.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter your Google Authenticator code or a backup recovery code to disable 2FA."))
        }
        val verified = verifyIdentityForSensitiveAction(accountUid, currentPassword, totpOrRecoveryCode)
            .getOrElse { return Result.failure(it) }
        val updated = verified.copy(
            totpEnabled = false,
            totpSecretEnc = "",
            lastUsedTotpCounter = -1L,
            twoFactorEnabledAtMs = 0L,
            failedTwoFactorAttempts = 0,
            twoFactorLockedUntilMs = 0L,
            updatedAtMs = System.currentTimeMillis()
        )
        accountDao.upsert(updated)
        securityDao.deleteAllRecoveryCodes(accountUid)
        logActivity(accountUid, "SECURITY_CHANGE", true, "Two-Step Verification disabled after identity verification")
        return Result.success(updated)
    }

    suspend fun regenerateRecoveryCodes(
        accountUid: String,
        currentPassword: String,
        totpOrRecoveryCode: String
    ): Result<List<String>> {
        val account = accountDao.getAccount(accountUid)
            ?: return Result.failure(IllegalStateException("Account not found."))
        if (!account.totpEnabled) {
            return Result.failure(IllegalStateException("Enable Two-Step Verification before generating recovery codes."))
        }
        if (totpOrRecoveryCode.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter your Google Authenticator code to verify identity."))
        }
        verifyIdentityForSensitiveAction(accountUid, currentPassword, totpOrRecoveryCode)
            .getOrElse { return Result.failure(it) }
        val codes = replaceRecoveryCodes(accountUid, System.currentTimeMillis())
        logActivity(accountUid, "SECURITY_CHANGE", true, "Backup recovery codes regenerated")
        return Result.success(codes)
    }

    private suspend fun replaceRecoveryCodes(accountUid: String, nowMs: Long): List<String> {
        securityDao.deleteAllRecoveryCodes(accountUid)
        val plainCodes = TotpAndSecurityManager.generateBackupRecoveryCodes()
        val entities = plainCodes.map { plain ->
            val salt = KeystoreCryptoManager.generateSaltBase64()
            RecoveryCodeEntity(
                id = "rec_" + UUID.randomUUID().toString().replace("-", "").take(12),
                accountUid = accountUid,
                codeHash = TotpAndSecurityManager.hashRecoveryCode(plain, salt),
                salt = salt,
                used = false,
                usedAtMs = 0L,
                createdAtMs = nowMs
            )
        }
        securityDao.insertRecoveryCodes(entities)
        return plainCodes
    }

    // --- Active Sessions & Trusted Devices ---

    suspend fun setSessionTrusted(accountUid: String, sessionId: String, trusted: Boolean) {
        securityDao.setSessionTrusted(accountUid, sessionId, trusted)
        logActivity(accountUid, "SECURITY_CHANGE", true, if (trusted) "Device marked as trusted" else "Device trust removed")
    }

    suspend fun revokeSession(accountUid: String, sessionId: String) {
        securityDao.revokeSession(accountUid, sessionId)
        logActivity(accountUid, "SECURITY_CHANGE", true, "Session revoked remotely")
    }

    suspend fun logoutOtherDevices(accountUid: String, keepSessionId: String) {
        securityDao.revokeOtherSessions(accountUid, keepSessionId)
        logActivity(accountUid, "SECURITY_CHANGE", true, "Logged out of all other devices")
    }

    private suspend fun createActiveSessionAndLog(
        account: LocalAccountEntity,
        method: LoginMethod,
        trusted: Boolean,
        detail: String
    ): UserSessionEntity {
        val now = System.currentTimeMillis()
        val sessionId = "ses_" + UUID.randomUUID().toString().replace("-", "").take(16)
        val rawToken = TotpAndSecurityManager.generateSessionToken()
        val session = UserSessionEntity(
            sessionId = sessionId,
            accountUid = account.uid,
            deviceName = TotpAndSecurityManager.currentDeviceLabel(),
            platformLabel = "Android",
            loginMethod = method.name,
            tokenHash = TotpAndSecurityManager.hashSessionToken(rawToken),
            trusted = trusted,
            isCurrentDevice = true,
            revoked = false,
            lastActiveMs = now,
            createdAtMs = now
        )
        securityDao.clearCurrentDeviceFlag(account.uid)
        securityDao.upsertSession(session)
        accountDao.upsert(account.copy(activeSession = true, onlineStatus = true, updatedAtMs = now))
        val currentSettings = settingsDao.getSettings() ?: AppSettingsEntity()
        settingsDao.upsert(currentSettings.copy(activeUserId = account.uid, authMode = TogetherAuthMode.GOOGLE_AUTH.name))
        KeystoreCryptoManager.saveEncryptedSession(context, account.uid, rawToken)
        logActivity(account.uid, method.name, true, detail)
        return session
    }

    private suspend fun logActivity(
        accountUid: String,
        method: String,
        success: Boolean,
        detail: String
    ) {
        securityDao.insertLoginActivity(
            LoginActivityEntity(
                id = "la_" + UUID.randomUUID().toString().replace("-", "").take(14),
                accountUid = accountUid,
                method = method,
                deviceName = TotpAndSecurityManager.currentDeviceLabel(),
                success = success,
                detail = detail,
                createdAtMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun logout(uid: String) {
        val account = accountDao.getAccount(uid)
        if (account != null) {
            accountDao.upsert(account.copy(activeSession = false, onlineStatus = false))
            logActivity(uid, "SECURITY_CHANGE", true, "Signed out from this device")
        }
        val currentSettings = settingsDao.getSettings() ?: AppSettingsEntity()
        settingsDao.upsert(currentSettings.copy(activeUserId = null))
        KeystoreCryptoManager.clearEncryptedSession(context)
        GoogleCredentialSignInHelper.signOutFirebase()
    }
}
