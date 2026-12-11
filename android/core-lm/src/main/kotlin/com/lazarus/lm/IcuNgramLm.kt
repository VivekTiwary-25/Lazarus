package com.lazarus.lm

import java.util.Locale
import kotlin.math.ln

data class NgramTransitionCount(
    val contextKey: String,
    val nextWordId: String,
    val count: Int,
)

interface NextWordLm {
    fun loadSeeds(activeVocab: List<String>, seedSentences: List<String>)
    fun restoreCounts(counts: List<NgramTransitionCount>)
    fun scoreNextWords(prevWords: List<String>, activeVocab: List<String>): Map<String, Float>
    fun recordTransition(prevWords: List<String>, wordId: String): List<NgramTransitionCount>
    fun undoTransition(prevWords: List<String>, wordId: String): List<NgramTransitionCount>
}

class IcuNgramLm(private val smoothingK: Float = 0.1f) : NextWordLm {
    private val seedCounts = mutableMapOf<String, MutableMap<String, Int>>()
    private val userCounts = mutableMapOf<String, MutableMap<String, Int>>()

    @Synchronized
    override fun loadSeeds(activeVocab: List<String>, seedSentences: List<String>) {
        seedCounts.clear()
        val allowedWords = activeVocab.mapTo(HashSet()) { normalize(it) }
        for (sentence in seedSentences) {
            val words = sentence.split(WHITESPACE).filter(String::isNotEmpty).map(::normalize)
            for (index in words.indices) {
                val nextWord = words[index]
                if (nextWord !in allowedWords) continue
                add(seedCounts, UNIGRAM_CONTEXT, nextWord, 1)
                add(seedCounts, bigramContext(words, index), nextWord, 1)
                if (index >= 2) add(seedCounts, trigramContext(words, index), nextWord, 1)
            }
        }
    }

    @Synchronized
    override fun restoreCounts(counts: List<NgramTransitionCount>) {
        userCounts.clear()
        for (transition in counts) {
            if (transition.count <= 0) continue
            add(
                userCounts,
                normalizeContext(transition.contextKey),
                normalize(transition.nextWordId),
                transition.count,
            )
        }
    }

    @Synchronized
    override fun scoreNextWords(
        prevWords: List<String>,
        activeVocab: List<String>,
    ): Map<String, Float> {
        val vocab = activeVocab.map(::normalize).distinct()
        if (vocab.isEmpty()) return emptyMap()

        val normalizedPrevWords = prevWords.map(::normalize)
        val unigramCounts = combinedCounts(UNIGRAM_CONTEXT)
        val bigramCounts = combinedCounts(bigramContext(normalizedPrevWords, normalizedPrevWords.size))
        val trigramCounts = if (normalizedPrevWords.size >= 2) {
            combinedCounts(trigramContext(normalizedPrevWords, normalizedPrevWords.size))
        } else {
            emptyMap()
        }

        return buildMap(vocab.size) {
            for (word in vocab) {
                val p1 = smoothedProbability(unigramCounts, word, vocab.size)
                val p2 = smoothedProbability(bigramCounts, word, vocab.size)
                val probability = if (normalizedPrevWords.size >= 2) {
                    val p3 = smoothedProbability(trigramCounts, word, vocab.size)
                    0.65f * p3 + 0.25f * p2 + 0.10f * p1
                } else {
                    0.80f * p2 + 0.20f * p1
                }
                put(word, ln(probability.coerceAtLeast(MIN_PROBABILITY)))
            }
        }
    }

    @Synchronized
    override fun recordTransition(
        prevWords: List<String>,
        wordId: String,
    ): List<NgramTransitionCount> = updateTransition(prevWords, wordId, delta = 1)

    @Synchronized
    override fun undoTransition(
        prevWords: List<String>,
        wordId: String,
    ): List<NgramTransitionCount> = updateTransition(prevWords, wordId, delta = -1)

    private fun updateTransition(
        prevWords: List<String>,
        wordId: String,
        delta: Int,
    ): List<NgramTransitionCount> {
        val words = prevWords.map(::normalize)
        val nextWord = normalize(wordId)
        val contexts = buildList {
            add(UNIGRAM_CONTEXT)
            add(bigramContext(words, words.size))
            if (words.size >= 2) add(trigramContext(words, words.size))
        }

        return contexts.map { context ->
            val byWord = userCounts[context]
            val updatedCount = ((byWord?.get(nextWord) ?: 0) + delta).coerceAtLeast(0)
            if (updatedCount == 0) {
                byWord?.remove(nextWord)
                if (byWord.isNullOrEmpty()) userCounts.remove(context)
            } else {
                userCounts.getOrPut(context, ::mutableMapOf)[nextWord] = updatedCount
            }
            NgramTransitionCount(context, nextWord, updatedCount)
        }
    }

    private fun combinedCounts(context: String): Map<String, Int> {
        val seeds = seedCounts[context].orEmpty()
        val user = userCounts[context].orEmpty()
        if (seeds.isEmpty()) return user
        if (user.isEmpty()) return seeds
        return buildMap(seeds.size + user.size) {
            for ((word, count) in seeds) put(word, count)
            for ((word, count) in user) put(word, (get(word) ?: 0) + count)
        }
    }

    private fun smoothedProbability(counts: Map<String, Int>, word: String, vocabSize: Int): Float {
        val k = smoothingK.coerceAtLeast(0f)
        val denominator = counts.values.sum().toFloat() + k * vocabSize
        val numerator = (counts[word] ?: 0).toFloat() + k
        return if (denominator > 0f) numerator / denominator else 1f / vocabSize
    }

    private fun add(
        counts: MutableMap<String, MutableMap<String, Int>>,
        context: String,
        word: String,
        amount: Int,
    ) {
        val byWord = counts.getOrPut(context, ::mutableMapOf)
        byWord[word] = (byWord[word] ?: 0) + amount
    }

    private fun bigramContext(words: List<String>, size: Int): String =
        words.getOrNull(size - 1) ?: BEGINNING_CONTEXT

    private fun trigramContext(words: List<String>, size: Int): String =
        "${words[size - 2]}|${words[size - 1]}"

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT)

    private fun normalizeContext(value: String): String =
        when {
            value.equals(UNIGRAM_CONTEXT, ignoreCase = true) -> UNIGRAM_CONTEXT
            value.equals(BEGINNING_CONTEXT, ignoreCase = true) -> BEGINNING_CONTEXT
            else -> normalize(value)
        }

    private companion object {
        const val UNIGRAM_CONTEXT = "<UNI>"
        const val BEGINNING_CONTEXT = "<BOS>"
        const val MIN_PROBABILITY = 1e-9f
        val WHITESPACE = Regex("\\s+")
    }
}
