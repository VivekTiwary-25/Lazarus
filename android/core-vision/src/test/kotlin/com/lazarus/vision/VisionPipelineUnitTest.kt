package com.lazarus.vision

import com.lazarus.contracts.VsrDimensions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class VisionPipelineUnitTest {

    private fun syntheticFaceLandmarks(
        mouthOpen: Float = 0.02f,
        rollRad: Float = 0f,
        scale: Float = 1f,
        irisShiftX: Float = 0f,
    ): Pair<FloatArray, FloatArray> {
        val xs = FloatArray(478) { 0.5f }
        val ys = FloatArray(478) { 0.5f }

        fun setPt(idx: Int, lx: Float, ly: Float) {
            val sx = lx * scale
            val sy = ly * scale
            val rx = sx * cos(rollRad) - sy * sin(rollRad)
            val ry = sx * sin(rollRad) + sy * cos(rollRad)
            xs[idx] = 0.5f + rx
            ys[idx] = 0.5f + ry
        }

        // Image-left eye (person's right eye): outer 33, inner 133, iris 468
        setPt(33, -0.18f, -0.12f)
        setPt(133, -0.08f, -0.12f)
        setPt(468, -0.13f + irisShiftX, -0.12f)

        // Image-right eye (person's left eye): inner 362, outer 263, iris 473
        setPt(362, 0.08f, -0.12f)
        setPt(263, 0.18f, -0.12f)
        setPt(473, 0.13f + irisShiftX, -0.12f)

        // Outer & inner lips
        val lipPts = mapOf(
            61 to (-0.07f to 0.12f),
            185 to (-0.05f to 0.105f),
            40 to (-0.03f to 0.10f),
            39 to (-0.02f to 0.098f),
            37 to (-0.01f to 0.096f),
            0 to (0.00f to 0.095f - mouthOpen * 0.5f),
            267 to (0.01f to 0.096f),
            269 to (0.02f to 0.098f),
            270 to (0.03f to 0.10f),
            409 to (0.05f to 0.105f),
            291 to (0.07f to 0.12f),
            146 to (-0.04f to 0.14f + mouthOpen * 0.4f),
            17 to (0.00f to 0.155f + mouthOpen * 0.5f),
            78 to (-0.055f to 0.12f),
            81 to (-0.02f to 0.11f - mouthOpen * 0.3f),
            13 to (0.00f to 0.11f - mouthOpen * 0.5f),
            311 to (0.02f to 0.11f - mouthOpen * 0.3f),
            308 to (0.055f to 0.12f),
            402 to (0.02f to 0.13f + mouthOpen * 0.3f),
            14 to (0.00f to 0.13f + mouthOpen * 0.5f),
            178 to (-0.02f to 0.13f + mouthOpen * 0.3f),
        )
        for ((idx, pt) in lipPts) setPt(idx, pt.first, pt.second)
        return xs to ys
    }

    @Test
    fun mouthGeometryComputesExpectedScaleAndAngle() {
        val (xs, ys) = syntheticFaceLandmarks(rollRad = 0f, scale = 1f)
        val geom = MouthRoiExtractor.computeGeometry(xs, ys, 480f, 640f)
        assertNotNull(geom)
        geom!!
        assertEquals(0f, geom.eyeAngleRad, 1e-3f)
        // dEye = 0.26 * 480 = 124.8 px -> scale = 48 / (0.55 * 124.8) ~= 0.699
        assertEquals(48f / (MouthRoiExtractor.EYE_TO_MOUTH_SCALE_RATIO * geom.eyeDistancePx), geom.scale, 1e-3f)
        assertTrue("Image-right eye X must exceed image-left eye X for upright un-mirrored face", geom.eyeRightX > geom.eyeLeftX)
    }

    @Test
    fun articulatoryExtractorProducesUnitNorm128AndIsScaleRollInvariant() {
        val extA = ArticulatoryExtractor()
        val extB = ArticulatoryExtractor()
        val (xsA, ysA) = syntheticFaceLandmarks(mouthOpen = 0.03f, rollRad = 0f, scale = 1.0f)
        val (xsB, ysB) = syntheticFaceLandmarks(mouthOpen = 0.03f, rollRad = 0.22f, scale = 1.35f)

        val outA = extA.extract(100L, xsA, ysA, aspectRatio = 1f, blendshapes = mapOf("jawOpen" to 0.4f))!!
        val outB = extB.extract(100L, xsB, ysB, aspectRatio = 1f, blendshapes = mapOf("jawOpen" to 0.4f))!!

        assertEquals(VsrDimensions.ARTICULATORY_DIM, outA.feature128.size)
        assertTrue(outA.feature128.all { it.isFinite() })
        assertTrue(outB.feature128.all { it.isFinite() })
        val normA = sqrt(outA.feature128.fold(0f) { acc, v -> acc + v * v })
        assertEquals(1f, normA, 1e-3f)

        // Cosine similarity between rolled+scaled face and canonical face must be ~1.0
        var dot = 0f
        for (i in outA.feature128.indices) dot += outA.feature128[i] * outB.feature128[i]
        assertTrue("Expected Procrustes invariance dot > 0.99, got $dot", dot > 0.99f)
    }

    @Test
    fun visualVadCapturesWithPreRollAndEmitsClip() {
        val vad = VisualVad(
            startThreshold = 0.08f,
            endThreshold = 0.04f,
            preRollFrames = 5,
            startTriggerFrames = 3,
            endSilenceFrames = 4,
            minClipFrames = 8,
            maxClipFrames = 45,
            targetPadFrames = 0,
            warmupFrames = 0,
        )
        val dummyCrop = ByteArray(VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE)
        val dummyArt = FloatArray(VsrDimensions.ARTICULATORY_DIM)

        var ts = 1000L
        // 5 quiet pre-roll frames
        repeat(5) {
            assertEquals(VisualVad.VadEvent.Idle, vad.feed(ts, dummyCrop, dummyArt, 0.01f))
            ts += 33L
        }
        // 3 frames above start threshold -> SpeechStarted
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(ts, dummyCrop, dummyArt, 0.12f)); ts += 33L
        assertEquals(VisualVad.VadEvent.Idle, vad.feed(ts, dummyCrop, dummyArt, 0.14f)); ts += 33L
        val started = vad.feed(ts, dummyCrop, dummyArt, 0.16f); ts += 33L
        assertTrue(started is VisualVad.VadEvent.SpeechStarted)

        // 6 active speech frames
        repeat(6) {
            val ev = vad.feed(ts, dummyCrop, dummyArt, 0.15f); ts += 33L
            assertTrue(ev is VisualVad.VadEvent.Capturing)
        }
        // 4 quiet frames -> ClipReady
        repeat(3) {
            assertTrue(vad.feed(ts, dummyCrop, dummyArt, 0.01f) is VisualVad.VadEvent.Capturing); ts += 33L
        }
        val done = vad.feed(ts, dummyCrop, dummyArt, 0.01f)
        assertTrue("Expected ClipReady, got $done", done is VisualVad.VadEvent.ClipReady)
        val clip = (done as VisualVad.VadEvent.ClipReady).clip
        // 5 pre-roll + 6 active + 4 silence = 15 frames
        assertEquals(15, clip.mouthCrops96.size)
        assertEquals(15, clip.articulatorySeq.size)
        assertEquals(1099L, clip.startMs)
        assertEquals(ts, clip.endMs)
        assertEquals(0.16f, clip.peakMotionEnergy, 1e-4f)
    }

    @Test
    fun gazeRawExtractorAgreesWithBlendshapeSignConvention() {
        // Front-camera bitmap after rotationDegrees=270 (verified on RMX3392 16:27 CALIB log):
        // Looking RIGHT shifts irises toward +x (positive irisShiftX) and raises eyeLookOutLeft/eyeLookInRight.
        val (xsRight, ysRight) = syntheticFaceLandmarks(irisShiftX = 0.025f)
        val gazeRight = GazeRawExtractor.extract(
            timestampMs = 100L,
            xs = xsRight,
            ys = ysRight,
            blendshapes = mapOf("eyeLookOutLeft" to 0.7f, "eyeLookInRight" to 0.7f, "eyeLookDownLeft" to 0.6f, "eyeLookDownRight" to 0.6f),
            transformMatrix4x4 = null,
        )!!
        assertTrue("Looking right should yield positive irisHorizontalRatio: ${gazeRight.irisHorizontalRatio}", gazeRight.irisHorizontalRatio > 0.3f)
        assertTrue("Looking right should yield high lookRightBlendshape", gazeRight.lookRightBlendshape > 0.6f)
        assertEquals(0.6f, gazeRight.lookDownBlendshape, 1e-4f)

        val (xsLeft, ysLeft) = syntheticFaceLandmarks(irisShiftX = -0.025f)
        val gazeLeft = GazeRawExtractor.extract(
            timestampMs = 133L,
            xs = xsLeft,
            ys = ysLeft,
            blendshapes = mapOf("eyeLookInLeft" to 0.7f, "eyeLookOutRight" to 0.7f),
            transformMatrix4x4 = null,
        )!!
        assertTrue("Looking left should yield negative irisHorizontalRatio: ${gazeLeft.irisHorizontalRatio}", gazeLeft.irisHorizontalRatio < -0.3f)
        assertTrue("Looking left should yield high lookLeftBlendshape", gazeLeft.lookLeftBlendshape > 0.6f)
    }

    private fun feedFrame(
        vad: VisualVad,
        id: Int,
        energy: Float,
        auto: Boolean = true,
    ): VisualVad.VadEvent = vad.feed(
        id.toLong(),
        ByteArray(VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE) { id.toByte() },
        FloatArray(VsrDimensions.ARTICULATORY_DIM) { id.toFloat() },
        energy,
        auto,
    )

    private fun assertClipFrames(event: VisualVad.VadEvent, ids: List<Int>, peak: Float) {
        assertTrue("Expected ClipReady, got $event", event is VisualVad.VadEvent.ClipReady)
        val clip = (event as VisualVad.VadEvent.ClipReady).clip
        assertEquals(ids.first().toLong(), clip.startMs)
        assertEquals(ids.last().toLong(), clip.endMs)
        assertEquals(ids, clip.mouthCrops96.map { it[0].toInt() })
        assertEquals(ids.map { it.toFloat() }, clip.articulatorySeq.map { it[0] })
        assertEquals(peak, clip.peakMotionEnergy, 1e-6f)
    }

    @Test
    fun shortAutoBurstIsDiscarded() {
        val vad = VisualVad(preRollFrames = 2, startTriggerFrames = 2, endSilenceFrames = 2, minClipFrames = 5, warmupFrames = 0)
        assertEquals(VisualVad.VadEvent.Idle, feedFrame(vad, 1, 0.2f))
        assertEquals(VisualVad.VadEvent.SpeechStarted(false), feedFrame(vad, 2, 0.2f))
        assertTrue(feedFrame(vad, 3, 0f) is VisualVad.VadEvent.Capturing)
        assertEquals(VisualVad.VadEvent.DiscardedTooShort(4), feedFrame(vad, 4, 0f))
        assertFalse(vad.isCapturing)
        assertEquals(VisualVad.VadEvent.Idle, feedFrame(vad, 5, 0f))
    }

    @Test
    fun manualCaptureWorksWithAutoTriggerDisabled() {
        val vad = VisualVad(preRollFrames = 2, startTriggerFrames = 1, endSilenceFrames = 1, minClipFrames = 3, targetPadFrames = 0, warmupFrames = 0)
        assertEquals(VisualVad.VadEvent.Idle, feedFrame(vad, 1, 0.8f, auto = false))
        assertEquals(VisualVad.VadEvent.Idle, feedFrame(vad, 2, 0.7f, auto = false))
        assertFalse(vad.isCapturing)
        vad.startManualCapture()
        assertTrue(vad.isCapturing)
        assertTrue(feedFrame(vad, 3, 0f, auto = false) is VisualVad.VadEvent.Capturing)
        assertTrue(feedFrame(vad, 4, 0f, auto = false) is VisualVad.VadEvent.Capturing)
        assertClipFrames(vad.stopManualCapture(), listOf(1, 2, 3, 4), 0.8f)
        assertFalse(vad.isCapturing)
        assertEquals(VisualVad.VadEvent.Idle, vad.stopManualCapture())
    }

    @Test
    fun faceLossFinalizesCaptureAndResetAbortsWithoutLeakingFrames() {
        val vad = VisualVad(
            preRollFrames = 2,
            startTriggerFrames = 1,
            minClipFrames = 2,
            targetPadFrames = 0,
            warmupFrames = 0,
            faceLossGraceFrames = 0,
        )
        assertEquals(VisualVad.VadEvent.SpeechStarted(false), feedFrame(vad, 1, 0.2f))
        feedFrame(vad, 2, 0.3f)
        // Face loss finalizes a long-enough capture; it does not discard it.
        assertClipFrames(vad.onFaceLost(), listOf(1, 2), 0.3f)
        assertFalse(vad.isCapturing)
        assertEquals(VisualVad.VadEvent.SpeechStarted(false), feedFrame(vad, 3, 0.4f))
        assertEquals(VisualVad.VadEvent.DiscardedTooShort(1), vad.onFaceLost())
        assertEquals(VisualVad.VadEvent.SpeechStarted(false), feedFrame(vad, 4, 0.5f))
        feedFrame(vad, 5, 0.6f)
        vad.reset()
        assertFalse(vad.isCapturing)
        assertEquals(0, vad.currentFrameCount)
        assertEquals(VisualVad.VadEvent.Idle, vad.stopManualCapture())
        assertEquals(VisualVad.VadEvent.SpeechStarted(false), feedFrame(vad, 6, 0.2f))
        feedFrame(vad, 7, 0.25f)
        assertClipFrames(vad.onFaceLost(), listOf(6, 7), 0.25f)
    }

    @Test
    fun maxFrameCapFinalizesContinuousSpeech() {
        val vad = VisualVad(preRollFrames = 2, startTriggerFrames = 2, minClipFrames = 3, maxClipFrames = 4, targetPadFrames = 0, warmupFrames = 0)
        assertEquals(VisualVad.VadEvent.Idle, feedFrame(vad, 1, 0.1f))
        assertEquals(VisualVad.VadEvent.SpeechStarted(false), feedFrame(vad, 2, 0.2f))
        assertTrue(feedFrame(vad, 3, 0.3f) is VisualVad.VadEvent.Capturing)
        assertClipFrames(feedFrame(vad, 4, 0.4f), listOf(1, 2, 3, 4), 0.4f)
        assertFalse(vad.isCapturing)
        assertEquals(0, vad.currentFrameCount)
    }

    @Test
    fun oneEuroSmoothsJitterTracksStepAndResets() {
        val filter = OneEuroFilter()
        assertEquals(0.0, filter.filter(0, 0.0), 0.0)
        var sumSquared = 0.0
        for (i in 1..100) {
            val input = if (i % 2 == 0) -1.0 else 1.0
            val output = filter.filter(i * 10L, input)
            assertTrue(output.isFinite())
            sumSquared += output * output
        }
        assertTrue("Jitter should be attenuated", sumSquared / 100 < 0.1)
        var step = 0.0
        for (i in 101..200) {
            step = filter.filter(i * 10L, 5.0)
            assertTrue(step.isFinite())
        }
        assertEquals(5.0, step, 0.01)
        filter.reset()
        assertEquals(-3.0, filter.filter(2010, -3.0), 0.0)
        assertEquals(-3.0, filter.filter(2020, Double.NaN), 0.0)
        assertEquals(-3.0, filter.filter(2030, Double.POSITIVE_INFINITY), 0.0)
    }

    @Test
    fun articulatoryMotionAndResetUseOnlyCurrentLandmarks() {
        val extractor = ArticulatoryExtractor()
        val (xs1, ys1) = syntheticFaceLandmarks(mouthOpen = 0.01f)
        val (xs2, ys2) = syntheticFaceLandmarks(mouthOpen = 0.08f)
        val first = extractor.extract(100, xs1, ys1, 1f, emptyMap())!!
        val moved = extractor.extract(133, xs2, ys2, 1f, emptyMap())!!
        assertEquals(0f, first.lipMotionEnergy, 0f)
        assertTrue(moved.lipMotionEnergy > 0f)
        assertTrue(moved.feature128.all { it.isFinite() })
        assertEquals(1f, sqrt(moved.feature128.sumOf { (it * it).toDouble() }).toFloat(), 1e-5f)
        assertTrue(moved.feature128.drop(64).any { it != 0f })
        extractor.reset()
        val afterReset = extractor.extract(166, xs2, ys2, 1f, emptyMap())!!
        assertEquals(0f, afterReset.lipMotionEnergy, 0f)
        assertTrue(afterReset.feature128.drop(64).all { it == 0f })
    }
}
