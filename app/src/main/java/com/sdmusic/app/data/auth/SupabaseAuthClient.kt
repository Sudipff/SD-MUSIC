package com.sdmusic.app.data.auth

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sdmusic.app.BuildConfig
import com.sdmusic.app.core.error.AppException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private val Context.authDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sd_music_auth_session",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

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
                provider = prefs[Keys.USER_PROVIDER] ?: "email"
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

    suspend fun signInWithEmail(email: String, password: String): AuthSession = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("email", email.trim())
            .put("password", password)

        val responseJson = executeAuthRequest(
            path = "/auth/v1/token?grant_type=password",
            method = "POST",
            body = payload
        )
        val session = parseSessionFromJson(responseJson)
            ?: throw AppException.AuthException("Invalid login response from authentication server.")
        persistSession(session)
        session
    }

    suspend fun signUpWithEmail(
        email: String,
        password: String,
        fullName: String
    ): Pair<AuthSession?, String> = withContext(Dispatchers.IO) {
        val dataObj = JSONObject().put("full_name", fullName.trim().ifBlank { email.substringBefore("@") })
        val payload = JSONObject()
            .put("email", email.trim())
            .put("password", password)
            .put("data", dataObj)

        val responseJson = executeAuthRequest(
            path = "/auth/v1/signup",
            method = "POST",
            body = payload
        )
        val session = parseSessionFromJson(responseJson)
        if (session != null) {
            persistSession(session)
            session to "Account created and signed in"
        } else {
            null to "Account created — please check your email to verify before signing in"
        }
    }

    suspend fun sendPasswordResetEmail(email: String): Unit = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("email", email.trim())
        executeAuthRequest(
            path = "/auth/v1/recover",
            method = "POST",
            body = payload
        )
    }

    suspend fun updatePassword(newPassword: String): AuthUser = withContext(Dispatchers.IO) {
        val current = loadSavedSession()
            ?: throw AppException.AuthException("Please sign in before changing your password.", statusCode = 401)
        val payload = JSONObject().put("password", newPassword)
        val responseJson = executeAuthRequest(
            path = "/auth/v1/user",
            method = "PUT",
            body = payload,
            bearerToken = current.accessToken
        )
        val updatedUser = parseUserObject(responseJson) ?: current.user
        persistSession(current.copy(user = updatedUser))
        updatedUser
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

    fun buildGoogleOAuthUri(): Uri {
        val redirect = URLEncoder.encode("sdmusic://auth/callback", "UTF-8")
        return Uri.parse("$supabaseUrl/auth/v1/authorize?provider=google&redirect_to=$redirect&prompt=select_account")
    }

    suspend fun handleAuthCallbackUri(uri: Uri): AuthSession? = withContext(Dispatchers.IO) {
        val fragment = uri.fragment.orEmpty()
        val params = mutableMapOf<String, String>()
        fragment.split("&").forEach { pair ->
            val idx = pair.indexOf('=')
            if (idx > 0) {
                params[pair.substring(0, idx)] = Uri.decode(pair.substring(idx + 1))
            }
        }

        val oauthError = (params["error"] ?: uri.getQueryParameter("error")).orEmpty().trim()
        val oauthErrorDesc = (params["error_description"] ?: uri.getQueryParameter("error_description")).orEmpty().trim()
        if (oauthError.isNotEmpty() || oauthErrorDesc.isNotEmpty()) {
            val isCancelled = oauthError.equals("access_denied", ignoreCase = true) ||
                oauthErrorDesc.contains("cancel", ignoreCase = true) ||
                oauthErrorDesc.contains("denied", ignoreCase = true)
            val friendlyMsg = if (isCancelled) {
                "Google sign-in was cancelled. Tap Continue with Google whenever you're ready."
            } else {
                oauthErrorDesc.ifBlank { "Google sign-in could not be completed ($oauthError)." }
            }
            throw AppException.AuthException(message = friendlyMsg, isCancelled = isCancelled)
        }

        val accessToken = params["access_token"] ?: uri.getQueryParameter("access_token")
        val refreshToken = params["refresh_token"] ?: uri.getQueryParameter("refresh_token").orEmpty()
        val expiresIn = (params["expires_in"] ?: uri.getQueryParameter("expires_in"))?.toLongOrNull() ?: 3600L

        if (accessToken.isNullOrBlank()) {
            throw AppException.AuthException(
                message = "Sign-in could not be completed because no session token was returned."
            )
        }

        val userJson = executeAuthRequest(
            path = "/auth/v1/user",
            method = "GET",
            body = null,
            bearerToken = accessToken
        )
        val user = parseUserObject(userJson)
            ?: throw AppException.AuthException("Unable to load your profile from Google sign-in.")

        val session = AuthSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochSec = (System.currentTimeMillis() / 1000L) + expiresIn,
            user = user
        )
        persistSession(session)
        session
    }

    suspend fun signOut(): Unit = withContext(Dispatchers.IO) {
        val saved = runCatching { loadSavedSession() }.getOrNull()
        if (saved != null && saved.accessToken.isNotBlank()) {
            try {
                executeAuthRequest(
                    path = "/auth/v1/logout?scope=local",
                    method = "POST",
                    body = JSONObject(),
                    bearerToken = saved.accessToken
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Always clear local session even if remote logout fails or offline
            }
        }
        runCatching {
            context.authDataStore.edit { it.clear() }
        }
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
        val provider = appMeta?.optString("provider").orEmpty().ifBlank { "email" }
        return AuthUser(
            id = id,
            email = email,
            fullName = fullName,
            avatarUrl = avatar,
            provider = provider
        )
    }
}
