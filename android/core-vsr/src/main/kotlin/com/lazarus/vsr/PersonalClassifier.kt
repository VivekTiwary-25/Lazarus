package com.lazarus.vsr

import com.lazarus.contracts.VsrDimensions
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.WordCandidate
import kotlin.math.sqrt

data class StoredExemplar(
    val id: Long,
    val wordId: String,
    val isSeed: Boolean,
    val embedding768: FloatArray?,
    val articulatory30x128: FloatArray,
    val createdAtMs: Long,
)

data class ScoredWordRanking(
    val candidates: List<WordCandidate>,
    val maxRawVisualSimilarity: Float,
    val sortedRawVisualSims: List<Float>,
    val rawScoresA: Map<String, Float> = emptyMap(),
    val rawScoresB: Map<String, Float> = emptyMap(),
)

class PersonalClassifier(
    private val dtwMatcher: ArticulatoryDtwMatcher = ArticulatoryDtwMatcher(),
    private val lmAlpha: Float = 0.20f,
) {
    private val words = LinkedHashMap<String, MutableList<StoredExemplar>>()
    private val wordById = HashMap<Long, String>()
    private val prototypes = HashMap<String, FloatArray>()

    init {
        require(lmAlpha.isFinite())
    }

    @Synchronized
    fun loadAll(exemplars: List<StoredExemplar>) {
        // Validate before replacing the current enrollment, including the case in
        // which retaining every seed would make the hard per-word cap impossible.
        require(exemplars.map { it.id }.toSet().size == exemplars.size) { "Duplicate exemplar IDs" }
        require(exemplars.filter { it.isSeed }.groupingBy { it.wordId }.eachCount().values.all {
            it <= MAX_EXEMPLARS_PER_WORD
        }) { "A word cannot contain more than 20 seed exemplars" }
        val owned = exemplars.map(::ownedCopy)
        clear()
        // Batch recomputation: load is not an online prototype update.
        for (exemplar in owned) insert(exemplar)
        for (word in words.keys) recomputePrototype(word)
    }

    @Synchronized
    fun addExemplar(exemplar: StoredExemplar) {
        val owned = ownedCopy(exemplar)
        val seeds = words[owned.wordId]?.count { it.isSeed && it.id != owned.id } ?: 0
        require(!owned.isSeed || seeds < MAX_EXEMPLARS_PER_WORD) { "A word cannot contain more than 20 seed exemplars" }
        val previousWord = wordById[owned.id]
        if (previousWord != null) {
            words.getValue(previousWord).removeAll { it.id == owned.id }
            wordById.remove(owned.id)
        }
        insert(owned)
        if (previousWord != null && previousWord != owned.wordId) recomputePrototype(previousWord)
        recomputePrototype(owned.wordId)
    }

    @Synchronized
    fun removeExemplar(exemplarId: Long): Boolean {
        val word = wordById.remove(exemplarId) ?: return false
        words.getValue(word).removeAll { it.id == exemplarId }
        recomputePrototype(word)
        return true
    }

    @Synchronized
    fun enrolledCounts(): Map<String, Int> = words.mapValues { it.value.size }

    @Synchronized
    fun clear() {
        words.clear()
        wordById.clear()
        prototypes.clear()
    }

    @Synchronized
    fun score(
        mode: VsrEngineMode,
        activeVocabIds: List<String>,
        queryEmbedding768: FloatArray?,
        queryArticulatory30x128: FloatArray,
        lmLogProbs: Map<String, Float>,
    ): ScoredWordRanking {
        val active = activeVocabIds.distinct().filter { words.containsKey(it) }
        if (active.isEmpty()) return ScoredWordRanking(emptyList(), -1f, emptyList())
        val query = if (mode != VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY && queryEmbedding768 != null) {
            normalizedEmbedding(queryEmbedding768)
        } else null
        val scoresA = LinkedHashMap<String, Float>()
        if (query != null) {
            for (word in active) {
                val prototype = prototypes[word] ?: continue
                var best = -1f
                for (exemplar in words.getValue(word)) {
                    val embedding = exemplar.embedding768 ?: continue
                    best = maxOf(best, dot(embedding, query))
                }
                scoresA[word] = 0.60f * dot(prototype, query) + 0.40f * best
            }
        }
        // Pure Engine A avoids DTW entirely when all active classes have embeddings.
        val needsB = mode != VsrEngineMode.PRETRAINED_ONLY || scoresA.size != active.size
        val scoresB = if (needsB) dtwMatcher.scoreWords(
            queryArticulatory30x128,
            active.associateWith { word -> words.getValue(word).map { it.articulatory30x128 } },
            shortlistK = active.size,
        ) else emptyMap()
        val rawVisual = LinkedHashMap<String, Float>()
        for (word in active) {
            val a = scoresA[word]
            val b = scoresB[word]
            rawVisual[word] = when {
                mode == VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY -> b!!
                mode == VsrEngineMode.PRETRAINED_ONLY -> a ?: b!!
                a != null -> 0.80f * a + 0.20f * b!!
                else -> b!!
            }
        }
        val visualRanking = if (mode == VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY && scoresA.isNotEmpty()) {
            val zA = zScores(scoresA)
            val zB = zScores(scoresB)
            active.associateWith { word ->
                zA[word]?.let { 0.80f * it + 0.20f * zB.getValue(word) } ?: zB.getValue(word)
            }
        } else zScores(rawVisual)
        // Missing LM entries are no more probable than the least probable active entry.
        val fallbackLm = active.mapNotNull { lmLogProbs[it] }.minOrNull() ?: 0f
        val rawLm = active.associateWith { lmLogProbs[it] ?: fallbackLm }
        require(rawLm.values.all(Float::isFinite))
        val zLm = zScores(rawLm)
        val alpha = lmAlpha.coerceIn(0f, 0.25f)
        val candidates = active.map { word ->
            WordCandidate(
                wordId = word,
                text = word, // Vocabulary localization is owned by the caller, not the classifier.
                score = (1f - alpha) * visualRanking.getValue(word) + alpha * zLm.getValue(word),
                visualSimilarity = rawVisual.getValue(word),
                lmLogProb = rawLm.getValue(word),
            )
        }.sortedWith(compareByDescending<WordCandidate> { it.score }.thenBy { it.wordId })
        val sortedRaw = rawVisual.values.sortedDescending()
        return ScoredWordRanking(
            candidates = candidates,
            maxRawVisualSimilarity = sortedRaw.first(),
            sortedRawVisualSims = sortedRaw,
            rawScoresA = scoresA,
            rawScoresB = scoresB,
        )
    }

    private fun insert(exemplar: StoredExemplar) {
        val bucket = words.getOrPut(exemplar.wordId) { ArrayList(MAX_EXEMPLARS_PER_WORD + 1) }
        bucket.add(exemplar)
        wordById[exemplar.id] = exemplar.wordId
        if (bucket.size > MAX_EXEMPLARS_PER_WORD) {
            val oldest = bucket.filter { !it.isSeed }.minWithOrNull(
                compareBy<StoredExemplar> { it.createdAtMs }.thenBy { it.id },
            )!!
            bucket.remove(oldest)
            wordById.remove(oldest.id)
        }
    }

    private fun recomputePrototype(word: String) {
        val bucket = words.getValue(word)
        if (bucket.isEmpty()) {
            words.remove(word)
            prototypes.remove(word)
            return
        }
        val embeddings = bucket.mapNotNull { it.embedding768 }
        if (embeddings.isEmpty()) {
            prototypes.remove(word)
            return
        }
        // Recompute in stable exemplar order rather than subtracting from an
        // accumulated sum: add followed by undo restores the exact floating bits.
        val mean = FloatArray(VsrDimensions.VISUAL_EMBEDDING_DIM)
        for (embedding in embeddings) {
            for (d in mean.indices) mean[d] += embedding[d] / embeddings.size
        }
        normalize(mean)
        prototypes[word] = mean
    }

    private fun ownedCopy(exemplar: StoredExemplar): StoredExemplar {
        require(exemplar.articulatory30x128.size == VsrDimensions.ARTICULATORY_FRAMES * VsrDimensions.ARTICULATORY_DIM)
        require(exemplar.articulatory30x128.all(Float::isFinite))
        return exemplar.copy(
            embedding768 = exemplar.embedding768?.let(::normalizedEmbedding),
            articulatory30x128 = exemplar.articulatory30x128.copyOf(),
        )
    }

    private fun normalizedEmbedding(values: FloatArray): FloatArray {
        require(values.size == VsrDimensions.VISUAL_EMBEDDING_DIM && values.all(Float::isFinite))
        return values.copyOf().also(::normalize)
    }

    private fun normalize(values: FloatArray) {
        var squaredNorm = 0.0
        for (value in values) squaredNorm += value.toDouble() * value
        if (squaredNorm == 0.0) return
        val inverseNorm = 1.0 / sqrt(squaredNorm)
        for (i in values.indices) values[i] = (values[i] * inverseNorm).toFloat()
    }

    private fun dot(a: FloatArray, b: FloatArray): Float {
        var result = 0f
        for (i in a.indices) result += a[i] * b[i]
        return result.coerceIn(-1f, 1f)
    }

    private fun zScores(values: Map<String, Float>): Map<String, Float> {
        if (values.isEmpty()) return emptyMap()
        val mean = values.values.sumOf { it.toDouble() } / values.size
        val variance = values.values.sumOf { (it - mean) * (it - mean) } / values.size
        val deviation = sqrt(variance)
        return values.mapValues { (_, value) -> if (deviation <= 1e-8) 0f else ((value - mean) / deviation).toFloat() }
    }

    companion object {
        const val MAX_EXEMPLARS_PER_WORD = 20
    }
}
