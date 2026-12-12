package com.lazarus.vision

import org.junit.Assert.*
import org.junit.Test

class GazeRawAndFilterEdgeTest {
    private fun xs(shift: Float = 0f) = FloatArray(474).apply {
        this[33] = 0.1f; this[133] = 0.3f; this[468] = 0.2f + shift
        this[362] = 0.6f; this[263] = 0.8f; this[473] = 0.7f + shift
    }
    private fun gaze(x: FloatArray = xs(), shapes: Map<String, Float> = emptyMap(), matrix: FloatArray? = null) =
        GazeRawExtractor.extract(1, x, FloatArray(474), shapes, matrix)!!

    @Test fun signsAndBlendshapes() {
        val left = gaze(xs(-0.05f), mapOf("eyeLookInLeft" to 0.9f, "eyeLookOutRight" to 0.7f))
        val right = gaze(xs(0.05f), mapOf("eyeLookOutLeft" to 0.9f, "eyeLookInRight" to 0.7f))
        assertTrue(left.irisHorizontalRatio < 0f && left.lookLeftBlendshape > left.lookRightBlendshape)
        assertTrue(right.irisHorizontalRatio > 0f && right.lookRightBlendshape > right.lookLeftBlendshape)
        assertEquals(0f, gaze().irisHorizontalRatio, 1e-6f)
        val b = gaze(shapes = mapOf("eyeBlinkLeft" to -1f, "eyeBlinkRight" to 2f, "eyeLookUpLeft" to 0.2f, "eyeLookUpRight" to 0.8f, "eyeLookDownLeft" to 0.3f, "eyeLookDownRight" to 0.7f))
        assertEquals(0f, b.blinkLeft, 0f); assertEquals(1f, b.blinkRight, 0f); assertEquals(0.5f, b.lookUpBlendshape, 1e-6f); assertEquals(0.5f, b.lookDownBlendshape, 1e-6f)
    }

    @Test fun yawAndDegenerateMatrices() {
        fun matrix(r02: Float, r22: Float, r20: Float = 0f) = FloatArray(16).apply { this[8] = r02; this[10] = r22; this[2] = r20 }
        assertEquals(0f, GazeRawExtractor.extractYawDeg(matrix(0f, 1f)), 0f)
        assertEquals(30f, GazeRawExtractor.extractYawDeg(matrix(0.5f, 0.8660254f)), 0.001f)
        assertEquals(-30f, GazeRawExtractor.extractYawDeg(matrix(-0.5f, 0.8660254f)), 0.001f)
        assertEquals(30f, GazeRawExtractor.extractYawDeg(matrix(0f, 0f, -0.5f)), 0.001f)
        assertEquals(0f, GazeRawExtractor.extractYawDeg(null), 0f)
        assertEquals(0f, GazeRawExtractor.extractYawDeg(FloatArray(15)), 0f)
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) for (index in listOf(2, 8, 10)) {
            assertEquals(0f, GazeRawExtractor.extractYawDeg(matrix(0f, 1f).apply { this[index] = bad }), 0f)
        }
    }

    @Test fun malformedLandmarksAndBlendshapes() {
        assertNull(GazeRawExtractor.extract(0, FloatArray(473), FloatArray(474), emptyMap(), null))
        assertNull(GazeRawExtractor.extract(0, xs(), FloatArray(473), emptyMap(), null))
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            for (index in listOf(33, 133, 468, 362, 263, 473)) assertEquals(0f, gaze(xs().apply { this[index] = bad }).irisHorizontalRatio, 0f)
            for (key in listOf("eyeLookOutLeft", "eyeLookInRight", "eyeLookInLeft", "eyeLookOutRight", "eyeLookUpLeft", "eyeLookUpRight", "eyeLookDownLeft", "eyeLookDownRight", "eyeBlinkLeft", "eyeBlinkRight")) {
                val frame = gaze(shapes = mapOf(key to bad))
                assertEquals(0f, frame.lookLeftBlendshape + frame.lookRightBlendshape + frame.lookUpBlendshape + frame.lookDownBlendshape + frame.blinkLeft + frame.blinkRight, 0f)
            }
        }
        assertEquals(0f, gaze(xs().apply { this[133] = this[33] }).irisHorizontalRatio, 0f)
        assertEquals(0f, gaze(xs().apply { this[263] = this[362] - 0.1f }).irisHorizontalRatio, 0f)
        assertEquals(0f, gaze(xs().apply { this[133] = this[33] + 0.000001f }).irisHorizontalRatio, 0f)
    }

    @Test fun filterRejectsBadSamplesAndRecovers() {
        val f = OneEuroFilter()
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) assertEquals(0.0, f.filter(0, bad), 0.0)
        assertEquals(1.0, f.filter(100, 1.0), 0.0)
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) assertEquals(1.0, f.filter(110, bad), 0.0)
        assertEquals(1.0, f.filter(100, 7.0), 0.0)
        assertEquals(1.0, f.filter(99, 7.0), 0.0)
        val next = f.filter(120, 2.0)
        assertTrue(next > 1.0 && next < 2.0)
        assertEquals(3.0, f.filter(Long.MAX_VALUE, 3.0), 0.0)
        assertEquals(3.0, f.filter(Long.MAX_VALUE, Double.NaN), 0.0)
        val extremes = OneEuroFilter()
        extremes.filter(1, Double.MAX_VALUE)
        assertEquals(Double.MAX_VALUE, extremes.filter(2, -Double.MAX_VALUE), 0.0)
        assertTrue(extremes.filter(3, 1.0).isFinite())
    }

    @Test fun governorThresholdsAndInvalidInputs() {
        val g = LoadGovernor()
        assertEquals(30L, g.update(0, 999, 0)); assertEquals(30L, g.update(-1, 999, 0))
        g.update(1, -1, 0)
        for (i in 0..6) assertEquals(30L, g.update(4001, 121, 0))
        assertEquals(45L, g.update(4001, 121, 0))
        assertEquals(45L, g.update(1, 0, 0))
        for (i in 0..7) g.update(34000, 64, 0)
        assertEquals(45L, g.gapMs)
        assertEquals(30L, g.update(34001, 64, 0))
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) assertEquals(30L, g.update(34002, -1, 0, bad))
        repeat(1000) { g.update(34003, 120, 0) }
        assertEquals(30L, g.gapMs)
        assertEquals(65L, g.update(34004, null, LoadGovernor.THERMAL_CRITICAL, 42f))
    }
}
