package com.lazarus.app

import com.lazarus.app.data.EmergencyPhrase
import com.lazarus.app.ui.CalibrationPhase
import com.lazarus.app.ui.CalibrationTarget
import com.lazarus.app.ui.CalibrationTestStatus
import com.lazarus.app.ui.EmergencyGazeDriver
import com.lazarus.app.ui.StepwiseCalibrationSession
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import com.lazarus.contracts.WordCandidate
import com.lazarus.contracts.WordVsrEngine
import com.lazarus.gaze.GazeSelectorImpl
import com.lazarus.vision.GazeRawExtractor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end horizontal polarity + Speak-by-gaze tests driven from raw front-camera landmarks
 * and MediaPipe blendshapes (matching the RMX3392 16:27 CALIB log polarity) through
 * [GazeRawExtractor] -> [GazeSelectorImpl] -> Word Mode, Emergency, and Stepwise Calibration.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GazeMirrorAndSpeakEndToEndTest {

    private fun frontCameraTelemetry(
        ts: Long,
        irisShiftX: Float = 0f,
        blendshapes: Map<String, Float> = emptyMap(),
        yawDeg: Float = 0f,
    ): FrameTelemetry {
        val xs = FloatArray(478) { 0.5f }
        val ys = FloatArray(478) { 0.5f }
        xs[33] = 0.30f; xs[133] = 0.42f; xs[468] = 0.36f + irisShiftX
        xs[362] = 0.58f; xs[263] = 0.70f; xs[473] = 0.64f + irisShiftX
        val rad = Math.toRadians(yawDeg.toDouble())
        val mat = FloatArray(16).apply {
            this[8] = kotlin.math.sin(rad).toFloat()
            this[10] = kotlin.math.cos(rad).toFloat()
        }
        val raw = GazeRawExtractor.extract(ts, xs, ys, blendshapes, mat)!!
        return FrameTelemetry(
            timestampMs = ts,
            faceDetected = true,
            lipsTracked = true,
            eyesTracked = true,
            faceBoxNorm = floatArrayOf(0.2f, 0.2f, 0.8f, 0.8f),
            nineNeutralDotsNorm = FloatArray(18),
            lipMotionEnergy = 0f,
            mouthCrop96Gray = null,
            articulatory128 = null,
            gazeRawSignal = raw,
        )
    }

    // Real RMX3392 16:27 front-camera polarity:
    // - Screen LEFT  -> irises shift -x, eyeLookInLeft/eyeLookOutRight high, yaw > 0
    // - Screen RIGHT -> irises shift +x, eyeLookOutLeft/eyeLookInRight high, yaw < 0
    private fun lookLeft(ts: Long) = frontCameraTelemetry(
        ts = ts,
        irisShiftX = -0.02f,
        blendshapes = mapOf("eyeLookInLeft" to 0.72f, "eyeLookOutRight" to 0.72f),
        yawDeg = 18f,
    )

    private fun lookRight(ts: Long) = frontCameraTelemetry(
        ts = ts,
        irisShiftX = 0.02f,
        blendshapes = mapOf("eyeLookOutLeft" to 0.65f, "eyeLookInRight" to 0.65f),
        yawDeg = -11f,
    )

    private fun lookCenter(ts: Long) = frontCameraTelemetry(
        ts = ts,
        irisShiftX = 0f,
        blendshapes = mapOf("eyeLookInLeft" to 0.05f, "eyeLookOutLeft" to 0.05f),
        yawDeg = 0f,
    )

    private fun lookUp(ts: Long) = frontCameraTelemetry(
        ts = ts,
        irisShiftX = 0f,
        blendshapes = mapOf("eyeLookUpLeft" to 0.70f, "eyeLookUpRight" to 0.70f),
        yawDeg = 0f,
    )

    private fun lookDownSpeak(ts: Long) = frontCameraTelemetry(
        ts = ts,
        irisShiftX = 0f,
        blendshapes = mapOf("eyeLookDownLeft" to 0.68f, "eyeLookDownRight" to 0.68f, "eyeBlinkLeft" to 0.22f, "eyeBlinkRight" to 0.22f),
        yawDeg = 0f,
    )

    @Test
    fun wordModeLookingLeftPicksLeftCardAndLookingRightPicksRightCardAndDownSpeaks() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val spoken = mutableListOf<String>()
        val candidates = listOf(
            WordCandidate("i", "I", 0.9f, 0.9f, 0.9f),       // index 0 -> Centre (Top-1)
            WordCandidate("want", "want", 0.85f, 0.85f, 0.85f), // index 1 -> Left (Top-2)
            WordCandidate("pain", "pain", 0.82f, 0.82f, 0.82f), // index 2 -> Right (Top-3)
        )
        val engine = object : WordVsrEngine {
            override suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>) = Unit
            override suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult =
                VsrPredictionResult.Candidates(candidates, 10L, FloatArray(768), FloatArray(128))
            override suspend fun commitConfirmation(
                userId: String, confirmedWordId: String, prevWords: List<String>,
                clipEmbedding: FloatArray?, clipArticulatory: FloatArray, wasTop1: Boolean,
            ): Long = 1L
            override suspend fun undoLastConfirmation(userId: String): Boolean = true
            override suspend fun getLearningStats(userId: String) = LearningMeterStats(0, emptyList())
        }
        val controller = LazarusStateController(
            vsrEngine = engine,
            gazeSelector = GazeSelectorImpl(),
            onSpeak = { text, _, _ -> spoken += text },
            scope = scope,
        )
        controller.skipCalibration()

        var ts = 100L
        val dummyClip = CapturedClip("c1", 0L, 100L, emptyList(), emptyList(), 0.2f)

        // 1) Look LEFT -> confirms index 1 ("want", Left / Top-2 card), NEVER speaks.
        controller.onClipCaptured(dummyClip)
        scope.advanceUntilIdle()
        assertEquals(LazarusFsmState.GAZE_CONFIRMING, controller.uiState.value.fsmState)
        repeat(40) {
            ts += 33L
            controller.onTelemetry(lookLeft(ts))
        }
        assertEquals(listOf("want"), controller.uiState.value.sentenceWords)
        assertTrue("Word pick must never speak", spoken.isEmpty())

        // 2) Look RIGHT -> confirms index 2 ("pain", Right / Top-3 card), NEVER speaks.
        controller.onClipCaptured(dummyClip)
        scope.advanceUntilIdle()
        assertEquals(LazarusFsmState.GAZE_CONFIRMING, controller.uiState.value.fsmState)
        repeat(40) {
            ts += 33L
            controller.onTelemetry(lookRight(ts))
        }
        assertEquals(listOf("want", "pain"), controller.uiState.value.sentenceWords)
        assertTrue("Word pick must never speak", spoken.isEmpty())

        // 3) Look DOWN at Speak for ~2 s in LISTENING_LIPS -> speaks "want pain".
        repeat(5) { ts += 33L; controller.onTelemetry(lookCenter(ts)) }
        repeat(75) { ts += 33L; controller.onTelemetry(lookDownSpeak(ts)) }
        assertEquals(1, spoken.size)
        assertEquals(LazarusFsmState.SPEAKING, controller.uiState.value.fsmState)
    }

    @Test
    fun emergencyGazeLookingLeftSpeaksLeftSlotAndRightSpeaksRightSlot() {
        val phrases = (1..8).map { i ->
            EmergencyPhrase("P0$i", "w$i", "Phrase $i", "HI $i", "KN $i")
        }
        val driver = EmergencyGazeDriver(phrases)
        driver.setActive(true)
        val confirmed = mutableListOf<String>()
        var ts = 100L

        // Look LEFT -> slot 0 (P01)
        repeat(35) {
            ts += 33L
            driver.onTelemetry(lookLeft(ts)) { confirmed += it.id }
        }
        assertEquals(listOf("P01"), confirmed)

        // Cooldown then Look RIGHT -> slot 2 (P03)
        repeat(25) { ts += 33L; driver.onTelemetry(lookCenter(ts)) { confirmed += it.id } }
        repeat(35) {
            ts += 33L
            driver.onTelemetry(lookRight(ts)) { confirmed += it.id }
        }
        assertEquals(listOf("P01", "P03"), confirmed)
    }

    @Test
    fun stepwiseCalibrationWithRealFrontCameraPolaritySucceedsAndLandsLeftRight() {
        var now = 0L
        var ts = 0L
        val session = StepwiseCalibrationSession { now }

        fun capture(target: CalibrationTarget, make: (Long) -> FrameTelemetry) {
            assertEquals(target, session.state.value.target)
            session.onReady()
            now += 3000L
            session.tick()
            repeat(20) {
                ts += 50L
                now += 50L
                session.onTelemetry(make(ts))
            }
            now += 500L
            session.tick()
            assertEquals(CalibrationPhase.CAPTURED, session.state.value.phase)
            assertTrue(session.state.value.captureValid)
            session.onNext()
        }

        capture(CalibrationTarget.CENTRE, ::lookCenter)
        capture(CalibrationTarget.LEFT, ::lookLeft)
        capture(CalibrationTarget.RIGHT, ::lookRight)
        capture(CalibrationTarget.UP, ::lookUp)

        assertEquals(CalibrationPhase.TEST, session.state.value.phase)
        val profile = session.state.value.profile
        assertNotNull("Real front-camera polarity must produce valid calibration profile", profile)
        assertTrue(profile!!.leftThreshold < profile.centerBaseline)
        assertTrue(profile.centerBaseline < profile.rightThreshold)

        // Verify TEST phase lands CENTRE, LEFT, RIGHT, UP in order with real polarity!
        val feeders = mapOf(
            CalibrationTarget.CENTRE to ::lookCenter,
            CalibrationTarget.LEFT to ::lookLeft,
            CalibrationTarget.RIGHT to ::lookRight,
            CalibrationTarget.UP to ::lookUp,
        )
        for (target in CalibrationTarget.entries) {
            repeat(70) {
                if (session.state.value.testTarget == target) {
                    ts += 50L
                    now += 50L
                    session.onTelemetry(feeders.getValue(target)(ts))
                }
            }
            assertEquals("Expected $target to land", CalibrationTestStatus.LANDED, session.state.value.testResults[target])
        }
    }
}
