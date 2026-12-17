package com.example.data

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "AuthManager"

@SuppressLint("DiscouragedApi")
internal fun resolveDefaultWebClientId(context: Context): String? = try {
    val packagesToCheck = listOf(context.packageName, "com.example").distinct()
    packagesToCheck.firstNotNullOfOrNull { pkg ->
        val resId = context.resources.getIdentifier("default_web_client_id", "string", pkg)
        if (resId != 0) context.getString(resId).trim().takeIf { it.isNotEmpty() } else null
    }
} catch (_: Exception) {
    null
}

internal fun isPlaceholderWebClientId(clientId: String): Boolean =
    clientId.startsWith("000000000000-") || clientId.contains("placeholder", ignoreCase = true)

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit
) {
    if (FirebaseApp.getApps(context).isEmpty()) {
        onUnauthenticated()
        return
    }
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = resolveDefaultWebClientId(context)?.takeUnless(::isPlaceholderWebClientId) ?: run {
        onUnauthenticated()
        return
    }
    val activeCredentialManager = CredentialManager.create(activity)
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    scope.launch {
        try {
            val cred = activeCredentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: (String) -> Unit = {}
) {
    if (FirebaseApp.getApps(context).isEmpty()) {
        onAuthError("Firebase is not initialized in this build. Please configure google-services.json and rebuild.")
        return
    }
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context.")
        return
    }
    val clientId = resolveDefaultWebClientId(context) ?: run {
        onAuthError("Google Sign-In configuration missing: default_web_client_id was not generated from google-services.json.")
        return
    }
    if (isPlaceholderWebClientId(clientId)) {
        onAuthError(
            "This APK was built without real Firebase config (GOOGLE_SERVICES_JSON & DEBUG_KEYSTORE_BASE64). " +
                "Add those secrets in GitHub Actions or install the APK built in AI Studio."
        )
        return
    }

    val activeCredentialManager = CredentialManager.create(activity)
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val primaryRequest = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val credential = try {
                activeCredentialManager.getCredential(activity, primaryRequest).credential
            } catch (e: NoCredentialException) {
                Log.w(TAG, "Primary GetSignInWithGoogleOption returned NoCredentialException, trying GoogleIdOption fallback", e)
                val fallbackOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(clientId)
                    .setAutoSelectEnabled(false)
                    .build()
                val fallbackRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(fallbackOption)
                    .build()
                activeCredentialManager.getCredential(activity, fallbackRequest).credential
            } catch (e: GetCredentialUnsupportedException) {
                Log.w(TAG, "GetSignInWithGoogleOption unsupported on device, trying GoogleIdOption fallback", e)
                val fallbackOption = GetGoogleIdOption.Builder()
                    .setFilterByAuthorizedAccounts(false)
                    .setServerClientId(clientId)
                    .setAutoSelectEnabled(false)
                    .build()
                val fallbackRequest = GetCredentialRequest.Builder()
                    .addCredentialOption(fallbackOption)
                    .build()
                activeCredentialManager.getCredential(activity, fallbackRequest).credential
            }

            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(credential.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned by Google Sign-In (${credential.type}).")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            val detail = e.message?.trim()?.takeIf { it.isNotEmpty() }
            val message = if (detail != null) {
                "Google Sign-In could not complete ($detail). Ensure a Google account is signed in on this device and the APK SHA-1 matches Firebase."
            } else {
                "Google Sign-In was cancelled. Tap Continue with Google to select an account."
            }
            onAuthCancelled(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            Log.e(TAG, "No Google credentials found on device", e)
            onAuthError("No Google account credentials available on this device. Add a Google account in Settings and try again.")
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Credential Manager error: ${e.type} - ${e.message}", e)
            val detail = e.message?.trim()?.takeIf { it.isNotEmpty() } ?: e.type
            onAuthError("Google Sign-In failed ($detail). Verify Google Play Services and Firebase OAuth configuration.")
        } catch (e: FirebaseAuthException) {
            Log.e(TAG, "FirebaseAuth error: ${e.errorCode} - ${e.message}", e)
            val detail = e.localizedMessage?.trim()?.takeIf { it.isNotEmpty() } ?: e.errorCode
            onAuthError("Firebase authentication failed (${e.errorCode}): $detail")
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            val detail = e.localizedMessage?.trim()?.takeIf { it.isNotEmpty() }
                ?: e.message?.trim()?.takeIf { it.isNotEmpty() }
                ?: e::class.java.simpleName
            onAuthError("Sign in failed: $detail")
        }
    }
}

fun signOutUser(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}
