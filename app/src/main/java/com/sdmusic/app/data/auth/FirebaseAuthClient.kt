package com.sdmusic.app.data.auth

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
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import com.sdmusic.app.R
import com.sdmusic.app.core.error.AppException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "FirebaseAuthClient"

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

class FirebaseAuthClient(
    private val appContext: Context
) {
    private val auth: FirebaseAuth by lazy { Firebase.auth }

    fun observeAuthState(onUserChanged: (AuthUser?) -> Unit): () -> Unit {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            onUserChanged(firebaseAuth.currentUser?.toAuthUser())
        }
        auth.addAuthStateListener(listener)
        return { auth.removeAuthStateListener(listener) }
    }

    fun currentUser(): AuthUser? = auth.currentUser?.toAuthUser()

    fun currentSession(): AuthSession? {
        val user = currentUser() ?: return null
        return AuthSession(
            accessToken = "",
            refreshToken = "",
            expiresAtEpochSec = 0L,
            user = user
        )
    }

    suspend fun signInWithGoogle(activityContext: Context): AuthUser {
        val activity = activityContext.findActivity()
            ?: throw AppException.AuthException("Unable to launch Google Sign-In without an active screen.")

        val clientId = try {
            activityContext.getString(R.string.default_web_client_id).trim()
        } catch (_: Exception) {
            ""
        }
        if (clientId.isBlank()) {
            throw AppException.AuthException("Google Sign-In configuration missing: default_web_client_id not found.")
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        val credentialManager = CredentialManager.create(activity)

        return try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(cred.data)
                val firebaseCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
                val result = auth.signInWithCredential(firebaseCredential).await()
                val fbUser = result.user ?: auth.currentUser
                    ?: throw AppException.AuthException("Google sign-in completed, but no user profile was returned.")
                fbUser.toAuthUser()
            } else {
                throw AppException.AuthException("Unexpected credential type returned by Google Sign-In.")
            }
        } catch (e: GetCredentialCancellationException) {
            val rawDetail = (e.errorMessage?.toString() ?: e.message).orEmpty().trim()
            Log.w(TAG, "Google Sign-In flow cancelled or dismissed: $rawDetail", e)
            val looksLikeConfigOrBlocked = rawDetail.contains("28444") ||
                rawDetail.contains("developer", ignoreCase = true) ||
                rawDetail.contains("blocked", ignoreCase = true) ||
                rawDetail.contains("sha", ignoreCase = true) ||
                rawDetail.contains("credential", ignoreCase = true) ||
                rawDetail.contains("16:")
            if (looksLikeConfigOrBlocked) {
                throw AppException.AuthException(
                    message = "Google Sign-In blocked ($rawDetail). Verify SHA-1 for ${appContext.packageName} in Firebase Console.",
                    isCancelled = false,
                    cause = e
                )
            }
            throw AppException.AuthException(
                message = "Google sign-in didn't complete. If it returned right after tapping your Gmail, verify SHA-1 for ${appContext.packageName} in Firebase Console.",
                isCancelled = true,
                cause = e
            )
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google credential available: ${e.message}", e)
            throw AppException.AuthException(
                message = "No Google account available for sign-in on this device. Please ensure a Google account is signed in and this app's SHA-1 is added in Firebase Console.",
                cause = e
            )
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Google Sign-In Credential Manager error: ${e.message}", e)
            val detail = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                ?: e.localizedMessage
                ?: "Google sign-in failed. Please try again."
            throw AppException.AuthException(message = detail, cause = e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthException) {
            Log.e(TAG, "Firebase signInWithCredential failed [${e.errorCode}]: ${e.message}", e)
            val msg = when (e.errorCode) {
                "ERROR_OPERATION_NOT_ALLOWED" ->
                    "Google Sign-In is not enabled in Firebase Console (Authentication → Sign-in method → Google)."
                "ERROR_INVALID_CREDENTIAL" ->
                    "Invalid Google credential. Please verify the SHA-1 fingerprint and Web Client ID in Firebase Console."
                "ERROR_USER_DISABLED" ->
                    "This account has been disabled."
                "ERROR_NETWORK_REQUEST_FAILED" ->
                    "No internet connection. Connect to the internet and try again."
                else -> e.localizedMessage ?: "Firebase authentication failed."
            }
            throw AppException.AuthException(message = msg, cause = e)
        } catch (e: AppException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            throw AppException.AuthException(
                message = e.localizedMessage ?: "Google sign-in failed. Please try again.",
                cause = e
            )
        }
    }

    suspend fun updateDisplayName(fullName: String): AuthUser = withContext(Dispatchers.IO) {
        val user = auth.currentUser
            ?: throw AppException.AuthException("Please sign in before updating your profile name.", statusCode = 401)
        val trimmed = fullName.trim().take(60)
        if (trimmed.isBlank()) {
            throw AppException.AuthException("Display name cannot be empty.")
        }
        val profileUpdates = userProfileChangeRequest {
            displayName = trimmed
        }
        user.updateProfile(profileUpdates).await()
        runCatching { user.reload().await() }
        (auth.currentUser ?: user).toAuthUser().let { updated ->
            if (updated.fullName.isBlank()) updated.copy(fullName = trimmed) else updated
        }
    }

    suspend fun signOut() {
        withContext(NonCancellable) {
            try {
                CredentialManager.create(appContext).clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                auth.signOut()
            }
        }
    }

    private fun FirebaseUser.toAuthUser(): AuthUser = AuthUser(
        id = uid,
        email = email.orEmpty(),
        fullName = displayName.orEmpty(),
        avatarUrl = photoUrl?.toString().orEmpty(),
        provider = "google"
    )
}
