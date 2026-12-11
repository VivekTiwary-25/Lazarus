package com.lazarus.vsr

import com.lazarus.contracts.VsrDimensions
import kotlin.math.sqrt

/** Engine B. Flattened inputs contain 30 row-major, L2-normalized 128-D frames. */
class ArticulatoryDtwMatcher {
    private val dpBuffers = object : ThreadLocal<FloatArray>() {
        override fun initialValue() = FloatArray(STRIDE * STRIDE)
    }

    fun resampleTo30x128(seq: List<FloatArray>): FloatArray {
        require(seq.isNotEmpty()) { "At least one articulatory frame is required" }
        require(seq.all { it.size == DIM && it.all(Float::isFinite) })
        val result = FloatArray(FRAMES * DIM)
        for (frame in 0 until FRAMES) {
            val position = frame.toDouble() * (seq.size - 1) / (FRAMES - 1)
            val left = position.toInt()
            val right = minOf(left + 1, seq.lastIndex)
            val fraction = (position - left).toFloat()
            val offset = frame * DIM
            for (d in 0 until DIM) {
                result[offset + d] = seq[left][d] * (1f - fraction) + seq[right][d] * fraction
            }
            normalize(result, offset, DIM)
        }
        return result
    }

    fun pooledMean128(flat30x128: FloatArray): FloatArray {
        require(flat30x128.size == FRAMES * DIM)
        val mean = FloatArray(DIM)
        for (frame in 0 until FRAMES) {
            val offset = frame * DIM
            for (d in 0 until DIM) mean[d] += flat30x128[offset + d] / FRAMES
        }
        normalize(mean, 0, DIM)
        return mean
    }

    fun bandedDtwDistance(seqA: FloatArray, seqB: FloatArray, radius: Int = 5): Float {
        require(seqA.size == FRAMES * DIM && seqB.size == FRAMES * DIM)
        require(radius >= 0)
        val dp = dpBuffers.get()!!
        dp.fill(Float.POSITIVE_INFINITY)
        dp[0] = 0f
        for (i in 1..FRAMES) {
            val aOffset = (i - 1) * DIM
            val row = i * STRIDE
            val previousRow = row - STRIDE
            // Clamp before adding/subtracting to support even Int.MAX_VALUE radii.
            val band = minOf(radius, FRAMES)
            for (j in maxOf(1, i - band)..minOf(FRAMES, i + band)) {
                val bOffset = (j - 1) * DIM
                var dot = 0f
                for (d in 0 until DIM) dot += seqA[aOffset + d] * seqB[bOffset + d]
                val cost = 1f - dot.coerceIn(-1f, 1f)
                dp[row + j] = cost + minOf(dp[previousRow + j], dp[row + j - 1], dp[previousRow + j - 1])
            }
        }
        return dp[FRAMES * STRIDE + FRAMES] / (2f * FRAMES)
    }

    fun scoreWords(
        query30x128: FloatArray,
        templatesByWord: Map<String, List<FloatArray>>,
        shortlistK: Int = 15,
    ): Map<String, Float> {
        require(shortlistK > 0)
        val queryMean = pooledMean128(query30x128)
        val coarse = LinkedHashMap<String, Float>(templatesByWord.size)
        for ((word, templates) in templatesByWord) {
            require(templates.isNotEmpty()) { "Enrolled words must have templates" }
            var best = -1f
            for (template in templates) {
                val mean = pooledMean128(template)
                var dot = 0f
                for (d in 0 until DIM) dot += queryMean[d] * mean[d]
                best = maxOf(best, dot.coerceIn(-1f, 1f))
            }
            coarse[word] = best
        }
        val shortlist = coarse.entries.sortedWith(
            compareByDescending<Map.Entry<String, Float>> { it.value }.thenBy { it.key },
        ).take(shortlistK)
        val scores = LinkedHashMap<String, Float>(coarse.size)
        // A diagonal path costs <= 60, so fine similarity is >= 0. Coarse-only
        // scores in [-1, 0] cannot outrank a verified fine match.
        for ((word, similarity) in coarse) scores[word] = (similarity - 1f) * 0.5f
        for ((word, _) in shortlist) {
            var distance = Float.POSITIVE_INFINITY
            for (template in templatesByWord.getValue(word)) {
                distance = minOf(distance, bandedDtwDistance(query30x128, template))
            }
            scores[word] = (1f - distance).coerceIn(-1f, 1f)
        }
        return scores
    }

    private fun normalize(values: FloatArray, offset: Int, length: Int) {
        var squaredNorm = 0.0
        for (i in offset until offset + length) squaredNorm += values[i].toDouble() * values[i]
        if (squaredNorm == 0.0) return // A zero observation remains zero, never NaN.
        val inverseNorm = 1.0 / sqrt(squaredNorm)
        for (i in offset until offset + length) values[i] = (values[i] * inverseNorm).toFloat()
    }

    private companion object {
        const val DIM = VsrDimensions.ARTICULATORY_DIM
        const val FRAMES = VsrDimensions.ARTICULATORY_FRAMES
        const val STRIDE = FRAMES + 1
    }
}
