package com.sdmusic.app.data.network

import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight, thread-safe per-host circuit breaker preventing repeated waits on
 * unreachable or overloaded upstream hosts.
 *
 * State transitions:
 * - CLOSED -> OPEN after [failureThreshold] consecutive transient failures.
 * - OPEN -> HALF_OPEN once [openDurationMs] has elapsed; allows a single probe call.
 * - HALF_OPEN -> CLOSED on success, or back to OPEN on transient failure.
 */
internal class HostCircuitBreaker(
    private val failureThreshold: Int = DEFAULT_FAILURE_THRESHOLD,
    private val openDurationMs: Long = DEFAULT_OPEN_DURATION_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val DEFAULT_FAILURE_THRESHOLD = 4
        const val DEFAULT_OPEN_DURATION_MS = 25_000L

        fun isTransientHttpStatus(statusCode: Int): Boolean =
            statusCode == 429 || statusCode in 500..599

        fun extractHost(rawUrl: String): String =
            runCatching { URI(rawUrl).host?.lowercase(Locale.US).orEmpty() }
                .getOrDefault("")
                .ifBlank { "unknown" }
    }

    private enum class State { CLOSED, OPEN, HALF_OPEN }

    private class HostState(
        var state: State = State.CLOSED,
        var consecutiveFailures: Int = 0,
        var openUntilMs: Long = 0L,
        var probeInFlight: Boolean = false
    )

    private val hosts = ConcurrentHashMap<String, HostState>()

    /**
     * Returns true if a request to [rawUrl] is allowed to proceed.
     * When the breaker is OPEN and cooldown has not expired, returns false so callers fail fast.
     */
    fun allowRequest(rawUrl: String): Boolean {
        val host = extractHost(rawUrl)
        val entry = hosts[host] ?: return true
        val now = clockMs()
        synchronized(entry) {
            return when (entry.state) {
                State.CLOSED -> true
                State.OPEN -> {
                    if (now >= entry.openUntilMs) {
                        entry.state = State.HALF_OPEN
                        entry.probeInFlight = true
                        true
                    } else {
                        false
                    }
                }
                State.HALF_OPEN -> {
                    if (!entry.probeInFlight) {
                        entry.probeInFlight = true
                        true
                    } else {
                        false
                    }
                }
            }
        }
    }

    fun recordSuccess(rawUrl: String) {
        val host = extractHost(rawUrl)
        val entry = hosts[host] ?: return
        synchronized(entry) {
            entry.state = State.CLOSED
            entry.consecutiveFailures = 0
            entry.openUntilMs = 0L
            entry.probeInFlight = false
        }
    }

    fun recordFailure(rawUrl: String) {
        val host = extractHost(rawUrl)
        val entry = hosts.computeIfAbsent(host) { HostState() }
        val now = clockMs()
        synchronized(entry) {
            entry.probeInFlight = false
            entry.consecutiveFailures += 1
            if (entry.state == State.HALF_OPEN || entry.consecutiveFailures >= failureThreshold) {
                entry.state = State.OPEN
                entry.openUntilMs = now + openDurationMs
            }
        }
    }

    fun remainingCooldownMs(rawUrl: String): Long {
        val host = extractHost(rawUrl)
        val entry = hosts[host] ?: return 0L
        val now = clockMs()
        synchronized(entry) {
            return if (entry.state == State.OPEN) (entry.openUntilMs - now).coerceAtLeast(0L) else 0L
        }
    }

    fun isOpen(rawUrl: String): Boolean = remainingCooldownMs(rawUrl) > 0L

    fun reset(rawUrl: String? = null) {
        if (rawUrl == null) {
            hosts.clear()
        } else {
            hosts.remove(extractHost(rawUrl))
        }
    }
}
