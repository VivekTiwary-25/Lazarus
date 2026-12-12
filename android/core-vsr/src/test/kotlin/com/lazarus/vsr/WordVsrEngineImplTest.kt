package com.lazarus.vsr

import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.VsrPredictionResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordVsrEngineImplTest {
    @Test
    fun enrollsMultipleWordsReturnsTopThreeAndSwitchesModes() = runTest {
        val encoder = MarkerEncoder()
        val engine = newEngine(encoder)
        engine.initialize(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, WORDS)
        WORDS.forEachIndexed { index, word ->
            assertEquals(1, engine.enrollSeedClip("vivek", word, clip(index)))
        }

        val hybrid = engine.predict(clip(0), emptyList()) as VsrPredictionResult.Candidates
        assertEquals(listOf("water", "help", "yes"), hybrid.top3.map { it.wordId })
        assertTrue(hybrid.latencyMs >= 0L)
        assertNotNull(hybrid.clipEmbedding)
        assertEquals(30 * 128, hybrid.clipArticulatory.size)

        engine.setEngineMode(VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY)
        assertEquals(VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY, engine.currentEngineMode())
        val rules = engine.predict(clip(0), emptyList()) as VsrPredictionResult.Candidates
        assertEquals("water", rules.top3.first().wordId)
        assertEquals(null, rules.clipEmbedding)
        assertTrue(engine.isPretrainedAvailable())
    }

    @Test
    fun clearingSeedsBeforeReenrollmentPreservesLearning() = runTest {
        val repository = InMemoryPersonalizationRepository()
        val engine = WordVsrEngineImpl(repository = repository, visualEncoder = MarkerEncoder())
        engine.initialize(VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY, WORDS)
        assertEquals("test", engine.pretrainedModelLabel())
        assertEquals("unavailable", WordVsrEngineImpl(repository).pretrainedModelLabel())

        repeat(5) { WORDS.forEachIndexed { index, word -> engine.enrollSeedClip("vivek", word, clip(index)) } }
        assertEquals(WORDS.associateWith { 5 }, engine.enrolledWordCounts())
        engine.commitConfirmation("vivek", "water", emptyList(), null, FloatArray(30 * 128), true)

        repeat(2) {
            engine.clearSeedExemplars()
            assertEquals(mapOf("water" to 1), engine.enrolledWordCounts())
            repeat(5) { WORDS.forEachIndexed { index, word -> engine.enrollSeedClip("vivek", word, clip(index)) } }
            assertEquals(mapOf("water" to 6, "help" to 5, "yes" to 5), engine.enrolledWordCounts())
            assertEquals(5, repository.loadExemplars("vivek").count { it.wordId == "water" && it.isSeed })
            assertEquals(1, engine.getLearningStats("vivek").totalConfirmedWords)
        }
        assertTrue(engine.undoLastConfirmation("vivek"))
        assertEquals(WORDS.associateWith { 5 }, engine.enrolledWordCounts())
    }

    @Test
    fun confirmationUpdatesClassifierLearningStatsAndLmAndUndoRestoresPriorScores() = runTest {
        val engine = newEngine(MarkerEncoder())
        engine.initialize(VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY, WORDS)
        WORDS.forEachIndexed { index, word -> engine.enrollSeedClip("vivek", word, clip(index)) }
        engine.setOovThresholds(OovThresholds(tauSimEngineB = -1f, tauMinMargin = 0f, tauTop3SoftmaxMass = 0f))
        engine.loadSeedSentences(listOf("I need help"))

        val query = clip(4)
        val before = engine.predict(query, listOf("I", "need")) as VsrPredictionResult.Candidates
        val priorScores = before.top3.associate { it.wordId to it.score }
        val priorWaterLm = before.top3.first { it.wordId == "water" }.lmLogProb
        val transactionId = engine.commitConfirmation(
            userId = "vivek",
            confirmedWordId = "water",
            prevWords = listOf("I", "need"),
            clipEmbedding = null,
            clipArticulatory = before.clipArticulatory,
            wasTop1 = false,
        )
        assertTrue(transactionId > 0L)
        val after = engine.predict(query, listOf("I", "need")) as VsrPredictionResult.Candidates
        assertTrue(after.top3.first { it.wordId == "water" }.score > priorScores.getValue("water"))
        assertTrue(after.top3.first { it.wordId == "water" }.lmLogProb > priorWaterLm)
        assertEquals(1, engine.getLearningStats("vivek").totalConfirmedWords)

        assertTrue(engine.undoLastConfirmation("vivek"))
        val restored = engine.predict(query, listOf("I", "need")) as VsrPredictionResult.Candidates
        assertEquals(priorScores, restored.top3.associate { it.wordId to it.score })
        assertEquals(priorWaterLm, restored.top3.first { it.wordId == "water" }.lmLogProb)
        assertEquals(0, engine.getLearningStats("vivek").totalConfirmedWords)
        assertFalse(engine.undoLastConfirmation("vivek"))
    }

    @Test
    fun rejectsShortLowMotionAndOutOfVocabularyClips() = runTest {
        val engine = newEngine(MarkerEncoder())
        engine.initialize(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, WORDS)
        WORDS.forEachIndexed { index, word -> engine.enrollSeedClip("vivek", word, clip(index)) }

        val short = engine.predict(clip(0, frameCount = 4), emptyList()) as VsrPredictionResult.NotSure
        assertEquals("TOO_SHORT", short.reason)
        val lowMotion = engine.predict(clip(0, motion = 0f), emptyList()) as VsrPredictionResult.NotSure
        assertEquals("LOW_MOTION", lowMotion.reason)
        val oov = engine.predict(clip(7), emptyList()) as VsrPredictionResult.NotSure
        assertEquals("LOW_SIMILARITY", oov.reason)
    }

    @Test
    fun emitsPreGateLazarusVsrDiagnosticLogForAcceptAndReject() = runTest {
        val logs = mutableListOf<Pair<String, String>>()
        val engine = WordVsrEngineImpl(
            repository = InMemoryPersonalizationRepository(),
            visualEncoder = MarkerEncoder(),
            defaultUserId = "vivek",
            logSink = { tag, msg -> logs += tag to msg },
        )
        engine.initialize(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, WORDS)
        WORDS.forEachIndexed { index, word -> engine.enrollSeedClip("vivek", word, clip(index)) }

        engine.predict(clip(0), emptyList())
        engine.predict(clip(7), emptyList())
        engine.predict(clip(0, frameCount = 4), emptyList())

        assertEquals(3, logs.size)
        assertTrue(logs.all { it.first == WordVsrEngineImpl.LOG_TAG })
        assertTrue(logs[0].second.contains("decision=ACCEPT"))
        assertTrue(logs[0].second.contains("top3=[water("))
        assertTrue(logs[0].second.contains("visTop3=[water("))
        assertTrue(logs[0].second.contains("tauSim=0.825"))
        assertTrue(logs[1].second.contains("decision=REJECT:LOW_SIMILARITY"))
        assertTrue(logs[1].second.contains("top3=["))
        assertTrue(logs[2].second.contains("decision=REJECT:TOO_SHORT"))
    }

    private fun newEngine(encoder: VisualEmbeddingExtractor) = WordVsrEngineImpl(
        repository = InMemoryPersonalizationRepository(),
        visualEncoder = encoder,
        defaultUserId = "vivek",
    )

    private fun clip(marker: Int, frameCount: Int = 12, motion: Float = 0.8f): CapturedClip {
        val vector = FloatArray(128) { if (it == marker) 1f else 0f }
        return CapturedClip(
            clipId = "clip-$marker",
            startMs = 0L,
            endMs = 500L,
            mouthCrops96 = List(frameCount) { byteArrayOf(marker.toByte()) },
            articulatorySeq = List(frameCount) { vector.copyOf() },
            peakMotionEnergy = motion,
        )
    }

    private class MarkerEncoder : VisualEmbeddingExtractor {
        override val isAvailable = true
        override val modelLabel = "test"
        override fun encode(mouthCrops96: List<ByteArray>): FloatArray? {
            val marker = mouthCrops96.firstOrNull()?.firstOrNull()?.toInt()?.and(0xff) ?: return null
            return FloatArray(768) { if (it == marker) 1f else 0f }
        }
        override fun close() = Unit
    }

    private companion object {
        val WORDS = listOf("water", "help", "yes")
    }
}
