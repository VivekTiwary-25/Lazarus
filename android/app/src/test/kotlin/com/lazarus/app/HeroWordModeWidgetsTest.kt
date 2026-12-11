package com.lazarus.app

import androidx.compose.ui.geometry.Offset
import com.lazarus.app.ui.components.calibrationInstructionFor
import com.lazarus.app.ui.components.computeSparklinePoints
import com.lazarus.app.ui.components.mapNotSureReason
import com.lazarus.app.ui.components.slotOrderForCandidates
import com.lazarus.contracts.CalibrationStep
import com.lazarus.contracts.WordCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class HeroWordModeWidgetsTest {
    @Test
    fun rejectionReasonsGiveActionableInstructions() {
        val expected = mapOf(
            "TOO_SHORT" to "Clip too short",
            "LOW_MOTION" to "Mouth a bit clearer",
            "LOW_SIMILARITY" to "Word not recognized",
            "FLAT_MARGIN" to "Word not recognized",
            "NO_ENROLLED_WORDS" to "Enroll words in Recorder first",
        )
        expected.forEach { (reason, instruction) ->
            assertEquals(reason, instruction, mapNotSureReason(reason))
        }
    }

    @Test
    fun missingAndUnknownRejectionDetailsDoNotExposeEngineCodes() {
        assertNull(mapNotSureReason(null))
        assertNull(mapNotSureReason("UNEXPECTED_INTERNAL_CODE"))
        assertNull(mapNotSureReason(""))
    }

    @Test
    fun candidateSlotsKeepTopTwoLeftTopOneCenterTopThreeRight() {
        val candidates = listOf(candidate("water"), candidate("pain"), candidate("nurse"), candidate("blanket"))
        val slots = slotOrderForCandidates(candidates)
        assertEquals(listOf(candidates[1], candidates[0], candidates[2]), slots)
        assertSame(candidates[1], slots[0])
        assertSame(candidates[0], slots[1])
        assertSame(candidates[2], slots[2])
    }

    @Test
    fun emptyCandidatesLeaveThreeDisabledSlotsInsteadOfInventedWords() {
        assertEquals(listOf(null, null, null), slotOrderForCandidates(emptyList()))
    }

    @Test
    fun singleCandidateStaysInCenter() {
        val top = candidate("water")
        assertEquals(listOf(null, top, null), slotOrderForCandidates(listOf(top)))
    }

    @Test
    fun twoCandidatesDoNotShiftTheRightSlot() {
        val top = candidate("water")
        val second = candidate("pain")
        assertEquals(listOf(second, top, null), slotOrderForCandidates(listOf(top, second)))
    }

    @Test
    fun emptySparklineIsAnHonestFlatBaseline() {
        assertEquals(listOf(Offset(0f, 0.5f), Offset(1f, 0.5f)), computeSparklinePoints(emptyList()))
    }

    @Test
    fun singletonHistoryDrawsFlatAtTheActualValue() {
        assertEquals(listOf(Offset(0f, 0.25f), Offset(1f, 0.25f)), computeSparklinePoints(listOf(0.75f)))
    }

    @Test
    fun sparklinePreservesRealRisesAndFallsInCanvasCoordinates() {
        assertEquals(
            listOf(Offset(0f, 1f), Offset(0.25f, 0.5f), Offset(0.5f, 0f), Offset(0.75f, 0.75f), Offset(1f, 1f)),
            computeSparklinePoints(listOf(0f, 0.5f, 1f, 0.25f, 0f)),
        )
    }

    @Test
    fun twoSampleSparklineSpansTheWholeWidth() {
        assertEquals(listOf(Offset(0f, 0f), Offset(1f, 1f)), computeSparklinePoints(listOf(1f, 0f)))
    }

    @Test
    fun sparklineClampsValuesToTheVisibleRange() {
        assertEquals(listOf(Offset(0f, 1f), Offset(1f, 0f)), computeSparklinePoints(listOf(-0.5f, 1.5f)))
    }

    @Test
    fun calibrationInstructionsCoverCenterLeftRightAndComplete() {
        assertEquals("Look at the CENTRE dot", calibrationInstructionFor(CalibrationStep.CENTER))
        assertEquals("Look LEFT", calibrationInstructionFor(CalibrationStep.LEFT))
        assertEquals("Look RIGHT", calibrationInstructionFor(CalibrationStep.RIGHT))
        assertEquals("Calibrated ✓", calibrationInstructionFor(CalibrationStep.COMPLETE))
    }

    private fun candidate(text: String) = WordCandidate(
        wordId = text,
        text = text,
        score = 0.8f,
        visualSimilarity = 0.7f,
        lmLogProb = -1f,
    )
}
