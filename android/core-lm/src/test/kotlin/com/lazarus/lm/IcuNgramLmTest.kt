package com.lazarus.lm

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IcuNgramLmTest {
    @Test
    fun canonicalSeedsBoostRelevantCandidates() {
        val (vocab, sentences) = loadCanonicalSeeds()
        val lm = IcuNgramLm()
        lm.loadSeeds(vocab, sentences)

        val afterI = lm.scoreNextWords(listOf("i"), vocab)
        assertTrue(afterI.getValue("need") > afterI.getValue("music"))
        assertTrue(afterI.getValue("want") > afterI.getValue("cough"))

        val afterINeed = lm.scoreNextWords(listOf("i", "need"), vocab)
        assertTrue(afterINeed.getValue("water") > afterINeed.getValue("music"))
        assertTrue(afterINeed.getValue("blanket") > afterINeed.getValue("cough"))
    }

    @Test
    fun recordAndUndoUseAllContextsAndRestoreExactScores() {
        val (vocab, sentences) = loadCanonicalSeeds()
        val lm = IcuNgramLm()
        lm.loadSeeds(vocab, sentences)
        val previousWords = listOf("i", "need")
        val before = lm.scoreNextWords(previousWords, vocab)

        val recorded = lm.recordTransition(previousWords, "water")
        assertEquals(listOf("<UNI>", "need", "i|need"), recorded.map { it.contextKey })
        assertTrue(lm.scoreNextWords(previousWords, vocab).getValue("water") > before.getValue("water"))

        val undone = lm.undoTransition(previousWords, "water")
        assertEquals(listOf(0, 0, 0), undone.map { it.count })
        val afterUndo = lm.scoreNextWords(previousWords, vocab)
        for (word in before.keys) assertEquals(before.getValue(word), afterUndo.getValue(word), 1e-6f)
    }

    @Test
    fun restoreCountsReplacesUserCountsAndUndoDecrementsThem() {
        val lm = IcuNgramLm()
        val persisted = listOf(
            NgramTransitionCount("<UNI>", "water", 4),
            NgramTransitionCount("need", "water", 2),
            NgramTransitionCount("i|need", "water", 3),
            NgramTransitionCount("i|need", "music", 0),
        )
        lm.restoreCounts(persisted)
        lm.restoreCounts(persisted + NgramTransitionCount("need", "music", -1))

        val incremented = lm.recordTransition(listOf("i", "need"), "water")
        assertEquals(listOf(5, 3, 4), incremented.map { it.count })
        val decremented = lm.undoTransition(listOf("i", "need"), "water")
        assertEquals(persisted.take(3), decremented)
    }

    @Test
    fun emptyInputsAndUnknownContextsHaveFiniteLogProbabilities() {
        val lm = IcuNgramLm()
        assertTrue(lm.scoreNextWords(emptyList(), emptyList()).isEmpty())

        val vocab = listOf("water", "cough", "music")
        lm.loadSeeds(emptyList(), emptyList())
        val emptyCounts = lm.scoreNextWords(emptyList(), vocab)
        assertTrue(emptyCounts.values.all(Float::isFinite))

        val unknown = lm.scoreNextWords(listOf("not-in-vocab", "unknown"), vocab)
        assertEquals(vocab.toSet(), unknown.keys)
        assertTrue(unknown.values.all(Float::isFinite))
    }

    private fun loadCanonicalSeeds(): Pair<List<String>, List<String>> {
        val json = Json.parseToJsonElement(File("../app/src/main/assets/icu_vocab_v1.json").readText()).jsonObject
        val vocab = json.getValue("core_40_words").jsonArray.map { it.jsonPrimitive.content }
        val sentences = json.getValue("ngram_seed_sentences").jsonArray.map { it.jsonPrimitive.content }
        return vocab to sentences
    }
}
