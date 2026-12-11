package com.lazarus.app

import com.lazarus.app.data.EmergencyPhrase
import com.lazarus.app.data.GazeTelemetryLogger
import com.lazarus.app.ui.EmergencyGazeDriver
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyGazeDriverTest {
    private val phrases = (1..8).map {
        EmergencyPhrase("P0$it", "trigger$it", "English $it", "Hindi $it", "Kannada $it")
    }
    private val lines = mutableListOf<Pair<String, String>>()
    private val driver = EmergencyGazeDriver(phrases, gazeLogger = GazeTelemetryLogger { tag, line -> lines += tag to line })
    private val spoken = mutableListOf<String>()
    private var timestamp = 0L

    private fun frame(gaze: Float = 0f, up: Float = 0.05f, face: Boolean = true, rawPresent: Boolean = true): FrameTelemetry {
        val raw = GazeRawFrame(timestamp, gaze, if (gaze < 0) -gaze else 0f, if (gaze > 0) gaze else 0f, up, 0f, 0f, 0f)
        return FrameTelemetry(timestamp, face, false, face, FloatArray(4), FloatArray(18), 0f, null, null, if (rawPresent) raw else null)
    }

    private fun send(gaze: Float = 0f, up: Float = 0.05f, face: Boolean = true, rawPresent: Boolean = true) {
        driver.onTelemetry(frame(gaze, up, face, rawPresent)) { spoken += it.id }
        timestamp += 33
    }

    private fun dwell(gaze: Float = 0f, up: Float = 0.05f, frames: Int = 40) {
        repeat(frames) { send(gaze, up) }
    }

    @Test
    fun centreAtActivationWaitsForRearmAndFullDwell() {
        driver.setActive(true)
        dwell(frames = 25)
        assertTrue(spoken.isEmpty())
        assertFalse(driver.snapshot.value.gazeState.centerArmed)
        dwell(frames = 40)
        assertEquals(listOf("P02"), spoken)
        assertEquals(1, lines.size)
        assertTrue(
            "Valid CENTER confirm after settle grace must log centerArmed=true, got: ${lines.single().second}",
            lines.single().second.matches(Regex("LAZARUS_GAZE confirm zone=CENTER elapsedMs=\\d+ centerArmed=true")),
        )
    }

    @Test
    fun leftUpLeftSpeaksCorrectPagesAndLogsConfirmations() {
        driver.setActive(true)
        dwell(gaze = -0.5f)
        assertEquals(listOf("P01"), spoken)
        dwell(up = 0.8f, frames = 55)
        assertEquals(1, driver.snapshot.value.currentPage)
        assertEquals(listOf("P04", "P05", "P06"), driver.snapshot.value.visiblePhrases.map { it.id })
        assertEquals(listOf("P01"), spoken)
        dwell(gaze = -0.5f, frames = 55)
        assertEquals(listOf("P01", "P04"), spoken)
        assertEquals(3, lines.size)
        listOf("LEFT", "UP_RETRY", "LEFT").zip(lines).forEach { (zone, entry) ->
            assertEquals("LAZARUS_GAZE", entry.first)
            assertTrue(entry.second.matches(Regex("LAZARUS_GAZE confirm zone=$zone elapsedMs=\\d+ centerArmed=(true|false)")))
        }
    }

    @Test
    fun inactiveAndInterruptedDwellCannotSpeak() {
        dwell(gaze = -0.5f, frames = 70)
        assertTrue(spoken.isEmpty())
        assertTrue(lines.isEmpty())
        driver.setActive(true)
        dwell(gaze = -0.5f, frames = 15)
        send(face = false)
        assertEquals(GazeZone.NONE, driver.snapshot.value.gazeState.activeZone)
        dwell(gaze = -0.5f, frames = 15)
        send(rawPresent = false)
        dwell(gaze = -0.5f, frames = 15)
        driver.setActive(false)
        driver.setActive(true)
        dwell(gaze = -0.5f, frames = 15)
        assertTrue(spoken.isEmpty())
        assertTrue(lines.isEmpty())
        dwell(gaze = -0.5f, frames = 15)
        assertEquals(listOf("P01"), spoken)
    }

    @Test
    fun manualPagingAndCalibrationClearDwell() {
        driver.setActive(true)
        dwell(gaze = -0.5f, frames = 15)
        driver.nextPage()
        assertEquals(1, driver.snapshot.value.currentPage)
        dwell(gaze = -0.5f, frames = 15)
        assertTrue(spoken.isEmpty())
        driver.applyCalibration(GazeCalibrationProfile(0f, -0.35f, 0.35f))
        dwell(gaze = -0.5f, frames = 15)
        assertTrue(spoken.isEmpty())
        dwell(gaze = -0.5f, frames = 15)
        assertEquals(listOf("P04"), spoken)
    }
}
