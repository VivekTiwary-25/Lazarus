package com.lazarus.vsr

import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import com.lazarus.lm.IcuNgramLm
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VsrEndToEndStressTest {
    private val vocabularyFile = File("../app/src/main/assets/icu_vocab_v1.json")
    private val json = vocabularyFile.readText()
    private val words = arrayStrings("core_40_words")
    private val sentences = arrayStrings("ngram_seed_sentences")

    private fun arrayStrings(key: String): List<String> {
        val body = Regex("\"$key\"\\s*:\\s*\\[([^]]*)]", RegexOption.DOT_MATCHES_ALL)
            .find(json)!!.groupValues[1]
        return Regex("\"([^\"]*)\"").findAll(body).map { it.groupValues[1] }.toList()
    }

    private fun engine(repo: InMemoryPersonalizationRepository) = WordVsrEngineImpl(
        repository = repo, lm = IcuNgramLm(), visualEncoder = MarkerEncoder(), defaultUserId = USER,
    )

    private suspend fun enrolled(mode: VsrEngineMode, repo: InMemoryPersonalizationRepository): WordVsrEngineImpl {
        assertEquals(40, words.size)
        assertEquals(40, words.distinct().size)
        assertEquals(40, sentences.size)
        val engine = engine(repo)
        engine.initialize(mode, words)
        engine.loadSeedSentences(sentences)
        words.forEachIndexed { index, word ->
            repeat(5) { seed -> assertEquals(seed + 1, engine.enrollSeedClip(USER, word, clip(index, seed))) }
        }
        assertEquals(words.associateWith { 5 }, engine.enrolledWordCounts())
        return engine
    }

    @Test
    fun allWordsEnrolledAndSentenceConfirmedSequentially() = runTest {
        val engine = enrolled(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, InMemoryPersonalizationRepository())
        val previous = mutableListOf<String>()
        assertEquals(0, engine.getLearningStats(USER).totalConfirmedWords)
        listOf("i", "need", "blanket").forEachIndexed { index, word ->
            val result = candidates(engine.predict(clip(words.indexOf(word), 7), previous))
            assertTrue("$word absent from ${result.top3}", result.top3.any { it.wordId == word })
            confirm(engine, word, previous, result)
            previous.add(word)
            assertEquals(index + 1, engine.getLearningStats(USER).totalConfirmedWords)
        }
    }

    @Test
    fun confirmationsPersonalizeShiftedBlanketStyleToTopOne() = runTest {
        val engine = enrolled(VsrEngineMode.PRETRAINED_ONLY, InMemoryPersonalizationRepository())
        // Synthetic MarkerEncoder shifted-style test sits at cosine ~0.60, below real Vivek-clip default tauSimEngineA=0.840.
        engine.setOovThresholds(OovThresholds(tauSimEngineA = 0.4f, tauSimHybrid = 0.4f, tauSimEngineB = 0.4f))
        val heldOut = clip(SHIFTED_HELD_OUT)
        val before = candidates(engine.predict(heldOut, emptyList()))
        assertNotEquals("blanket", before.top3.first().wordId)
        assertTrue(before.top3.any { it.wordId == "blanket" })
        repeat(3) {
            val shifted = candidates(engine.predict(clip(SHIFTED_TRAIN), emptyList()))
            confirm(engine, "blanket", emptyList(), shifted)
        }
        val after = candidates(engine.predict(heldOut, emptyList()))
        assertEquals("blanket", after.top3.first().wordId)
        assertEquals(3, engine.getLearningStats(USER).totalConfirmedWords)
    }

    @Test
    fun undoRestoresEachPriorVisualAndLanguageScoreAndStatsExactly() = runTest {
        val engine = enrolled(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, InMemoryPersonalizationRepository())
        val query = clip(words.indexOf("blanket"), 9)
        val context = listOf("i", "need")
        val snapshots = mutableListOf<Pair<List<com.lazarus.contracts.WordCandidate>, com.lazarus.contracts.LearningMeterStats>>()
        val previous = mutableListOf<String>()
        for (word in listOf("i", "need", "blanket")) {
            snapshots.add(candidates(engine.predict(query, context)).top3 to engine.getLearningStats(USER))
            val pick = candidates(engine.predict(clip(words.indexOf(word), 8), previous))
            confirm(engine, word, previous, pick)
            previous.add(word)
        }
        for (snapshot in snapshots.asReversed()) {
            assertTrue(engine.undoLastConfirmation(USER))
            assertEquals(snapshot.second, engine.getLearningStats(USER))
            // WordCandidate equality compares fused, raw visual and LM floats exactly.
            assertEquals(snapshot.first, candidates(engine.predict(query, context)).top3)
        }
        assertEquals(0, engine.getLearningStats(USER).totalConfirmedWords)
        assertFalse(engine.undoLastConfirmation(USER))
    }

    @Test
    fun rejectsUnseenShortAndLowMotionClips() = runTest {
        val engine = enrolled(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, InMemoryPersonalizationRepository())
        val cases = listOf(clip(80) to "LOW_SIMILARITY", clip(0, frames = 7) to "TOO_SHORT", clip(0, motion = 0.039f) to "LOW_MOTION")
        for ((clip, reason) in cases) {
            val result = engine.predict(clip, emptyList()) as VsrPredictionResult.NotSure
            assertEquals(reason, result.reason)
        }
    }

    @Test
    fun reloadPreservesExemplarsCountsStatsAndPredictionsInEveryMode() = runTest {
        val repo = InMemoryPersonalizationRepository()
        val original = enrolled(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, repo)
        val context = listOf("i", "need")
        val query = clip(words.indexOf("blanket"), 10)
        val pick = candidates(original.predict(query, context))
        confirm(original, "blanket", context, pick)
        val stats = original.getLearningStats(USER)
        val counts = repo.loadNgramCounts(USER)
        assertTrue(counts.any { it.nextWordId == "blanket" && it.count > 0 })
        assertEquals(6, original.enrolledWordCounts()["blanket"])
        for (mode in VsrEngineMode.entries) {
            original.setEngineMode(mode)
            val expected = candidates(original.predict(query, context)).top3
            val reloaded = engine(repo)
            reloaded.initialize(mode, words)
            reloaded.loadSeedSentences(sentences)
            assertEquals(mode, reloaded.currentEngineMode())
            assertEquals(original.enrolledWordCounts(), reloaded.enrolledWordCounts())
            assertEquals(stats, reloaded.getLearningStats(USER))
            assertEquals(counts, repo.loadNgramCounts(USER))
            assertEquals(expected, candidates(reloaded.predict(query, context)).top3)
        }
    }

    private suspend fun confirm(engine: WordVsrEngineImpl, word: String, previous: List<String>, result: VsrPredictionResult.Candidates) {
        engine.commitConfirmation(USER, word, previous.toList(), result.clipEmbedding, result.clipArticulatory, result.top3.first().wordId == word)
    }

    private fun candidates(result: VsrPredictionResult) = result as VsrPredictionResult.Candidates

    // Marker 100/101 encode nearby but distinct held-out/training styles, lying between
    // the original blanket and need clusters; neither is a seed exemplar.
    private fun vector(marker: Int, dimension: Int, seed: Int = 0): FloatArray {
        val blanket = words.indexOf("blanket")
        val need = words.indexOf("need")
        return FloatArray(dimension).also {
            when (marker) {
                SHIFTED_TRAIN -> { it[blanket] = 0.6f; it[need] = 0.8f }
                SHIFTED_HELD_OUT -> { it[blanket] = 0.62f; it[need] = 0.78f }
                else -> { it[marker] = 1f; it[64 + seed] = 0.05f }
            }
        }
    }

    private fun clip(marker: Int, seed: Int = 0, frames: Int = 12, motion: Float = 0.8f): CapturedClip {
        val art = vector(marker, 128, seed)
        return CapturedClip("$marker-$seed", 0, 500, List(frames) { byteArrayOf(marker.toByte(), seed.toByte()) }, List(frames) { art.copyOf() }, motion)
    }

    private inner class MarkerEncoder : VisualEmbeddingExtractor {
        override val isAvailable = true
        override val modelLabel = "deterministic-test"
        override fun encode(mouthCrops96: List<ByteArray>): FloatArray =
            vector(mouthCrops96.first()[0].toInt() and 0xff, 768, mouthCrops96.first()[1].toInt() and 0xff)
        override fun close() = Unit
    }

    private companion object {
        const val USER = "vivek"
        const val SHIFTED_TRAIN = 100
        const val SHIFTED_HELD_OUT = 101
    }
}
