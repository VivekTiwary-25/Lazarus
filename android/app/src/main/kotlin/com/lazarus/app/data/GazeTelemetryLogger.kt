package com.lazarus.app.data

import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone

/**
 * Measures dwell-onset -> confirmation latency and emits the `LAZARUS_GAZE` logcat line parsed by
 * `android/scripts/metrics_report_harness.py` and `gaze_accuracy_test.py`:
 *
 *     LAZARUS_GAZE confirm zone=<LEFT|CENTER|RIGHT|UP_RETRY> elapsedMs=<N> centerArmed=<true|false>
 *
 * Onset is the first frame of the current dwell (`dwellProgress > 0f`); if a confirmation arrives
 * without any observed dwell progress, the frame where the zone was entered is used instead.
 */
class GazeTelemetryLogger(
    private val sink: (tag: String, message: String) -> Unit = DEFAULT_LOGCAT_SINK,
) {
    private var trackedZone: GazeZone = GazeZone.NONE
    private var zoneEntryTs: Long? = null
    private var dwellOnsetTs: Long? = null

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

    fun reset() {
        trackedZone = GazeZone.NONE
        zoneEntryTs = null
        dwellOnsetTs = null
    }

    companion object {
        const val TAG = "LAZARUS_GAZE"

        val DEFAULT_LOGCAT_SINK: (String, String) -> Unit = { tag, msg ->
            try {
                android.util.Log.i(tag, msg)
            } catch (_: RuntimeException) {
                // Host-JVM unit tests: android.util.Log is not mocked.
            }
        }
    }
}
