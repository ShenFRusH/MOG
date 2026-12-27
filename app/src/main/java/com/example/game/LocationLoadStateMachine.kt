package com.example.game

import com.example.model.LocationLoadPhase
import com.example.model.LocationLoadStatus

/**
 * Thread-safe pure-Kotlin state machine governing location transitions:
 * - Explicit phases: `preparing` -> `generating` -> `building` -> `uploading` -> `ready` | `failed`
 * - Epoch-based cancellation of superseded requests
 * - Deduplication of concurrent requests targeting the same `(floorNumber, seed)`
 * - Bounded retry tracking with explicit failure state (never silently serves broken levels)
 * - Transition timing telemetry (`genMs`, `buildMs`, `uploadMs`, `totalMs`)
 */
class LocationLoadStateMachine(
    val maxAttempts: Int = 3
) {
    private val lock = Any()
    private var epoch: Long = 0L
    private var activeFloor: Int = 0
    private var activeSeed: Long = 0L
    private var status: LocationLoadStatus = LocationLoadStatus(
        phase = LocationLoadPhase.READY,
        progress = 1f,
        targetFloor = 1,
        attempt = 1,
        maxAttempts = maxAttempts
    )
    private var startNs: Long = 0L

    fun currentStatus(): LocationLoadStatus = synchronized(lock) { status }

    fun currentEpoch(): Long = synchronized(lock) { epoch }

    /**
     * Begins a new transition unless an identical in-flight request is already running.
     * Returns the assigned epoch, or `null` if deduplicated (caller should skip starting duplicate work).
     */
    fun beginRequest(targetFloor: Int, seed: Long, nowNs: Long = System.nanoTime()): Long? = synchronized(lock) {
        if (status.isBlocking && activeFloor == targetFloor && activeSeed == seed) {
            return null
        }
        epoch++
        activeFloor = targetFloor
        activeSeed = seed
        startNs = nowNs
        status = LocationLoadStatus(
            phase = LocationLoadPhase.PREPARING,
            progress = 0.05f,
            targetFloor = targetFloor,
            attempt = 1,
            maxAttempts = maxAttempts,
            errorMessage = null,
            genMs = 0f,
            buildMs = 0f,
            uploadMs = 0f,
            totalMs = 0f,
            retries = 0
        )
        return epoch
    }

    fun isCurrent(requestEpoch: Long): Boolean = synchronized(lock) { requestEpoch == epoch }

    fun enterGenerating(requestEpoch: Long, attempt: Int = 1): Boolean = synchronized(lock) {
        if (requestEpoch != epoch) return false
        status = status.copy(
            phase = LocationLoadPhase.GENERATING,
            progress = 0.22f,
            attempt = attempt.coerceIn(1, maxAttempts),
            retries = (attempt - 1).coerceAtLeast(0),
            errorMessage = null
        )
        return true
    }

    fun recordGenerationDone(requestEpoch: Long, genMs: Float): Boolean = synchronized(lock) {
        if (requestEpoch != epoch) return false
        status = status.copy(
            phase = LocationLoadPhase.BUILDING,
            progress = 0.48f,
            genMs = genMs.coerceAtLeast(0f),
            errorMessage = null
        )
        return true
    }

    fun enterBuilding(requestEpoch: Long, targetFloor: Int, attempt: Int = status.attempt): Boolean = synchronized(lock) {
        if (requestEpoch != epoch) return false
        status = status.copy(
            phase = LocationLoadPhase.BUILDING,
            progress = 0.50f,
            targetFloor = targetFloor,
            attempt = attempt.coerceIn(1, maxAttempts),
            retries = (attempt - 1).coerceAtLeast(0),
            errorMessage = null
        )
        return true
    }

    fun recordBuildDone(requestEpoch: Long, buildMs: Float): Boolean = synchronized(lock) {
        if (requestEpoch != epoch) return false
        status = status.copy(
            phase = LocationLoadPhase.UPLOADING,
            progress = 0.72f,
            buildMs = buildMs.coerceAtLeast(0f),
            errorMessage = null
        )
        return true
    }

    fun updateUploadProgress(requestEpoch: Long, fraction: Float): Boolean = synchronized(lock) {
        if (requestEpoch != epoch) return false
        val clamped = fraction.coerceIn(0f, 1f)
        status = status.copy(
            phase = LocationLoadPhase.UPLOADING,
            progress = 0.72f + clamped * 0.26f
        )
        return true
    }

    fun markReady(
        requestEpoch: Long,
        uploadMs: Float,
        nowNs: Long = System.nanoTime()
    ): Boolean = synchronized(lock) {
        if (requestEpoch != epoch) return false
        val totalMs = if (startNs > 0L) ((nowNs - startNs).coerceAtLeast(0L) / 1_000_000f) else (status.genMs + status.buildMs + uploadMs)
        status = status.copy(
            phase = LocationLoadPhase.READY,
            progress = 1f,
            uploadMs = uploadMs.coerceAtLeast(0f),
            totalMs = totalMs.coerceAtLeast(0f),
            errorMessage = null
        )
        return true
    }

    fun canRetry(attempt: Int): Boolean = attempt < maxAttempts

    fun markFailed(requestEpoch: Long, message: String, attempt: Int = status.attempt): Boolean = synchronized(lock) {
        if (requestEpoch != epoch) return false
        status = status.copy(
            phase = LocationLoadPhase.FAILED,
            progress = 0f,
            attempt = attempt.coerceIn(1, maxAttempts),
            retries = (attempt - 1).coerceAtLeast(0),
            errorMessage = message.ifBlank { "Не удалось загрузить локацию" }
        )
        return true
    }

    fun cancelActive() = synchronized(lock) {
        epoch++
        activeFloor = 0
        activeSeed = 0L
        status = LocationLoadStatus(
            phase = LocationLoadPhase.READY,
            progress = 1f,
            targetFloor = status.targetFloor,
            attempt = 1,
            maxAttempts = maxAttempts
        )
    }
}
