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

class WordVsrEngineImpl(
    private val repository: PersonalizationRepository,
    private val lm: NextWordLm = IcuNgramLm(),
    private val visualEncoder: VisualEmbeddingExtractor? = null,
    private val dtwMatcher: ArticulatoryDtwMatcher = ArticulatoryDtwMatcher(),
    private val classifier: PersonalClassifier = PersonalClassifier(dtwMatcher),
    private val oovGate: OovRejectionGate = OovRejectionGate(),
    private val defaultUserId: String = "vivek",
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
        if (clip.articulatorySeq.isEmpty() || clip.mouthCrops96.size < thresholds.minFrames) {
            return VsrPredictionResult.NotSure("TOO_SHORT", 0f, elapsedMs(startedAtNs))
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

    companion object {
        fun createAndroid(context: Context, userId: String = "vivek"): WordVsrEngineImpl =
            WordVsrEngineImpl(
                repository = RoomPersonalizationRepository(LazarusDatabase.build(context)),
                lm = IcuNgramLm(),
                visualEncoder = OnnxVisualEncoder(context),
                defaultUserId = userId,
            )
    }
}
