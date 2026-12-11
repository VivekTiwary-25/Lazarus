package com.lazarus.app.data

import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.gaze.GazeSelectorImpl
import java.util.Locale

/**
 * Measures dwell-onset -> confirmation latency and emits the `LAZARUS_GAZE` logcat line parsed by
 * `android/scripts/metrics_report_harness.py` and `gaze_accuracy_test.py`:
 *
 *     LAZARUS_GAZE confirm zone=<LEFT|CENTER|RIGHT|UP_RETRY> elapsedMs=<N> centerArmed=<true|false>
 *
 * Optional throttled raw-gaze diagnostics and calibration summaries emit on [DIAG_TAG] via
 * [diagSink] so they never interfere with `confirm` parsers or unit tests asserting on [sink].
 */
class GazeTelemetryLogger(
    private val sink: (tag: String, message: String) -> Unit = DEFAULT_LOGCAT_SINK,
) {
    private var diagSink: (tag: String, message: String) -> Unit = DEFAULT_LOGCAT_SINK
    private var diagIntervalMs: Long = DEFAULT_DIAG_INTERVAL_MS

    constructor(
        sink: (tag: String, message: String) -> Unit,
        diagSink: (tag: String, message: String) -> Unit,
        diagIntervalMs: Long = DEFAULT_DIAG_INTERVAL_MS,
    ) : this(sink) {
        this.diagSink = diagSink
        this.diagIntervalMs = diagIntervalMs
    }
    private var trackedZone: GazeZone = GazeZone.NONE
    private var zoneEntryTs: Long? = null
    private var dwellOnsetTs: Long? = null
    private var lastDiagTs: Long = Long.MIN_VALUE

    /** Call on every processed frame. Returns the emitted line if this frame confirmed a zone, else null. */
    fun observe(state: GazeUiState, timestampMs: Long): String? {
        if (state.activeZone != trackedZone) {
            trackedZone = state.activeZone
            zoneEntryTs = if (trackedZone == GazeZone.NONE) null else timestampMs
            dwellOnsetTs = null
        }

        val confirmed = state.confirmedZone
        if (confirmed == null) {
            if (trackedZone != GazeZone.NONE) {
                if (state.dwellProgress > 0f) {
                    if (dwellOnsetTs == null) dwellOnsetTs = timestampMs
                } else {
                    dwellOnsetTs = null
                }
            }
            return null
        }

        val onset = dwellOnsetTs ?: zoneEntryTs ?: timestampMs
        val elapsedMs = (timestampMs - onset).coerceAtLeast(0L)
        reset()
        if (confirmed == GazeZone.NONE) return null
        val line = "$TAG confirm zone=${confirmed.name} elapsedMs=$elapsedMs centerArmed=${state.centerArmed}"
        sink(TAG, line)
        return line
    }

    /**
     * Emits a throttled raw-gaze diagnostic line on [DIAG_TAG] (never matches `confirm zone=...`).
     * Returns the emitted line when the interval elapsed, else null.
     */
    fun observeDiagnostic(
        mode: String,
        raw: GazeRawFrame,
        fused: Float,
        state: GazeUiState?,
        profile: GazeCalibrationProfile,
    ): String? {
        val ts = raw.timestampMs
        if (lastDiagTs != Long.MIN_VALUE && ts >= lastDiagTs && ts - lastDiagTs < diagIntervalMs) {
            return null
        }
        lastDiagTs = ts
        val line = String.format(
            Locale.US,
            "%s diag mode=%s iris=%.3f lookL=%.3f lookR=%.3f lookUp=%.3f blink=%.2f/%.2f yaw=%.1f fused=%.3f zone=%s dwell=%.2f armed=%s thrL=%.3f thrR=%.3f thrU=%.3f",
            DIAG_TAG,
            mode,
            raw.irisHorizontalRatio,
            raw.lookLeftBlendshape,
            raw.lookRightBlendshape,
            raw.lookUpBlendshape,
            raw.blinkLeft,
            raw.blinkRight,
            raw.headYawDeg,
            fused,
            state?.activeZone?.name ?: "CALIB",
            state?.dwellProgress ?: 0f,
            state?.centerArmed ?: false,
            profile.leftThreshold,
            profile.rightThreshold,
            profile.upThreshold,
        )
        diagSink(DIAG_TAG, line)
        return line
    }

    /** Emits a one-line calibration outcome summary on [DIAG_TAG]. */
    fun logCalibration(diag: GazeSelectorImpl.CalibrationDiagnostics): String {
        fun fmt(v: Float?): String = if (v == null) "null" else String.format(Locale.US, "%.3f", v)
        val p = diag.profile
        val line = String.format(
            Locale.US,
            "%s calib valid=%s center=%s left=%s right=%s upBase=%s thrL=%.3f thrR=%.3f thrU=%.3f samples=%d/%d/%d",
            DIAG_TAG,
            diag.valid,
            fmt(diag.centerMed),
            fmt(diag.leftMed),
            fmt(diag.rightMed),
            fmt(diag.centerUpMed),
            p.leftThreshold,
            p.rightThreshold,
            p.upThreshold,
            diag.centerSamples,
            diag.leftSamples,
            diag.rightSamples,
        )
        diagSink(DIAG_TAG, line)
        return line
    }

    fun reset() {
        trackedZone = GazeZone.NONE
        zoneEntryTs = null
        dwellOnsetTs = null
        lastDiagTs = Long.MIN_VALUE
    }

    companion object {
        const val TAG = "LAZARUS_GAZE"
        const val DIAG_TAG = "LAZARUS_GAZE_DIAG"
        const val DEFAULT_DIAG_INTERVAL_MS = 500L

        val DEFAULT_LOGCAT_SINK: (String, String) -> Unit = { tag, msg ->
            try {
                android.util.Log.i(tag, msg)
            } catch (_: RuntimeException) {
                // Host-JVM unit tests: android.util.Log is not mocked.
            }
        }
    }
}
