package com.lazarus.lm

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IcuNgramLmDemoSentencesTest {
    private val canonical = Json.parseToJsonElement(
        File("../app/src/main/assets/icu_vocab_v1.json").readText(),
    ).jsonObject
    private val core40 = canonical.getValue("core_40_words").jsonArray.map { it.jsonPrimitive.content }
    private val seeds = canonical.getValue("ngram_seed_sentences").jsonArray.map { it.jsonPrimitive.content }
    private val core25 = listOf(
        "i", "need", "want", "please", "yes", "no", "help", "pain", "water", "nurse",
        "doctor", "family", "medicine", "blanket", "cold", "hot", "breath", "cough",
        "tired", "toilet", "pillow", "more", "stop", "sleep", "head",
    )
    private val context = listOf("i", "need")

    private fun model(vocab: List<String> = core40) = IcuNgramLm().also { it.loadSeeds(vocab, seeds) }

    @Test
    fun finishLineContextRanksRelevantWords() {
        val vocab = core40 + "hello"
        val lm = model(vocab)
        val afterI = lm.scoreNextWords(listOf("i"), vocab)
        for (word in listOf("pillow", "doctor")) {
            assertTrue(afterI.getValue("need") > afterI.getValue(word))
        }
        val scores = lm.scoreNextWords(context, vocab)
        for (word in listOf("blanket", "water")) {
            val score = scores.getValue(word)
            assertTrue(score.isFinite() && score <= 0f)
            assertTrue(scores.values.count { it > score } < 12)
            for (unrelated in listOf("i", "hello")) assertTrue(score > scores.getValue(unrelated))
        }
    }

    @Test
    fun confirmationsLiftBlanketScore() {
        val lm = model()
        val before = lm.scoreNextWords(context, core40).getValue("blanket")
        repeat(3) { lm.recordTransition(context, "blanket") }
        assertTrue(lm.scoreNextWords(context, core40).getValue("blanket") > before)
    }

    @Test
    fun undoRestoresEveryScoreAndRepeatedUndoClampsCounts() {
        val lm = model()
        val before = lm.scoreNextWords(context, core40)
        lm.recordTransition(context, "blanket")
        assertTrue(lm.scoreNextWords(context, core40).getValue("blanket") > before.getValue("blanket"))
        lm.undoTransition(context, "blanket")
        assertScoresEqual(before, lm.scoreNextWords(context, core40))
        val repeatedUndo = lm.undoTransition(context, "blanket")
        assertTrue(repeatedUndo.all { it.count == 0 })
        val after = lm.scoreNextWords(context, core40)
        assertTrue(after.values.all { it.isFinite() })
        assertScoresEqual(before, after)
    }

    @Test
    fun persistedTransitionCountsRestoreAllContextsIncludingBeginning() {
        val original = model()
        // recordTransition returns the updated rows that persistence must upsert.
        val snapshot = mutableMapOf<Pair<String, String>, NgramTransitionCount>()
        fun record(previous: List<String>, word: String) {
            original.recordTransition(previous, word).forEach { snapshot[it.contextKey to it.nextWordId] = it }
        }
        record(emptyList(), "water")
        record(emptyList(), "water")
        record(listOf("i"), "need")
        record(context, "blanket")
        record(context, "water")
        val restored = model()
        restored.restoreCounts(snapshot.values.toList())
        for (previous in listOf(emptyList(), listOf("i"), context)) {
            assertScoresEqual(original.scoreNextWords(previous, core40), restored.scoreNextWords(previous, core40))
        }
    }

    @Test
    fun activeVocabPresetsAndUnknownContextsHaveFiniteScores() {
        assertEquals(25, core25.size)
        assertEquals(40, core40.size)
        assertTrue(core40.containsAll(core25))
        for (vocab in listOf(core25, core40)) {
            val lm = model(vocab)
            for (previous in listOf(emptyList(), context, listOf("unknown", "not-in-vocab"))) {
                val scores = lm.scoreNextWords(previous, vocab)
                assertEquals(vocab.toSet(), scores.keys)
                assertTrue(scores.values.all { it.isFinite() && it <= 0f })
            }
        }
    }

    private fun assertScoresEqual(expected: Map<String, Float>, actual: Map<String, Float>) {
        assertEquals(expected.keys, actual.keys)
        for (word in expected.keys) assertEquals(word, expected.getValue(word), actual.getValue(word), 1e-5f)
    }
}
