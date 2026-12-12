package com.lazarus.vision

import kotlin.math.hypot

/**
 * Locks onto the primary foreground user's face so background people walking past
 * cannot hijack MediaPipe's multi-face landmark stream.
 *
 * Pure Kotlin (JVM-testable without Android dependencies).
 */
class PrimaryFaceLock(
    val minFaceHeightNorm: Float = DEFAULT_MIN_FACE_HEIGHT_NORM,
    val maxLockCenterDist: Float = DEFAULT_MAX_LOCK_CENTER_DIST,
    val minSizeRatio: Float = DEFAULT_MIN_SIZE_RATIO,
    val maxSizeRatio: Float = DEFAULT_MAX_SIZE_RATIO,
    val unlockAfterMissedFrames: Int = DEFAULT_UNLOCK_AFTER_MISSED_FRAMES,
) {
    data class FaceCandidate(
        val index: Int,
        val minX: Float,
        val minY: Float,
        val maxX: Float,
        val maxY: Float,
    ) {
        val width: Float get() = maxX - minX
        val height: Float get() = maxY - minY
        val area: Float get() = width.coerceAtLeast(0f) * height.coerceAtLeast(0f)
        val centerX: Float get() = (minX + maxX) * 0.5f
        val centerY: Float get() = (minY + maxY) * 0.5f

        fun isValid(minHeight: Float): Boolean =
            minX.isFinite() && minY.isFinite() && maxX.isFinite() && maxY.isFinite() &&
                width > 0f && height >= minHeight
    }

    data class Selection(
        val index: Int,
        val faceSwitched: Boolean,
    )

    private var lockedBox: FaceCandidate? = null
    private var hadPriorLock = false
    private var missedFrames = 0

    val isLocked: Boolean get() = lockedBox != null
    val currentMissedFrames: Int get() = missedFrames

    fun reset() {
        lockedBox = null
        hadPriorLock = false
        missedFrames = 0
    }

    fun select(candidates: List<FaceCandidate>): Selection? {
        val valid = candidates.filter { it.isValid(minFaceHeightNorm) }
        val locked = lockedBox
        if (locked == null) {
            return acquireFresh(valid)
        }

        val match = findMatchingCandidate(locked, valid)
        if (match != null) {
            lockedBox = match
            missedFrames = 0
            return Selection(index = match.index, faceSwitched = false)
        }

        missedFrames++
        if (missedFrames < unlockAfterMissedFrames.coerceAtLeast(1)) {
            return null
        }

        lockedBox = null
        missedFrames = 0
        hadPriorLock = true
        return acquireFresh(valid)
    }

    private fun acquireFresh(valid: List<FaceCandidate>): Selection? {
        if (valid.isEmpty()) return null
        val best = valid.maxByOrNull { prominenceScore(it) } ?: return null
        val switched = hadPriorLock
        lockedBox = best
        hadPriorLock = true
        missedFrames = 0
        return Selection(index = best.index, faceSwitched = switched)
    }

    private fun findMatchingCandidate(
        locked: FaceCandidate,
        valid: List<FaceCandidate>,
    ): FaceCandidate? {
        var best: FaceCandidate? = null
        var bestDist = Float.POSITIVE_INFINITY
        val lockedHeight = locked.height.coerceAtLeast(1e-4f)
        for (c in valid) {
            val dist = hypot(c.centerX - locked.centerX, c.centerY - locked.centerY)
            if (dist > maxLockCenterDist) continue
            val ratio = c.height / lockedHeight
            if (ratio < minSizeRatio || ratio > maxSizeRatio) continue
            if (dist < bestDist || (dist == bestDist && best != null && c.area > best.area)) {
                best = c
                bestDist = dist
            }
        }
        return best
    }

    private fun prominenceScore(c: FaceCandidate): Float {
        val distFromCenter = hypot(c.centerX - 0.5f, c.centerY - 0.5f)
        val centerWeight = (1f - 0.8f * distFromCenter).coerceAtLeast(0.05f)
        return c.area * centerWeight
    }

    companion object {
        const val DEFAULT_MIN_FACE_HEIGHT_NORM = 0.14f
        const val DEFAULT_MAX_LOCK_CENTER_DIST = 0.18f
        const val DEFAULT_MIN_SIZE_RATIO = 0.55f
        const val DEFAULT_MAX_SIZE_RATIO = 1.80f
        const val DEFAULT_UNLOCK_AFTER_MISSED_FRAMES = 5
    }
}
