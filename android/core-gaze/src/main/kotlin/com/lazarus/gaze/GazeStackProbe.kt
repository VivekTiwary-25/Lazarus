package com.lazarus.gaze

import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeSelector
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone

/**
 * Skeleton probe proving :core-gaze compiles cleanly against :core-contracts.
 */
class StubGazeSelector : GazeSelector {
    private var profile = GazeCalibrationProfile(
        centerBaseline = 0f,
        leftThreshold = -0.35f,
        rightThreshold = 0.35f
    )

    override fun startCalibration() = Unit

    override fun feedCalibrationFrame(frame: GazeRawFrame): Float = 0f

    override fun setCalibration(profile: GazeCalibrationProfile) {
        this.profile = profile
    }

    override fun processFrame(frame: GazeRawFrame, selectionActive: Boolean): GazeUiState {
        return GazeUiState(
            activeZone = GazeZone.NONE,
            dwellProgress = 0f,
            confirmedZone = null,
            doubleBlinkDetected = false
        )
    }

    override fun resetDwell() = Unit

    fun currentProfile(): GazeCalibrationProfile = profile
}
