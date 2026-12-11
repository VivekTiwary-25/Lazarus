package com.lazarus.vsr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class OnnxVisualEncoderTest {
    private class FakeExtractor : VisualEmbeddingExtractor {
        override val isAvailable = true
        override val modelLabel = "fake model"
        override fun encode(mouthCrops96: List<ByteArray>) = FloatArray(768) { (1.0 / sqrt(768.0)).toFloat() }
        override fun close() = Unit
    }

    @Test
    fun preprocessorShapeAndNormalizationInvariantsHold() {
        assertEquals(listOf(1L, 1L, 29L, 88L, 88L), OnnxVisualPreprocessor.INPUT_SHAPE.toList())
        assertEquals(0.421f, OnnxVisualPreprocessor.MEAN)
        assertEquals(0.165f, OnnxVisualPreprocessor.STD)
        val tensor = OnnxVisualPreprocessor.packTensor(listOf(ByteArray(96 * 96) { 64 }))
        assertEquals(OnnxVisualPreprocessor.INPUT_SHAPE.reduce { a, b -> a * b }.toInt(), tensor.size)
        assertTrue(tensor.all { it == 0f && it.isFinite() })
        val normalized = OnnxVisualPreprocessor.l2Normalize(floatArrayOf(3f, 4f))
        assertEquals(0.6f, normalized[0], 1e-6f)
        assertEquals(0.8f, normalized[1], 1e-6f)
    }

    @Test
    fun fakeExtractorBenchmarkRetainsExactSummaryTokenFormat() {
        val result = OnnxBenchmarkRunner(FakeExtractor()).runBenchmark(warmup = 0, runs = 2)
        val summary = formatBenchSummary(result)
        assertTrue(result.available)
        assertEquals(
            "LAZARUS_BENCH model=fake_model available=true runs=2 meanMs=${"%.6f".format(java.util.Locale.ROOT, result.meanMs)} " +
                "medianMs=${"%.6f".format(java.util.Locale.ROOT, result.medianMs)} p90Ms=${"%.6f".format(java.util.Locale.ROOT, result.p90Ms)} " +
                "minMs=${"%.6f".format(java.util.Locale.ROOT, result.minMs)} maxMs=${"%.6f".format(java.util.Locale.ROOT, result.maxMs)} dim=768 norm=1.000000",
            summary,
        )
    }
}
