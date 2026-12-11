package com.lazarus.app

import com.lazarus.app.ui.components.benchmarkButtonLabel
import com.lazarus.app.ui.components.benchmarkDisplayText
import com.lazarus.app.ui.components.engineModeChipLabel
import com.lazarus.app.ui.components.enrollButtonLabel
import com.lazarus.app.ui.components.localeAccessibilityLabel
import com.lazarus.app.ui.emergencyGazeNextPageContentDescription
import com.lazarus.app.ui.emergencyGazeSlotContentDescription
import com.lazarus.app.ui.holdToMouthContentDescription
import com.lazarus.app.ui.sosBarContentDescription
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.VsrEngineMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UiWidgetHelpersTest {
    @Test
    fun localeAccessibilityLabelsCoverAllSupportedLocales() {
        assertEquals("English (EN)", localeAccessibilityLabel(SupportedLocale.EN_IN))
        assertEquals("Hindi (हिंदी)", localeAccessibilityLabel(SupportedLocale.HI_IN))
        assertEquals("Kannada (ಕನ್ನಡ)", localeAccessibilityLabel(SupportedLocale.KN_IN))
    }

    @Test
    fun engineModeChipLabelsStaySingleLineAndHonest() {
        assertEquals(
            "Hybrid A+B",
            engineModeChipLabel(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, pretrainedAvailable = false),
        )
        assertEquals(
            "Engine B",
            engineModeChipLabel(VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY, pretrainedAvailable = false),
        )
        assertEquals(
            "Engine A",
            engineModeChipLabel(VsrEngineMode.PRETRAINED_ONLY, pretrainedAvailable = true),
        )
        val unavailable = engineModeChipLabel(VsrEngineMode.PRETRAINED_ONLY, pretrainedAvailable = false)
        assertEquals("Engine A (N/A)", unavailable)
        assertFalse(unavailable.contains('\n'))
    }

    @Test
    fun diagnosticsRunningStatesReflectActiveJobs() {
        assertEquals("Running ONNX benchmark…", benchmarkDisplayText(isBenchmarking = true, lastBenchmarkSummary = "old"))
        assertEquals("Not run yet", benchmarkDisplayText(isBenchmarking = false, lastBenchmarkSummary = null))
        assertEquals("INT8 24 ms", benchmarkDisplayText(isBenchmarking = false, lastBenchmarkSummary = "INT8 24 ms"))

        assertEquals("Enrolling…", enrollButtonLabel(isEnrolling = true))
        assertEquals("Enroll Recorded Train Clips", enrollButtonLabel(isEnrolling = false))

        assertEquals("Running Benchmark…", benchmarkButtonLabel(isBenchmarking = true))
        assertEquals("Run ONNX Benchmark (20×)", benchmarkButtonLabel(isBenchmarking = false))
    }

    @Test
    fun wordAndEmergencyAccessibilityLabelsAreConsistent() {
        assertEquals("SOS Call nurse", sosBarContentDescription())
        assertEquals("Hold to mouth word", holdToMouthContentDescription(isCapturing = false))
        assertEquals("Capturing lip motion", holdToMouthContentDescription(isCapturing = true))
        assertEquals(
            "Centre gaze slot: I need water.",
            emergencyGazeSlotContentDescription("Centre", "I need water."),
        )
        assertEquals(
            "Next emergency gaze page, page 2 of 3",
            emergencyGazeNextPageContentDescription(pageIndex = 1, totalPages = 3),
        )
    }
}
