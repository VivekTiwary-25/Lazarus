package com.lazarus.vision

import com.lazarus.contracts.VsrDimensions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class VisualVadAndRoiEdgeCaseTest {
    private fun feed(vad: VisualVad, id: Int, energy: Float): VisualVad.VadEvent = vad.feed(
        timestampMs = id.toLong(),
        mouthCrop96 = ByteArray(VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE) { id.toByte() },
        articulatory128 = FloatArray(VsrDimensions.ARTICULATORY_DIM) { id.toFloat() },
        lipMotionEnergy = energy,
    )

    @Test
    fun speechStartIsSingleAndClipIncludesPrerollAndSilenceHangtime() {
        val vad = VisualVad(
            startThreshold = 0.08f,
            endThreshold = 0.04f,
            preRollFrames = 5,
            startTriggerFrames = 3,
            endSilenceFrames = 7,
            minClipFrames = 12,
            maxClipFrames = 45,
            targetPadFrames = 0,
            warmupFrames = 0,
        )
        repeat(5) { assertEquals(VisualVad.VadEvent.Idle, feed(vad, it, 0.01f)) }

        var starts = 0
        repeat(3) { index ->
            val event = feed(vad, 5 + index, 0.12f)
            if (event is VisualVad.VadEvent.SpeechStarted) starts++
        }
        repeat(4) { index ->
            val event = feed(vad, 8 + index, 0.15f)
            if (event is VisualVad.VadEvent.SpeechStarted) starts++
        }
        var finalEvent: VisualVad.VadEvent = VisualVad.VadEvent.Idle
        repeat(7) { index -> finalEvent = feed(vad, 12 + index, 0.01f) }

        assertEquals(1, starts)
        assertTrue("Expected ClipReady, got $finalEvent", finalEvent is VisualVad.VadEvent.ClipReady)
        val clip = (finalEvent as VisualVad.VadEvent.ClipReady).clip
        assertTrue(clip.mouthCrops96.size in 12..45)
        assertEquals(clip.mouthCrops96.size, clip.articulatorySeq.size)
        assertEquals(3, clip.mouthCrops96.first()[0].toInt())
        assertEquals(18, clip.mouthCrops96.last()[0].toInt())
        assertFalse(vad.isCapturing)
    }

    @Test
    fun twoFrameNoiseSpikeNeverProducesClip() {
        val vad = VisualVad()
        val events = (0 until 20).map { id ->
            feed(vad, id, if (id in 5..6) 0.5f else 0f)
        }
        assertFalse(events.any { it is VisualVad.VadEvent.ClipReady })
        assertFalse(events.any { it is VisualVad.VadEvent.SpeechStarted })
        assertFalse(vad.isCapturing)
    }

    @Test
    fun stillFaceBlinkAndTrainJitterNeverFireDefaultVad() {
        val vad = VisualVad()
        // Real neutral_still/blink_only energies peak <= 0.031; train jitter up to 0.105 never sustains >= 0.110 or burst >= 0.20.
        val quietStream = List(40) { i -> if (i % 7 == 0) 0.031f else 0.015f } +
            List(40) { i -> if (i in 10..15) 0.105f else 0.02f }
        val events = quietStream.mapIndexed { idx, e -> feed(vad, idx, e) }
        assertFalse(events.any { it is VisualVad.VadEvent.SpeechStarted })
        assertFalse(events.any { it is VisualVad.VadEvent.ClipReady })
    }

    @Test
    fun hysteresisBurstTriggersAndPeakCentersShortClipTo34Frames() {
        val vad = VisualVad(warmupFrames = 0, maxClipBrightnessJump = 0f)
        // 12 quiet pre-roll frames, then a plosive burst (0.06, 0.45, 0.07) -> 3 active >= 0.055 with peak >= 0.20!
        for (i in 0 until 12) assertEquals(VisualVad.VadEvent.Idle, feed(vad, i, 0.01f))
        assertEquals(VisualVad.VadEvent.Idle, feed(vad, 12, 0.06f))
        assertEquals(VisualVad.VadEvent.Idle, feed(vad, 13, 0.45f))
        val started = feed(vad, 14, 0.07f)
        assertTrue("Expected burst SpeechStarted, got $started", started is VisualVad.VadEvent.SpeechStarted)

        var clipReady: VisualVad.VadEvent.ClipReady? = null
        for (i in 15 until 30) {
            val ev = feed(vad, i, 0.01f)
            if (ev is VisualVad.VadEvent.ClipReady) {
                clipReady = ev
                break
            }
        }
        assertTrue("Expected padded ClipReady", clipReady != null)
        val clip = clipReady!!.clip
        assertEquals(34, clip.mouthCrops96.size)
        assertEquals(34, clip.articulatorySeq.size)
        assertEquals(0.45f, clip.peakMotionEnergy, 1e-6f)
        // Peak frame (id=13) should be centered near index 17 of the 34-frame window!
        val peakIdxInPadded = clip.mouthCrops96.indexOfFirst { it[0].toInt() == 13 }
        assertEquals(17, peakIdxInPadded)
    }

    @Test
    fun longClipOver34FramesIsPeakCenterCroppedTo34Frames() {
        val vad = VisualVad(warmupFrames = 0, maxClipBrightnessJump = 0f)
        // 12 quiet pre-roll + 22 active (peak at id=25, raw idx 22 of 41) + 7 quiet -> cropped to 34 centered on id=25.
        for (i in 0 until 12) assertEquals(VisualVad.VadEvent.Idle, feed(vad, i, 0.01f))
        assertEquals(VisualVad.VadEvent.Idle, feed(vad, 12, 0.14f))
        assertEquals(VisualVad.VadEvent.Idle, feed(vad, 13, 0.14f))
        assertTrue(feed(vad, 14, 0.14f) is VisualVad.VadEvent.SpeechStarted)
        for (i in 15 until 37) {
            val energy = if (i == 25) 0.50f else 0.14f
            assertTrue(feed(vad, i, energy) is VisualVad.VadEvent.Capturing)
        }
        var clipReady: VisualVad.VadEvent.ClipReady? = null
        for (i in 37 until 50) {
            val ev = feed(vad, i, 0.01f)
            if (ev is VisualVad.VadEvent.ClipReady) {
                clipReady = ev
                break
            }
        }
        assertTrue("Expected cropped ClipReady", clipReady != null)
        val clip = clipReady!!.clip
        assertEquals(34, clip.mouthCrops96.size)
        assertEquals(34, clip.articulatorySeq.size)
        // Raw clip is ids 3..43 (41 frames); id=25 is raw idx 22 -> start=22-17=5 (ids 8..41), peak at idx 17!
        val peakIdxInCropped = clip.mouthCrops96.indexOfFirst { it[0].toInt() == 25 }
        assertEquals(17, peakIdxInCropped)
        assertEquals(8L, clip.startMs)
        assertEquals(41L, clip.endMs)
    }

    @Test
    fun warmupBlocksPickupResetAndFaceReentrySpikesFor15Frames() {
        val vad = VisualVad()
        val steadyCrop = ByteArray(VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE) { 130.toByte() }
        val art = FloatArray(VsrDimensions.ARTICULATORY_DIM)

        // Initial 15 pickup/reentry frames with huge spike energy=0.65 must NEVER trigger.
        for (i in 0 until 15) {
            assertEquals(VisualVad.VadEvent.Idle, vad.feed(i.toLong(), steadyCrop, art, 0.65f))
        }
        // Frames 15..17 after warmup trigger normally.
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(15L, steadyCrop, art, 0.25f))
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(16L, steadyCrop, art, 0.25f))
        assertTrue(vad.feed(17L, steadyCrop, art, 0.25f) is VisualVad.VadEvent.SpeechStarted)

        // Sustained face loss (> 3 grace frames) resets warmup to 15 frames again.
        repeat(4) { vad.onFaceLost() }
        for (i in 20 until 35) {
            assertEquals(VisualVad.VadEvent.Idle, vad.feed(i.toLong(), steadyCrop, art, 0.65f))
        }
        // reset() also resets warmup to 15 frames.
        vad.reset()
        for (i in 40 until 55) {
            assertEquals(VisualVad.VadEvent.Idle, vad.feed(i.toLong(), steadyCrop, art, 0.65f))
        }
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(55L, steadyCrop, art, 0.25f))
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(56L, steadyCrop, art, 0.25f))
        assertTrue(vad.feed(57L, steadyCrop, art, 0.25f) is VisualVad.VadEvent.SpeechStarted)
    }

    @Test
    fun briefFaceLossWithinGraceDoesNotAbortCaptureOrResetWarmup() {
        val vad = VisualVad(
            preRollFrames = 4,
            startTriggerFrames = 3,
            endSilenceFrames = 4,
            minClipFrames = 8,
            targetPadFrames = 0,
            warmupFrames = 15,
            faceLossGraceFrames = 3,
            maxClipBrightnessJump = 0f,
        )
        val steadyCrop = ByteArray(VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE) { 130.toByte() }
        val art = FloatArray(VsrDimensions.ARTICULATORY_DIM)

        // Drain initial 15-frame warmup.
        for (i in 0 until 15) {
            assertEquals(VisualVad.VadEvent.Idle, vad.feed(i.toLong(), steadyCrop, art, 0.01f))
        }

        // 3 brief face-loss frames while idle must NOT re-arm the 15-frame warmup.
        repeat(3) { assertEquals(VisualVad.VadEvent.Idle, vad.onFaceLost()) }

        // Next 3 high-energy frames should immediately start capture (no 15-frame warmup wait).
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(20L, steadyCrop, art, 0.25f))
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(21L, steadyCrop, art, 0.25f))
        assertTrue(vad.feed(22L, steadyCrop, art, 0.25f) is VisualVad.VadEvent.SpeechStarted)
        assertTrue(vad.isCapturing)

        // 3 brief face-loss frames mid-capture keep capturing without finalizing or aborting.
        repeat(3) {
            assertTrue(vad.onFaceLost() is VisualVad.VadEvent.Capturing)
            assertTrue(vad.isCapturing)
        }

        // Face returns and utterance completes cleanly.
        assertTrue(vad.feed(26L, steadyCrop, art, 0.25f) is VisualVad.VadEvent.Capturing)
        assertTrue(vad.feed(27L, steadyCrop, art, 0.25f) is VisualVad.VadEvent.Capturing)
        var ready: VisualVad.VadEvent = VisualVad.VadEvent.Idle
        for (t in 28L..31L) {
            ready = vad.feed(t, steadyCrop, art, 0.01f)
        }
        assertTrue("Expected ClipReady after brief dropout, got $ready", ready is VisualVad.VadEvent.ClipReady)
        assertFalse(vad.isCapturing)

        // 4 consecutive face-loss frames DO finalize an active capture and re-arm warmup.
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(40L, steadyCrop, art, 0.25f))
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(41L, steadyCrop, art, 0.25f))
        assertTrue(vad.feed(42L, steadyCrop, art, 0.25f) is VisualVad.VadEvent.SpeechStarted)
        for (t in 43L..48L) vad.feed(t, steadyCrop, art, 0.25f)
        repeat(3) { assertTrue(vad.onFaceLost() is VisualVad.VadEvent.Capturing) }
        val finalized = vad.onFaceLost()
        assertTrue("4th lost frame must finalize capture, got $finalized", finalized is VisualVad.VadEvent.ClipReady)
        assertFalse(vad.isCapturing)

        // Warmup is now armed for 15 frames again.
        for (t in 60L until 75L) {
            assertEquals(VisualVad.VadEvent.Idle, vad.feed(t, steadyCrop, art, 0.60f))
        }
    }

    @Test
    fun suddenBrightnessJumpInAutoClipIsDiscardedQuietlyWhileSteadyPasses() {
        val vad = VisualVad(warmupFrames = 0)
        val art = FloatArray(VsrDimensions.ARTICULATORY_DIM)
        fun crop(gray: Int) = ByteArray(VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE) { gray.toByte() }

        // Hand-pass shadow: steady 130 pre-roll, then sudden drop to 60 (span = 70 > 30) -> discarded quietly.
        for (i in 0 until 12) assertEquals(VisualVad.VadEvent.Idle, vad.feed(i.toLong(), crop(130), art, 0.01f))
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(12L, crop(60), art, 0.35f))
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(13L, crop(60), art, 0.35f))
        assertTrue(vad.feed(14L, crop(60), art, 0.35f) is VisualVad.VadEvent.SpeechStarted)
        var handDone: VisualVad.VadEvent = VisualVad.VadEvent.Idle
        for (i in 15 until 22) handDone = vad.feed(i.toLong(), crop(130), art, 0.01f)
        assertEquals(VisualVad.VadEvent.Idle, handDone)
        assertFalse(vad.isCapturing)

        // Steady lighting (125..140, span = 15 <= 30) passes cleanly.
        for (i in 30 until 42) assertEquals(VisualVad.VadEvent.Idle, vad.feed(i.toLong(), crop(130), art, 0.01f))
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(42L, crop(135), art, 0.30f))
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(43L, crop(140), art, 0.30f))
        assertTrue(vad.feed(44L, crop(125), art, 0.30f) is VisualVad.VadEvent.SpeechStarted)
        var steadyDone: VisualVad.VadEvent = VisualVad.VadEvent.Idle
        for (i in 45 until 52) steadyDone = vad.feed(i.toLong(), crop(130), art, 0.01f)
        assertTrue("Expected steady ClipReady, got $steadyDone", steadyDone is VisualVad.VadEvent.ClipReady)
    }

    @Test
    fun subThresholdPeakAutoCaptureIsDiscardedQuietly() {
        // Explicit startThreshold=0.05 so it triggers, but minClipPeakEnergy=0.125 discards weak auto capture quietly.
        val vad = VisualVad(
            startThreshold = 0.05f,
            endThreshold = 0.03f,
            preRollFrames = 4,
            startTriggerFrames = 3,
            endSilenceFrames = 4,
            minClipFrames = 8,
            minClipPeakEnergy = 0.125f,
            warmupFrames = 0,
        )
        val energies = List(4) { 0.01f } + List(5) { 0.09f } + List(5) { 0.01f }
        val events = energies.mapIndexed { i, e -> feed(vad, i, e) }
        assertTrue(events.any { it is VisualVad.VadEvent.SpeechStarted })
        assertFalse(events.any { it is VisualVad.VadEvent.ClipReady })
        assertFalse(vad.isCapturing)
    }

    @Test
    fun maxDurationBoundsClipAndVadCanCaptureNextUtterance() {
        val vad = VisualVad(preRollFrames = 5, startTriggerFrames = 3, minClipFrames = 12, maxClipFrames = 45, targetPadFrames = 0, warmupFrames = 0, maxClipBrightnessJump = 0f)
        var completed: VisualVad.VadEvent? = null
        for (id in 0 until 70) {
            val event = feed(vad, id, 0.2f)
            if (event is VisualVad.VadEvent.ClipReady) {
                completed = event
                break
            }
        }
        assertTrue("Expected max-duration ClipReady, got $completed", completed is VisualVad.VadEvent.ClipReady)
        val clip = (completed as VisualVad.VadEvent.ClipReady).clip
        assertEquals(45, clip.mouthCrops96.size)
        assertFalse(vad.isCapturing)
        assertEquals(0, vad.currentFrameCount)

        val restart = (100 until 103).map { feed(vad, it, 0.2f) }
        assertTrue(restart.last() is VisualVad.VadEvent.SpeechStarted)
        assertTrue(vad.isCapturing)
    }

    @Test
    fun resetDuringUtteranceClearsFramesWithoutPartialClip() {
        val vad = VisualVad(preRollFrames = 2, startTriggerFrames = 2, minClipFrames = 3, warmupFrames = 0)
        feed(vad, 0, 0.2f)
        assertTrue(feed(vad, 1, 0.2f) is VisualVad.VadEvent.SpeechStarted)
        feed(vad, 2, 0.2f)
        assertTrue(vad.currentFrameCount > 0)

        vad.reset()
        assertFalse(vad.isCapturing)
        assertEquals(0, vad.currentFrameCount)
        assertEquals(VisualVad.VadEvent.Idle, feed(vad, 3, 0f))
        assertFalse(vad.isCapturing)
    }

    @Test
    fun articulatoryExtractorReturnsFinite128DimensionalFeaturesForDegenerateAndScaledLandmarks() {
        val extractor = ArticulatoryExtractor()
        for ((timestamp, landmarks) in listOf(
            0L to landmarks(scale = 1f, collapsedMouth = false),
            33L to landmarks(scale = 1f, collapsedMouth = true),
            66L to landmarks(scale = 10_000f, collapsedMouth = false),
        )) {
            val output = extractor.extract(timestamp, landmarks.first, landmarks.second, 1f, emptyMap())
            assertTrue("Extractor rejected valid eye geometry at $timestamp", output != null)
            val features = output!!.feature128
            assertEquals(VsrDimensions.ARTICULATORY_DIM, features.size)
            assertTrue("Non-finite feature at $timestamp", features.all(Float::isFinite))
            assertTrue(output.lipMotionEnergy.isFinite())
            assertTrue(output.outerMar.isFinite())
            assertTrue(output.innerMar.isFinite())
        }
    }

    private fun landmarks(scale: Float, collapsedMouth: Boolean): Pair<FloatArray, FloatArray> {
        val xs = FloatArray(478) { 0.5f }
        val ys = FloatArray(478) { 0.5f }
        fun point(index: Int, x: Float, y: Float) {
            xs[index] = 0.5f + x * scale
            ys[index] = 0.5f + y * scale
        }

        point(33, -0.18f, -0.12f)
        point(133, -0.08f, -0.12f)
        point(362, 0.08f, -0.12f)
        point(263, 0.18f, -0.12f)
        if (!collapsedMouth) {
            val lips = mapOf(
                61 to (-0.07f to 0.12f), 185 to (-0.05f to 0.105f), 40 to (-0.03f to 0.10f),
                39 to (-0.02f to 0.098f), 37 to (-0.01f to 0.096f), 0 to (0f to 0.09f),
                267 to (0.01f to 0.096f), 269 to (0.02f to 0.098f), 270 to (0.03f to 0.10f),
                409 to (0.05f to 0.105f), 291 to (0.07f to 0.12f), 146 to (-0.04f to 0.14f),
                17 to (0f to 0.155f), 78 to (-0.055f to 0.12f), 81 to (-0.02f to 0.11f),
                13 to (0f to 0.11f), 311 to (0.02f to 0.11f), 308 to (0.055f to 0.12f),
                402 to (0.02f to 0.13f), 14 to (0f to 0.13f), 178 to (-0.02f to 0.13f),
            )
            for ((index, coordinates) in lips) point(index, coordinates.first, coordinates.second)
        }
        return xs to ys
    }
}
