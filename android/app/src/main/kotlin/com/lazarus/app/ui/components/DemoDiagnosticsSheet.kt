package com.lazarus.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.VsrEngineMode

data class DemoDiagnosticsUiState(
    val engineMode: VsrEngineMode = VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY,
    val vocabPreset: VocabPreset = VocabPreset.CORE_40,
    val pretrainedModelLabel: String = "unavailable",
    val pretrainedAvailable: Boolean = false,
    val enrolledWordsCount: Int = 0,
    val enrolledClipsCount: Int = 0,
    val confirmedPicksCount: Int = 0,
    val isEnrolling: Boolean = false,
    val enrollProgressText: String? = null,
    val isBenchmarking: Boolean = false,
    val lastBenchmarkSummary: String? = null,
    val lastLatencyMs: Long? = null,
    val gazeCalibrated: Boolean = false,
)

enum class VocabPreset(val label: String, val wordCount: Int) {
    CORE_40("Core 40", 40),
    CORE_25("Core 25", 25),
}

private fun VsrEngineMode.label(): String = when (this) {
    VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY -> "Hybrid A+B"
    VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY -> "Engine B"
    VsrEngineMode.PRETRAINED_ONLY -> "Engine A"
}

internal fun engineModeChipLabel(mode: VsrEngineMode, pretrainedAvailable: Boolean): String =
    if (mode == VsrEngineMode.PRETRAINED_ONLY && !pretrainedAvailable) "Engine A (N/A)" else mode.label()

internal fun benchmarkDisplayText(isBenchmarking: Boolean, lastBenchmarkSummary: String?): String =
    if (isBenchmarking) "Running ONNX benchmark…" else lastBenchmarkSummary ?: "Not run yet"

internal fun enrollButtonLabel(isEnrolling: Boolean): String =
    if (isEnrolling) "Enrolling…" else "Enroll Recorded Train Clips"

internal fun benchmarkButtonLabel(isBenchmarking: Boolean): String =
    if (isBenchmarking) "Running Benchmark…" else "Run ONNX Benchmark (20×)"

internal const val GAZE_PRACTICE_BUTTON_LABEL = "Gaze Practice (20 trials + 60s)"

private fun latencyText(latencyMs: Long?): String = latencyMs?.let { "$it ms" } ?: "—"

fun formatDiagnosticsReport(state: DemoDiagnosticsUiState): String = buildString {
    appendLine("Engine mode: ${state.engineMode.label()}")
    appendLine("Vocabulary: ${state.vocabPreset.label}")
    appendLine("Model: ${state.pretrainedModelLabel}")
    appendLine("Pretrained available: ${if (state.pretrainedAvailable) "Yes" else "No"}")
    appendLine("Enrolled words: ${state.enrolledWordsCount}")
    appendLine("Enrolled clips: ${state.enrolledClipsCount}")
    appendLine("Confirmed picks: ${state.confirmedPicksCount}")
    appendLine("Gaze calibrated: ${if (state.gazeCalibrated) "Yes" else "No"}")
    appendLine("Last word latency: ${latencyText(state.lastLatencyMs)}")
    append("Benchmark: ${state.lastBenchmarkSummary ?: "Not run yet"}")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DemoDiagnosticsSheet(
    state: DemoDiagnosticsUiState,
    onDismiss: () -> Unit,
    onEngineModeSelected: (VsrEngineMode) -> Unit,
    onVocabPresetSelected: (VocabPreset) -> Unit,
    onEnroll: () -> Unit,
    onBenchmark: () -> Unit,
    onRecalibrateGaze: () -> Unit,
    onClearSentence: () -> Unit,
    onOpenGazePractice: () -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = LazarusColors.Surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Demo diagnostics", style = MaterialTheme.typography.titleLarge, color = LazarusColors.Navy)
            Text("Engine mode", style = MaterialTheme.typography.titleSmall, color = LazarusColors.Navy)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY,
                    VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY,
                    VsrEngineMode.PRETRAINED_ONLY,
                ).forEach { mode ->
                    FilterChip(
                        selected = state.engineMode == mode,
                        onClick = { onEngineModeSelected(mode) },
                        enabled = mode != VsrEngineMode.PRETRAINED_ONLY || state.pretrainedAvailable,
                        label = {
                            Text(
                                text = engineModeChipLabel(mode, state.pretrainedAvailable),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            Text("Vocabulary preset", style = MaterialTheme.typography.titleSmall, color = LazarusColors.Navy)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VocabPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = state.vocabPreset == preset,
                        onClick = { onVocabPresetSelected(preset) },
                        label = { Text(preset.label, maxLines = 1) },
                    )
                }
            }
            Button(
                onClick = onEnroll,
                enabled = !state.isEnrolling,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Enroll recorded training clips" },
                colors = ButtonDefaults.buttonColors(containerColor = LazarusColors.Teal, contentColor = LazarusColors.Navy),
            ) { Text(enrollButtonLabel(state.isEnrolling)) }
            state.enrollProgressText?.let { Text(it, color = LazarusColors.MutedText) }
            OutlinedButton(
                onClick = onBenchmark,
                enabled = !state.isBenchmarking,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Run ONNX benchmark" },
            ) {
                Text(benchmarkButtonLabel(state.isBenchmarking))
            }
            Text(
                text = benchmarkDisplayText(state.isBenchmarking, state.lastBenchmarkSummary),
                fontFamily = FontFamily.Monospace,
                color = LazarusColors.Navy,
            )
            OutlinedButton(
                onClick = onRecalibrateGaze,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Recalibrate gaze" },
            ) { Text("Recalibrate Gaze (5s)") }
            Button(
                onClick = onOpenGazePractice,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Open gaze practice" },
                colors = ButtonDefaults.buttonColors(containerColor = LazarusColors.Teal, contentColor = LazarusColors.Navy),
            ) { Text(GAZE_PRACTICE_BUTTON_LABEL) }
            OutlinedButton(
                onClick = onClearSentence,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Clear sentence" },
            ) { Text("Clear Sentence") }
            Text("Session status", style = MaterialTheme.typography.titleSmall, color = LazarusColors.Navy)
            DiagnosticsStatus("Enrolled words / clips: ${state.enrolledWordsCount} / ${state.enrolledClipsCount}")
            DiagnosticsStatus("Confirmed picks: ${state.confirmedPicksCount}")
            DiagnosticsStatus("Model: ${state.pretrainedModelLabel}")
            DiagnosticsStatus("Gaze calibrated: ${if (state.gazeCalibrated) "Yes" else "No"}")
            DiagnosticsStatus("Last word latency: ${latencyText(state.lastLatencyMs)}")
        }
    }
}

@Composable
private fun DiagnosticsStatus(text: String) {
    Surface(
        color = LazarusColors.CardWhite,
        contentColor = LazarusColors.TealDeep,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, LazarusColors.Border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}
