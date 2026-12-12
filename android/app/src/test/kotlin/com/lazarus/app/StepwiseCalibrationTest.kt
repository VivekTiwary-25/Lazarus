package com.lazarus.app

import com.lazarus.app.data.CalibrationProfileStore
import com.lazarus.app.ui.CalibrationPhase
import com.lazarus.app.ui.CalibrationTarget
import com.lazarus.app.ui.CalibrationTestStatus
import com.lazarus.app.ui.StepwiseCalibrationSession
import com.lazarus.contracts.*
import com.lazarus.gaze.GazeSelectorImpl
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StepwiseCalibrationTest {
    @get:Rule val temp = TemporaryFolder()

    /** Synthetic eye signals, not recognition or accuracy measurements. */
    private class Driver {
        var now = 0L
        var frameTime = 0L
        val session = StepwiseCalibrationSession { now }
        fun advance(ms: Long) { now += ms; session.tick() }
        fun feed(target: CalibrationTarget, up: Float = if (target == CalibrationTarget.UP) 0.7f else 0.1f,
                 blink: Float = 0f, face: Boolean = true, eyes: Boolean = true, x: Float? = null) {
            frameTime += 50L
            session.onTelemetry(telemetry(frame(frameTime, target, up, blink, x), face, eyes))
        }
        fun capture(target: CalibrationTarget, up: Float = if (target == CalibrationTarget.UP) 0.7f else 0.1f) {
            assertEquals(target, session.state.value.target)
            session.onReady()
            advance(3000L)
            repeat(20) { feed(target, up); advance(50L) }
            advance(500L)
            assertEquals(CalibrationPhase.CAPTURED, session.state.value.phase)
            assertTrue(session.state.value.captureValid)
        }
        fun calibrate(centerUp: Float = 0.1f, up: Float = 0.7f) {
            CalibrationTarget.entries.forEach {
                capture(it, if (it == CalibrationTarget.UP) up else centerUp)
                session.onNext()
            }
            assertEquals(CalibrationPhase.TEST, session.state.value.phase)
        }
    }

    @Test fun everyTargetWaitsForReadyAndNextNeverAutoAdvances() {
        val d = Driver()
        CalibrationTarget.entries.forEach { target ->
            assertEquals(target, d.session.state.value.target)
            assertEquals(CalibrationPhase.WAIT_READY, d.session.state.value.phase)
            repeat(100) { d.feed(target); d.advance(100L) }
            assertEquals(CalibrationPhase.WAIT_READY, d.session.state.value.phase)
            assertEquals(0, d.session.state.value.sampleCount)
            d.session.onNext()
            assertEquals(target, d.session.state.value.target)
            assertNull(d.session.onDone())
            d.capture(target)
            d.advance(60_000L)
            assertEquals(CalibrationPhase.CAPTURED, d.session.state.value.phase)
            assertEquals(target, d.session.state.value.target)
            d.session.onNext()
        }
        assertEquals(CalibrationPhase.TEST, d.session.state.value.phase)
    }

    @Test fun countdownShowsThreeTwoOneAndCaptureUsesItsOwnWindow() {
        val d = Driver()
        d.session.onReady()
        assertEquals(3, d.session.state.value.countdown)
        d.advance(1000L)
        assertEquals(2, d.session.state.value.countdown)
        assertEquals(1f / 3f, d.session.state.value.progress, 0.001f)
        d.session.onReady() // Double tap cannot restart the countdown.
        d.feed(CalibrationTarget.CENTRE)
        d.advance(1000L)
        assertEquals(1, d.session.state.value.countdown)
        assertEquals(0, d.session.state.value.sampleCount)
        d.advance(999L)
        assertEquals(CalibrationPhase.COUNTDOWN, d.session.state.value.phase)
        d.advance(1L)
        assertEquals(CalibrationPhase.CAPTURING, d.session.state.value.phase)
        repeat(5) { d.feed(CalibrationTarget.CENTRE) }
        d.advance(1499L)
        assertEquals(CalibrationPhase.CAPTURING, d.session.state.value.phase)
        d.advance(1L)
        assertEquals(CalibrationPhase.CAPTURED, d.session.state.value.phase)
        assertTrue(d.session.state.value.captureValid)
    }

    @Test fun invalidFramesNeverCountAndFailedCaptureCanOnlyRetryOrSkip() {
        val d = Driver()
        d.session.onReady()
        d.advance(3000L)
        repeat(5) {
            d.feed(CalibrationTarget.CENTRE, face = false)
            d.feed(CalibrationTarget.CENTRE, eyes = false)
            d.feed(CalibrationTarget.CENTRE, blink = 0.8f)
            d.feed(CalibrationTarget.CENTRE, x = Float.NaN)
            d.feed(CalibrationTarget.CENTRE, up = Float.POSITIVE_INFINITY)
        }
        d.advance(1500L)
        assertFalse(d.session.state.value.captureValid)
        assertEquals(0, d.session.state.value.sampleCount)
        assertNotNull(d.session.state.value.message)
        d.session.onNext()
        assertEquals(CalibrationTarget.CENTRE, d.session.state.value.target)
        d.session.onRedoStep()
        assertEquals(CalibrationPhase.WAIT_READY, d.session.state.value.phase)
        d.capture(CalibrationTarget.CENTRE)
        assertTrue(d.session.state.value.captureValid)
    }

    @Test fun fourSamplesAreTooFewAndMissingFramesStillFinishCapture() {
        val d = Driver()
        d.session.onReady()
        d.advance(3000L)
        repeat(4) { d.feed(CalibrationTarget.CENTRE) }
        d.advance(1500L)
        assertFalse(d.session.state.value.captureValid)
        d.session.onRedoStep()
        d.session.onReady()
        d.advance(4500L)
        assertEquals(CalibrationPhase.CAPTURED, d.session.state.value.phase)
        assertFalse(d.session.state.value.captureValid)
        assertEquals(0, d.session.state.value.sampleCount)
    }

    @Test fun duplicateAndBackwardCameraFramesCannotInflateSampleCount() {
        val d = Driver()
        d.session.onReady()
        d.advance(3000L)
        repeat(10) { d.session.onTelemetry(telemetry(frame(100L, CalibrationTarget.CENTRE))) }
        d.session.onTelemetry(telemetry(frame(99L, CalibrationTarget.CENTRE)))
        d.advance(1500L)
        assertEquals(1, d.session.state.value.sampleCount)
        assertFalse(d.session.state.value.captureValid)
    }

    @Test fun horizontalProfileExactlyMatchesUntouchedCoreReplayAndUpUsesMedian() {
        val d = Driver()
        d.calibrate()
        val core = GazeSelectorImpl()
        core.startCalibration()
        CalibrationTarget.entries.take(3).forEach { target ->
            repeat(20) { index ->
                val ts = target.ordinal * GazeSelectorImpl.CALIBRATION_STEP_MS +
                    index * (GazeSelectorImpl.CALIBRATION_STEP_MS - 10L) / 19L
                core.feedCalibrationFrame(frame(ts, target))
            }
        }
        core.feedCalibrationFrame(frame(5005L, CalibrationTarget.CENTRE))
        assertTrue(core.lastCalibrationValid)
        val profile = d.session.state.value.profile!!
        val expected = core.getCalibrationProfile()
        assertEquals(expected.centerBaseline, profile.centerBaseline, 0f)
        assertEquals(expected.leftThreshold, profile.leftThreshold, 0f)
        assertEquals(expected.rightThreshold, profile.rightThreshold, 0f)
        assertEquals(0.43f, profile.upThreshold, 0.0001f)
        assertEquals(900L, profile.centerSettleGraceMs)
        assertTrue(CalibrationProfileStore.isValid(profile))
    }

    @Test fun upWithoutExcursionKeepsCoreThresholdAndRefinementClampsSafely() {
        val unchanged = Driver().apply { calibrate(centerUp = 0.1f, up = 0.17f) }.session.state.value.profile!!
        val core = GazeSelectorImpl()
        core.startCalibration()
        CalibrationTarget.entries.take(3).forEach { target ->
            repeat(20) { index ->
                core.feedCalibrationFrame(frame(target.ordinal * GazeSelectorImpl.CALIBRATION_STEP_MS + index * 50L, target))
            }
        }
        core.feedCalibrationFrame(frame(5005L, CalibrationTarget.CENTRE))
        assertEquals(core.getCalibrationProfile().upThreshold, unchanged.upThreshold, 0f)
        val low = Driver().apply { calibrate(centerUp = 0f, up = 0.1f) }.session.state.value.profile!!
        val high = Driver().apply { calibrate(centerUp = 0.5f, up = 1f) }.session.state.value.profile!!
        assertEquals(0.18f, low.upThreshold, 0f)
        assertEquals(0.65f, high.upThreshold, 0f)
    }

    @Test fun upMedianRejectsBlinkOutliersAndNotJustLastFrame() {
        val d = Driver()
        CalibrationTarget.entries.take(3).forEach { d.capture(it); d.session.onNext() }
        d.session.onReady()
        d.advance(3000L)
        repeat(10) { d.feed(CalibrationTarget.UP, up = 0.7f) }
        repeat(50) { d.feed(CalibrationTarget.UP, up = 0f, blink = 0.8f) }
        d.feed(CalibrationTarget.UP, up = 0.2f)
        d.advance(1500L)
        d.session.onNext()
        assertEquals(0.43f, d.session.state.value.profile!!.upThreshold, 0.0001f)
    }

    @Test fun redoStepReplacesOnlyItsSamples() {
        val d = Driver()
        d.capture(CalibrationTarget.CENTRE)
        d.session.onNext()
        d.capture(CalibrationTarget.LEFT)
        d.session.onRedoStep()
        assertEquals(CalibrationTarget.LEFT, d.session.state.value.target)
        assertEquals(CalibrationPhase.WAIT_READY, d.session.state.value.phase)
        assertEquals(0, d.session.state.value.sampleCount)
        d.capture(CalibrationTarget.LEFT)
        d.session.onNext()
        d.capture(CalibrationTarget.RIGHT)
        d.session.onNext()
        d.capture(CalibrationTarget.UP)
        d.session.onNext()
        assertNotNull(d.session.state.value.profile)
    }

    @Test fun verificationHighlightsInOrderAndRequiresRealDwellNotTapForLanded() {
        val d = Driver()
        d.calibrate()
        repeat(10) { d.feed(CalibrationTarget.CENTRE) }
        assertEquals(CalibrationTarget.CENTRE, d.session.state.value.testTarget)
        assertEquals(0f, d.session.state.value.gazeState.dwellProgress, 0f)
        CalibrationTarget.entries.forEach { target ->
            assertEquals(target, d.session.state.value.testTarget)
            assertEquals(CalibrationTestStatus.WAITING, d.session.state.value.testResults[target])
            var sawDwell = false
            repeat(70) {
                if (d.session.state.value.testTarget == target) {
                    d.feed(target)
                    sawDwell = sawDwell || d.session.state.value.gazeState.dwellProgress > 0f
                }
            }
            assertTrue("No dwell on $target", sawDwell)
            assertEquals(CalibrationTestStatus.LANDED, d.session.state.value.testResults[target])
        }
        assertNull(d.session.state.value.testTarget)
        assertNotNull(d.session.onDone())
        assertEquals(CalibrationPhase.COMPLETE, d.session.state.value.phase)
    }

    @Test fun wrongTargetAndFaceLossCannotPassVerificationAndManualNextRecordsMissed() {
        val d = Driver()
        d.calibrate()
        repeat(40) { d.feed(CalibrationTarget.LEFT) }
        assertEquals(CalibrationTarget.CENTRE, d.session.state.value.testTarget)
        assertEquals(CalibrationTestStatus.WAITING, d.session.state.value.testResults[CalibrationTarget.CENTRE])
        d.feed(CalibrationTarget.CENTRE, face = false)
        assertEquals(GazeZone.NONE, d.session.state.value.gazeState.activeZone)
        assertEquals(0f, d.session.state.value.gazeState.dwellProgress, 0f)
        CalibrationTarget.entries.forEach { target ->
            assertEquals(target, d.session.state.value.testTarget)
            d.session.onTestNext()
            assertEquals(CalibrationTestStatus.MISSED, d.session.state.value.testResults[target])
        }
        assertNull(d.session.state.value.testTarget)
    }

    @Test fun redoCalibrationClearsProfileVerificationAndAllTargets() {
        val d = Driver()
        d.calibrate()
        d.session.onTestNext()
        d.session.onRedoCalibration()
        assertEquals(CalibrationTarget.CENTRE, d.session.state.value.target)
        assertEquals(CalibrationPhase.WAIT_READY, d.session.state.value.phase)
        assertNull(d.session.state.value.profile)
        assertTrue(d.session.state.value.testResults.isEmpty())
        assertEquals(0, d.session.state.value.sampleCount)
        assertNull(d.session.onDone())
        d.calibrate()
        assertNotNull(d.session.onDone())
    }

    @Test fun skipAlwaysReturnsDefaultWithoutApplyingPartiallyCapturedProfile() {
        val d = Driver()
        d.capture(CalibrationTarget.CENTRE)
        assertEquals(GazeSelectorImpl.DEFAULT_PROFILE, d.session.onSkip())
        assertEquals(CalibrationPhase.COMPLETE, d.session.state.value.phase)
        val test = Driver().apply { calibrate() }
        assertEquals(GazeSelectorImpl.DEFAULT_PROFILE, test.session.onSkip())
    }

    @Test fun controllerDoesNotAutoFinishAndDonePersistsWhileSkipDoesNot() = runTest {
        val store = CalibrationProfileStore(temp.newFolder())
        val selector = GazeSelectorImpl()
        val controller = LazarusStateController(
            vsrEngine = FakeEngine(), gazeSelector = selector, scope = this,
            onSpeak = { _, _, _ -> fail("Calibration must never speak") },
            calibrationStore = store, autoCalibration = false,
        )
        for (ts in 0L..10_000L step 50L) controller.onTelemetry(telemetry(frame(ts, CalibrationTarget.CENTRE)))
        assertEquals(LazarusFsmState.CALIBRATING, controller.uiState.value.fsmState)
        assertFalse(selector.lastCalibrationValid)
        val d = Driver().apply { calibrate() }
        val profile = d.session.onDone()!!
        controller.onEvent(LazarusEvent.CalibrationCompleted(profile))
        assertEquals(profile, selector.getCalibrationProfile())
        assertEquals(profile, store.load("vivek"))
        assertEquals(LazarusFsmState.LISTENING_LIPS, controller.uiState.value.fsmState)
        assertTrue(controller.isGazeCalibrated.value)
        controller.onEvent(LazarusEvent.StartCalibration)
        controller.skipCalibration()
        assertEquals(GazeSelectorImpl.DEFAULT_PROFILE, selector.getCalibrationProfile())
        assertFalse(controller.isGazeCalibrated.value)
        assertEquals(profile, store.load("vivek"))
    }

    /** Fake engine only satisfies the controller dependency; no recognition is performed. */
    private class FakeEngine : WordVsrEngine {
        override suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>) = Unit
        override suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult = error("Not used")
        override suspend fun commitConfirmation(userId: String, confirmedWordId: String, prevWords: List<String>,
            clipEmbedding: FloatArray?, clipArticulatory: FloatArray, wasTop1: Boolean): Long = error("Not used")
        override suspend fun undoLastConfirmation(userId: String): Boolean = error("Not used")
        override suspend fun getLearningStats(userId: String) = LearningMeterStats(0, emptyList())
    }

    companion object {
        private fun frame(ts: Long, target: CalibrationTarget, up: Float = if (target == CalibrationTarget.UP) 0.7f else 0.1f,
                          blink: Float = 0f, x: Float? = null): GazeRawFrame {
            val horizontal = x ?: when (target) {
                CalibrationTarget.LEFT -> -0.8f
                CalibrationTarget.RIGHT -> 0.8f
                else -> 0f
            }
            return GazeRawFrame(ts, horizontal, if (horizontal < 0f) -horizontal else 0f,
                if (horizontal > 0f) horizontal else 0f, up, blink, blink, 0f)
        }
        private fun telemetry(frame: GazeRawFrame, face: Boolean = true, eyes: Boolean = true) = FrameTelemetry(
            frame.timestampMs, face, face, eyes, floatArrayOf(), floatArrayOf(), 0f, null, null, frame,
        )
    }
}
