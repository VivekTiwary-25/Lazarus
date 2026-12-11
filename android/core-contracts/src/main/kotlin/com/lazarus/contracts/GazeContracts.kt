package com.lazarus.contracts

enum class GazeZone { LEFT, CENTER, RIGHT, UP_RETRY, NONE }

data class GazeCalibrationProfile(
    val centerBaseline: Float,
    val leftThreshold: Float,
    val rightThreshold: Float,
    val upThreshold: Float = 0.52f,
    val dwellDurationMs: Long = 750L
)

data class GazeUiState(
    val activeZone: GazeZone,
    val dwellProgress: Float,              // 0.0f .. 1.0f (drives circular dwell ring on card)
    val confirmedZone: GazeZone?,          // non-null for 1 tick when dwell completes
    val doubleBlinkDetected: Boolean       // Stretch: 2 blinks within 500ms (Advanced Mode)
)

interface GazeSelector {
    fun startCalibration()
    fun feedCalibrationFrame(frame: GazeRawFrame): Float // returns progress 0..1
    fun setCalibration(profile: GazeCalibrationProfile)
    fun processFrame(frame: GazeRawFrame, selectionActive: Boolean): GazeUiState
    fun resetDwell()
}
