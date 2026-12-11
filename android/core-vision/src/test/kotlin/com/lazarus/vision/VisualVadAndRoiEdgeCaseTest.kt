package com.lazarus.vision

import com.lazarus.contracts.VsrDimensions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualVadAndRoiEdgeCaseTest {
    private fun feed(vad: VisualVad, id: Int, energy: Float, enabled: Boolean = true) = vad.feed(
        timestampMs = id.toLong(),
        mouthCrop96 = ByteArray(VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE) { id.toByte() },
        articulatory128 = FloatArray(VsrDimensions.ARTICULATORY_DIM) { id.toFloat() },
        lipMotionEnergy = energy,
        autoTriggerEnabled = enabled,
    )

    @Test
    fun speechBoundaryIncludesPreRollAndEmitsOneBoundedClip() {
        val vad = VisualVad()
        var startEvents = 0
        var clip: VisualVad.VadEvent.ClipReady? = null

        repeat(5) { assertTrue(feed(vad, it + 1, 0f) is VisualVad.VadEvent.Idle) }
        repeat(8) { index ->
            val event = feed(vad, 6 + index, 0.2f)
            if (event is VisualVad.VadEvent.SpeechStarted) startEvents++
        }
        repeat(VisualVad.DEFAULT_END_SILENCE_FRAMES) { index ->
            val event = feed(vad, 14 + index, 0f)
            if (event is VisualVad.VadEvent.SpeechStarted) startEvents++
            if (event is VisualVad.VadEvent.ClipReady) clip = event
        }

        val captured = clip ?: throw AssertionError("Expected one completed speech clip")
        val frameCount = captured.clip.mouthCrops96.size
        assertTrue("Unexpected clip size $frameCount", frameCount in 12..45)
        assertEquals(frameCount, captured.clip.articulatorySeq.size)
        assertEquals(4, captured.clip.mouthCrops96.first()[0].toInt())
        assertFalse(vad.isCapturing)
    }

    @Test
    fun twoFrameNoiseSpikeDoesNotStartOrEmitAClip() {
        val vad = VisualVad()
        var clipCount = 0
        repeat(2) { index ->
            val event = feed(vad, index + 1, 0.2f)
            assertFalse(event is VisualVad.VadEvent.SpeechStarted)
            assertFalse(event is VisualVad.VadEvent.ClipReady)
        }
        repeat(VisualVad.DEFAULT_END_SILENCE_FRAMES + 2) { index ->
            if (feed(vad, index + 3, 0f) is VisualVad.VadEvent.ClipReady) clipCount++
        }
        assertEquals(0, clipCount)
        assertFalse(vad.isCapturing)
    }

    @Test
    fun maxDurationCapsContinuousMotionAndAllowsAnotherUtterance() {
        val vad = VisualVad()
        val completedClips = mutableListOf<VisualVad.VadEvent.ClipReady>()
        repeat(65) { index ->
            val event = feed(vad, index + 1, 0.2f)
            if (event is VisualVad.VadEvent.ClipReady) {
                completedClips += event
                assertTrue(event.clip.mouthCrops96.size <= VisualVad.DEFAULT_MAX_CLIP_FRAMES)
                assertEquals(0, vad.currentFrameCount)
            }
        }

        assertEquals(1, completedClips.size)
        assertEquals(VisualVad.DEFAULT_MAX_CLIP_FRAMES, completedClips.single().clip.mouthCrops96.size)
        assertTrue(vad.isCapturing)
        assertTrue(vad.currentFrameCount < VisualVad.DEFAULT_MAX_CLIP_FRAMES)

        var nextClip: VisualVad.VadEvent.ClipReady? = null
        repeat(VisualVad.DEFAULT_END_SILENCE_FRAMES) { index ->
            val event = feed(vad, 66 + index, 0f)
            if (event is VisualVad.VadEvent.ClipReady) nextClip = event
        }
        val next = nextClip ?: throw AssertionError("Expected the next utterance to finish")
        assertTrue(next.clip.mouthCrops96.size in VisualVad.DEFAULT_MIN_CLIP_FRAMES..VisualVad.DEFAULT_MAX_CLIP_FRAMES)
        assertFalse(vad.isCapturing)
        assertEquals(0, vad.currentFrameCount)
    }

    @Test
    fun resetAbortsActiveUtteranceAndDisabledFramesDoNotTrigger() {
        val vad = VisualVad()
        assertTrue(feed(vad, 1, 0.2f, enabled = false) is VisualVad.VadEvent.Idle)
        assertFalse(vad.isCapturing)
        assertTrue(feed(vad, 2, 0.2f) is VisualVad.VadEvent.Idle)
        assertTrue(feed(vad, 3, 0.2f) is VisualVad.VadEvent.Idle)
        assertTrue(feed(vad, 4, 0.2f) is VisualVad.VadEvent.SpeechStarted)
        assertTrue(feed(vad, 5, 0.2f) is VisualVad.VadEvent.Capturing)

        vad.reset()
        assertFalse(vad.isCapturing)
        assertEquals(0, vad.currentFrameCount)
        repeat(VisualVad.DEFAULT_END_SILENCE_FRAMES + 1) { index ->
            val event = feed(vad, 6 + index, 0f)
            assertFalse("Reset must not emit a partial clip", event is VisualVad.VadEvent.ClipReady)
        }
        assertFalse(vad.isCapturing)
    }

    @Test
    fun articulatoryExtractorIsFiniteForCollapsedNormalAndExtremeScaleLandmarks() {
        val extractor = ArticulatoryExtractor()
        val (collapsedX, collapsedY) = landmarks(collapsed = true)
        assertNull(extractor.extract(1L, collapsedX, collapsedY, 1f, emptyMap()))

        val (normalX, normalY) = landmarks()
        assertStable(extractor.extract(2L, normalX, normalY, 1f, emptyMap()))
        extractor.reset()
        assertStable(extractor.extract(3L, normalX, normalY, 1e20f, emptyMap()))
    }

    private fun assertStable(output: ArticulatoryExtractor.Output?) {
        assertTrue("Expected features for valid eye landmarks", output != null)
        val features = output!!.feature128
        assertEquals(VsrDimensions.ARTICULATORY_DIM, features.size)
        assertTrue("Features contain NaN or Infinity", features.all(Float::isFinite))
        assertTrue(output.lipMotionEnergy.isFinite())
        assertTrue(output.outerMar.isFinite())
        assertTrue(output.innerMar.isFinite())
    }

    private fun landmarks(collapsed: Boolean = false): Pair<FloatArray, FloatArray> {
        val xs = FloatArray(478) { 0.5f }
        val ys = FloatArray(478) { 0.5f }
        if (!collapsed) {
            xs[33] = 0.30f
            xs[133] = 0.34f
            xs[362] = 0.66f
            xs[263] = 0.70f
            ys[33] = 0.35f
            ys[133] = 0.35f
            ys[362] = 0.35f
            ys[263] = 0.35f
            val lipPoints = mapOf(
                61 to (0.42f to 0.58f), 185 to (0.45f to 0.56f), 40 to (0.47f to 0.55f),
                39 to (0.48f to 0.55f), 37 to (0.49f to 0.55f), 0 to (0.50f to 0.54f),
                267 to (0.51f to 0.55f), 269 to (0.52f to 0.55f), 270 to (0.53f to 0.55f),
                409 to (0.55f to 0.56f), 291 to (0.58f to 0.58f), 146 to (0.45f to 0.61f),
                17 to (0.50f to 0.63f), 78 to (0.45f to 0.58f), 81 to (0.48f to 0.57f),
                13 to (0.50f to 0.57f), 311 to (0.52f to 0.57f), 308 to (0.55f to 0.58f),
                402 to (0.52f to 0.60f), 14 to (0.50f to 0.60f), 178 to (0.48f to 0.60f),
            )
            for ((index, point) in lipPoints) {
                xs[index] = point.first
                ys[index] = point.second
            }
        }
        return xs to ys
    }
}
