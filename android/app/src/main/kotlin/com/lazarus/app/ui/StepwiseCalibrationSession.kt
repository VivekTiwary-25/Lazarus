package com.lazarus.app.ui

import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.gaze.GazeSelectorImpl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CalibrationTarget(val zone: GazeZone) {
    CENTRE(GazeZone.CENTER), LEFT(GazeZone.LEFT), RIGHT(GazeZone.RIGHT), UP(GazeZone.UP_RETRY),
}
enum class CalibrationPhase { WAIT_READY, COUNTDOWN, CAPTURING, CAPTURED, TEST, COMPLETE }
enum class CalibrationTestStatus { WAITING, LANDED, MISSED }

private fun idleCalibrationGaze() = GazeUiState(GazeZone.NONE, 0f, null, false, centerArmed = false)

data class StepwiseCalibrationState(
    val target: CalibrationTarget = CalibrationTarget.CENTRE,
    val phase: CalibrationPhase = CalibrationPhase.WAIT_READY,
    val progress: Float = 0f,
    val countdown: Int = 3,
    val faceDetected: Boolean = false,
    val sampleCount: Int = 0,
    val captureValid: Boolean = false,
    val message: String? = null,
    val profile: GazeCalibrationProfile? = null,
    val testTarget: CalibrationTarget? = CalibrationTarget.CENTRE,
    val testResults: Map<CalibrationTarget, CalibrationTestStatus> = emptyMap(),
    val gazeState: GazeUiState = idleCalibrationGaze(),
)

/** App-layer pacing only. Horizontal calibration and verification use the unchanged Core selector.
 * UI ticks and analyzer frames serialize here; the injected monotonic clock is independent of frame time.
 */
class StepwiseCalibrationSession(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private val mutableState = MutableStateFlow(StepwiseCalibrationState())
    val state = mutableState.asStateFlow()
    private val samples = Array(CalibrationTarget.entries.size) { ArrayList<GazeRawFrame>() }
    private var phaseStartMs = 0L
    private var lastSampleTs: Long? = null
    private var testSelector: GazeSelectorImpl? = null
    private val current get() = mutableState.value

    @Synchronized fun onReady() {
        if (current.phase != CalibrationPhase.WAIT_READY) return
        phaseStartMs = nowMs()
        mutableState.value = current.copy(phase = CalibrationPhase.COUNTDOWN, progress = 0f, countdown = 3)
    }

    /** Called even without camera frames, so face loss cannot leave a capture running forever. */
    @Synchronized fun tick() {
        val elapsed = (nowMs() - phaseStartMs).coerceAtLeast(0L)
        if (current.phase == CalibrationPhase.COUNTDOWN) {
            if (elapsed < COUNTDOWN_MS) {
                mutableState.value = current.copy(
                    progress = elapsed.toFloat() / COUNTDOWN_MS,
                    countdown = (3 - elapsed / 1000L).toInt().coerceAtLeast(1),
                )
                return
            }
            phaseStartMs += COUNTDOWN_MS
            mutableState.value = current.copy(phase = CalibrationPhase.CAPTURING, progress = 0f)
        }
        if (current.phase == CalibrationPhase.CAPTURING) {
            val captureElapsed = (nowMs() - phaseStartMs).coerceAtLeast(0L)
            if (captureElapsed >= CAPTURE_MS) {
                val valid = samples[current.target.ordinal].size >= GazeSelectorImpl.MIN_CALIB_SAMPLES
                mutableState.value = current.copy(
                    phase = CalibrationPhase.CAPTURED, progress = 1f, captureValid = valid,
                    message = if (valid) null else "Not enough clear samples. Face the camera and redo this step.",
                )
            } else {
                mutableState.value = current.copy(progress = captureElapsed.toFloat() / CAPTURE_MS)
            }
        }
    }

    @Synchronized fun onTelemetry(telemetry: FrameTelemetry) {
        tick()
        mutableState.value = current.copy(faceDetected = telemetry.faceDetected)
        val frame = telemetry.gazeRawSignal
        if (!telemetry.faceDetected || !telemetry.eyesTracked || frame == null || !frame.isFinite()) {
            testSelector?.onFaceLost()
            if (current.phase == CalibrationPhase.TEST) {
                mutableState.value = current.copy(gazeState = idleCalibrationGaze())
            }
            return
        }
        when (current.phase) {
            CalibrationPhase.CAPTURING -> {
                if (frame.isNonBlink() && (lastSampleTs == null || frame.timestampMs > lastSampleTs!!)) {
                    samples[current.target.ordinal].add(frame)
                    lastSampleTs = frame.timestampMs
                    mutableState.value = current.copy(sampleCount = samples[current.target.ordinal].size)
                }
            }
            CalibrationPhase.TEST -> {
                val gaze = testSelector!!.processFrame(frame, selectionActive = true)
                mutableState.value = current.copy(gazeState = gaze)
                val target = current.testTarget
                if (target != null && gaze.confirmedZone == target.zone) {
                    mutableState.value = current.copy(testResults = current.testResults + (target to CalibrationTestStatus.LANDED))
                    advanceTest()
                }
            }
            else -> Unit
        }
    }

    @Synchronized fun onNext() {
        if (current.phase != CalibrationPhase.CAPTURED || !current.captureValid) return
        if (current.target != CalibrationTarget.UP) {
            enterTarget(CalibrationTarget.entries[current.target.ordinal + 1])
            return
        }
        val selector = GazeSelectorImpl()
        selector.startCalibration()
        // Use actual Core bucket boundaries, not the nominal "5-second" UI duration.
        for (target in CalibrationTarget.entries.take(3)) {
            val bucket = samples[target.ordinal]
            val start = target.ordinal * GazeSelectorImpl.CALIBRATION_STEP_MS
            val span = GazeSelectorImpl.CALIBRATION_STEP_MS - 10L
            bucket.forEachIndexed { index, frame ->
                val timestamp = start + index * span / (bucket.size - 1).coerceAtLeast(1)
                selector.feedCalibrationFrame(frame.copy(timestampMs = timestamp))
            }
        }
        selector.feedCalibrationFrame(samples[0].first().copy(timestampMs = 5005L))
        if (!selector.lastCalibrationValid) {
            mutableState.value = current.copy(message = "The gaze directions were too similar. Please redo calibration.")
            return
        }
        val horizontal = selector.getCalibrationProfile()
        val centerUp = samples[CalibrationTarget.CENTRE.ordinal].map { it.lookUpBlendshape }
        val up = samples[CalibrationTarget.UP.ordinal].map { it.lookUpBlendshape }
        val centerMedian = centerUp.median()
        val upMedian = up.median()
        val profile = if (centerUp.size >= 5 && up.size >= 5 && upMedian > centerMedian + 0.08f) {
            horizontal.copy(upThreshold = (centerMedian + 0.55f * (upMedian - centerMedian)).coerceIn(0.18f, 0.65f))
        } else horizontal
        testSelector = GazeSelectorImpl(profile)
        mutableState.value = current.copy(
            phase = CalibrationPhase.TEST, profile = profile, progress = 0f, message = null,
            testTarget = CalibrationTarget.CENTRE,
            testResults = CalibrationTarget.entries.associateWith { CalibrationTestStatus.WAITING },
            gazeState = idleCalibrationGaze(),
        )
    }

    @Synchronized fun onRedoStep() {
        if (current.phase == CalibrationPhase.CAPTURED) enterTarget(current.target)
    }

    @Synchronized fun onRedoCalibration() {
        samples.forEach { it.clear() }
        lastSampleTs = null
        testSelector = null
        mutableState.value = StepwiseCalibrationState(faceDetected = current.faceDetected)
    }

    @Synchronized fun onTestNext() {
        if (current.phase != CalibrationPhase.TEST) return
        val target = current.testTarget ?: return
        mutableState.value = current.copy(testResults = current.testResults + (target to CalibrationTestStatus.MISSED))
        advanceTest()
    }

    @Synchronized fun onDone(): GazeCalibrationProfile? {
        if (current.phase != CalibrationPhase.TEST) return null
        val profile = current.profile ?: return null
        complete(profile)
        return profile
    }

    @Synchronized fun onSkip(): GazeCalibrationProfile {
        complete(GazeSelectorImpl.DEFAULT_PROFILE)
        return GazeSelectorImpl.DEFAULT_PROFILE
    }

    private fun complete(profile: GazeCalibrationProfile) {
        samples.forEach { it.clear() }
        testSelector = null
        mutableState.value = current.copy(phase = CalibrationPhase.COMPLETE, profile = profile, gazeState = idleCalibrationGaze())
    }

    private fun enterTarget(target: CalibrationTarget) {
        samples[target.ordinal].clear()
        lastSampleTs = null
        mutableState.value = StepwiseCalibrationState(target = target, faceDetected = current.faceDetected)
    }

    private fun advanceTest() {
        val target = current.testTarget ?: return
        mutableState.value = current.copy(testTarget = CalibrationTarget.entries.getOrNull(target.ordinal + 1))
        testSelector?.resetDwell()
    }

    private fun List<Float>.median(): Float {
        val sorted = sorted()
        val middle = size / 2
        return if (size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2f
    }

    private fun GazeRawFrame.isNonBlink() =
        blinkLeft <= GazeSelectorImpl.CALIB_BLINK_REJECT && blinkRight <= GazeSelectorImpl.CALIB_BLINK_REJECT

    private fun GazeRawFrame.isFinite() = irisHorizontalRatio.isFinite() && lookLeftBlendshape.isFinite() &&
        lookRightBlendshape.isFinite() && lookUpBlendshape.isFinite() && blinkLeft.isFinite() &&
        blinkRight.isFinite() && headYawDeg.isFinite()

    companion object {
        const val COUNTDOWN_MS = 3000L
        const val CAPTURE_MS = 1500L
    }
}
