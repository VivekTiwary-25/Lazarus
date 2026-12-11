package com.lazarus.app

import com.lazarus.app.ui.components.DemoDiagnosticsUiState
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.app.ui.components.formatDiagnosticsReport
import com.lazarus.contracts.VsrEngineMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoDiagnosticsStateTest {
    @Test
    fun defaultsDoNotInventMeasurements() {
        val report = formatDiagnosticsReport(DemoDiagnosticsUiState())
        assertTrue(report.contains("Last word latency: —"))
        assertTrue(report.contains("Benchmark: Not run yet"))
        assertTrue(report.contains("Model: unavailable"))
        assertTrue(report.contains("Pretrained available: No"))
    }

    @Test
    fun reportsEachEngineAndVocabulary() {
        val modes = mapOf(
            VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY to "Hybrid A+B",
            VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY to "Engine B",
            VsrEngineMode.PRETRAINED_ONLY to "Engine A",
        )
        for ((mode, label) in modes) {
            for (preset in VocabPreset.entries) {
                val report = formatDiagnosticsReport(DemoDiagnosticsUiState(engineMode = mode, vocabPreset = preset))
                assertTrue(report.contains("Engine mode: $label\n"))
                assertTrue(report.contains("Vocabulary: ${preset.label}\n"))
            }
        }
        assertEquals(25, VocabPreset.CORE_25.wordCount)
        assertEquals(40, VocabPreset.CORE_40.wordCount)
    }

    @Test
    fun reportsActualValuesAndPreservesBenchmarkText() {
        val summary = "INT8: 23 ms\nFP32: unavailable"
        val report = formatDiagnosticsReport(DemoDiagnosticsUiState(
            pretrainedModelLabel = "model-v1", pretrainedAvailable = true,
            enrolledWordsCount = 3, enrolledClipsCount = 12, confirmedPicksCount = 5,
            gazeCalibrated = true, lastLatencyMs = 0, lastBenchmarkSummary = summary,
        ))
        assertTrue(report.contains("Model: model-v1\nPretrained available: Yes"))
        assertTrue(report.contains("Enrolled words: 3\nEnrolled clips: 12\nConfirmed picks: 5"))
        assertTrue(report.contains("Gaze calibrated: Yes\nLast word latency: 0 ms"))
        assertTrue(report.endsWith("Benchmark: $summary"))
    }
}
