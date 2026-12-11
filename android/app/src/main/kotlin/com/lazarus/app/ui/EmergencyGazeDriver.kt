package com.lazarus.app.ui

import com.lazarus.app.data.EmergencyPhrase
import com.lazarus.app.data.GazeTelemetryLogger
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.gaze.GazeSelectorImpl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class EmergencyGazeSnapshot(
    val gazeState: GazeUiState = GazeUiState(GazeZone.NONE, 0f, null, false, centerArmed = false),
    val visiblePhrases: List<EmergencyPhrase>,
    val currentPage: Int = 0,
    val totalPages: Int = 3,
)

/** Serializes selector, logger and pager updates; phrase callbacks run after releasing the lock. */
class EmergencyGazeDriver(
    phrases: List<EmergencyPhrase>,
    private val gazeSelector: GazeSelectorImpl = GazeSelectorImpl(),
    private val gazeLogger: GazeTelemetryLogger = GazeTelemetryLogger(),
) {
    private val lock = Any()
    private val pager = EmergencyGazePager(phrases)
    private var active = false
    private var lastObservedCenterArmed = false
    private val mutableSnapshot = MutableStateFlow(pageSnapshot())
    val snapshot: StateFlow<EmergencyGazeSnapshot> = mutableSnapshot.asStateFlow()

    private fun pageSnapshot(gazeState: GazeUiState = GazeUiState(GazeZone.NONE, 0f, null, false, centerArmed = false)) =
        EmergencyGazeSnapshot(gazeState, pager.visibleSlotPhrases(), pager.currentPage, pager.totalPages)

    private fun loggedGazeState(g: GazeUiState): GazeUiState {
        if (g.confirmedZone == null) {
            lastObservedCenterArmed = g.centerArmed
            return g
        }
        val armed = lastObservedCenterArmed || g.centerArmed
        lastObservedCenterArmed = false
        return g.copy(centerArmed = armed)
    }

    private fun resetTracking() {
        gazeLogger.reset()
        lastObservedCenterArmed = false
    }

    fun applyCalibration(profile: GazeCalibrationProfile) = synchronized(lock) {
        gazeSelector.setCalibration(profile)
        resetTracking()
        mutableSnapshot.value = pageSnapshot()
    }

    fun setActive(active: Boolean) = synchronized(lock) {
        if (this.active != active || !active) {
            this.active = active
            gazeSelector.onFaceLost()
            resetTracking()
            mutableSnapshot.value = pageSnapshot()
        }
    }

    fun nextPage() = synchronized(lock) {
        pager.nextPage()
        gazeSelector.resetDwell()
        resetTracking()
        mutableSnapshot.value = pageSnapshot()
    }

    fun onTelemetry(frame: FrameTelemetry, onPhraseConfirmed: (EmergencyPhrase) -> Unit) {
        val phrase = synchronized(lock) {
            val raw = frame.gazeRawSignal
            if (!active || !frame.faceDetected || raw == null) {
                gazeSelector.onFaceLost()
                resetTracking()
                mutableSnapshot.value = pageSnapshot()
                null
            } else {
                val state = gazeSelector.processFrame(raw, selectionActive = true)
                val logged = loggedGazeState(state)
                gazeLogger.observe(logged, raw.timestampMs)
                gazeLogger.observeDiagnostic(
                    mode = "EMERGENCY",
                    raw = raw,
                    fused = gazeSelector.lastFusedSignal(),
                    state = logged,
                    profile = gazeSelector.getCalibrationProfile(),
                )
                val confirmedPhrase = state.confirmedZone?.let(pager::handleConfirmedZone)
                mutableSnapshot.value = pageSnapshot(state)
                confirmedPhrase
            }
        }
        if (phrase != null) onPhraseConfirmed(phrase)
    }
}
