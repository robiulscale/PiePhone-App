package com.example.remote

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.BuildConfig
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface AdminSignInOutcome {
    data object Success : AdminSignInOutcome
    data object Cancelled : AdminSignInOutcome
    data class Error(val message: String) : AdminSignInOutcome
}

fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

private fun cleanConfiguredValue(raw: String): String {
    val trimmed = raw.trim().trim('"')
    return if (trimmed.equals("your_admin_email_here", ignoreCase = true) ||
        trimmed.equals("your_firestore_database_id_here", ignoreCase = true)
    ) {
        ""
    } else {
        trimmed
    }
}

fun resolveFirestoreDatabaseId(context: Context): String? {
    val envId = cleanConfiguredValue(BuildConfig.FIRESTORE_DATABASE_ID)
    if (envId.isNotBlank()) return envId
    val resId = context.resources.getIdentifier("firestore_database_id", "string", context.packageName)
    if (resId == 0) return null
    return runCatching { context.getString(resId).trim() }.getOrNull()?.takeIf { it.isNotBlank() }
}

fun hasConfiguredAdminEmail(): Boolean = cleanConfiguredValue(BuildConfig.ADMIN_EMAIL).isNotBlank()

fun isAuthorizedAdmin(user: FirebaseUser?): Boolean {
    if (user == null || !user.isEmailVerified) return false
    val configuredEmail = cleanConfiguredValue(BuildConfig.ADMIN_EMAIL)
    if (configuredEmail.isBlank()) return false
    return user.email?.trim().equals(configuredEmail, ignoreCase = true)
}

suspend fun checkServerAdminAccess(context: Context, user: FirebaseUser?): Boolean {
    if (user == null || !user.isEmailVerified) return false
    val configuredEmail = cleanConfiguredValue(BuildConfig.ADMIN_EMAIL)
    if (configuredEmail.isNotBlank()) {
        return user.email?.trim().equals(configuredEmail, ignoreCase = true)
    }
    if (FirebaseApp.getApps(context).isEmpty()) return false
    val dbId = resolveFirestoreDatabaseId(context) ?: return false
    return try {
        FirebaseFirestore.getInstance(dbId)
            .collection(RemoteControlRepository.COLLECTION_APP_CONFIG)
            .limit(1)
            .get()
            .await()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}

private fun getDefaultWebClientId(context: Context): String? {
    val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
    if (resId == 0) return null
    return runCatching { context.getString(resId) }.getOrNull()?.takeIf { it.isNotBlank() }
}

suspend fun attemptSilentAdminSignIn(
    context: Context,
    credentialManager: CredentialManager
): Boolean {
    if (Firebase.auth.currentUser != null) return true
    val clientId = getDefaultWebClientId(context) ?: return false

    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()

    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    return try {
        val cred = credentialManager.getCredential(context, request).credential
        if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
            Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
            true
        } else {
            false
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }
}

suspend fun signInAdminWithGoogle(
    context: Context,
    credentialManager: CredentialManager
): AdminSignInOutcome {
    val clientId = getDefaultWebClientId(context)
        ?: return AdminSignInOutcome.Error("Sign-in configuration missing.")

    val activity = context as? Activity
        ?: return AdminSignInOutcome.Error("Activity context unavailable for sign-in.")

    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    return try {
        val cred = credentialManager.getCredential(activity, request).credential
        if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
            Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
            AdminSignInOutcome.Success
        } else {
            AdminSignInOutcome.Error("Unexpected credential type returned.")
        }
    } catch (e: GetCredentialCancellationException) {
        Log.w("Auth", "Google Sign-In cancelled or dismissed: ${e.message}", e)
        AdminSignInOutcome.Cancelled
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("Auth", "Google Sign-In failed", e)
        AdminSignInOutcome.Error(e.localizedMessage ?: "Sign-in failed")
    }
}

suspend fun signOutAdmin(credentialManager: CredentialManager) {
    withContext(NonCancellable) {
        try {
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: Exception) {
            Log.w("Auth", "Failed to clear credential state: ${e.message}")
        } finally {
            Firebase.auth.signOut()
        }
    }
}
