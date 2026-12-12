package com.lazarus.gaze

import com.lazarus.contracts.GazeRawFrame

data class EyesClosedUndoState(
    val triggered: Boolean,
    val progress: Float,
    val eyesClosed: Boolean,
    val armed: Boolean,
)

/**
 * Detects a deliberate ~2.0 s both-eyes-closed hold to trigger Undo once per closure.
 *
 * Pure Kotlin, driven strictly by frame timestamps (deterministic on host JVM):
 * - Normal blinks (< 600 ms), single-eye winks, and looking down at Speak never trigger.
 * - One undo per closure: holding eyes closed for 6 s triggers exactly once until both
 *   eyes reopen below [openThreshold].
 * - Enabling while eyes are already closed requires opening both eyes first before arming.
 */
class EyesClosedUndoDetector(
    val holdDurationMs: Long = DEFAULT_HOLD_DURATION_MS,
    val closedThreshold: Float = DEFAULT_CLOSED_THRESHOLD,
    val closedSustainThreshold: Float = DEFAULT_CLOSED_SUSTAIN_THRESHOLD,
    val openThreshold: Float = DEFAULT_OPEN_THRESHOLD,
) {
    private var wasEnabled = false
    private var lastTs: Long? = null
    private var wasClosed = false
    private var closedMs = 0L
    private var firedForCurrentClosure = false
    private var needsOpenBeforeArming = false

    fun reset() {
        wasEnabled = false
        lastTs = null
        wasClosed = false
        closedMs = 0L
        firedForCurrentClosure = false
        needsOpenBeforeArming = false
    }

    fun onFaceLost() {
        closedMs = 0L
        lastTs = null
        if (wasClosed || firedForCurrentClosure) {
            needsOpenBeforeArming = true
        }
        wasClosed = false
    }

    fun update(frame: GazeRawFrame, enabled: Boolean): EyesClosedUndoState {
        val ts = frame.timestampMs
        val prev = lastTs
        val dt: Long
        if (prev == null || ts < prev || ts - prev > GAP_RESET_MS) {
            closedMs = 0L
            if (wasClosed || firedForCurrentClosure) {
                needsOpenBeforeArming = true
            }
            wasClosed = false
            dt = 0L
        } else {
            dt = (ts - prev).coerceIn(MIN_DT_MS, MAX_DT_MS)
        }
        lastTs = ts

        val bl = frame.blinkLeft
        val br = frame.blinkRight
        if (!bl.isFinite() || !br.isFinite()) {
            closedMs = 0L
            wasClosed = false
            return EyesClosedUndoState(triggered = false, progress = 0f, eyesClosed = false, armed = false)
        }

        val bothOpen = bl < openThreshold && br < openThreshold
        val bothClosed = (bl >= closedThreshold && br >= closedThreshold) ||
            (wasClosed && bl >= closedSustainThreshold && br >= closedSustainThreshold)

        if (bothOpen) {
            wasClosed = false
            closedMs = 0L
            firedForCurrentClosure = false
            needsOpenBeforeArming = false
        }

        if (!enabled) {
            wasEnabled = false
            closedMs = 0L
            wasClosed = bothClosed
            return EyesClosedUndoState(triggered = false, progress = 0f, eyesClosed = bothClosed, armed = false)
        }

        if (!wasEnabled) {
            wasEnabled = true
            closedMs = 0L
            if (!bothOpen) {
                needsOpenBeforeArming = true
            }
        }

        if (firedForCurrentClosure || needsOpenBeforeArming) {
            wasClosed = bothClosed
            closedMs = 0L
            return EyesClosedUndoState(triggered = false, progress = 0f, eyesClosed = bothClosed, armed = false)
        }

        if (bothClosed) {
            if (wasClosed) {
                closedMs += dt
            }
            wasClosed = true
            if (closedMs >= holdDurationMs) {
                firedForCurrentClosure = true
                closedMs = 0L
                return EyesClosedUndoState(triggered = true, progress = 1f, eyesClosed = true, armed = false)
            }
            val progress = (closedMs.toFloat() / holdDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            return EyesClosedUndoState(triggered = false, progress = progress, eyesClosed = true, armed = true)
        }

        wasClosed = false
        closedMs = 0L
        return EyesClosedUndoState(triggered = false, progress = 0f, eyesClosed = false, armed = true)
    }

    companion object {
        const val DEFAULT_HOLD_DURATION_MS = 2_000L
        const val DEFAULT_CLOSED_THRESHOLD = 0.65f
        const val DEFAULT_CLOSED_SUSTAIN_THRESHOLD = 0.56f
        const val DEFAULT_OPEN_THRESHOLD = 0.35f
        const val GAP_RESET_MS = 500L
        const val MIN_DT_MS = 1L
        const val MAX_DT_MS = 150L
    }
}
