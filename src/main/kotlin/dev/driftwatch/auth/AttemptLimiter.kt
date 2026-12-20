package dev.driftwatch.auth

import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/**
 * In-process sliding-window limiter for credential attempts.
 *
 * The app runs as a single instance over an embedded database, so an in-memory window is the
 * honest implementation: it resets on restart and never claims to be a shared store.
 */
class AttemptLimiter(
    private val limit: Int,
    private val windowSeconds: Long,
    private val clock: Clock,
) {
    private val attempts = ConcurrentHashMap<String, MutableList<Long>>()

    fun allow(key: String): Boolean {
        val now = clock.instant().epochSecond
        val cutoff = now - windowSeconds
        if (attempts.size > 10_000) attempts.clear()
        val window = attempts.computeIfAbsent(key) { mutableListOf() }
        synchronized(window) {
            window.removeAll { it < cutoff }
            if (window.size >= limit) return false
            window += now
            return true
        }
    }

    fun reset(key: String) {
        attempts.remove(key)
    }
}
