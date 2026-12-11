package com.lazarus.vsr

import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationAndEnrollmentStressTest {
    @Test
    fun core25FiltersAllQueriesAndCore40RestoresEveryWordWithoutEnrollment() = runTest {
        val json = File("../app/src/main/assets/icu_vocab_v1.json").readText()
        val body = Regex("\"core_40_words\"\\s*:\\s*\\[([^]]*)]", RegexOption.DOT_MATCHES_ALL)
            .find(json)!!.groupValues[1]
        val words = Regex("\"([^\"]*)\"").findAll(body).map { it.groupValues[1] }.toList()
        assertEquals(40, words.toSet().size)
        assertTrue(words.containsAll(CORE_25))
        val engine = WordVsrEngineImpl(InMemoryPersonalizationRepository(), visualEncoder = MarkerEncoder())
        // Excluded words have orthogonal embeddings; permit those queries so filtering is observable.
        engine.setOovThresholds(OovThresholds(tauSimEngineA = -1f, tauMinMargin = 0f, tauTop3SoftmaxMass = 0f))
        engine.initialize(VsrEngineMode.PRETRAINED_ONLY, CORE_25)
        words.forEachIndexed { index, word -> repeat(5) { engine.enrollSeedClip(USER, word, clip(index)) } }
        assertEquals(words.associateWith { 5 }, engine.enrolledWordCounts())
        words.indices.forEach { index ->
            val candidates = engine.predict(clip(index), emptyList()) as VsrPredictionResult.Candidates
            assertEquals(3, candidates.top3.size)
            assertTrue(candidates.top3.all { it.wordId in CORE_25 })
        }
        engine.initialize(VsrEngineMode.PRETRAINED_ONLY, words)
        assertEquals(words.associateWith { 5 }, engine.enrolledWordCounts())
        words.forEachIndexed { index, word ->
            val candidates = engine.predict(clip(index), emptyList()) as VsrPredictionResult.Candidates
            assertEquals(word, candidates.top3.first().wordId)
        }
    }

    @Test
    fun capRetainsSeedsAndNewestConfirmationsBeforeAndAfterReload() = runTest {
        val repository = InMemoryPersonalizationRepository()
        val classifier = PersonalClassifier()
        val engine = WordVsrEngineImpl(repository, visualEncoder = MarkerEncoder(), classifier = classifier)
        val vocab = listOf("water")
        engine.initialize(VsrEngineMode.PRETRAINED_ONLY, vocab)
        repeat(5) { engine.enrollSeedClip(USER, "water", clip(it)) }
        repeat(20) { index ->
            engine.commitConfirmation(USER, "water", emptyList(), embedding(index + 5), art(index + 5), true)
            assertEquals(minOf(20, index + 6), engine.enrolledWordCounts()["water"])
        }
        val stored = repository.loadExemplars(USER)
        assertEquals(25, stored.size) // Repository retains confirmation history for undo.
        val seeds = stored.filter { it.isSeed }.map { it.id }
        val confirmations = stored.filterNot { it.isSeed }.sortedWith(compareBy({ it.createdAtMs }, { it.id })).map { it.id }
        assertEquals(5, seeds.size)
        fun assertActiveIds() {
            assertEquals(20, engine.enrolledWordCounts()["water"])
            confirmations.take(5).forEach { assertFalse("old confirmation $it", classifier.removeExemplar(it)) }
            seeds.forEach { assertTrue("seed $it", classifier.removeExemplar(it)) }
            confirmations.drop(5).forEach { assertTrue("recent confirmation $it", classifier.removeExemplar(it)) }
        }
        assertActiveIds()
        engine.initialize(VsrEngineMode.PRETRAINED_ONLY, vocab)
        assertActiveIds()
    }

    @Test
    fun calibratedDefaultsAcceptCleanScoresAndRejectBelowModeThreshold() {
        val gate = OovRejectionGate()
        val hybrid = VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY
        val pretrained = VsrEngineMode.PRETRAINED_ONLY
        fun evaluate(mode: VsrEngineMode, top: Float) =
            gate.evaluate(12, 0.8f, mode, listOf(top) + List(39) { 0.81f })
        assertNull(evaluate(hybrid, 0.91f))
        assertNull(evaluate(pretrained, 0.91f))
        assertEquals("LOW_SIMILARITY", evaluate(hybrid, 0.82f))
        assertEquals("LOW_SIMILARITY", evaluate(pretrained, 0.81f))
        assertNull(evaluate(hybrid, 0.877f))
        assertEquals("LOW_SIMILARITY", evaluate(hybrid, Math.nextDown(0.877f)))
        assertNull(evaluate(pretrained, 0.849f))
        assertEquals("LOW_SIMILARITY", evaluate(pretrained, Math.nextDown(0.849f)))
    }

    @Test
    fun switchingModesPreservesEnrollmentAndLearning() = runTest {
        val engine = WordVsrEngineImpl(InMemoryPersonalizationRepository(), visualEncoder = MarkerEncoder())
        val words = listOf("water", "help", "yes")
        engine.initialize(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, words)
        words.forEachIndexed { index, word -> repeat(5) { engine.enrollSeedClip(USER, word, clip(index)) } }
        engine.commitConfirmation(USER, "water", emptyList(), embedding(0), art(0), true)
        val counts = engine.enrolledWordCounts()
        val stats = engine.getLearningStats(USER)
        assertEquals(1, stats.totalConfirmedWords)
        VsrEngineMode.entries.forEach { mode ->
            engine.setEngineMode(mode)
            assertEquals(mode, engine.currentEngineMode())
            val prediction = engine.predict(clip(0), emptyList()) as VsrPredictionResult.Candidates
            assertEquals("water", prediction.top3.first().wordId)
            assertEquals(3, prediction.top3.size)
            assertEquals(counts, engine.enrolledWordCounts())
            assertEquals(stats, engine.getLearningStats(USER))
        }
    }

    private fun embedding(marker: Int) = FloatArray(768) { if (it == marker) 1f else 0f }
    private fun art(marker: Int) = FloatArray(30 * 128) { if (it % 128 == marker) 1f else 0f }
    private fun clip(marker: Int): CapturedClip {
        val frame = FloatArray(128) { if (it == marker) 1f else 0f }
        return CapturedClip("clip-$marker", 0, 500, List(12) { byteArrayOf(marker.toByte()) }, List(12) { frame.copyOf() }, 0.8f)
    }

    private class MarkerEncoder : VisualEmbeddingExtractor {
        override val isAvailable = true
        override val modelLabel = "deterministic-test"
        override fun encode(mouthCrops96: List<ByteArray>): FloatArray {
            val marker = mouthCrops96.first().first().toInt() and 0xff
            return FloatArray(768) { if (it == marker) 1f else 0f }
        }
        override fun close() = Unit
    }

    private companion object {
        const val USER = "vivek"
        val CORE_25 = listOf(
            "i", "need", "want", "please", "yes", "no", "help", "pain", "water", "nurse",
            "doctor", "family", "medicine", "blanket", "cold", "hot", "breath", "cough", "tired",
            "toilet", "pillow", "more", "stop", "sleep", "head",
        )
    }
}
