package com.lazarus.vsr

import android.content.Context
import android.util.Log
import com.lazarus.contracts.VsrDimensions
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.sqrt

data class OnnxBenchResult(
    val modelLabel: String,
    val available: Boolean,
    val runs: Int,
    val meanMs: Double,
    val medianMs: Double,
    val p90Ms: Double,
    val minMs: Double,
    val maxMs: Double,
    val embeddingNorm: Float,
    val embeddingDim: Int,
)

data class BenchStats(
    val meanMs: Double,
    val medianMs: Double,
    val p90Ms: Double,
    val minMs: Double,
    val maxMs: Double,
)

/** P90 uses the nearest-rank definition. The input is not modified. */
fun computeStats(samplesMs: DoubleArray): BenchStats {
    if (samplesMs.isEmpty()) return BenchStats(0.0, 0.0, 0.0, 0.0, 0.0)
    val sorted = samplesMs.sortedArray()
    val middle = sorted.size / 2
    val median = if (sorted.size % 2 == 0) {
        (sorted[middle - 1] + sorted[middle]) / 2.0
    } else {
        sorted[middle]
    }
    return BenchStats(
        samplesMs.average(), median, sorted[ceil(sorted.size * 0.9).toInt() - 1],
        sorted.first(), sorted.last(),
    )
}

fun syntheticBenchmarkClip(): List<ByteArray> = List(VsrDimensions.VISUAL_FRAMES) { frame ->
    val size = VsrDimensions.MOUTH_ROI_SIZE
    ByteArray(size * size) { pixel ->
        ((pixel % size + pixel / size + frame * 7) and 255).toByte()
    }
}

fun formatBenchSummary(result: OnnxBenchResult): String = String.format(
    Locale.ROOT,
    "LAZARUS_BENCH model=%s available=%s runs=%d meanMs=%.6f medianMs=%.6f p90Ms=%.6f minMs=%.6f maxMs=%.6f dim=%d norm=%.6f",
    result.modelLabel.replace(Regex("\\s+"), "_"), result.available, result.runs,
    result.meanMs, result.medianMs, result.p90Ms, result.minMs, result.maxMs,
    result.embeddingDim, result.embeddingNorm,
)

class OnnxBenchmarkRunner(private val extractor: VisualEmbeddingExtractor) {
    fun runBenchmark(warmup: Int = 3, runs: Int = 20): OnnxBenchResult {
        require(warmup >= 0) { "warmup must be non-negative" }
        require(runs > 0) { "runs must be positive" }
        val result = if (!extractor.isAvailable) {
            OnnxBenchResult(extractor.modelLabel, false, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0f, 0)
        } else {
            val clip = syntheticBenchmarkClip()
            repeat(warmup) { checkNotNull(extractor.encode(clip)) { "Encoder returned no embedding" } }
            val samples = DoubleArray(runs)
            var embedding = FloatArray(0)
            repeat(runs) { index ->
                val start = System.nanoTime()
                embedding = checkNotNull(extractor.encode(clip)) { "Encoder returned no embedding" }
                samples[index] = (System.nanoTime() - start) / 1_000_000.0
            }
            val stats = computeStats(samples)
            val norm = sqrt(embedding.sumOf { it.toDouble() * it }).toFloat()
            OnnxBenchResult(
                extractor.modelLabel, true, runs, stats.meanMs, stats.medianMs, stats.p90Ms,
                stats.minMs, stats.maxMs, norm, embedding.size,
            )
        }
        try {
            Log.i("LAZARUS_BENCH", formatBenchSummary(result))
        } catch (_: RuntimeException) {
            // Android's stub Log throws on a host JVM.
        }
        return result
    }
}

fun runAssetBenchmark(
    context: Context,
    assetPath: String,
    warmup: Int = 3,
    runs: Int = 20,
    intraOpThreads: Int = 4,
    useXnnpack: Boolean = false,
): OnnxBenchResult {
    val encoder = OnnxVisualEncoder(context, listOf(assetPath), intraOpThreads, useXnnpack)
    return try {
        OnnxBenchmarkRunner(encoder).runBenchmark(warmup, runs)
    } finally {
        encoder.close()
    }
}
