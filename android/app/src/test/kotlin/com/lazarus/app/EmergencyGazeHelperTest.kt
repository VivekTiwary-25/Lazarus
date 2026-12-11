package com.lazarus.app

import com.lazarus.app.data.EmergencyPhrase
import com.lazarus.app.ui.EmergencyGazePager
import com.lazarus.contracts.GazeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class EmergencyGazeHelperTest {
    private val phrases = (1..8).map { index ->
        EmergencyPhrase("P0$index", "trigger$index", "English $index", "Hindi $index", "Kannada $index")
    }
    private val expectedPages = listOf(
        listOf("P01", "P02", "P03"),
        listOf("P04", "P05", "P06"),
        listOf("P07", "P08", "P03"),
    )

    @Test
    fun startsOnFirstOfThreePagesAndUsesStableIds() {
        val pager = EmergencyGazePager(phrases.reversed())
        assertEquals(0, pager.currentPage)
        assertEquals(3, pager.totalPages)
        expectedPages.forEach { ids ->
            assertEquals(ids, pager.visibleSlotPhrases().map { it.id })
            pager.nextPage()
        }
        assertEquals(0, pager.currentPage)
    }

    @Test
    fun eachSingleConfirmedDwellImmediatelyReturnsItsSlotOnEveryPage() {
        val pager = EmergencyGazePager(phrases)
        val zones = listOf(GazeZone.LEFT, GazeZone.CENTER, GazeZone.RIGHT)
        expectedPages.forEachIndexed { page, ids ->
            zones.forEachIndexed { slot, zone ->
                val expected = phrases.single { it.id == ids[slot] }
                assertSame(expected, pager.handleConfirmedZone(zone))
                assertEquals(page, pager.currentPage)
            }
            pager.nextPage()
        }
    }

    @Test
    fun lookUpCyclesPagesWithoutSpeakingAndReachesAllEightPhrases() {
        val pager = EmergencyGazePager(phrases)
        val reached = mutableSetOf<String>()
        repeat(9) { turn ->
            assertEquals(turn % 3, pager.currentPage)
            reached += pager.visibleSlotPhrases().map { it.id }
            assertNull(pager.handleConfirmedZone(GazeZone.UP_RETRY))
        }
        assertEquals(phrases.map { it.id }.toSet(), reached)
        assertEquals(0, pager.currentPage)
    }

    @Test
    fun previousWrapsAndBothDirectionsAreInverses() {
        val pager = EmergencyGazePager(phrases)
        repeat(12) { turn ->
            pager.prevPage()
            val page = (2 - turn % 3 + 3) % 3
            assertEquals(page, pager.currentPage)
            assertEquals(expectedPages[page], pager.visibleSlotPhrases().map { it.id })
            pager.nextPage()
            pager.prevPage()
            assertEquals(page, pager.currentPage)
        }
    }

    @Test
    fun noneNeverSpeaksOrChangesPages() {
        val pager = EmergencyGazePager(phrases)
        repeat(3) { page ->
            repeat(5) { assertNull(pager.handleConfirmedZone(GazeZone.NONE)) }
            assertEquals(page, pager.currentPage)
            pager.nextPage()
        }
    }

    @Test
    fun separateConfirmedCentreEventsNeedNoSecondConfirmationInPager() {
        // The caller supplies confirmed events only AFTER GazeSelector's re-arm rule.
        val pager = EmergencyGazePager(phrases)
        assertSame(phrases[1], pager.handleConfirmedZone(GazeZone.CENTER))
        assertNull(pager.handleConfirmedZone(GazeZone.NONE))
        assertSame(phrases[1], pager.handleConfirmedZone(GazeZone.CENTER))
        pager.nextPage()
        assertSame(phrases[4], pager.handleConfirmedZone(GazeZone.CENTER))
    }

    @Test
    fun inputMutationCannotChangeSlotAssignmentsOrTranslations() {
        val input = phrases.toMutableList()
        val pager = EmergencyGazePager(input)
        val firstPage = pager.visibleSlotPhrases()
        input.clear()
        pager.nextPage()
        assertEquals(expectedPages[0], firstPage.map { it.id })
        assertEquals(expectedPages[1], pager.visibleSlotPhrases().map { it.id })
        val phrase = pager.handleConfirmedZone(GazeZone.CENTER)!!
        assertEquals("English 5", phrase.enIn)
        assertEquals("Hindi 5", phrase.hiIn)
        assertEquals("Kannada 5", phrase.knIn)
    }

    @Test
    fun rejectsEmptyMissingDuplicateAndUnknownPhraseIds() {
        val invalid = listOf(
            emptyList(),
            phrases.dropLast(1),
            phrases.dropLast(1) + phrases.first(),
            phrases.dropLast(1) + phrases.last().copy(id = "P09"),
            phrases + phrases.first(),
        )
        invalid.forEach { input ->
            assertThrows(IllegalArgumentException::class.java) { EmergencyGazePager(input) }
        }
    }
}
