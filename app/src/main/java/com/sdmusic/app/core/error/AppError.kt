package com.sdmusic.app.core.error

import android.content.ActivityNotFoundException
import androidx.compose.runtime.Immutable
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import com.sdmusic.app.data.model.PlaybackError
import com.sdmusic.app.data.model.PlaybackErrorCode
import kotlinx.coroutines.CancellationException
import org.json.JSONException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

enum class ErrorCategory {
    OFFLINE,
    TIMEOUT,
    SERVER,
    AUTH,
    PLAYBACK,
    UNAVAILABLE,
    PARSE,
    PERMISSION,
    UNKNOWN
}

@Immutable
data class UiError(
    val category: ErrorCategory,
    val title: String,
    val message: String,
    val isRetryable: Boolean = true
)

sealed class AppException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause) {

    class NetworkException(
        message: String = "No internet connection. Check Wi-Fi or mobile data and try again.",
        cause: Throwable? = null
    ) : AppException(message, cause)

    class TimeoutException(
        message: String = "The request took too long to respond. Please try again.",
        cause: Throwable? = null
    ) : AppException(message, cause)

    class HttpStatusException(
        val statusCode: Int,
        val endpoint: String = "",
        message: String = "Service returned HTTP $statusCode.",
        cause: Throwable? = null
    ) : AppException(message, cause)

    class AuthException(
        message: String,
        val statusCode: Int? = null,
        val isCancelled: Boolean = false,
        cause: Throwable? = null
    ) : AppException(message, cause)

    class ContentParseException(
        message: String = "Received an unexpected response format from the music service.",
        cause: Throwable? = null
    ) : AppException(message, cause)

    class UnavailableContentException(
        message: String = "This content is currently unavailable or cannot be played.",
        cause: Throwable? = null
    ) : AppException(message, cause)
}

object ErrorMapper {

    fun throwIfCancellation(throwable: Throwable) {
        if (throwable is CancellationException) throw throwable
    }

    fun isNetworkCause(throwable: Throwable): Boolean {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 12) {
            when (current) {
                is AppException.NetworkException,
                is UnknownHostException,
                is ConnectException,
                is NoRouteToHostException,
                is SocketException -> return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    fun isTimeoutCause(throwable: Throwable): Boolean {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 12) {
            when (current) {
                is AppException.TimeoutException,
                is SocketTimeoutException,
                is InterruptedIOException -> return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    fun findHttpStatusCode(throwable: Throwable): Int? {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 12) {
            when (current) {
                is AppException.HttpStatusException -> return current.statusCode
                is AppException.AuthException -> if (current.statusCode != null) return current.statusCode
                is HttpDataSource.InvalidResponseCodeException -> return current.responseCode
            }
            current = current.cause
            depth++
        }
        return null
    }

    fun toUiError(
        throwable: Throwable,
        fallbackMessage: String = "Something went wrong. Please try again.",
        isOnline: Boolean = true
    ): UiError {
        throwIfCancellation(throwable)

        if (!isOnline || isNetworkCause(throwable)) {
            return UiError(
                category = ErrorCategory.OFFLINE,
                title = "No internet connection",
                message = "Check your Wi-Fi or mobile data connection and tap Retry.",
                isRetryable = true
            )
        }

        if (isTimeoutCause(throwable)) {
            return UiError(
                category = ErrorCategory.TIMEOUT,
                title = "Connection timed out",
                message = "The server is taking too long to respond. Please try again.",
                isRetryable = true
            )
        }

        return when (throwable) {
            is AppException.AuthException -> UiError(
                category = ErrorCategory.AUTH,
                title = if (throwable.isCancelled) "Sign-in cancelled" else "Authentication issue",
                message = throwable.message ?: fallbackMessage,
                isRetryable = !throwable.isCancelled
            )

            is AppException.UnavailableContentException -> UiError(
                category = ErrorCategory.UNAVAILABLE,
                title = "Content unavailable",
                message = throwable.message ?: "This item is unavailable right now.",
                isRetryable = false
            )

            is AppException.ContentParseException,
            is JSONException -> UiError(
                category = ErrorCategory.PARSE,
                title = "Unexpected response",
                message = "Could not read the server response. Try refreshing in a moment.",
                isRetryable = true
            )

            is SSLException -> UiError(
                category = ErrorCategory.SERVER,
                title = "Secure connection failed",
                message = "Could not establish a secure connection. Check your network or device time.",
                isRetryable = true
            )

            is AppException.HttpStatusException -> {
                if (throwable.statusCode == 403 && throwable.endpoint.contains("youtubei/v1/player", ignoreCase = true)) {
                    UiError(
                        category = ErrorCategory.SERVER,
                        title = "Verification required",
                        message = "YouTube requested bot verification (LOGIN_REQUIRED) for this track and no alternate audio source matched. Try another track or tap Retry.",
                        isRetryable = true
                    )
                } else {
                    mapHttpStatus(throwable.statusCode)
                }
            }

            is SecurityException -> UiError(
                category = ErrorCategory.PERMISSION,
                title = "System restriction",
                message = "A system policy or permission prevented this action.",
                isRetryable = false
            )

            is ActivityNotFoundException -> UiError(
                category = ErrorCategory.UNAVAILABLE,
                title = "App not available",
                message = "No installed app can open this link on your device.",
                isRetryable = false
            )

            else -> {
                val status = findHttpStatusCode(throwable)
                if (status != null) {
                    mapHttpStatus(status)
                } else {
                    val cleanMsg = sanitizeMessage(throwable.localizedMessage, fallbackMessage)
                    UiError(
                        category = ErrorCategory.UNKNOWN,
                        title = "Something went wrong",
                        message = cleanMsg,
                        isRetryable = true
                    )
                }
            }
        }
    }

    fun toUserMessage(
        throwable: Throwable,
        fallbackMessage: String = "Something went wrong. Please try again.",
        isOnline: Boolean = true
    ): String = toUiError(throwable, fallbackMessage, isOnline).message

    fun mapHttpStatus(code: Int): UiError = when (code) {
        400, 422 -> UiError(
            category = ErrorCategory.SERVER,
            title = "Invalid request",
            message = "The request could not be processed. Please adjust your selection and try again.",
            isRetryable = false
        )
        401 -> UiError(
            category = ErrorCategory.AUTH,
            title = "Session expired",
            message = "Please sign in again to continue.",
            isRetryable = false
        )
        403 -> UiError(
            category = ErrorCategory.SERVER,
            title = "Access restricted",
            message = "This content is temporarily restricted or the link expired. Tap Retry to refresh.",
            isRetryable = true
        )
        404, 410 -> UiError(
            category = ErrorCategory.UNAVAILABLE,
            title = "Not found",
            message = "This track or page could not be found. It may have been removed.",
            isRetryable = false
        )
        429 -> UiError(
            category = ErrorCategory.SERVER,
            title = "Too many requests",
            message = "Music service rate limit reached. Wait a few seconds and tap Retry.",
            isRetryable = true
        )
        in 500..599 -> UiError(
            category = ErrorCategory.SERVER,
            title = "Server temporarily unavailable",
            message = "The upstream music service had a temporary error (HTTP $code). Please try again.",
            isRetryable = true
        )
        else -> UiError(
            category = ErrorCategory.SERVER,
            title = "Service error",
            message = "Could not complete request (HTTP $code). Please try again.",
            isRetryable = true
        )
    }

    fun mapPlaybackException(
        error: PlaybackException,
        isOnline: Boolean = true
    ): PlaybackError {
        if (!isOnline) {
            return PlaybackError(
                code = PlaybackErrorCode.NETWORK,
                message = "You appear to be offline. Reconnect to the internet and tap Retry.",
                recoverable = true
            )
        }

        val httpCode = findHttpStatusCode(error)
        if (httpCode != null) {
            return when (httpCode) {
                403, 410 -> PlaybackError(
                    code = PlaybackErrorCode.UNAVAILABLE,
                    message = "Stream link expired or restricted (HTTP $httpCode). Tap Retry to fetch a fresh stream.",
                    recoverable = true
                )
                404 -> PlaybackError(
                    code = PlaybackErrorCode.UNAVAILABLE,
                    message = "This audio stream is no longer available.",
                    recoverable = false
                )
                429 -> PlaybackError(
                    code = PlaybackErrorCode.NETWORK,
                    message = "Too many stream requests right now. Wait a moment and tap Retry.",
                    recoverable = true
                )
                in 500..599 -> PlaybackError(
                    code = PlaybackErrorCode.NETWORK,
                    message = "Audio server error (HTTP $httpCode). Tap Retry or skip to next track.",
                    recoverable = true
                )
                else -> PlaybackError(
                    code = PlaybackErrorCode.NETWORK,
                    message = "Stream request failed (HTTP $httpCode). Tap Retry.",
                    recoverable = true
                )
            }
        }

        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> PlaybackError(
                code = PlaybackErrorCode.NETWORK,
                message = "Network connection lost during playback. Check your connection and tap Retry.",
                recoverable = true
            )
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> PlaybackError(
                code = PlaybackErrorCode.TIMEOUT,
                message = "Audio stream timed out while buffering. Tap Retry to resume.",
                recoverable = true
            )
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> PlaybackError(
                code = PlaybackErrorCode.UNAVAILABLE,
                message = "Stream link could not be accessed. Tap Retry to reload a fresh stream.",
                recoverable = true
            )
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> PlaybackError(
                code = PlaybackErrorCode.MEDIA_DECODE,
                message = "This audio format could not be decoded. Tap Retry or switch quality.",
                recoverable = true
            )
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> PlaybackError(
                code = PlaybackErrorCode.MEDIA_DECODE,
                message = "Device audio output failed to initialize. Tap Retry to restart playback.",
                recoverable = true
            )
            else -> PlaybackError(
                code = PlaybackErrorCode.UNKNOWN,
                message = sanitizeMessage(
                    error.localizedMessage,
                    "Playback ran into an unexpected error. Tap Retry or skip to the next track."
                ),
                recoverable = true
            )
        }
    }

    private fun sanitizeMessage(raw: String?, fallback: String): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return fallback
        val looksTooTechnical = clean.contains("java.", ignoreCase = true) ||
            clean.contains("javax.", ignoreCase = true) ||
            clean.contains("okhttp", ignoreCase = true) ||
            clean.contains("exception", ignoreCase = true) ||
            clean.contains("stacktrace", ignoreCase = true)
        return if (looksTooTechnical) fallback else clean
    }
}
