package com.lazarus.gaze

import com.lazarus.contracts.CalibrationStep
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeSelector
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Calibrated, blink-gated Left / Centre / Right / Up-Retry dwell selector.
 *
 * Pure Kotlin, driven only by frame timestamps (no wall clock), so it is deterministic in
 * JVM unit tests. Not thread-safe: call from a single frame-processing thread.
 *
 * Safety rules implemented here:
 * - Blink gate: frames with either eyelid > [BLINK_GATE] never increment or confirm dwell.
 * - Centre Re-Arm Rule: when selection becomes active (or after [resetDwell] / a confirm)
 *   with eyes already resting on CENTER, CENTER dwell is blocked until gaze leaves CENTER
 *   and returns, or eyes stay steady on CENTER for `centerSettleGraceMs`.
 * - One-shot confirm followed by a [CONFIRM_COOLDOWN_MS] cooldown.
 */
class GazeSelectorImpl(
    initialProfile: GazeCalibrationProfile = DEFAULT_PROFILE,
) : GazeSelector {

    private var profile: GazeCalibrationProfile = initialProfile

    // ---------------------------------------------------------------- fusion (EMA) state
    private var emaValue = 0f
    private var emaValid = false
    private var lastFusionTs: Long? = null
    private var lastFused = 0f

    // ---------------------------------------------------------------- calibration state
    /** Current step of the 5-second calibration flow. */
    var currentCalibrationStep: CalibrationStep = CalibrationStep.CENTER
        private set

    /** Calibration progress in `0f..1f`. */
    var calibrationProgress: Float = 0f
        private set

    /**
     * True if the most recent completed calibration had enough non-blink samples in every
     * bucket and was applied. False before any calibration, or if the last one was rejected
     * (the previous profile is then kept).
     */
    var lastCalibrationValid: Boolean = false
        private set

    /** Diagnostic snapshot of the most recent completed calibration (medians, sample counts, profile). */
    var lastCalibrationDiagnostics: CalibrationDiagnostics? = null
        private set

    private var calibrating = false
    private var calibStartTs: Long? = null
    private val calibBuckets = Array(3) { ArrayList<CalibSample>() }
    private val calibCenterUpSamples = ArrayList<CalibSample>()

    // ---------------------------------------------------------------- selector state
    private var wasActive = false
    private var lastTs: Long? = null
    private var zone = GazeZone.NONE
    private var dwellZone = GazeZone.NONE
    private var dwellMs = 0L
    private var cooldownUntilMs = Long.MIN_VALUE
    private var centerArmed = false
    private var pendingArmEval = true
    private var settleMs = 0L
    private var awayMs = 0L
    private var blinkStartTs: Long? = null

    // ---------------------------------------------------------------- speak-chip state
    private var chipWasEnabled = false
    private var chipLastTs: Long? = null
    private var chipDown = false
    private var chipArmed = false
    private var chipPendingArm = true
    private var chipDwellMs = 0L
    private var chipCooldownUntilMs = Long.MIN_VALUE
    private var chipBlinkStartTs: Long? = null

    private val doubleBlink = DoubleBlinkDetector()

    // =================================================================== public API

    fun getCalibrationProfile(): GazeCalibrationProfile = profile

    /** Last EMA-smoothed fused horizontal gaze value (or raw value while EMA is uninitialised). */
    fun lastFusedSignal(): Float = lastFused

    override fun setCalibration(profile: GazeCalibrationProfile) {
        this.profile = profile
        resetDwell()
    }

    /** Face/eyes lost: drop smoothing history, dwell, arming and blink trackers. */
    fun onFaceLost() {
        emaValid = false
        lastFusionTs = null
        resetSelectorTracking()
        lastTs = null
        resetChip()
        chipLastTs = null
        doubleBlink.reset()
    }

    override fun resetDwell() {
        dwellMs = 0L
        dwellZone = GazeZone.NONE
        settleMs = 0L
        awayMs = 0L
        centerArmed = false
        pendingArmEval = true
        blinkStartTs = null
    }

    // ------------------------------------------------------------------- calibration

    override fun startCalibration() {
        calibrating = true
        calibStartTs = null
        calibBuckets.forEach { it.clear() }
        calibCenterUpSamples.clear()
        currentCalibrationStep = CalibrationStep.CENTER
        calibrationProgress = 0f
    }

    override fun feedCalibrationFrame(frame: GazeRawFrame): Float {
        if (!calibrating) {
            if (currentCalibrationStep == CalibrationStep.COMPLETE) return 1f
            startCalibration() // lenient: first fed frame starts calibration
        }
        fuse(frame)
        val start = calibStartTs ?: frame.timestampMs.also { calibStartTs = it }
        val elapsed = frame.timestampMs - start
        if (elapsed < 0) {
            // Timestamps went backwards: restart cleanly from this frame.
            startCalibration()
            calibStartTs = frame.timestampMs
            return feedCalibrationFrame(frame)
        }
        if (elapsed >= CALIBRATION_TOTAL_MS) {
            finishCalibration()
            return 1f
        }
        val stepIndex = (elapsed / CALIBRATION_STEP_MS).toInt()
        currentCalibrationStep = CALIBRATION_STEPS[stepIndex]
        calibrationProgress = (elapsed.toFloat() / CALIBRATION_TOTAL_MS).coerceIn(0f, 1f)
        if (frame.blinkLeft <= CALIB_BLINK_REJECT && frame.blinkRight <= CALIB_BLINK_REJECT) {
            val offsetInStep = elapsed - stepIndex * CALIBRATION_STEP_MS
            calibBuckets[stepIndex].add(CalibSample(offsetInStep, rawFusedGaze(frame)))
            if (stepIndex == 0 && frame.lookUpBlendshape.isFinite()) {
                calibCenterUpSamples.add(CalibSample(offsetInStep, frame.lookUpBlendshape))
            }
        }
        return calibrationProgress
    }

    private fun finishCalibration() {
        calibrating = false
        currentCalibrationStep = CalibrationStep.COMPLETE
        calibrationProgress = 1f
        val centerMed = robustMedian(calibBuckets[0])
        val leftMed = robustMedian(calibBuckets[1])
        val rightMed = robustMedian(calibBuckets[2])
        val centerUpMed = robustMedian(calibCenterUpSamples)
        val cCount = calibBuckets[0].size
        val lCount = calibBuckets[1].size
        val rCount = calibBuckets[2].size
        if (centerMed == null || leftMed == null || rightMed == null) {
            lastCalibrationValid = false
            lastCalibrationDiagnostics = CalibrationDiagnostics(
                valid = false,
                centerSamples = cCount,
                leftSamples = lCount,
                rightSamples = rCount,
                centerMed = centerMed,
                leftMed = leftMed,
                rightMed = rightMed,
                centerUpMed = centerUpMed,
                profile = profile,
            )
            return
        }
        val leftSpan = centerMed - leftMed
        val rightSpan = rightMed - centerMed
        if (leftSpan < MIN_CALIB_EXCURSION || rightSpan < MIN_CALIB_EXCURSION) {
            lastCalibrationValid = false
            lastCalibrationDiagnostics = CalibrationDiagnostics(
                valid = false,
                centerSamples = cCount,
                leftSamples = lCount,
                rightSamples = rCount,
                centerMed = centerMed,
                leftMed = leftMed,
                rightMed = rightMed,
                centerUpMed = centerUpMed,
                profile = profile,
            )
            return
        }
        val calibratedUp = if (centerUpMed != null) {
            (centerUpMed + UP_CALIB_MARGIN).coerceIn(MIN_UP_THRESHOLD, MAX_UP_THRESHOLD)
        } else {
            profile.upThreshold
        }
        val newProfile = profile.copy(
            centerBaseline = centerMed,
            leftThreshold = min(centerMed - THRESHOLD_FRACTION * leftSpan, centerMed - MIN_THRESHOLD_OFFSET),
            rightThreshold = max(centerMed + THRESHOLD_FRACTION * rightSpan, centerMed + MIN_THRESHOLD_OFFSET),
            upThreshold = calibratedUp,
        )
        lastCalibrationValid = true
        setCalibration(newProfile)
        lastCalibrationDiagnostics = CalibrationDiagnostics(
            valid = true,
            centerSamples = cCount,
            leftSamples = lCount,
            rightSamples = rCount,
            centerMed = centerMed,
            leftMed = leftMed,
            rightMed = rightMed,
            centerUpMed = centerUpMed,
            profile = newProfile,
        )
    }

    // ------------------------------------------------------------------- selection

    override fun processFrame(frame: GazeRawFrame, selectionActive: Boolean): GazeUiState {
        val ts = frame.timestampMs
        val doubleBlinkNow = doubleBlink.update(frame)
        val g = fuse(frame)

        val prev = lastTs
        val dt: Long
        if (prev == null || ts < prev || ts - prev > GAP_RESET_MS) {
            resetSelectorTracking()
            dt = 0L
        } else {
            dt = (ts - prev).coerceIn(MIN_DT_MS, MAX_DT_MS)
        }
        lastTs = ts

        if (!selectionActive) {
            wasActive = false
            resetSelectorTracking()
            return GazeUiState(GazeZone.NONE, 0f, null, doubleBlinkNow, centerArmed = false)
        }
        if (!wasActive) {
            wasActive = true
            resetDwell()
        }

        if (isBlinking(frame)) {
            // Blink gate: freeze everything; a long blink wipes dwell and settle progress.
            val start = blinkStartTs ?: ts.also { blinkStartTs = it }
            settleMs = 0L
            if (ts - start > LONG_BLINK_MS) dwellMs = 0L
            return uiState(null, doubleBlinkNow)
        }
        blinkStartTs = null

        val z = classify(g, frame.lookUpBlendshape, zone)
        zone = z
        updateArming(z, dt)

        when {
            z == GazeZone.NONE -> dwellMs = max(0L, dwellMs - 2 * dt)
            z == GazeZone.CENTER && !centerArmed -> {
                dwellMs = 0L
                dwellZone = GazeZone.NONE
            }
            ts < cooldownUntilMs -> {
                dwellMs = 0L
                dwellZone = z
            }
            z == dwellZone -> dwellMs += dt
            else -> {
                dwellMs -= 2 * dt
                if (dwellMs <= 0L) {
                    dwellMs = 0L
                    dwellZone = z
                }
            }
        }

        var confirmed: GazeZone? = null
        if (z != GazeZone.NONE && z == dwellZone && dwellMs >= profile.dwellDurationMs) {
            confirmed = z
            dwellMs = 0L
            dwellZone = GazeZone.NONE
            cooldownUntilMs = ts + CONFIRM_COOLDOWN_MS
            // Re-require centre arming for the next pick.
            centerArmed = false
            pendingArmEval = true
            settleMs = 0L
            awayMs = 0L
        }
        return uiState(confirmed, doubleBlinkNow)
    }

    /**
     * Hands-free Speak chip (use only in LISTENING_LIPS, never in GAZE_CONFIRMING).
     *
     * Emits `confirmedZone = DOWN_SPEAK` once after a blink-gated [SPEAK_CHIP_DWELL_MS] (~2 s)
     * downward dwell on the bottom Speak button, followed by a [SPEAK_CHIP_COOLDOWN_MS] cooldown.
     * To prevent accidental speech, gaze must lift above the down band before the chip can fire
     * again, and if eyes are already down when the chip becomes enabled they must first lift.
     * `centerArmed` in the returned state reports this chip arming flag.
     */
    fun processSpeakChipFrame(frame: GazeRawFrame, sentenceNonEmpty: Boolean): GazeUiState {
        val ts = frame.timestampMs
        val doubleBlinkNow = doubleBlink.update(frame)
        fuse(frame)

        val prev = chipLastTs
        val dt: Long
        if (prev == null || ts < prev || ts - prev > GAP_RESET_MS) {
            resetChip()
            dt = 0L
        } else {
            dt = (ts - prev).coerceIn(MIN_DT_MS, MAX_DT_MS)
        }
        chipLastTs = ts

        if (!sentenceNonEmpty) {
            chipWasEnabled = false
            resetChip()
            return GazeUiState(GazeZone.NONE, 0f, null, doubleBlinkNow, centerArmed = false)
        }
        if (!chipWasEnabled) {
            chipWasEnabled = true
            resetChip()
        }

        if (isSpeakChipBlinking(frame)) {
            val start = chipBlinkStartTs ?: ts.also { chipBlinkStartTs = it }
            if (ts - start > LONG_BLINK_MS) chipDwellMs = 0L
            return chipState(null, doubleBlinkNow)
        }
        chipBlinkStartTs = null

        val lookDown = if (frame.lookDownBlendshape.isFinite()) frame.lookDownBlendshape else 0f
        val down = lookDown >= DEFAULT_DOWN_THRESHOLD ||
            (chipDown && lookDown >= DEFAULT_DOWN_THRESHOLD - DOWN_HYSTERESIS)
        chipDown = down
        if (chipPendingArm) {
            chipPendingArm = false
            chipArmed = !down
        } else if (!down) {
            chipArmed = true
        }

        if (down && chipArmed && ts >= chipCooldownUntilMs) {
            chipDwellMs += dt
        } else {
            chipDwellMs = max(0L, chipDwellMs - 2 * dt)
        }

        var confirmed: GazeZone? = null
        if (chipDwellMs >= SPEAK_CHIP_DWELL_MS) {
            confirmed = GazeZone.DOWN_SPEAK
            chipDwellMs = 0L
            chipCooldownUntilMs = ts + SPEAK_CHIP_COOLDOWN_MS
            chipArmed = false
        }
        return chipState(confirmed, doubleBlinkNow)
    }

    // =================================================================== internals

    private fun uiState(confirmed: GazeZone?, doubleBlinkNow: Boolean): GazeUiState {
        val progress = if (zone != GazeZone.NONE && zone == dwellZone) {
            (dwellMs.toFloat() / profile.dwellDurationMs).coerceIn(0f, 1f)
        } else {
            0f
        }
        return GazeUiState(
            activeZone = zone,
            dwellProgress = if (confirmed != null) 1f else progress,
            confirmedZone = confirmed,
            doubleBlinkDetected = doubleBlinkNow,
            centerArmed = centerArmed,
        )
    }

    private fun chipState(confirmed: GazeZone?, doubleBlinkNow: Boolean): GazeUiState = GazeUiState(
        activeZone = if (chipDown) GazeZone.DOWN_SPEAK else GazeZone.NONE,
        dwellProgress = if (confirmed != null) 1f else
            (chipDwellMs.toFloat() / SPEAK_CHIP_DWELL_MS).coerceIn(0f, 1f),
        confirmedZone = confirmed,
        doubleBlinkDetected = doubleBlinkNow,
        centerArmed = chipArmed,
    )

    /**
     * Arming rule. At (re)activation, eyes on LEFT/RIGHT/UP arm immediately. Eyes on CENTER
     * (or in the NONE deadband, which is usually boundary jitter of resting eyes) start
     * unarmed. Unarmed -> armed when gaze is clearly off CENTER (LEFT/RIGHT/UP, or NONE for
     * at least [MIN_AWAY_MS]) or when CENTER is held without blinking for the settle grace.
     */
    private fun updateArming(z: GazeZone, dt: Long) {
        if (pendingArmEval) {
            pendingArmEval = false
            settleMs = 0L
            awayMs = 0L
            centerArmed = z == GazeZone.LEFT || z == GazeZone.RIGHT || z == GazeZone.UP_RETRY
            return
        }
        if (centerArmed) return
        if (z == GazeZone.CENTER) {
            awayMs = 0L
            settleMs += dt
            if (settleMs >= profile.centerSettleGraceMs) centerArmed = true
        } else {
            settleMs = 0L
            awayMs += dt
            if (z != GazeZone.NONE || awayMs >= MIN_AWAY_MS) centerArmed = true
        }
    }

    private fun classify(g: Float, lookUp: Float, previous: GazeZone): GazeZone {
        val p = profile
        if (lookUp >= p.upThreshold ||
            (previous == GazeZone.UP_RETRY && lookUp >= p.upThreshold - UP_HYSTERESIS)
        ) return GazeZone.UP_RETRY

        val leftSpan = abs(p.leftThreshold - p.centerBaseline)
        val rightSpan = abs(p.rightThreshold - p.centerBaseline)
        if (g <= p.leftThreshold ||
            (previous == GazeZone.LEFT && g <= p.leftThreshold + HYSTERESIS_FRACTION * leftSpan)
        ) return GazeZone.LEFT
        if (g >= p.rightThreshold ||
            (previous == GazeZone.RIGHT && g >= p.rightThreshold - HYSTERESIS_FRACTION * rightSpan)
        ) return GazeZone.RIGHT

        val centerHalfWidth = CENTER_BAND_FRACTION * min(leftSpan, rightSpan)
        if (abs(g - p.centerBaseline) <= centerHalfWidth) return GazeZone.CENTER
        return GazeZone.NONE
    }

    /**
     * EMA-smoothed fused signal. Idempotent per timestamp (safe to call from several paths for
     * the same frame). Resets on a > [GAP_RESET_MS] gap or backwards time; holds its value
     * during blink frames so eyelid-closure artefacts do not leak into post-blink frames.
     */
    private fun fuse(frame: GazeRawFrame): Float {
        val ts = frame.timestampMs
        val prev = lastFusionTs
        if (prev != null && ts == prev) return lastFused
        if (prev != null && (ts < prev || ts - prev > GAP_RESET_MS)) emaValid = false
        lastFusionTs = ts
        val raw = rawFusedGaze(frame)
        if (isBlinking(frame)) {
            lastFused = if (emaValid) emaValue else raw
            return lastFused
        }
        if (!emaValid) {
            emaValue = raw
            emaValid = true
        } else {
            emaValue += EMA_BETA * (raw - emaValue)
        }
        lastFused = emaValue
        return lastFused
    }

    private fun resetSelectorTracking() {
        resetDwell()
        zone = GazeZone.NONE
    }

    private fun resetChip() {
        chipDown = false
        chipArmed = false
        chipPendingArm = true
        chipDwellMs = 0L
        chipBlinkStartTs = null
    }

    private fun isBlinking(frame: GazeRawFrame): Boolean =
        frame.blinkLeft > BLINK_GATE || frame.blinkRight > BLINK_GATE

    private fun isSpeakChipBlinking(frame: GazeRawFrame): Boolean =
        frame.blinkLeft > SPEAK_CHIP_BLINK_GATE || frame.blinkRight > SPEAK_CHIP_BLINK_GATE

    private class CalibSample(val offsetInStepMs: Long, val value: Float)

    /** Median of a bucket, skipping the first [CALIB_TRANSIT_SKIP_MS] (eye transit) if enough samples remain. */
    private fun robustMedian(samples: List<CalibSample>): Float? {
        val settled = samples.filter { it.offsetInStepMs >= CALIB_TRANSIT_SKIP_MS }
        val use = if (settled.size >= MIN_CALIB_SAMPLES) settled else samples
        if (use.size < MIN_CALIB_SAMPLES) return null
        val sorted = use.map { it.value }.sorted()
        val n = sorted.size
        return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2f
    }

    /**
     * Stretch signal only (never used to confirm words): two distinct blink peaks
     * (`max(blinkLeft, blinkRight) > 0.65`) separated by eyes reopening (`< 0.30`) within 500 ms.
     */
    private class DoubleBlinkDetector {
        private var lastTs: Long? = null
        private var lastResult = false
        private var eyesOpen = false
        private var firstPeakTs: Long? = null

        fun reset() {
            lastTs = null
            lastResult = false
            eyesOpen = false
            firstPeakTs = null
        }

        fun update(frame: GazeRawFrame): Boolean {
            val ts = frame.timestampMs
            val prev = lastTs
            if (prev != null && ts == prev) return lastResult
            if (prev != null && (ts < prev || ts - prev > GAP_RESET_MS)) reset()
            lastTs = ts
            val closure = max(frame.blinkLeft, frame.blinkRight)
            var detected = false
            val first = firstPeakTs
            if (first != null && ts - first > DOUBLE_BLINK_WINDOW_MS) firstPeakTs = null
            if (eyesOpen) {
                if (closure > DOUBLE_BLINK_PEAK) {
                    eyesOpen = false
                    val f = firstPeakTs
                    if (f != null) {
                        detected = true
                        firstPeakTs = null
                    } else {
                        firstPeakTs = ts
                    }
                }
            } else if (closure < DOUBLE_BLINK_OPEN) {
                eyesOpen = true
            }
            lastResult = detected
            return detected
        }
    }

    data class CalibrationDiagnostics(
        val valid: Boolean,
        val centerSamples: Int,
        val leftSamples: Int,
        val rightSamples: Int,
        val centerMed: Float?,
        val leftMed: Float?,
        val rightMed: Float?,
        val centerUpMed: Float?,
        val profile: GazeCalibrationProfile,
    )

    companion object {
        const val DEFAULT_UP_THRESHOLD = 0.30f
        const val HEAD_YAW_WEIGHT = 0.003f

        val DEFAULT_PROFILE: GazeCalibrationProfile = GazeCalibrationProfile(
            centerBaseline = 0f,
            leftThreshold = -0.12f,
            rightThreshold = 0.12f,
            upThreshold = DEFAULT_UP_THRESHOLD,
        )

        /** Un-smoothed fused horizontal gaze: `0.55*iris + 0.45*(lookRight-lookLeft) - 0.003*yawDeg`. */
        fun rawFusedGaze(frame: GazeRawFrame): Float {
            val blendGaze = frame.lookRightBlendshape - frame.lookLeftBlendshape
            return 0.55f * frame.irisHorizontalRatio + 0.45f * blendGaze - HEAD_YAW_WEIGHT * frame.headYawDeg
        }

        const val EMA_BETA = 0.35f
        const val GAP_RESET_MS = 500L
        const val MIN_DT_MS = 1L
        const val MAX_DT_MS = 150L

        const val CALIBRATION_STEP_MS = 1500L
        const val CALIBRATION_TOTAL_MS = 4500L
        const val CALIB_BLINK_REJECT = 0.45f
        const val CALIB_TRANSIT_SKIP_MS = 250L
        const val MIN_CALIB_SAMPLES = 5
        const val MIN_CALIB_EXCURSION = 0.03f
        const val THRESHOLD_FRACTION = 0.50f
        const val MIN_THRESHOLD_OFFSET = 0.06f
        const val UP_CALIB_MARGIN = 0.16f
        const val MIN_UP_THRESHOLD = 0.24f
        const val MAX_UP_THRESHOLD = 0.42f

        const val BLINK_GATE = 0.50f
        const val SPEAK_CHIP_BLINK_GATE = 0.55f
        const val LONG_BLINK_MS = 450L
        const val HYSTERESIS_FRACTION = 0.20f
        const val CENTER_BAND_FRACTION = 0.55f
        const val UP_HYSTERESIS = 0.05f
        const val DEFAULT_DOWN_THRESHOLD = 0.38f
        const val DOWN_HYSTERESIS = 0.05f
        const val SPEAK_CHIP_DWELL_MS = 2_000L
        const val CONFIRM_COOLDOWN_MS = 600L
        const val SPEAK_CHIP_COOLDOWN_MS = 1_500L
        const val MIN_AWAY_MS = 100L

        const val DOUBLE_BLINK_PEAK = 0.65f
        const val DOUBLE_BLINK_OPEN = 0.30f
        const val DOUBLE_BLINK_WINDOW_MS = 500L

        private val CALIBRATION_STEPS =
            arrayOf(CalibrationStep.CENTER, CalibrationStep.LEFT, CalibrationStep.RIGHT)
    }
}
