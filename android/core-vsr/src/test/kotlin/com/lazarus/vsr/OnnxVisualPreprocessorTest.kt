package com.lazarus.vsr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.round
import kotlin.math.sqrt

class OnnxVisualPreprocessorTest {
    @Test
    fun frameSamplingCoversEndpointsAndMatchesUniformRounding() {
        assertArrayEquals(intArrayOf(), OnnxVisualPreprocessor.sampleFrameIndices(0))
        assertArrayEquals(intArrayOf(), OnnxVisualPreprocessor.sampleFrameIndices(-1))
        for (count in listOf(1, 12, 29, 45)) {
            val indices = OnnxVisualPreprocessor.sampleFrameIndices(count)
            assertEquals(29, indices.size)
            assertEquals(0, indices.first())
            assertEquals(count - 1, indices.last())
            for (i in indices.indices) {
                val expected = round(i * (count - 1) / 28.0).toInt()
                assertEquals(expected, indices[i])
            }
        }
        assertArrayEquals(intArrayOf(0), OnnxVisualPreprocessor.sampleFrameIndices(45, 1))
    }

    @Test
    fun packsCenterCropUnsignedPixelsAndSampledFramesInOrder() {
        val frames = List(45) { frame ->
            ByteArray(96 * 96) { index ->
                val y = index / 96
                val x = index % 96
                if (x < 4 || x >= 92 || y < 4 || y >= 92) 17 else ((frame * 7 + y + x) and 255).toByte()
            }
        }
        frames[0][4 * 96 + 4] = 0xff.toByte()
        val actual = OnnxVisualPreprocessor.packTensor(frames)
        assertEquals(224576, actual.size)
        val sampled = OnnxVisualPreprocessor.sampleFrameIndices(frames.size)
        for (t in 0 until 29) {
            for (y in 0 until 88) {
                for (x in 0 until 88) {
                    val u8 = frames[sampled[t]][(y + 4) * 96 + x + 4].toInt() and 255
                    val expected = (u8 / 255f - 0.421f) / 0.165f
                    assertEquals(expected, actual[t * 88 * 88 + y * 88 + x], 1e-5f)
                }
            }
        }
        assertEquals((1f - 0.421f) / 0.165f, actual[0], 1e-5f)
    }

    @Test
    fun rejectsEmptyAndMalformedCropsIncludingUnsampledFrames() {
        for (frames in listOf(emptyList(), listOf(ByteArray(9215)), List(45) { if (it == 1) ByteArray(1) else ByteArray(9216) })) {
            try {
                OnnxVisualPreprocessor.packTensor(frames)
                throw AssertionError("Invalid crop accepted")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
    }

    @Test
    fun normalizesVectorsAndLeavesZeroFinite() {
        val normalized = OnnxVisualPreprocessor.l2Normalize(floatArrayOf(3f, 4f))
        assertEquals(1f, sqrt(normalized.sumOf { it.toDouble() * it }.toFloat()), 1e-6f)
        assertEquals(0.6f, normalized[0], 1e-6f)
        assertEquals(0.8f, normalized[1], 1e-6f)
        val zero = OnnxVisualPreprocessor.l2Normalize(FloatArray(768))
        assertTrue(zero.all { it == 0f && it.isFinite() })
    }
}
