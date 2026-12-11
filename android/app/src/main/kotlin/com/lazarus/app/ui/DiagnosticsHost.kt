package com.lazarus.app

import androidx.compose.runtime.Composable
import com.lazarus.app.data.EnrollmentProgress
import com.lazarus.app.data.EnrollmentSummary
import com.lazarus.app.ui.components.DemoDiagnosticsSheet
import com.lazarus.app.ui.components.DemoDiagnosticsUiState
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.vsr.OnnxBenchResult
import com.lazarus.vsr.formatBenchSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

interface DiagnosticsActions {
    fun setEngineMode(mode: VsrEngineMode)
    fun setVocabPreset(preset: VocabPreset)
    fun enrollRecordedClips()
    fun runOnnxBenchmark()
    fun recalibrateGaze()
    fun clearSentence()
    fun openGazePractice() {}
}

/** The supplied scope owns these jobs. Inject the disk enroller and asset benchmark at integration. */
class DiagnosticsCoordinator(
    private val scope: CoroutineScope,
    private val enroller: suspend ((EnrollmentProgress) -> Unit) -> EnrollmentSummary,
    private val benchmark: suspend () -> OnnxBenchResult,
    private val onEngineModeSelected: (VsrEngineMode) -> Unit,
    private val onVocabPresetSelected: (VocabPreset) -> Unit,
    private val onRecalibrateGaze: () -> Unit,
    private val onClearSentence: () -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    initialState: DemoDiagnosticsUiState = DemoDiagnosticsUiState(),
    private val onOpenGazePractice: () -> Unit = {},
) : DiagnosticsActions {
    private val mutableState = MutableStateFlow(initialState)
    val state: StateFlow<DemoDiagnosticsUiState> = mutableState.asStateFlow()

    override fun setEngineMode(mode: VsrEngineMode) = onEngineModeSelected(mode)
    override fun setVocabPreset(preset: VocabPreset) = onVocabPresetSelected(preset)
    override fun recalibrateGaze() = onRecalibrateGaze()
    override fun clearSentence() = onClearSentence()
    override fun openGazePractice() = onOpenGazePractice()

    override fun enrollRecordedClips() {
        synchronized(this) {
            if (mutableState.value.isEnrolling) return
            mutableState.update { it.copy(isEnrolling = true, enrollProgressText = "Starting enrollment") }
        }
        val job = scope.launch(ioDispatcher) {
            try {
                val result = enroller { progress ->
                    mutableState.update {
                        it.copy(enrollProgressText = "Enrolling ${progress.completedClips}/${progress.totalClips} clips; ${progress.skippedClips} skipped")
                    }
                }
                mutableState.update {
                    it.copy(enrollProgressText = "Enrolled ${result.enrolledClips} clips; ${result.skippedClips} skipped")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(enrollProgressText = "Enrollment failed: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
        job.invokeOnCompletion { mutableState.update { it.copy(isEnrolling = false) } }
    }

    override fun runOnnxBenchmark() {
        synchronized(this) {
            if (mutableState.value.isBenchmarking) return
            mutableState.update { it.copy(isBenchmarking = true, lastBenchmarkSummary = null) }
        }
        val job = scope.launch(ioDispatcher) {
            try {
                val result = benchmark()
                val summary = if (result.available) formatBenchSummary(result) else "Benchmark unavailable: ${result.modelLabel}"
                mutableState.update { it.copy(lastBenchmarkSummary = summary) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(lastBenchmarkSummary = "Benchmark failed: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
        job.invokeOnCompletion { mutableState.update { it.copy(isBenchmarking = false) } }
    }
}

@Composable
fun DiagnosticsHost(
    visible: Boolean,
    state: DemoDiagnosticsUiState,
    actions: DiagnosticsActions,
    onDismiss: () -> Unit,
) {
    if (visible) {
        DemoDiagnosticsSheet(
            state = state,
            onDismiss = onDismiss,
            onEngineModeSelected = actions::setEngineMode,
            onVocabPresetSelected = actions::setVocabPreset,
            onEnroll = actions::enrollRecordedClips,
            onBenchmark = actions::runOnnxBenchmark,
            onRecalibrateGaze = actions::recalibrateGaze,
            onClearSentence = actions::clearSentence,
            onOpenGazePractice = actions::openGazePractice,
        )
    }
}
