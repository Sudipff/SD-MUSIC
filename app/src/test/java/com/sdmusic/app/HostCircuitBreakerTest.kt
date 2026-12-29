package com.sdmusic.app

import com.sdmusic.app.data.network.HostCircuitBreaker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostCircuitBreakerTest {

    @Test
    fun circuitBreaker_opensAfterThreshold_andRecoversAfterHalfOpenProbe() {
        var nowMs = 1_000L
        val breaker = HostCircuitBreaker(
            failureThreshold = 3,
            openDurationMs = 10_000L,
            clockMs = { nowMs }
        )
        val url = "https://music.example.com/api/search?q=test"
        val otherHostUrl = "https://other.example.com/api/health"

        assertTrue(breaker.allowRequest(url))
        breaker.recordFailure(url)
        breaker.recordFailure(url)
        assertTrue(breaker.allowRequest(url))

        // 3rd consecutive failure opens the circuit
        breaker.recordFailure(url)
        assertFalse(breaker.allowRequest(url))
        assertTrue(breaker.isOpen(url))
        assertEquals(10_000L, breaker.remainingCooldownMs(url))

        // Other hosts remain unaffected
        assertTrue(breaker.allowRequest(otherHostUrl))

        // Still open before cooldown expires
        nowMs = 10_999L
        assertFalse(breaker.allowRequest(url))

        // After cooldown expires, allow exactly one half-open probe
        nowMs = 11_000L
        assertTrue(breaker.allowRequest(url))
        assertFalse(breaker.allowRequest(url))

        // Failed probe re-opens circuit
        breaker.recordFailure(url)
        assertFalse(breaker.allowRequest(url))
        assertEquals(10_000L, breaker.remainingCooldownMs(url))

        // Wait again, probe succeeds -> fully closed
        nowMs = 21_000L
        assertTrue(breaker.allowRequest(url))
        breaker.recordSuccess(url)
        assertFalse(breaker.isOpen(url))
        assertTrue(breaker.allowRequest(url))
        assertTrue(breaker.allowRequest(url))
    }

    @Test
    fun transientStatusClassification_excludesClientErrors() {
        assertTrue(HostCircuitBreaker.isTransientHttpStatus(429))
        assertTrue(HostCircuitBreaker.isTransientHttpStatus(500))
        assertTrue(HostCircuitBreaker.isTransientHttpStatus(503))
        assertFalse(HostCircuitBreaker.isTransientHttpStatus(400))
        assertFalse(HostCircuitBreaker.isTransientHttpStatus(401))
        assertFalse(HostCircuitBreaker.isTransientHttpStatus(403))
        assertFalse(HostCircuitBreaker.isTransientHttpStatus(404))
    }
}
