package com.lazarus.app

import com.lazarus.contracts.FrameTelemetry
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
            visualVad = VisualVad(startTriggerFrames = 3),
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
            visualVad = VisualVad(),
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

    private fun syntheticFrame(timestamp: Long, energy: Float = 0.1f) = FrameTelemetry(
        timestampMs = timestamp,
        faceDetected = true,
        lipsTracked = true,
        eyesTracked = false,
        faceBoxNorm = floatArrayOf(0f, 0f, 1f, 1f),
        nineNeutralDotsNorm = FloatArray(18),
        lipMotionEnergy = energy,
        mouthCrop96Gray = ByteArray(96 * 96),
        articulatory128 = FloatArray(128),
        gazeRawSignal = null,
    )
}
