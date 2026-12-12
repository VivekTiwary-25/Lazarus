package com.lazarus.vsr

import android.content.Context
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import com.lazarus.contracts.WordVsrEngine
import com.lazarus.lm.IcuNgramLm
import com.lazarus.lm.NextWordLm
import com.lazarus.lm.NgramTransitionCount
import com.lazarus.vsr.db.LazarusDatabase
import java.util.Locale

class WordVsrEngineImpl(
    private val repository: PersonalizationRepository,
    private val lm: NextWordLm = IcuNgramLm(),
    private val visualEncoder: VisualEmbeddingExtractor? = null,
    private val dtwMatcher: ArticulatoryDtwMatcher = ArticulatoryDtwMatcher(),
    private val classifier: PersonalClassifier = PersonalClassifier(dtwMatcher),
    private val oovGate: OovRejectionGate = OovRejectionGate(),
    private val defaultUserId: String = "vivek",
    private val logSink: (tag: String, message: String) -> Unit = DEFAULT_LOG_SINK,
) : WordVsrEngine {
    @Volatile
    private var mode: VsrEngineMode = VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY

    @Volatile
    private var activeVocab: List<String> = emptyList()

    override suspend fun initialize(mode: VsrEngineMode, activeVocabIds: List<String>) {
        this.mode = mode
        activeVocab = activeVocabIds.toList()
        reloadExemplars(defaultUserId)
        lm.restoreCounts(repository.loadNgramCounts(defaultUserId).map { count ->
            NgramTransitionCount(count.contextKey, count.nextWordId, count.count)
        })
    }

    fun setEngineMode(mode: VsrEngineMode) {
        this.mode = mode
    }

    fun currentEngineMode(): VsrEngineMode = mode

    fun setOovThresholds(thresholds: OovThresholds) {
        oovGate.thresholds = thresholds
    }

    fun loadSeedSentences(seedSentences: List<String>) {
        lm.loadSeeds(activeVocab, seedSentences)
    }

    suspend fun enrollSeedClip(userId: String, wordId: String, clip: CapturedClip): Int {
        val art30x128 = dtwMatcher.resampleTo30x128(clip.articulatorySeq)
        val embedding = if (visualEncoder?.isAvailable == true) visualEncoder.encode(clip.mouthCrops96) else null
        val createdAtMs = System.currentTimeMillis()
        val id = repository.insertSeedExemplar(userId, wordId, embedding, art30x128, createdAtMs)
        classifier.addExemplar(
            StoredExemplar(id, wordId, true, embedding, art30x128, createdAtMs),
        )
        return classifier.enrolledCounts()[wordId] ?: 0
    }

    suspend fun clearSeedExemplars(userId: String = defaultUserId) {
        repository.clearSeedExemplars(userId)
        reloadExemplars(userId)
    }

    private suspend fun reloadExemplars(userId: String) {
        classifier.loadAll(repository.loadExemplars(userId).map { exemplar ->
            StoredExemplar(
                id = exemplar.id,
                wordId = exemplar.wordId,
                isSeed = exemplar.isSeed,
                embedding768 = exemplar.embedding768,
                articulatory30x128 = exemplar.articulatory30x128,
                createdAtMs = exemplar.createdAtMs,
            )
        })
    }

    fun enrolledWordCounts(): Map<String, Int> = classifier.enrolledCounts()

    fun isPretrainedAvailable(): Boolean = visualEncoder?.isAvailable == true

    fun pretrainedModelLabel(): String = visualEncoder?.modelLabel ?: "unavailable"

    fun close() {
        visualEncoder?.close()
    }

    override suspend fun predict(clip: CapturedClip, prevWords: List<String>): VsrPredictionResult {
        val startedAtNs = System.nanoTime()
        val thresholds = oovGate.thresholds
        val meanGray = computeMidCropMeanGray(clip.mouthCrops96)
        if (clip.articulatorySeq.isEmpty() || clip.mouthCrops96.size < thresholds.minFrames) {
            val latencyMs = elapsedMs(startedAtNs)
            emitPredictLog(
                clip = clip,
                mode = mode,
                meanGray = meanGray,
                ranking = null,
                thresholds = thresholds,
                rejection = "TOO_SHORT",
                latencyMs = latencyMs,
            )
            return VsrPredictionResult.NotSure("TOO_SHORT", 0f, latencyMs)
        }

        val currentMode = mode
        val vocab = activeVocab
        val art30x128 = dtwMatcher.resampleTo30x128(clip.articulatorySeq)
        val clipEmbedding = if (
            currentMode != VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY && visualEncoder?.isAvailable == true
        ) visualEncoder.encode(clip.mouthCrops96) else null
        val lmLogProbs = lm.scoreNextWords(prevWords, vocab)
        val ranking = classifier.score(currentMode, vocab, clipEmbedding, art30x128, lmLogProbs)
        val rejection = oovGate.evaluate(
            clip.mouthCrops96.size,
            clip.peakMotionEnergy,
            currentMode,
            ranking.sortedRawVisualSims,
        )
        val latencyMs = elapsedMs(startedAtNs)
        emitPredictLog(
            clip = clip,
            mode = currentMode,
            meanGray = meanGray,
            ranking = ranking,
            thresholds = thresholds,
            rejection = rejection,
            latencyMs = latencyMs,
        )
        if (rejection != null) {
            return VsrPredictionResult.NotSure(rejection, ranking.maxRawVisualSimilarity, latencyMs)
        }
        return VsrPredictionResult.Candidates(
            top3 = ranking.candidates.take(3),
            latencyMs = latencyMs,
            clipEmbedding = clipEmbedding,
            clipArticulatory = art30x128,
        )
    }

    override suspend fun commitConfirmation(
        userId: String,
        confirmedWordId: String,
        prevWords: List<String>,
        clipEmbedding: FloatArray?,
        clipArticulatory: FloatArray,
        wasTop1: Boolean,
    ): Long {
        val now = System.currentTimeMillis()
        val (txId, exemplarId) = repository.recordConfirmation(
            userId,
            confirmedWordId,
            prevWords,
            clipEmbedding,
            clipArticulatory,
            wasTop1,
            now,
        )
        classifier.addExemplar(
            StoredExemplar(exemplarId, confirmedWordId, false, clipEmbedding, clipArticulatory, now),
        )
        val updatedCounts = lm.recordTransition(prevWords, confirmedWordId)
        repository.upsertNgramCounts(userId, updatedCounts.map { it.toPersisted() })
        return txId
    }

    override suspend fun undoLastConfirmation(userId: String): Boolean {
        val undo = repository.popLastConfirmation(userId) ?: return false
        classifier.removeExemplar(undo.removedExemplarId)
        val updatedCounts = lm.undoTransition(undo.prevWords, undo.wordId)
        repository.upsertNgramCounts(userId, updatedCounts.map { it.toPersisted() })
        return true
    }

    override suspend fun getLearningStats(userId: String): LearningMeterStats =
        repository.getLearningStats(userId)

    private fun NgramTransitionCount.toPersisted() = PersistedNgramCount(contextKey, nextWordId, count)

    private fun elapsedMs(startedAtNs: Long): Long = (System.nanoTime() - startedAtNs) / 1_000_000L

    private fun computeMidCropMeanGray(crops: List<ByteArray>): Float {
        if (crops.isEmpty()) return 0f
        val mid = crops[crops.size / 2]
        if (mid.isEmpty()) return 0f
        var sum = 0L
        for (b in mid) sum += (b.toInt() and 0xFF)
        return sum.toFloat() / mid.size
    }

    private fun emitPredictLog(
        clip: CapturedClip,
        mode: VsrEngineMode,
        meanGray: Float,
        ranking: ScoredWordRanking?,
        thresholds: OovThresholds,
        rejection: String?,
        latencyMs: Long,
    ) {
        val tauSim = when (mode) {
            VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY -> thresholds.tauSimEngineB
            VsrEngineMode.PRETRAINED_ONLY -> thresholds.tauSimEngineA
            VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY -> thresholds.tauSimHybrid
        }
        val tauMargin = if (mode == VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY) {
            minOf(thresholds.tauMinMargin, thresholds.tauMinMarginEngineB)
        } else {
            thresholds.tauMinMargin
        }
        val sims = ranking?.sortedRawVisualSims.orEmpty()
        val maxSim = sims.getOrNull(0) ?: 0f
        val margin = if (sims.size >= 2) sims[0] - sims[1] else 0f
        val top3Text = ranking?.candidates?.take(3)?.joinToString(", ") { c ->
            val a = ranking.rawScoresA[c.wordId]
            val b = ranking.rawScoresB[c.wordId]
            val aStr = if (a != null) String.format(Locale.US, "%.3f", a) else "-"
            val bStr = if (b != null) String.format(Locale.US, "%.3f", b) else "-"
            String.format(Locale.US, "%s(H=%.3f,A=%s,B=%s,s=%.2f)", c.wordId, c.visualSimilarity, aStr, bStr, c.score)
        } ?: ""
        val visTop3Text = ranking?.candidates
            ?.sortedByDescending { it.visualSimilarity }
            ?.take(3)
            ?.joinToString(", ") { c -> String.format(Locale.US, "%s(%.3f)", c.wordId, c.visualSimilarity) }
            ?: ""
        val decision = if (rejection == null) "ACCEPT" else "REJECT:$rejection"
        val line = String.format(
            Locale.US,
            "predict clip=%s frames=%d peak=%.3f meanGray=%.1f mode=%s decision=%s maxSim=%.4f margin=%.4f tauSim=%.3f tauMargin=%.4f minMotion=%.3f latencyMs=%d top3=[%s] visTop3=[%s]",
            clip.clipId,
            clip.mouthCrops96.size,
            clip.peakMotionEnergy,
            meanGray,
            mode.name,
            decision,
            maxSim,
            margin,
            tauSim,
            tauMargin,
            thresholds.minMotionEnergy,
            latencyMs,
            top3Text,
            visTop3Text,
        )
        logSink(LOG_TAG, line)
    }

    companion object {
        const val LOG_TAG = "LAZARUS_VSR"

        val DEFAULT_LOG_SINK: (String, String) -> Unit = { tag, msg ->
            try {
                android.util.Log.i(tag, msg)
            } catch (_: RuntimeException) {
                // Host-JVM unit tests: android.util.Log is not mocked.
            }
        }

        fun createAndroid(context: Context, userId: String = "vivek"): WordVsrEngineImpl =
            WordVsrEngineImpl(
                repository = RoomPersonalizationRepository(LazarusDatabase.build(context)),
                lm = IcuNgramLm(),
                visualEncoder = OnnxVisualEncoder(context),
                defaultUserId = userId,
            )
    }
}
