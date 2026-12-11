package com.lazarus.app

import androidx.compose.ui.geometry.Offset
import com.lazarus.app.ui.components.DemoDiagnosticsUiState
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.app.ui.components.benchmarkButtonLabel
import com.lazarus.app.ui.components.benchmarkDisplayText
import com.lazarus.app.ui.components.computeSparklinePoints
import com.lazarus.app.ui.components.engineModeChipLabel
import com.lazarus.app.ui.components.enrollButtonLabel
import com.lazarus.app.ui.components.formatDiagnosticsReport
import com.lazarus.app.ui.components.mapNotSureReason
import com.lazarus.app.ui.components.slotOrderForCandidates
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.WordCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchOptionsAndWidgetEdgeTest {
    @Test
    fun absentIntentAndEmptyExtrasUseWordModeWithAllFlagsDisabled() {
        val expected = LaunchOptions(LazarusMode.WORD_MODE, false, false, false)
        assertEquals(expected, LaunchOptions.fromIntent(null))
        assertEquals(expected, parse())
        assertEquals(expected, parse(mode = ""))
    }

    @Test
    fun validModesIgnoreCaseAndAllFlagCombinationsStayIndependent() {
        val modes = mapOf(
            "word" to LazarusMode.WORD_MODE,
            "emergency" to LazarusMode.EMERGENCY_MENU,
            "recorder" to LazarusMode.RECORDER_MODE,
        )
        for ((mode, expectedMode) in modes) {
            for (input in listOf(mode, mode.uppercase(), mode.replaceFirstChar { it.uppercaseChar() })) {
                for (mask in 0..7) {
                    val skipCalibration = mask and 1 != 0
                    val dumpCrops = mask and 2 != 0
                    val runOnnxBench = mask and 4 != 0
                    assertEquals(
                        "$input flags=$mask",
                        LaunchOptions(expectedMode, dumpCrops, skipCalibration, runOnnxBench),
                        parse(input, mapOf(
                            "skip_calib" to skipCalibration,
                            "dump_crops" to dumpCrops,
                            "run_onnx_bench" to runOnnxBench,
                        )),
                    )
                }
            }
        }
    }

    @Test
    fun whitespaceAndUnknownModesFallBackWithoutDiscardingFlags() {
        // The parser lowercases but deliberately does not trim the supplied mode.
        val fallbackModes = listOf(
            null, "", " ", "\t\n", " word ", " emergency", "emergency ",
            "\trecorder\n", "UNKNOWN", "advanced", "emergency_menu", "recorder_mode",
        )
        for (mode in fallbackModes) {
            assertEquals("mode=$mode", LazarusMode.WORD_MODE, parse(mode).initialMode)
            assertEquals(
                "mode=$mode with flags enabled",
                LaunchOptions(LazarusMode.WORD_MODE, true, true, true),
                parse(mode, mapOf("skip_calib" to true, "dump_crops" to true, "run_onnx_bench" to true)),
            )
        }
    }

    @Test
    fun omittedFlagsDoNotInheritAnotherEnabledFlagOrUnrelatedExtras() {
        val cases = mapOf(
            "skip_calib" to LaunchOptions(LazarusMode.WORD_MODE, false, true, false),
            "dump_crops" to LaunchOptions(LazarusMode.WORD_MODE, true, false, false),
            "run_onnx_bench" to LaunchOptions(LazarusMode.WORD_MODE, false, false, true),
            "unknown_flag" to LaunchOptions(LazarusMode.WORD_MODE, false, false, false),
        )
        for ((flag, expected) in cases) {
            assertEquals(flag, expected, parse(flags = mapOf(flag to true)))
        }
    }

    @Test
    fun zeroThroughManyCandidatesKeepFixedLeftCentreRightSlots() {
        val candidates = List(6) { index ->
            WordCandidate("word-$index", "Word $index", 1f - index * 0.1f, 0.9f, -1f)
        }
        for (count in 0..candidates.size) {
            val supplied = candidates.take(count)
            val slots = slotOrderForCandidates(supplied)
            assertEquals("count=$count", 3, slots.size)
            for ((slot, candidateIndex) in listOf(1, 0, 2).withIndex()) {
                assertSame("count=$count slot=$slot", supplied.getOrNull(candidateIndex), slots[slot])
            }
        }
    }

    @Test
    fun knownRejectionsGiveCalmInstructionsInsteadOfEngineCodes() {
        val messages = mapOf(
            "TOO_SHORT" to "Clip too short",
            "LOW_MOTION" to "Mouth a bit clearer",
            "LOW_SIMILARITY" to "Word not recognized",
            "FLAT_MARGIN" to "Word not recognized",
            "NO_ENROLLED_WORDS" to "Enroll words in Recorder first",
        )
        for ((code, message) in messages) {
            assertEquals(code, message, mapNotSureReason(code))
        }
        for (code in listOf(null, "", "UNKNOWN", "too_short", " LOW_MOTION ")) {
            assertNull("code=$code", mapNotSureReason(code))
        }
    }

    @Test
    fun emptySparklineUsesFiniteNeutralBaseline() {
        assertSparkline(emptyList(), listOf(Offset(0f, 0.5f), Offset(1f, 0.5f)))
    }

    @Test
    fun singletonSparklineClampsAndSpansTheEntireWidth() {
        for ((value, expectedY) in listOf(
            -2f to 1f, 0f to 1f, 0.25f to 0.75f, 1f to 0f, 2f to 0f,
            Float.NEGATIVE_INFINITY to 1f, Float.POSITIVE_INFINITY to 0f,
        )) {
            assertSparkline(listOf(value), listOf(Offset(0f, expectedY), Offset(1f, expectedY)))
        }
    }

    @Test
    fun twoPointSparklineClampsWithoutLosingCanvasDirection() {
        assertSparkline(listOf(-1f, 2f), listOf(Offset(0f, 1f), Offset(1f, 0f)))
        assertSparkline(listOf(1f, 0f), listOf(Offset(0f, 0f), Offset(1f, 1f)))
        assertSparkline(
            listOf(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY),
            listOf(Offset(0f, 0f), Offset(1f, 1f)),
        )
    }

    @Test
    fun manyPointSparklinePreservesOrderAndSpacingWhileClamping() {
        assertSparkline(
            listOf(-5f, 0.25f, 2f, 0.5f, Float.NEGATIVE_INFINITY),
            listOf(Offset(0f, 1f), Offset(0.25f, 0.75f), Offset(0.5f, 0f), Offset(0.75f, 0.5f), Offset(1f, 1f)),
        )
    }

    @Test
    fun engineChipsDistinguishUnavailablePretrainedOnlyFromUsableModes() {
        for (available in listOf(false, true)) {
            assertEquals(
                "Hybrid A+B",
                engineModeChipLabel(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, available),
            )
            assertEquals("Engine B", engineModeChipLabel(VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY, available))
            assertEquals(
                if (available) "Engine A" else "Engine A (N/A)",
                engineModeChipLabel(VsrEngineMode.PRETRAINED_ONLY, available),
            )
        }
    }

    @Test
    fun enrollmentAndBenchmarkActivityAreIndependent() {
        for (isEnrolling in listOf(false, true)) {
            for (isBenchmarking in listOf(false, true)) {
                val state = DemoDiagnosticsUiState(isEnrolling = isEnrolling, isBenchmarking = isBenchmarking)
                assertEquals(
                    if (isEnrolling) "Enrolling…" else "Enroll Recorded Train Clips",
                    enrollButtonLabel(state.isEnrolling),
                )
                assertEquals(
                    if (isBenchmarking) "Running Benchmark…" else "Run ONNX Benchmark (20×)",
                    benchmarkButtonLabel(state.isBenchmarking),
                )
            }
        }
    }

    @Test
    fun activeBenchmarkDisplayHidesOldOrUnavailableResultsUntilIdle() {
        val summaries = listOf(null, "INT8 median: 317 ms\nP90: 395 ms", "ONNX benchmark unavailable; no measurements collected.")
        for (summary in summaries) {
            assertEquals("Running ONNX benchmark…", benchmarkDisplayText(true, summary))
            assertEquals(summary ?: "Not run yet", benchmarkDisplayText(false, summary))
        }
    }

    @Test
    fun idleUnavailableReportDoesNotInventMeasurements() {
        assertEquals(
            """
                Engine mode: Hybrid A+B
                Vocabulary: Core 40
                Model: unavailable
                Pretrained available: No
                Enrolled words: 0
                Enrolled clips: 0
                Confirmed picks: 0
                Gaze calibrated: No
                Last word latency: —
                Benchmark: Not run yet
            """.trimIndent(),
            formatDiagnosticsReport(DemoDiagnosticsUiState()),
        )
    }

    @Test
    fun diagnosticReportsKeepMeasuredResultsDuringActiveJobsAndUnavailableStates() {
        val modes = mapOf(
            VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY to "Hybrid A+B",
            VsrEngineMode.PRETRAINED_ONLY to "Engine A",
            VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY to "Engine B",
        )
        val presets = mapOf(VocabPreset.CORE_25 to "Core 25", VocabPreset.CORE_40 to "Core 40")
        for ((mode, modeLabel) in modes) {
            for ((preset, presetLabel) in presets) {
                for (available in listOf(false, true)) {
                    for (active in listOf(false, true)) {
                        val summary = if (available) "INT8 median: 317 ms\nP90: 395 ms" else "ONNX benchmark unavailable; no measurements collected."
                        val state = DemoDiagnosticsUiState(
                            engineMode = mode,
                            vocabPreset = preset,
                            pretrainedModelLabel = if (available) "INT8" else "unavailable",
                            pretrainedAvailable = available,
                            enrolledWordsCount = 3,
                            enrolledClipsCount = 12,
                            confirmedPicksCount = 5,
                            isEnrolling = active,
                            enrollProgressText = if (active) "Enrolling clip 2 of 12" else null,
                            isBenchmarking = active,
                            lastBenchmarkSummary = summary,
                            lastLatencyMs = if (active) 0L else 317L,
                            gazeCalibrated = true,
                        )
                        assertEquals(
                            """
                                Engine mode: $modeLabel
                                Vocabulary: $presetLabel
                                Model: ${if (available) "INT8" else "unavailable"}
                                Pretrained available: ${if (available) "Yes" else "No"}
                                Enrolled words: 3
                                Enrolled clips: 12
                                Confirmed picks: 5
                                Gaze calibrated: Yes
                                Last word latency: ${if (active) 0 else 317} ms
                            """.trimIndent() + "\nBenchmark: $summary",
                            formatDiagnosticsReport(state),
                        )
                    }
                }
            }
        }
    }

    private fun parse(mode: String? = null, flags: Map<String, Boolean> = emptyMap()): LaunchOptions =
        LaunchOptions.from(
            getString = { key -> if (key == "start_mode") mode else null },
            getBool = { key, default -> flags[key] ?: default },
        )

    private fun assertSparkline(history: List<Float>, expected: List<Offset>) {
        val points = computeSparklinePoints(history)
        assertEquals("history=$history", expected, points)
        for (point in points) {
            assertTrue("finite x for $history: $point", point.x.isFinite())
            assertTrue("finite y for $history: $point", point.y.isFinite())
            assertTrue("visible x for $history: $point", point.x in 0f..1f)
            assertTrue("visible y for $history: $point", point.y in 0f..1f)
        }
    }
}
