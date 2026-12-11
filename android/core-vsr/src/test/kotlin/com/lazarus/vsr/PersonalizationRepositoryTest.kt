package com.lazarus.vsr

import com.lazarus.contracts.LearningMeterStats
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalizationRepositoryTest {
    @Test
    fun floatArrayCodecRoundTrips768AndArticulatoryArraysBitForBit() {
        val random = Random(41)
        val arrays = listOf(
            FloatArray(768) { Float.fromBits(random.nextInt()) },
            FloatArray(30 * 128) { Float.fromBits(random.nextInt()) },
        )

        arrays.forEach { original ->
            val decoded = FloatArrayCodec.decode(FloatArrayCodec.encode(original))
            assertEquals(original.size, decoded.size)
            original.indices.forEach { index ->
                assertEquals(original[index].toRawBits(), decoded[index].toRawBits())
            }
        }
    }

    @Test
    fun inMemoryUndoRemovesConfirmationAndExemplarAndRestoresLearningStats() = runTest {
        val repository = InMemoryPersonalizationRepository()
        val seedId = repository.insertSeedExemplar("user", "seed", null, FloatArray(30 * 128), 1L)
        val initialStats = repository.getLearningStats("user")
        assertEquals(LearningMeterStats(0, emptyList()), initialStats)

        val top1 = listOf(true, false, false, true, true, true)
        var lastIds: Pair<Long, Long>? = null
        top1.forEachIndexed { index, wasTop1 ->
            lastIds = repository.recordConfirmation(
                userId = "user",
                wordId = "word$index",
                prevWords = listOf("I", "need"),
                embedding768 = FloatArray(768) { index.toFloat() },
                articulatory30x128 = FloatArray(30 * 128) { -index.toFloat() },
                wasTop1 = wasTop1,
                createdAtMs = index.toLong() + 2,
            )
        }
        val beforeUndo = repository.getLearningStats("user")
        assertEquals(6, beforeUndo.totalConfirmedWords)
        assertEquals(listOf(1f, 0.5f, 1f / 3f, 0.5f, 0.6f, 0.6f), beforeUndo.rollingTop1History)

        val undo = repository.popLastConfirmation("user")
        assertEquals(lastIds!!.first, undo?.undoneTxId)
        assertEquals(lastIds!!.second, undo?.removedExemplarId)
        assertEquals("word5", undo?.wordId)
        assertEquals(listOf("I", "need"), undo?.prevWords)
        assertEquals(LearningMeterStats(5, listOf(1f, 0.5f, 1f / 3f, 0.5f, 0.6f)), repository.getLearningStats("user"))

        val exemplars = repository.loadExemplars("user")
        assertEquals(6, exemplars.size)
        assertTrue(exemplars.any { it.id == seedId && it.isSeed })
        assertFalse(exemplars.any { it.id == lastIds!!.second })
        repeat(5) { assertTrue(repository.popLastConfirmation("user") != null) }
        assertNull(repository.popLastConfirmation("user"))
        assertEquals(initialStats, repository.getLearningStats("user"))
    }

    @Test
    fun clearSeedsPreservesLearningAndOtherUsers() = runTest {
        val repository = InMemoryPersonalizationRepository()
        val art = FloatArray(30 * 128)
        repository.insertSeedExemplar("user", "water", null, art, 1L)
        repository.insertSeedExemplar("user", "help", null, art, 2L)
        val (txId, learnedId) = repository.recordConfirmation("user", "water", listOf("need"), null, art, true, 3L)
        val otherSeed = repository.insertSeedExemplar("other", "water", null, art, 4L)
        val (_, otherLearned) = repository.recordConfirmation("other", "help", emptyList(), null, art, false, 5L)
        val stats = repository.getLearningStats("user")
        val otherStats = repository.getLearningStats("other")

        repeat(2) { repository.clearSeedExemplars("user") }

        assertEquals(listOf(learnedId), repository.loadExemplars("user").map { it.id })
        assertEquals(listOf(otherSeed, otherLearned), repository.loadExemplars("other").map { it.id })
        assertEquals(stats, repository.getLearningStats("user"))
        assertEquals(otherStats, repository.getLearningStats("other"))
        assertEquals(txId, repository.popLastConfirmation("user")?.undoneTxId)
    }

    @Test
    fun ngramUpsertsReplaceCountsAndRemoveZeroOrNegativeCounts() = runTest {
        val repository = InMemoryPersonalizationRepository()
        repository.upsertNgramCounts(
            "user",
            listOf(
                PersistedNgramCount("I", "need", 2),
                PersistedNgramCount("I", "want", 0),
                PersistedNgramCount("need", "water", -1),
            ),
        )
        assertEquals(listOf(PersistedNgramCount("I", "need", 2)), repository.loadNgramCounts("user"))

        repository.upsertNgramCounts("user", listOf(PersistedNgramCount("I", "need", 4)))
        assertEquals(listOf(PersistedNgramCount("I", "need", 4)), repository.loadNgramCounts("user"))
        repository.upsertNgramCounts("user", listOf(PersistedNgramCount("I", "need", 0)))
        assertTrue(repository.loadNgramCounts("user").isEmpty())
    }
}
