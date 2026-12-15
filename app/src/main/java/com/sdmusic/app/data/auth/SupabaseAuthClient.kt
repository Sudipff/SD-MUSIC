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
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.core.error.AppException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val TAG = "SupabaseAuthClient"

private val Context.authDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sd_music_auth_session",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

private tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

class SupabaseAuthClient(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()
) {

    private val supabaseUrl: String = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val publishableKey: String = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
    private val googleWebClientId: String = BuildConfig.GOOGLE_OAUTH_CLIENT_ID.trim()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private object Keys {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val EXPIRES_AT = longPreferencesKey("expires_at")
        val USER_ID = stringPreferencesKey("user_id")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_AVATAR = stringPreferencesKey("user_avatar")
        val USER_PROVIDER = stringPreferencesKey("user_provider")
    }

    suspend fun loadSavedSession(): AuthSession? = withContext(Dispatchers.IO) {
        val prefs = context.authDataStore.data
            .catch { err ->
                if (err is IOException) emit(emptyPreferences()) else throw err
            }
            .first()
        val access = prefs[Keys.ACCESS_TOKEN].orEmpty()
        val refresh = prefs[Keys.REFRESH_TOKEN].orEmpty()
        val uid = prefs[Keys.USER_ID].orEmpty()
        val email = prefs[Keys.USER_EMAIL].orEmpty()
        if (access.isBlank() || uid.isBlank()) return@withContext null

        val session = AuthSession(
            accessToken = access,
            refreshToken = refresh,
            expiresAtEpochSec = prefs[Keys.EXPIRES_AT] ?: 0L,
            user = AuthUser(
                id = uid,
                email = email,
                fullName = prefs[Keys.USER_NAME].orEmpty(),
                avatarUrl = prefs[Keys.USER_AVATAR].orEmpty(),
                provider = prefs[Keys.USER_PROVIDER] ?: "google"
            )
        )

        if (session.isExpired() && refresh.isNotBlank()) {
            return@withContext try {
                refreshSession(refresh)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                session
            }
        }
        session
    }

    suspend fun signInWithGoogle(activityContext: Context): AuthSession {
        val activity = activityContext.findActivity()
            ?: throw AppException.AuthException("Unable to launch Google Sign-In without an active screen.")

        if (googleWebClientId.isBlank()) {
            throw AppException.AuthException("Google Sign-In Web Client ID is missing.")
        }
        if (supabaseUrl.isBlank() || publishableKey.isBlank()) {
            throw AppException.AuthException("Supabase configuration is missing.")
        }

        val (rawNonce, hashedNonce) = generateNoncePair()

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = googleWebClientId)
            .setNonce(hashedNonce)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        val credentialManager = CredentialManager.create(activity)

        val googleIdToken = try {
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                GoogleIdTokenCredential.createFrom(cred.data).idToken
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
                    message = "Google Sign-In blocked ($rawDetail). Verify SHA-1 for ${context.packageName} in Google Cloud Console.",
                    isCancelled = false,
                    cause = e
                )
            }
            throw AppException.AuthException(
                message = "Google sign-in didn't complete. Tap Continue with Google whenever you're ready.",
                isCancelled = true,
                cause = e
            )
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google credential available: ${e.message}", e)
            throw AppException.AuthException(
                message = "No Google account available for sign-in on this device. Please ensure a Google account is signed in.",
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
        } catch (e: AppException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In failed", e)
            throw AppException.AuthException(
                message = e.localizedMessage ?: "Google sign-in failed. Please try again.",
                cause = e
            )
        }

        return withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("provider", "google")
                .put("id_token", googleIdToken)
                .put("nonce", rawNonce)

            val responseJson = executeAuthRequest(
                path = "/auth/v1/token?grant_type=id_token",
                method = "POST",
                body = payload
            )
            val session = parseSessionFromJson(responseJson)
                ?: throw AppException.AuthException("Invalid Google sign-in response from Supabase.")
            persistSession(session)
            session
        }
    }

    suspend fun updateDisplayName(fullName: String): AuthUser = withContext(Dispatchers.IO) {
        val current = loadSavedSession()
            ?: throw AppException.AuthException("Please sign in before updating your profile name.", statusCode = 401)
        val trimmed = fullName.trim().take(60)
        if (trimmed.isBlank()) {
            throw AppException.AuthException("Display name cannot be empty.")
        }
        val payload = JSONObject().put("data", JSONObject().put("full_name", trimmed))
        val responseJson = executeAuthRequest(
            path = "/auth/v1/user",
            method = "PUT",
            body = payload,
            bearerToken = current.accessToken
        )
        val updatedUser = parseUserObject(responseJson) ?: current.user.copy(fullName = trimmed)
        persistSession(current.copy(user = updatedUser))
        updatedUser
    }

    suspend fun refreshSession(refreshToken: String): AuthSession = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("refresh_token", refreshToken)
        val responseJson = executeAuthRequest(
            path = "/auth/v1/token?grant_type=refresh_token",
            method = "POST",
            body = payload
        )
        val session = parseSessionFromJson(responseJson)
            ?: throw AppException.AuthException("Session refresh failed. Please sign in again.", statusCode = 401)
        persistSession(session)
        session
    }

    suspend fun signOut() {
        withContext(NonCancellable) {
            runCatching {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            }.onFailure { e ->
                Log.w(TAG, "Failed to clear credential state: ${e.message}")
            }

            withContext(Dispatchers.IO) {
                val saved = runCatching { loadSavedSession() }.getOrNull()
                if (saved != null && saved.accessToken.isNotBlank()) {
                    runCatching {
                        executeAuthRequest(
                            path = "/auth/v1/logout?scope=local",
                            method = "POST",
                            body = JSONObject(),
                            bearerToken = saved.accessToken
                        )
                    }
                }
                runCatching {
                    context.authDataStore.edit { it.clear() }
                }
            }
        }
    }

    private fun generateNoncePair(): Pair<String, String> {
        val rawNonce = UUID.randomUUID().toString()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(rawNonce.toByteArray(Charsets.UTF_8))
        val hashedNonce = digest.joinToString("") { "%02x".format(it) }
        return rawNonce to hashedNonce
    }

    private suspend fun persistSession(session: AuthSession) {
        context.authDataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = session.accessToken
            prefs[Keys.REFRESH_TOKEN] = session.refreshToken
            prefs[Keys.EXPIRES_AT] = session.expiresAtEpochSec
            prefs[Keys.USER_ID] = session.user.id
            prefs[Keys.USER_EMAIL] = session.user.email
            prefs[Keys.USER_NAME] = session.user.fullName
            prefs[Keys.USER_AVATAR] = session.user.avatarUrl
            prefs[Keys.USER_PROVIDER] = session.user.provider
        }
    }

    private fun executeAuthRequest(
        path: String,
        method: String,
        body: JSONObject?,
        bearerToken: String? = null
    ): JSONObject {
        val builder = Request.Builder()
            .url("$supabaseUrl$path")
            .header("apikey", publishableKey)
            .header("Accept", "application/json")

        if (!bearerToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $bearerToken")
        }

        when (method.uppercase()) {
            "GET" -> builder.get()
            "POST" -> builder.post((body?.toString() ?: "{}").toRequestBody(jsonMediaType))
            "PUT" -> builder.put((body?.toString() ?: "{}").toRequestBody(jsonMediaType))
        }

        try {
            httpClient.newCall(builder.build()).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val parsed = runCatching { if (raw.isNotBlank()) JSONObject(raw) else JSONObject() }
                    .getOrElse { JSONObject() }

                if (!response.isSuccessful) {
                    val errMsg = parsed.optString("msg")
                        .ifBlank { parsed.optString("error_description") }
                        .ifBlank { parsed.optString("message") }
                        .ifBlank { parsed.optString("error") }
                        .ifBlank {
                            when (response.code) {
                                401 -> "Your session expired. Please sign in again."
                                429 -> "Too many sign-in attempts. Wait a moment and try again."
                                in 500..599 -> "Authentication service is temporarily unavailable."
                                else -> "Authentication failed (HTTP ${response.code})."
                            }
                        }
                    throw AppException.AuthException(
                        message = errMsg,
                        statusCode = response.code
                    )
                }
                return parsed
            }
        } catch (e: AppException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw AppException.TimeoutException(
                message = "Authentication request timed out. Please try again.",
                cause = e
            )
        } catch (e: InterruptedIOException) {
            throw AppException.TimeoutException(
                message = "Authentication request timed out. Please try again.",
                cause = e
            )
        } catch (e: IOException) {
            throw AppException.NetworkException(
                message = "No internet connection. Connect to the internet to manage your account.",
                cause = e
            )
        }
    }

    private fun parseSessionFromJson(json: JSONObject): AuthSession? {
        val accessToken = json.optString("access_token")
        if (accessToken.isBlank()) return null
        val refreshToken = json.optString("refresh_token")
        val expiresAt = json.optLong("expires_at", 0L).takeIf { it > 0L }
            ?: ((System.currentTimeMillis() / 1000L) + json.optLong("expires_in", 3600L))
        val userObj = json.optJSONObject("user") ?: return null
        val user = parseUserObject(userObj) ?: return null
        return AuthSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochSec = expiresAt,
            user = user
        )
    }

    private fun parseUserObject(obj: JSONObject): AuthUser? {
        val id = obj.optString("id")
        if (id.isBlank()) return null
        val email = obj.optString("email")
        val meta = obj.optJSONObject("user_metadata")
        val appMeta = obj.optJSONObject("app_metadata")
        val fullName = meta?.optString("full_name").orEmpty()
            .ifBlank { meta?.optString("name").orEmpty() }
        val avatar = meta?.optString("avatar_url").orEmpty()
            .ifBlank { meta?.optString("picture").orEmpty() }
        val provider = appMeta?.optString("provider").orEmpty().ifBlank { "google" }
        return AuthUser(
            id = id,
            email = email,
            fullName = fullName,
            avatarUrl = avatar,
            provider = provider
        )
    }
}
