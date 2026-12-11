package com.lazarus.contracts

enum class VsrEngineMode {
    HYBRID_PRETRAINED_PLUS_ARTICULATORY,   // Engine A + Engine B late fusion (default if pretrained allowed)
    PRETRAINED_ONLY,                       // Engine A only
    RULES_SAFE_ARTICULATORY_ONLY           // Engine B only (zero pretrained VSR weights)
}

data class WordCandidate(
    val wordId: String,
    val text: String,
    val score: Float,                      // fused visual + LM score
    val visualSimilarity: Float,           // raw cosine/DTW similarity before LM
    val lmLogProb: Float
)

sealed class VsrPredictionResult {
    data class Candidates(
        val top3: List<WordCandidate>,     // ordered: index 0 = Top-1, 1 = Top-2, 2 = Top-3
        val latencyMs: Long,
        val clipEmbedding: FloatArray?,    // 512-D (Engine A) for online learning
        val clipArticulatory: FloatArray   // flattened 30*128 (Engine B) for online learning
    ) : VsrPredictionResult()

    data class NotSure(
        val reason: String,                // "LOW_SIMILARITY" | "FLAT_MARGIN" | "TOO_SHORT"
        val maxSimilarity: Float,
        val latencyMs: Long
    ) : VsrPredictionResult()
}

interface WordVsrEngine {
    suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>)
    suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult
    suspend fun commitConfirmation(
        userId: String,
        confirmedWordId: String,
        prevWords: List<String>,
        clipEmbedding: FloatArray?,
        clipArticulatory: FloatArray,
        wasTop1: Boolean
    ): Long                                // returns transactionId for Undo
    suspend fun undoLastConfirmation(userId: String): Boolean
    suspend fun getLearningStats(userId: String): LearningMeterStats
}

data class LearningMeterStats(
    val totalConfirmedWords: Int,
    val rollingTop1History: List<Float>    // last 10 points for "Learning your lips" sparkline
)
