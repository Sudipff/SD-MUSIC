package com.sdmusic.app.data.auth

import androidx.compose.runtime.Immutable

@Immutable
data class AuthUser(
    val id: String,
    val email: String,
    val fullName: String = "",
    val avatarUrl: String = "",
    val provider: String = "email"
) {
    val displayName: String
        get() = fullName.ifBlank { email.substringBefore("@").ifBlank { "SD MUSIC User" } }
}

@Immutable
data class AuthSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long,
    val user: AuthUser
) {
    fun isExpired(nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        expiresAtEpochSec > 0L && nowEpochSec >= (expiresAtEpochSec - 60L)
}

@Immutable
data class AuthUiState(
    val user: AuthUser? = null,
    val isLoading: Boolean = false,
    val isRestoring: Boolean = true,
    val errorMessage: String? = null,
    val statusMessage: String? = null
) {
    val isSignedIn: Boolean get() = user != null
}
