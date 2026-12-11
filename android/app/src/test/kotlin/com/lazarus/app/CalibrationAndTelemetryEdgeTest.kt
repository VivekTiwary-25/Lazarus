package com.lazarus.app

import com.lazarus.app.data.CalibrationProfileStore
import com.lazarus.app.data.GazeTelemetryLogger
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CalibrationAndTelemetryEdgeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun calibrationProfileRoundTripsEveryFieldAndIsIsolatedByUser() {
        val directory = tempFolder.newFolder("profiles")
        val store = CalibrationProfileStore(directory)
        val profile = GazeCalibrationProfile(
            centerBaseline = 0.47f,
            leftThreshold = 0.28f,
            rightThreshold = 0.73f,
            upThreshold = 0.61f,
            dwellDurationMs = 1_125L,
            centerSettleGraceMs = 1_350L,
        )

        store.save("vivek", profile)

        assertEquals(profile, store.load("vivek"))
        assertNull(store.load("other"))
        assertTrue(File(directory, "calibration_vivek.json").isFile)
        assertTrue(!File(directory, "calibration_other.json").exists())
    }

    @Test
    fun calibrationLoadReturnsNullForTruncatedInvalidTypeAndEmptyJson() {
        val directory = tempFolder.newFolder("corrupt-profiles")
        val store = CalibrationProfileStore(directory)
        store.save("vivek", GazeCalibrationProfile(0.5f, 0.3f, 0.7f))
        val file = File(directory, "calibration_vivek.json")
        val corruptions = listOf(
            "{\"centerBaseline\":0.5,\"leftThreshold\":",
            """{"centerBaseline":"not-a-number","leftThreshold":0.3,"rightThreshold":0.7,"upThreshold":0.52,"dwellDurationMs":750,"centerSettleGraceMs":900}""",
            "",
        )

        for (contents in corruptions) {
            file.writeText(contents)
            assertNull("Corrupt profile must safely load as null: $contents", store.load("vivek"))
        }
    }

    private val accuracyScriptRegex = Regex(
        """\bconfirm\s+zone=(LEFT|CENTER|RIGHT|UP_RETRY)\s+elapsedMs=(\d+)\s+centerArmed=(true|false)\b""",
        RegexOption.IGNORE_CASE,
    )

    private fun state(
        zone: GazeZone,
        progress: Float = 0f,
        confirmed: GazeZone? = null,
        centerArmed: Boolean = true,
    ) = GazeUiState(
        activeZone = zone,
        dwellProgress = progress,
        confirmedZone = confirmed,
        doubleBlinkDetected = false,
        centerArmed = centerArmed,
    )

    @Test
    fun confirmationLinesMatchAccuracyScriptRegexForEveryZoneAndArmedValue() {
        val emitted = mutableListOf<Pair<String, String>>()
        val logger = GazeTelemetryLogger { tag, message -> emitted += tag to message }
        val zones = listOf(GazeZone.LEFT, GazeZone.CENTER, GazeZone.RIGHT, GazeZone.UP_RETRY)

        for (zone in zones) {
            for (centerArmed in listOf(true, false)) {
                assertNull(logger.observe(state(zone, progress = 0.2f), 1_000L))
                val line = logger.observe(
                    state(zone, progress = 1f, confirmed = zone, centerArmed = centerArmed),
                    1_275L,
                )
                assertEquals("LAZARUS_GAZE confirm zone=${zone.name} elapsedMs=275 centerArmed=$centerArmed", line)
                val match = accuracyScriptRegex.find(line!!)
                assertTrue("Line does not match gaze_accuracy_test.py regex: $line", match != null)
                assertEquals(zone.name, match!!.groupValues[1].uppercase())
                assertEquals("275", match.groupValues[2])
                assertEquals(centerArmed.toString(), match.groupValues[3].lowercase())
            }
        }
        assertEquals(8, emitted.size)
        assertTrue(emitted.all { (tag, _) -> tag == GazeTelemetryLogger.TAG })
    }

    @Test
    fun nonConfirmFramesEmitNothingAndResetStartsElapsedTimingOver() {
        val emitted = mutableListOf<String>()
        val logger = GazeTelemetryLogger { _, message -> emitted += message }
        assertNull(logger.observe(state(GazeZone.LEFT), 100L))
        assertNull(logger.observe(state(GazeZone.LEFT, progress = 0.5f), 200L))
        assertNull(logger.observe(state(GazeZone.LEFT, progress = 0.8f), 400L))
        assertTrue(emitted.isEmpty())

        logger.reset()
        assertNull(logger.observe(state(GazeZone.RIGHT, progress = 0.5f), 5_000L))
        val confirmation = logger.observe(
            state(GazeZone.RIGHT, progress = 1f, confirmed = GazeZone.RIGHT),
            5_120L,
        )
        assertEquals("LAZARUS_GAZE confirm zone=RIGHT elapsedMs=120 centerArmed=true", confirmation)
        assertEquals(listOf(confirmation), emitted)
    }
}
