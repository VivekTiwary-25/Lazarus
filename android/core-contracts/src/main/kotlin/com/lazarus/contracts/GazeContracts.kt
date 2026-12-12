package com.lazarus.contracts

enum class GazeZone { LEFT, CENTER, RIGHT, UP_RETRY, DOWN_SPEAK, NONE }

data class GazeCalibrationProfile(
    val centerBaseline: Float,
    val leftThreshold: Float,
    val rightThreshold: Float,
    val upThreshold: Float = 0.52f,
    val dwellDurationMs: Long = 750L,
    /**
     * Centre Re-Arm Rule (locked by Vivek):
     * When GAZE_CONFIRMING starts while eyes are already resting on CENTER, the CENTER card
     * must NEVER auto-confirm immediately. It arms only after gaze leaves CENTER and returns,
     * OR after eyes remain steady for [centerSettleGraceMs] before dwell begins.
     */
    val centerSettleGraceMs: Long = 900L,
)

data class GazeUiState(
    val activeZone: GazeZone,
    val dwellProgress: Float,              // 0.0f .. 1.0f (drives circular dwell ring on card)
    val confirmedZone: GazeZone?,          // non-null for 1 tick when dwell completes
    val doubleBlinkDetected: Boolean,      // Stretch: 2 blinks within 500ms (Advanced Mode)
    val centerArmed: Boolean = true,       // false while waiting for centre re-arm/settle grace
)

interface GazeSelector {
    fun startCalibration()
    fun feedCalibrationFrame(frame: GazeRawFrame): Float // returns progress 0..1
    fun setCalibration(profile: GazeCalibrationProfile)
    fun processFrame(frame: GazeRawFrame, selectionActive: Boolean): GazeUiState
    fun resetDwell()
}
