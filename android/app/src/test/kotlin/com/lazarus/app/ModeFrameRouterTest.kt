package com.lazarus.app

import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.LazarusMode
import com.lazarus.vision.VisualVad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModeFrameRouterTest {
    @Test
    fun telemetryIsGatedByActiveMode() {
        var wordFrames = 0
        var emergencyFrames = 0
        val router = ModeFrameRouter(
            onWordTelemetry = { wordFrames++ },
            onEmergencyTelemetry = { emergencyFrames++ },
        )
        val frame = syntheticFrame(1)

        router.setMode(LazarusMode.WORD_MODE)
        router.onFrame(frame, lipVadEnabled = false)
        router.setMode(LazarusMode.EMERGENCY_MENU)
        router.onFrame(frame, lipVadEnabled = true)
        router.setMode(LazarusMode.RECORDER_MODE)
        router.onFrame(frame, lipVadEnabled = true)

        assertEquals(1, wordFrames)
        assertEquals(1, emergencyFrames)
    }

    @Test
    fun disabledLipVadResetsPendingSpeechDetection() {
        var speechStarts = 0
        val router = ModeFrameRouter(
            visualVad = VisualVad(startTriggerFrames = 3, warmupFrames = 0),
            onVadSpeechStarted = { speechStarts++ },
        )

        router.onFrame(syntheticFrame(1, energy = 0.2f), lipVadEnabled = true)
        router.onFrame(syntheticFrame(2, energy = 0.2f), lipVadEnabled = true)
        router.onFrame(syntheticFrame(3, energy = 0.2f), lipVadEnabled = false)
        router.onFrame(syntheticFrame(4, energy = 0.2f), lipVadEnabled = true)
        router.onFrame(syntheticFrame(5, energy = 0.2f), lipVadEnabled = true)
        assertEquals(0, speechStarts)

        router.onFrame(syntheticFrame(6, energy = 0.2f), lipVadEnabled = true)
        assertEquals(1, speechStarts)
    }

    @Test
    fun subThresholdAutoCaptureCallsDiscardCallbackAndEmitsNoClip() {
        var speechStarts = 0
        var discards = 0
        var clips = 0
        val router = ModeFrameRouter(
            visualVad = VisualVad(warmupFrames = 0),
            onVadSpeechStarted = { speechStarts++ },
            onVadCaptureDiscarded = { discards++ },
            onClipReady = { clips++ },
        )

        var ts = 1L
        repeat(4) { router.onFrame(syntheticFrame(ts++, energy = 0.115f), lipVadEnabled = true) }
        repeat(7) { router.onFrame(syntheticFrame(ts++, energy = 0.02f), lipVadEnabled = true) }

        assertEquals(1, speechStarts)
        assertEquals(1, discards)
        assertEquals(0, clips)
    }

    @Test
    fun sidewaysHeadYawSuppressesAutoTriggerWhileFrontalYawTriggers() {
        var speechStarts = 0
        val router = ModeFrameRouter(
            visualVad = VisualVad(warmupFrames = 0),
            onVadSpeechStarted = { speechStarts++ },
        )

        fun gazeWithYaw(ts: Long, yawDeg: Float) = GazeRawFrame(
            timestampMs = ts,
            irisHorizontalRatio = 0f,
            lookLeftBlendshape = 0f,
            lookRightBlendshape = 0f,
            lookUpBlendshape = 0f,
            blinkLeft = 0.1f,
            blinkRight = 0.1f,
            headYawDeg = yawDeg,
        )

        // Sideways head turn (yaw=30 deg and -25 deg) must never auto-trigger even with high lip energy.
        var ts = 1L
        repeat(5) {
            router.onFrame(syntheticFrame(ts, energy = 0.40f, gaze = gazeWithYaw(ts, 30f)), lipVadEnabled = true)
            ts++
        }
        repeat(5) {
            router.onFrame(syntheticFrame(ts, energy = 0.40f, gaze = gazeWithYaw(ts, -25f)), lipVadEnabled = true)
            ts++
        }
        assertEquals(0, speechStarts)

        // Frontal face (yaw=4 deg) triggers cleanly after 3 frames.
        repeat(3) {
            router.onFrame(syntheticFrame(ts, energy = 0.30f, gaze = gazeWithYaw(ts, 4f)), lipVadEnabled = true)
            ts++
        }
        assertEquals(1, speechStarts)
    }

    @Test
    fun recorderCaptureIsCappedAtSixtyFrames() {
        val router = ModeFrameRouter()
        router.setMode(LazarusMode.RECORDER_MODE)
        router.startRecorderCapture()

        for (timestamp in 1L..75L) {
            router.onFrame(syntheticFrame(timestamp, energy = timestamp.toFloat()), lipVadEnabled = false)
        }

        val clip = router.stopRecorderCapture()
        assertEquals(60, clip?.mouthCrops96?.size)
        assertEquals(1L, clip?.startMs)
        assertEquals(60L, clip?.endMs)
        assertEquals(60f, clip?.peakMotionEnergy)
    }

    @Test
    fun stoppingEmptyRecorderCaptureReturnsNull() {
        val router = ModeFrameRouter()
        router.setMode(LazarusMode.RECORDER_MODE)
        router.startRecorderCapture()

        assertNull(router.stopRecorderCapture())
    }

    private fun syntheticFrame(timestamp: Long, energy: Float = 0.1f, gaze: GazeRawFrame? = null) = FrameTelemetry(
        timestampMs = timestamp,
        faceDetected = true,
        lipsTracked = true,
        eyesTracked = gaze != null,
        faceBoxNorm = floatArrayOf(0f, 0f, 1f, 1f),
        nineNeutralDotsNorm = FloatArray(18),
        lipMotionEnergy = energy,
        mouthCrop96Gray = ByteArray(96 * 96),
        articulatory128 = FloatArray(128),
        gazeRawSignal = gaze,
    )
}
