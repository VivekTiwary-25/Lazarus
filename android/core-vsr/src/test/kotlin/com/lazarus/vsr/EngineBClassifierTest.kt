package com.lazarus.vsr

import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.WordCandidate
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.sqrt
import kotlin.random.Random

class EngineBClassifierTest {
    private val matcher = ArticulatoryDtwMatcher()
    private val rules = VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY
    private val pretrained = VsrEngineMode.PRETRAINED_ONLY
    private val hybrid = VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY

    @Test
    fun resamplingInterpolatesNormalizesAndPreservesEndpoints() {
        val first = FloatArray(128).also { it[0] = 2f }
        val last = FloatArray(128).also { it[1] = 3f }
        val result = matcher.resampleTo30x128(listOf(first, last))
        assertEquals(3840, result.size)
        assertEquals(1f, result[0], 0f)
        assertEquals(1f, result[29 * 128 + 1], 0f)
        val fraction = 14f / 29f
        val x = 2f * (1f - fraction)
        val y = 3f * fraction
        val length = sqrt(x * x + y * y)
        assertEquals(x / length, result[14 * 128], 1e-6f)
        assertEquals(y / length, result[14 * 128 + 1], 1e-6f)
        for (frame in 0 until 30) {
            var norm = 0f
            for (d in 0 until 128) norm += result[frame * 128 + d] * result[frame * 128 + d]
            assertEquals(1f, norm, 1e-6f)
        }
        assertEquals(2f, first[0], 0f)
        assertEquals(3f, last[1], 0f)
    }

    @Test
    fun singletonZeroAndManyFrameSequencesAreSupported() {
        val singleton = matcher.resampleTo30x128(listOf(FloatArray(128).also { it[7] = 9f }))
        for (frame in 0 until 30) assertEquals(1f, singleton[frame * 128 + 7], 0f)
        assertArrayEquals(FloatArray(3840), matcher.resampleTo30x128(listOf(FloatArray(128))), 0f)
        assertArrayEquals(FloatArray(128), matcher.pooledMean128(FloatArray(3840)), 0f)
        val many = matcher.resampleTo30x128(List(45) { i -> FloatArray(128).also { it[i] = 1f } })
        assertEquals(1f, many[0], 0f)
        assertEquals(1f, many[29 * 128 + 44], 0f)
        val mean = matcher.pooledMean128(singleton)
        assertEquals(1f, mean[7], 0f)
        assertEquals(0f, mean[0], 0f)
    }

    @Test
    fun dtwUsesExactBandAndSixtyFrameNormalization() {
        val a = transitions(10, 20)
        val shifted = transitions(14, 24)
        assertEquals(0f, matcher.bandedDtwDistance(a, a), 0f)
        assertEquals(8f / 60f, matcher.bandedDtwDistance(a, shifted, 0), 1e-7f)
        assertTrue(matcher.bandedDtwDistance(a, shifted, 1) > 0f)
        assertEquals(0f, matcher.bandedDtwDistance(a, shifted, 5), 0f)
        assertEquals(0f, matcher.bandedDtwDistance(shifted, a, 5), 0f)
        assertEquals(0f, matcher.bandedDtwDistance(a, shifted, 30), 0f)
        assertEquals(0f, matcher.bandedDtwDistance(a, shifted, Int.MAX_VALUE), 0f)
        assertEquals(0.5f, matcher.bandedDtwDistance(art(0), art(1)), 0f)
        assertEquals(1f, matcher.bandedDtwDistance(art(0), art(0, -1f)), 0f)
        // The reusable DP buffer must not retain an earlier wider/narrower path.
        assertEquals(8f / 60f, matcher.bandedDtwDistance(a, shifted, 0), 1e-7f)
    }

    @Test
    fun matchingTemplateWinsAndCoarseOnlyWordsHaveFiniteLowerScores() {
        val templates = linkedMapOf("other" to listOf(art(1)), "match" to listOf(art(2), art(0)), "opposite" to listOf(art(0, -1f)))
        val scores = matcher.scoreWords(art(0), templates, shortlistK = 1)
        assertEquals("match", scores.maxByOrNull { it.value }!!.key)
        assertEquals(1f, scores.getValue("match"), 0f)
        assertEquals(-0.5f, scores.getValue("other"), 0f)
        assertEquals(-1f, scores.getValue("opposite"), 0f)
        assertEquals(templates.keys, scores.keys)
        assertTrue(scores.values.all(Float::isFinite))
        val all = matcher.scoreWords(art(0), templates, shortlistK = 15)
        assertEquals(0.5f, all.getValue("other"), 0f)
        assertEquals(0f, all.getValue("opposite"), 0f)
        assertTrue(matcher.scoreWords(art(0), emptyMap()).isEmpty())
    }

    @Test
    fun dtwBufferIsIsolatedAcrossThreads() {
        val executor = Executors.newFixedThreadPool(4)
        try {
            val tasks = List(24) { index -> Callable {
                val radius = if (index % 2 == 0) 0 else 5
                matcher.bandedDtwDistance(transitions(10, 20), transitions(14, 24), radius)
            } }
            val results = executor.invokeAll(tasks)
            for (i in results.indices) assertEquals(if (i % 2 == 0) 8f / 60f else 0f, results[i].get(), 1e-7f)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun benchmarkOneHundredWordsFiveTemplatesUnderOneHundredMilliseconds() {
        val random = Random(20261211)
        val templates = (0 until 100).associate { word ->
            "word$word" to List(5) {
                matcher.resampleTo30x128(List(30) {
                    FloatArray(128) { d -> (if (d == word) 1f else 0f) + random.nextFloat() * 0.04f }
                })
            }
        }
        val query = templates.getValue("word42")[2]
        repeat(5) { matcher.scoreWords(query, templates) }
        val start = System.nanoTime()
        val scores = matcher.scoreWords(query, templates)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
        println("Engine B host JVM: 100 words x 5 templates = $elapsedMs ms")
        assertEquals("word42", scores.maxByOrNull { it.value }!!.key)
        assertTrue("Engine B took $elapsedMs ms (limit 100 ms)", elapsedMs < 100.0)
    }

    @Test
    fun confirmedExemplarBoostsWordAndUndoRestoresEveryScoreBit() {
        val classifier = PersonalClassifier(lmAlpha = 0f)
        classifier.loadAll(listOf(
            exemplar(1, "learn", embedding(0f, 1f)),
            exemplar(2, "other", embedding(0.6f, 0.8f)),
            exemplar(3, "third", embedding(-1f, 0f)),
        ))
        val active = listOf("learn", "other", "third")
        val before = classifier.score(pretrained, active, embedding(1f, 0f), art(0), emptyMap())
        classifier.addExemplar(exemplar(4, "learn", embedding(1f, 0f), seed = false))
        val learned = classifier.score(pretrained, active, embedding(1f, 0f), art(0), emptyMap())
        assertTrue(candidate(learned, "learn").visualSimilarity > candidate(before, "learn").visualSimilarity)
        assertTrue(candidate(learned, "learn").score > candidate(before, "learn").score)
        assertEquals("learn", learned.candidates.first().wordId)
        assertTrue(classifier.removeExemplar(4))
        val restored = classifier.score(pretrained, active, embedding(1f, 0f), art(0), emptyMap())
        assertEquals(before, restored)
        // Query every coordinate: kNN is unchanged, so equality also constrains the cached prototype.
        val reloaded = PersonalClassifier(lmAlpha = 0f).also {
            it.loadAll(listOf(exemplar(1, "learn", embedding(0f, 1f)), exemplar(2, "other", embedding(0.6f, 0.8f)), exemplar(3, "third", embedding(-1f, 0f))))
        }
        for (d in 0 until 768) {
            val query = FloatArray(768).also { it[d] = 1f }
            assertEquals(reloaded.score(pretrained, active, query, art(0), emptyMap()), classifier.score(pretrained, active, query, art(0), emptyMap()))
        }
        assertFalse(classifier.removeExemplar(999))
    }

    @Test
    fun engineAUsesSixtyFortyPrototypeAndNearestExemplar() {
        val classifier = PersonalClassifier(lmAlpha = 0f)
        classifier.loadAll(listOf(exemplar(1, "word", embedding(1f, 0f)), exemplar(2, "word", embedding(0f, 1f))))
        val score = classifier.score(pretrained, listOf("word"), embedding(1f, 0f), art(0), emptyMap())
        assertEquals(0.6f / sqrt(2f) + 0.4f, score.maxRawVisualSimilarity, 1e-6f)
    }

    @Test
    fun hybridUsesSeparateEngineZScoresAndRawOovSimilarity() {
        val classifier = PersonalClassifier(lmAlpha = 0f)
        classifier.loadAll(listOf(
            exemplar(1, "a", embedding(1f, 0f), art(0, -1f)),
            exemplar(2, "b", embedding(0f, 1f), art(0)),
            exemplar(3, "c", embedding(-1f, 0f), art(1)),
        ))
        val result = classifier.score(hybrid, listOf("a", "b", "c"), embedding(1f, 0f), art(0), emptyMap())
        val z = sqrt(1.5f)
        assertEquals(0.80f * z - 0.20f * z, candidate(result, "a").score, 1e-6f)
        assertEquals(0.20f * z, candidate(result, "b").score, 1e-6f)
        assertEquals(-0.80f * z, candidate(result, "c").score, 1e-6f)
        assertEquals(0.80f, candidate(result, "a").visualSimilarity, 1e-6f)
        assertEquals(0.20f, candidate(result, "b").visualSimilarity, 1e-6f)
        val expectedRaw = listOf(0.80f, 0.20f, -0.70f)
        for (i in expectedRaw.indices) assertEquals(expectedRaw[i], result.sortedRawVisualSims[i], 1e-6f)
    }

    @Test
    fun fortyWordClassifierUsesFullDtwWithoutShortlistCliff() {
        val query = art(0)
        val templates = (0 until 40).associate { i ->
            val x = 1f - i * 0.01f
            val y = sqrt(1f - x * x)
            val sequence = FloatArray(3840) { index ->
                when (index % 128) { 0 -> x; 1 -> y; else -> 0f }
            }
            "word%02d".format(i) to listOf(sequence)
        }
        val classifier = PersonalClassifier(lmAlpha = 0f)
        classifier.loadAll(templates.entries.mapIndexed { i, (word, sequences) ->
            exemplar(i.toLong(), word, embedding(1f, 0f), sequences.single())
        })
        val coarse = matcher.scoreWords(query, templates)
        assertTrue(coarse.getValue("word25") < 0f)
        val full = matcher.scoreWords(query, templates, shortlistK = 40)
        val mean = full.values.average().toFloat()
        val deviation = sqrt(full.values.map { (it - mean) * (it - mean) }.average()).toFloat()
        for (mode in listOf(rules, hybrid)) {
            val result = classifier.score(mode, templates.keys.toList(), embedding(1f, 0f), query, emptyMap())
            for ((word, similarity) in full) {
                val scored = candidate(result, word)
                val expectedVisual = if (mode == rules) similarity else 0.8f + 0.2f * similarity
                val expectedRank = (similarity - mean) / deviation * if (mode == rules) 1f else 0.2f
                assertTrue(similarity >= 0f)
                assertEquals(expectedVisual, scored.visualSimilarity, 1e-6f)
                assertEquals(expectedRank, scored.score, 1e-4f)
            }
        }
    }

    @Test
    fun lmBreaksVisualTiesIsCappedAndCannotChangeRawOovScores() {
        val samples = listOf(exemplar(1, "a", embedding(1f, 0f)), exemplar(2, "b", embedding(1f, 0f)), exemplar(3, "c", embedding(-1f, 0f)))
        val classifier = PersonalClassifier(lmAlpha = 100f).also { it.loadAll(samples) }
        val capped = PersonalClassifier(lmAlpha = 0.25f).also { it.loadAll(samples) }
        val active = listOf("a", "b", "c")
        val lm = mapOf("a" to -10f, "b" to -1f, "c" to -10f)
        val scored = classifier.score(pretrained, active, embedding(1f, 0f), art(0), lm)
        assertEquals("b", scored.candidates.first().wordId)
        assertEquals(capped.score(pretrained, active, embedding(1f, 0f), art(0), lm), scored)
        assertEquals(listOf(1f, 1f, -1f), scored.sortedRawVisualSims)
        assertEquals(-1f, candidate(scored, "b").lmLogProb, 0f)
        val defaultWeight = PersonalClassifier().also { it.loadAll(samples) }
            .score(pretrained, active, embedding(1f, 0f), art(0), lm)
        assertEquals(0.8f / sqrt(2f) + 0.2f * sqrt(2f), candidate(defaultWeight, "b").score, 1e-6f)
        val contrary = classifier.score(pretrained, active, embedding(-1f, 0f), art(0), lm)
        assertEquals("c", contrary.candidates.first().wordId)
        val negative = PersonalClassifier(lmAlpha = -1f).also { it.loadAll(samples) }
        val zero = PersonalClassifier(lmAlpha = 0f).also { it.loadAll(samples) }
        assertEquals(zero.score(pretrained, active, embedding(1f, 0f), art(0), lm), negative.score(pretrained, active, embedding(1f, 0f), art(0), lm))
    }

    @Test
    fun missingEngineAFallsBackToBIncludingPartiallyEnrolledWords() {
        val noA = listOf(exemplar(1, "a", null, art(0)), exemplar(2, "b", null, art(1)))
        val classifier = PersonalClassifier().also { it.loadAll(noA) }
        val active = listOf("b", "a")
        val baseline = classifier.score(rules, active, null, art(0), emptyMap())
        for (mode in listOf(pretrained, hybrid)) {
            assertEquals(baseline, classifier.score(mode, active, null, art(0), emptyMap()))
            assertEquals(baseline, classifier.score(mode, active, embedding(1f, 0f), art(0), emptyMap()))
        }
        classifier.addExemplar(exemplar(3, "b", embedding(0f, 1f), art(1)))
        for (mode in listOf(pretrained, hybrid)) {
            val partial = classifier.score(mode, active, embedding(1f, 0f), art(0), emptyMap())
            assertEquals(1f, candidate(partial, "a").visualSimilarity, 0f)
            assertTrue(partial.candidates.all { it.score.isFinite() && it.visualSimilarity.isFinite() })
            assertEquals("a", partial.candidates.first().wordId)
        }
        assertEquals(baseline, classifier.score(rules, active, embedding(-1f, 0f), art(0), emptyMap()))
    }

    @Test
    fun activeVocabularyFiltersDuplicatesUnknownWordsAndLmStatistics() {
        val classifier = PersonalClassifier().also { it.loadAll(listOf(exemplar(1, "a", null), exemplar(2, "b", null), exemplar(3, "inactive", null))) }
        val result = classifier.score(rules, listOf("unknown", "a", "b", "a"), null, art(0), mapOf("a" to -1f, "b" to -2f, "inactive" to 1000f))
        assertEquals(setOf("a", "b"), result.candidates.map { it.wordId }.toSet())
        assertEquals(2, result.candidates.size)
        assertEquals("a", result.candidates.first().wordId)
        assertEquals(ScoredWordRanking(emptyList(), -1f, emptyList()), classifier.score(rules, listOf("unknown"), null, art(0), emptyMap()))
        val missingLm = classifier.score(rules, listOf("a", "b"), null, art(0), mapOf("a" to -2f))
        assertEquals(-2f, candidate(missingLm, "b").lmLogProb, 0f)
    }

    @Test
    fun seedPreservingFifoUsesTimestampRatherThanLoadOrderAndEnforcesCap() {
        val classifier = PersonalClassifier()
        val samples = listOf(exemplar(1, "word", null, seed = true, time = -100)) +
            (2L..21L).reversed().map { exemplar(it, "word", null, seed = false, time = it) }
        classifier.loadAll(samples)
        assertEquals(mapOf("word" to 20), classifier.enrolledCounts())
        assertFalse(classifier.removeExemplar(2))
        classifier.addExemplar(exemplar(22, "word", null, seed = false, time = 22))
        assertFalse(classifier.removeExemplar(3))
        assertTrue(classifier.removeExemplar(1))
        assertEquals(mapOf("word" to 19), classifier.enrolledCounts())
        val allSeeds = (1L..20L).map { exemplar(it, "seed", null) }
        classifier.loadAll(allSeeds)
        classifier.addExemplar(exemplar(21, "seed", null, seed = false))
        assertEquals(mapOf("seed" to 20), classifier.enrolledCounts())
        assertFalse(classifier.removeExemplar(21))
        invalid { classifier.addExemplar(exemplar(22, "seed", null)) }
        invalid { classifier.loadAll(allSeeds + exemplar(23, "seed", null)) }
        assertEquals(mapOf("seed" to 20), classifier.enrolledCounts())
    }

    @Test
    fun ownsInputArraysUpdatesDuplicateIdsAndRemovesEmptyWords() {
        val classifier = PersonalClassifier()
        val embedding = embedding(1f, 0f)
        val articulatory = art(0)
        classifier.addExemplar(exemplar(1, "a", embedding, articulatory))
        embedding.fill(0f)
        articulatory.fill(0f)
        assertEquals(1f, classifier.score(pretrained, listOf("a"), embedding(1f, 0f), art(0), emptyMap()).maxRawVisualSimilarity, 0f)
        assertEquals(1f, classifier.score(rules, listOf("a"), null, art(0), emptyMap()).maxRawVisualSimilarity, 0f)
        classifier.addExemplar(exemplar(1, "b", null, art(1)))
        assertEquals(mapOf("b" to 1), classifier.enrolledCounts())
        classifier.addExemplar(exemplar(1, "b", null, art(0)))
        assertEquals(mapOf("b" to 1), classifier.enrolledCounts())
        assertEquals(1f, classifier.score(rules, listOf("b"), null, art(0), emptyMap()).maxRawVisualSimilarity, 0f)
        assertTrue(classifier.removeExemplar(1))
        assertTrue(classifier.enrolledCounts().isEmpty())
        classifier.addExemplar(exemplar(5, "c", null))
        classifier.clear()
        assertTrue(classifier.enrolledCounts().isEmpty())
        assertFalse(classifier.removeExemplar(5))
    }

    @Test
    fun concurrentClassifierMutationsDoNotLoseExemplars() {
        val classifier = PersonalClassifier()
        val executor = Executors.newFixedThreadPool(4)
        try {
            val jobs = List(16) { i -> Callable {
                classifier.addExemplar(exemplar(i.toLong(), "word", embedding(1f, 0f), seed = false))
                classifier.score(hybrid, listOf("word"), embedding(1f, 0f), art(0), emptyMap())
            } }
            executor.invokeAll(jobs).forEach { assertEquals(1f, it.get().maxRawVisualSimilarity, 0f) }
            assertEquals(mapOf("word" to 16), classifier.enrolledCounts())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun calibratedDefaultsMatchMeasuredVivekClipValues() {
        val t = OovThresholds()
        assertEquals(8, t.minFrames)
        assertEquals(0.125f, t.minMotionEnergy, 0f)
        assertEquals(0.993f, t.tauSimEngineB, 0f)
        assertEquals(0.821f, t.tauSimEngineA, 0f)
        assertEquals(0.855f, t.tauSimHybrid, 0f)
        assertEquals(0.0005f, t.tauMinMargin, 0f)
        assertEquals(0.08f, t.tauTop3SoftmaxMass, 0f)
        assertEquals(0.0002f, t.tauMinMarginEngineB, 0f)
        assertEquals(0.075f, t.tauTop3SoftmaxMassEngineB, 0f)
        assertEquals(0.12f, t.softmaxTemperature, 0f)
    }

    @Test
    fun oovRejectsDurationMotionSimilarityMarginAndDiffuseTopThree() {
        val gate = OovRejectionGate()
        assertEquals("TOO_SHORT", gate.evaluate(7, 1f, rules, listOf(1f, 0.4f, 0.1f)))
        assertEquals("LOW_MOTION", gate.evaluate(8, 0.124f, rules, listOf(1f, 0.4f, 0.1f)))
        assertEquals("LOW_SIMILARITY", gate.evaluate(8, 1f, rules, listOf(0.98f, 0.3f, 0.1f)))
        assertEquals("FLAT_MARGIN", gate.evaluate(8, 1f, rules, listOf(0.995f, 0.9949f, 0.1f)))
        assertEquals("FLAT_MARGIN", gate.evaluate(8, 1f, rules, listOf(0.995f) + List(99) { 0.99f }))
        assertNull(gate.evaluate(8, 0.125f, rules, listOf(0.995f, 0.5f, 0.1f) + List(97) { -0.5f }))
    }

    @Test
    fun engineBRelativeGatesAreCalibratedSeparatelyFromHybrid() {
        val gate = OovRejectionGate()
        val realistic = listOf(0.9960f, 0.9956f, 0.9950f) + List(37) { 0.994f }
        assertNull(gate.evaluate(8, 1f, rules, realistic))
        assertEquals("FLAT_MARGIN", gate.evaluate(8, 1f, rules, listOf(0.9960f, 0.9959f, 0.9950f)))
        assertEquals("FLAT_MARGIN", gate.evaluate(8, 1f, hybrid, realistic))
        val diffuse = listOf(0.996f, 0.993f, 0.992f) + List(37) { 0.991f }
        assertNull(gate.evaluate(8, 1f, rules, diffuse))
        assertEquals("FLAT_MARGIN", gate.evaluate(8, 1f, hybrid, diffuse))
        val custom = OovRejectionGate(OovThresholds(tauMinMarginEngineB = 0.001f, tauTop3SoftmaxMassEngineB = 0.1f))
        assertEquals("FLAT_MARGIN", custom.evaluate(8, 1f, rules, realistic))
        assertEquals("FLAT_MARGIN", custom.evaluate(8, 1f, rules, diffuse))
    }

    @Test
    fun oovEmptyAndSmallVocabulariesSkipOnlyRelativeGates() {
        val gate = OovRejectionGate()
        assertEquals("NO_ENROLLED_WORDS", gate.evaluate(0, 0f, rules, emptyList()))
        for (sims in listOf(listOf(0.995f), listOf(0.995f, 0.995f))) {
            assertNull(gate.evaluate(8, 0.125f, rules, sims))
            assertEquals("TOO_SHORT", gate.evaluate(7, 1f, rules, sims))
            assertEquals("LOW_MOTION", gate.evaluate(8, 0f, rules, sims))
            assertEquals("LOW_SIMILARITY", gate.evaluate(8, 1f, rules, sims.map { 0.4f }))
        }
        assertEquals("FLAT_MARGIN", gate.evaluate(8, 1f, rules, listOf(0.995f, 0.995f, 0.995f)))
        assertNull(gate.evaluate(8, 0.125f, rules, listOf(0.993f)))
        assertEquals("LOW_SIMILARITY", gate.evaluate(8, 1f, rules, listOf(0.98f)))
        assertNull(gate.evaluate(8, 1f, pretrained, listOf(0.821f)))
        assertNull(gate.evaluate(8, 1f, hybrid, listOf(0.855f)))
        assertEquals("LOW_SIMILARITY", gate.evaluate(8, 1f, pretrained, listOf(0.81f)))
        assertEquals("LOW_SIMILARITY", gate.evaluate(8, 1f, hybrid, listOf(0.84f)))
    }

    @Test
    fun thresholdReplacementAndStableSoftmaxWorkWithoutOverflow() {
        val gate = OovRejectionGate(OovThresholds(softmaxTemperature = Float.MIN_VALUE))
        assertNull(gate.evaluate(8, 1f, rules, listOf(1f, 0f, -1f)))
        gate.thresholds = OovThresholds(tauSimEngineB = 0.9f)
        assertEquals("LOW_SIMILARITY", gate.evaluate(8, 1f, rules, listOf(0.8f)))
        assertEquals("LOW_MOTION", gate.evaluate(8, Float.NaN, rules, listOf(1f)))
        assertEquals("LOW_SIMILARITY", gate.evaluate(8, 1f, rules, listOf(Float.NaN)))
        assertEquals("LOW_SIMILARITY", gate.evaluate(8, 1f, rules, listOf(1f, Float.POSITIVE_INFINITY)))
    }

    @Test
    fun invalidDimensionsAndConfigurationsFailBeforeMutatingEnrollment() {
        invalid { matcher.resampleTo30x128(emptyList()) }
        invalid { matcher.resampleTo30x128(listOf(FloatArray(127))) }
        invalid { matcher.resampleTo30x128(listOf(FloatArray(128) { Float.NaN })) }
        invalid { matcher.pooledMean128(FloatArray(128)) }
        invalid { matcher.bandedDtwDistance(art(0), art(1), -1) }
        invalid { matcher.bandedDtwDistance(FloatArray(1), art(1)) }
        invalid { matcher.scoreWords(art(0), mapOf("a" to emptyList())) }
        invalid { matcher.scoreWords(art(0), emptyMap(), 0) }
        invalid { OovThresholds(softmaxTemperature = 0f) }
        invalid { OovThresholds(tauTop3SoftmaxMass = 1.1f) }
        invalid { OovThresholds(tauMinMarginEngineB = Float.NaN) }
        invalid { OovThresholds(tauMinMarginEngineB = -0.001f) }
        invalid { OovThresholds(tauTop3SoftmaxMassEngineB = 1.1f) }
        invalid { OovThresholds(tauTop3SoftmaxMassEngineB = Float.NaN) }
        invalid { PersonalClassifier(lmAlpha = Float.NaN) }
        val classifier = PersonalClassifier().also { it.addExemplar(exemplar(1, "a", null)) }
        invalid { classifier.addExemplar(exemplar(2, "a", FloatArray(512))) }
        invalid { classifier.loadAll(listOf(exemplar(2, "b", null, FloatArray(1)))) }
        invalid { classifier.loadAll(listOf(exemplar(2, "b", null), exemplar(2, "c", null))) }
        assertEquals(mapOf("a" to 1), classifier.enrolledCounts())
    }

    private fun transitions(first: Int, second: Int): FloatArray = FloatArray(3840).also { values ->
        for (t in 0 until 30) values[t * 128 + if (t < first) 0 else if (t < second) 1 else 2] = 1f
    }

    private fun art(axis: Int, sign: Float = 1f): FloatArray = FloatArray(3840).also { values ->
        for (t in 0 until 30) values[t * 128 + axis] = sign
    }

    private fun embedding(x: Float, y: Float): FloatArray = FloatArray(768).also {
        it[0] = x
        it[1] = y
    }

    private fun exemplar(
        id: Long,
        word: String,
        embedding: FloatArray?,
        articulatory: FloatArray = art(0),
        seed: Boolean = true,
        time: Long = id,
    ) = StoredExemplar(id, word, seed, embedding, articulatory, time)

    private fun candidate(ranking: ScoredWordRanking, word: String): WordCandidate =
        ranking.candidates.single { it.wordId == word }

    private fun invalid(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // The input contract is deliberately rejected.
        }
    }
}
