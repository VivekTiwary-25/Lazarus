package com.lazarus.vsr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class OnnxBenchmarkRunnerTest {
    private class FakeExtractor(override val isAvailable: Boolean = true) : VisualEmbeddingExtractor {
        override val modelLabel = "fake model"
        var calls = 0
        override fun encode(mouthCrops96: List<ByteArray>): FloatArray {
            calls++
            return FloatArray(768) { (1.0 / sqrt(768.0)).toFloat() }
        }
        override fun close() = Unit
    }

    @Test
    fun unavailableModelDoesNotRun() {
        val extractor = FakeExtractor(false)
        val result = OnnxBenchmarkRunner(extractor).runBenchmark()
        assertFalse(result.available)
        assertEquals(0, extractor.calls)
        assertEquals(0, result.runs)
        assertEquals(0.0, result.meanMs, 0.0)
        assertEquals(0.0, result.medianMs, 0.0)
        assertEquals(0.0, result.p90Ms, 0.0)
        assertEquals(0.0, result.minMs, 0.0)
        assertEquals(0.0, result.maxMs, 0.0)
    }

    @Test
    fun benchmarkRunsWarmupAndMeasuredIterations() {
        val extractor = FakeExtractor()
        val result = OnnxBenchmarkRunner(extractor).runBenchmark(warmup = 3, runs = 20)
        assertEquals(23, extractor.calls)
        assertTrue(result.available)
        assertEquals(20, result.runs)
        assertEquals(768, result.embeddingDim)
        assertEquals(1f, result.embeddingNorm, 1e-5f)
        assertTrue(listOf(result.meanMs, result.medianMs, result.p90Ms, result.minMs, result.maxMs).all { it.isFinite() && it >= 0.0 })
        assertTrue(result.minMs <= result.medianMs && result.medianMs <= result.p90Ms && result.p90Ms <= result.maxMs)
    }

    @Test
    fun statisticsUseNearestRankAndDoNotMutateInput() {
        val even = doubleArrayOf(4.0, 1.0, 3.0, 2.0)
        assertEquals(BenchStats(2.5, 2.5, 4.0, 1.0, 4.0), computeStats(even))
        assertArrayEquals(doubleArrayOf(4.0, 1.0, 3.0, 2.0), even, 0.0)
        assertEquals(BenchStats(3.0, 3.0, 5.0, 1.0, 5.0), computeStats(doubleArrayOf(5.0, 1.0, 4.0, 2.0, 3.0)))
        assertEquals(BenchStats(5.5, 5.5, 9.0, 1.0, 10.0), computeStats(DoubleArray(10) { (it + 1).toDouble() }))
        assertEquals(BenchStats(0.0, 0.0, 0.0, 0.0, 0.0), computeStats(doubleArrayOf()))
    }

    @Test
    fun syntheticClipIsDeterministicAndVaried() {
        val clip = syntheticBenchmarkClip()
        val again = syntheticBenchmarkClip()
        assertEquals(29, clip.size)
        clip.forEachIndexed { index, frame ->
            assertEquals(9216, frame.size)
            assertTrue(frame.any { it != frame[0] })
            assertArrayEquals(frame, again[index])
        }
        assertFalse(clip[0].contentEquals(clip[1]))
    }

    @Test
    fun summaryIncludesAllFieldsOnOneLine() {
        val summary = formatBenchSummary(OnnxBenchResult("fake model", true, 2, 1.0, 1.1, 1.2, 0.9, 1.3, 1f, 768))
        for (field in listOf("LAZARUS_BENCH", "model=fake_model", "available=true", "runs=2", "meanMs=", "medianMs=", "p90Ms=", "minMs=", "maxMs=", "dim=768", "norm=")) {
            assertTrue(field, summary.contains(field))
        }
        assertFalse(summary.contains('\n'))
    }
}
