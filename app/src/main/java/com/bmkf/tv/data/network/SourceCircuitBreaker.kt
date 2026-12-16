package com.bmkf.tv.data.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.bmkf.tv.data.model.SourceId

enum class SourceCircuitState {
    HEALTHY,
    DEGRADED,
    OPEN
}

data class SourceHealthSnapshot(
    val sourceId: SourceId,
    val state: SourceCircuitState = SourceCircuitState.HEALTHY,
    val consecutiveFailures: Int = 0,
    val openUntilMs: Long = 0L,
    val lastLatencyMs: Long = 0L,
    val lastError: String = "",
    val lastCheckedMs: Long = 0L
)

/**
 * Lightweight per-source Circuit Breaker for TV stability:
 * After [FAILURE_THRESHOLD] consecutive failures, temporarily skips a broken source for [COOLDOWN_MS]
 * so Home/Browse/Search stays responsive instead of stalling on timed-out domains.
 */
class SourceCircuitBreaker(
    private val failureThreshold: Int = FAILURE_THRESHOLD,
    private val cooldownMs: Long = COOLDOWN_MS
) {
    private val lock = Any()
    private val snapshots = LinkedHashMap<SourceId, SourceHealthSnapshot>()

    private val _healthFlow = MutableStateFlow<Map<SourceId, SourceHealthSnapshot>>(emptyMap())
    val healthFlow: StateFlow<Map<SourceId, SourceHealthSnapshot>> = _healthFlow.asStateFlow()

    fun canAttempt(sourceId: SourceId, nowMs: Long = System.currentTimeMillis()): Boolean {
        synchronized(lock) {
            val current = snapshots[sourceId] ?: return true
            if (current.state != SourceCircuitState.OPEN) return true
            return nowMs >= current.openUntilMs
        }
    }

    fun recordSuccess(
        sourceId: SourceId,
        latencyMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            snapshots[sourceId] = SourceHealthSnapshot(
                sourceId = sourceId,
                state = SourceCircuitState.HEALTHY,
                consecutiveFailures = 0,
                openUntilMs = 0L,
                lastLatencyMs = latencyMs.coerceAtLeast(0L),
                lastError = "",
                lastCheckedMs = nowMs
            )
            _healthFlow.value = snapshots.toMap()
        }
    }

    fun recordFailure(
        sourceId: SourceId,
        error: String = "",
        nowMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            val prev = snapshots[sourceId]
            val nextFailures = (prev?.consecutiveFailures ?: 0) + 1
            val isOpen = nextFailures >= failureThreshold
            snapshots[sourceId] = SourceHealthSnapshot(
                sourceId = sourceId,
                state = if (isOpen) SourceCircuitState.OPEN else SourceCircuitState.DEGRADED,
                consecutiveFailures = nextFailures,
                openUntilMs = if (isOpen) nowMs + cooldownMs else 0L,
                lastLatencyMs = prev?.lastLatencyMs ?: 0L,
                lastError = error.take(96),
                lastCheckedMs = nowMs
            )
            _healthFlow.value = snapshots.toMap()
        }
    }

    fun statusOf(sourceId: SourceId, nowMs: Long = System.currentTimeMillis()): SourceHealthSnapshot {
        synchronized(lock) {
            val current = snapshots[sourceId] ?: return SourceHealthSnapshot(sourceId)
            if (current.state == SourceCircuitState.OPEN && nowMs >= current.openUntilMs) {
                return current.copy(state = SourceCircuitState.DEGRADED)
            }
            return current
        }
    }

    fun resetAll() {
        synchronized(lock) {
            snapshots.clear()
            _healthFlow.value = emptyMap()
        }
    }

    companion object {
        const val FAILURE_THRESHOLD = 3
        const val COOLDOWN_MS = 60_000L
    }
}
