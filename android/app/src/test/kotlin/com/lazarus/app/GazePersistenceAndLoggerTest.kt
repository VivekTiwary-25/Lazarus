package com.lazarus.app

import com.lazarus.app.data.CalibrationProfileStore
import com.lazarus.app.data.GazeTelemetryLogger
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GazePersistenceAndLoggerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val profile = GazeCalibrationProfile(
        centerBaseline = 0.5f,
        leftThreshold = 0.3f,
        rightThreshold = 0.7f,
        upThreshold = 0.55f,
        dwellDurationMs = 800L,
        centerSettleGraceMs = 1000L,
    )

    // ---- CalibrationProfileStore ----

    @Test
    fun saveLoadClearRoundTrip() {
        val dir = tempFolder.newFolder("profiles")
        val store = CalibrationProfileStore(dir)
        assertNull(store.load("alice"))

        store.save("alice", profile)
        assertTrue(File(dir, "calibration_alice.json").isFile)
        assertEquals(profile, store.load("alice"))
        assertEquals(emptyList<String>(), dir.listFiles()!!.filter { it.name.endsWith(".tmp") }.map { it.name })

        val updated = profile.copy(dwellDurationMs = 600L)
        store.save("alice", updated)
        assertEquals(updated, store.load("alice"))

        assertTrue(store.clear("alice"))
        assertNull(store.load("alice"))
        assertFalse(store.clear("alice"))
    }

    @Test
    fun defaultsRoundTrip() {
        val store = CalibrationProfileStore(tempFolder.newFolder("defaults"))
        val p = GazeCalibrationProfile(centerBaseline = 0.5f, leftThreshold = 0.3f, rightThreshold = 0.7f)
        store.save("u", p)
        assertEquals(p, store.load("u"))
    }

    @Test
    fun corruptFileReturnsNull() {
        val dir = tempFolder.newFolder("corrupt")
        val store = CalibrationProfileStore(dir)
        File(dir, "calibration_bob.json").writeText("{ not json !!")
        assertNull(store.load("bob"))
        File(dir, "calibration_bob.json").writeText("")
        assertNull(store.load("bob"))
        File(dir, "calibration_bob.json").writeText("""{"centerBaseline":0.5}""")
        assertNull(store.load("bob"))
    }

    @Test
    fun invalidThresholdOrderOrValuesReturnNull() {
        val dir = tempFolder.newFolder("invalid")
        val store = CalibrationProfileStore(dir)
        fun write(json: String) = File(dir, "calibration_carol.json").writeText(json)
        fun json(c: String, l: String, r: String, dwell: Long = 750, grace: Long = 900) =
            """{"centerBaseline":$c,"leftThreshold":$l,"rightThreshold":$r,"upThreshold":0.52,""" +
                """"dwellDurationMs":$dwell,"centerSettleGraceMs":$grace}"""

        write(json("0.5", "0.3", "0.7"))
        assertNotNull(store.load("carol"))
        write(json("0.5", "0.7", "0.3"))
        assertNull(store.load("carol"))
        write(json("0.5", "0.5", "0.7"))
        assertNull(store.load("carol"))
        write(json("0.5", "0.3", "0.5"))
        assertNull(store.load("carol"))
        write(json("0.5", "0.3", "0.7", dwell = 0))
        assertNull(store.load("carol"))
        write(json("0.5", "0.3", "0.7", grace = -1))
        assertNull(store.load("carol"))
        write(json("NaN", "0.3", "0.7"))
        assertNull(store.load("carol"))
        write(json("0.5", "-Infinity", "0.7"))
        assertNull(store.load("carol"))
    }

    @Test
    fun saveRejectsInvalidProfile() {
        val dir = tempFolder.newFolder("rejects")
        val store = CalibrationProfileStore(dir)
        val bad = profile.copy(leftThreshold = 0.9f)
        try {
            store.save("dave", bad)
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        assertNull(store.load("dave"))
        assertEquals(0, dir.listFiles()!!.size)
    }

    @Test
    fun pathTraversalUserIdIsSanitized() {
        val root = tempFolder.newFolder("root")
        val dir = File(root, "profiles").apply { mkdirs() }
        val store = CalibrationProfileStore(dir)

        store.save("../../evil", profile)
        assertEquals(setOf("calibration_evil.json"), dir.listFiles()!!.map { it.name }.toSet())
        assertEquals(listOf("profiles"), root.listFiles()!!.map { it.name })
        assertEquals(profile, store.load("../../evil"))

        // Identical after sanitization -> same file; no escape via separators.
        assertEquals(profile, store.load("..\\..\\evil"))
        assertEquals("evil", CalibrationProfileStore.sanitizeUserId("../../evil"))

        // Nothing safe left -> nothing saved/loaded, no crash on load/clear.
        assertNull(store.load("../.."))
        assertFalse(store.clear("///"))
        try {
            store.save("../..", profile)
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }

    // ---- GazeTelemetryLogger ----

    // Mirrors GAZE_RE in android/scripts/metrics_report_harness.py and gaze_accuracy_test.py.
    private val gazeRe = Regex(
        """\bconfirm\s+zone=(LEFT|CENTER|RIGHT|UP_RETRY)\s+elapsedMs=(\d+)\s+centerArmed=(true|false)\b""",
        RegexOption.IGNORE_CASE,
    )

    private fun state(
        zone: GazeZone,
        progress: Float = 0f,
        confirmed: GazeZone? = null,
        armed: Boolean = true,
    ) = GazeUiState(
        activeZone = zone,
        dwellProgress = progress,
        confirmedZone = confirmed,
        doubleBlinkDetected = false,
        centerArmed = armed,
    )

    private class Capture {
        val events = mutableListOf<Pair<String, String>>()
        val sink: (String, String) -> Unit = { t, m -> events += t to m }
    }

    @Test
    fun confirmLatencyMeasuredFromDwellOnsetAndMatchesHarnessRegex() {
        val cap = Capture()
        val logger = GazeTelemetryLogger(cap.sink)

        assertNull(logger.observe(state(GazeZone.LEFT), 1_000L))            // zone entered, no dwell yet
        assertNull(logger.observe(state(GazeZone.LEFT, 0.1f), 1_100L))      // dwell onset
        assertNull(logger.observe(state(GazeZone.LEFT, 0.6f), 1_500L))
        val line = logger.observe(state(GazeZone.LEFT, 1f, confirmed = GazeZone.LEFT), 1_850L)

        assertEquals("LAZARUS_GAZE confirm zone=LEFT elapsedMs=750 centerArmed=true", line)
        assertEquals(listOf("LAZARUS_GAZE" to line!!), cap.events)
        val m = gazeRe.find(line)!!
        assertEquals("LEFT", m.groupValues[1])
        assertEquals("750", m.groupValues[2])
        assertEquals("true", m.groupValues[3])
    }

    @Test
    fun fallsBackToZoneEntryWhenNoDwellProgressSeen() {
        val logger = GazeTelemetryLogger(Capture().sink)
        logger.observe(state(GazeZone.RIGHT), 2_000L)
        val line = logger.observe(state(GazeZone.RIGHT, confirmed = GazeZone.RIGHT), 2_700L)
        assertEquals("LAZARUS_GAZE confirm zone=RIGHT elapsedMs=700 centerArmed=true", line)
    }

    @Test
    fun reportsCenterArmedFlagAndAllZonesMatchRegex() {
        val cap = Capture()
        val logger = GazeTelemetryLogger(cap.sink)
        var t = 0L
        for (zone in listOf(GazeZone.LEFT, GazeZone.CENTER, GazeZone.RIGHT, GazeZone.UP_RETRY)) {
            logger.observe(state(zone, 0.2f, armed = zone != GazeZone.CENTER), t)
            val line = logger.observe(
                state(zone, 1f, confirmed = zone, armed = zone != GazeZone.CENTER), t + 400L,
            )!!
            assertTrue(line, gazeRe.containsMatchIn(line))
            assertTrue(line.endsWith("centerArmed=${zone != GazeZone.CENTER}"))
            t += 5_000L
        }
        assertEquals(4, cap.events.size)
        assertTrue(cap.events.all { it.first == "LAZARUS_GAZE" })
    }

    @Test
    fun emitsNothingOnNonConfirmFrames() {
        val cap = Capture()
        val logger = GazeTelemetryLogger(cap.sink)
        assertNull(logger.observe(state(GazeZone.NONE), 0L))
        assertNull(logger.observe(state(GazeZone.CENTER, 0.3f), 100L))
        assertNull(logger.observe(state(GazeZone.CENTER, 0.9f), 500L))
        assertTrue(cap.events.isEmpty())
    }

    @Test
    fun zoneSwitchRestartsOnsetAndConfirmResetsTracking() {
        val cap = Capture()
        val logger = GazeTelemetryLogger(cap.sink)
        logger.observe(state(GazeZone.LEFT, 0.5f), 0L)
        logger.observe(state(GazeZone.RIGHT, 0.2f), 600L)                   // switched: onset restarts
        val first = logger.observe(state(GazeZone.RIGHT, 1f, confirmed = GazeZone.RIGHT), 1_000L)
        assertEquals("LAZARUS_GAZE confirm zone=RIGHT elapsedMs=400 centerArmed=true", first)

        // Next dwell must not reuse the previous onset.
        logger.observe(state(GazeZone.LEFT, 0.2f), 5_000L)
        val second = logger.observe(state(GazeZone.LEFT, 1f, confirmed = GazeZone.LEFT), 5_750L)
        assertEquals("LAZARUS_GAZE confirm zone=LEFT elapsedMs=750 centerArmed=true", second)
        assertEquals(2, cap.events.size)
    }

    @Test
    fun dwellDropResetsOnsetAndNoneClearsTracking() {
        val logger = GazeTelemetryLogger(Capture().sink)
        logger.observe(state(GazeZone.LEFT, 0.4f), 0L)
        logger.observe(state(GazeZone.LEFT, 0f), 300L)                      // dwell dropped
        logger.observe(state(GazeZone.LEFT, 0.1f), 1_000L)                  // new dwell onset
        val line = logger.observe(state(GazeZone.LEFT, 1f, confirmed = GazeZone.LEFT), 1_800L)
        assertEquals("LAZARUS_GAZE confirm zone=LEFT elapsedMs=800 centerArmed=true", line)

        logger.observe(state(GazeZone.LEFT, 0.4f), 10_000L)
        logger.observe(state(GazeZone.NONE), 10_100L)
        val after = logger.observe(state(GazeZone.LEFT, 1f, confirmed = GazeZone.LEFT), 10_500L)
        assertEquals("LAZARUS_GAZE confirm zone=LEFT elapsedMs=0 centerArmed=true", after)
    }

    @Test
    fun resetClearsOnsetAndElapsedIsNeverNegative() {
        val logger = GazeTelemetryLogger(Capture().sink)
        logger.observe(state(GazeZone.CENTER, 0.5f), 100L)
        logger.reset()
        val afterReset = logger.observe(state(GazeZone.CENTER, 1f, confirmed = GazeZone.CENTER), 900L)
        assertEquals("LAZARUS_GAZE confirm zone=CENTER elapsedMs=0 centerArmed=true", afterReset)

        logger.observe(state(GazeZone.LEFT, 0.5f), 5_000L)
        val backwards = logger.observe(state(GazeZone.LEFT, 1f, confirmed = GazeZone.LEFT), 4_000L)
        assertEquals("LAZARUS_GAZE confirm zone=LEFT elapsedMs=0 centerArmed=true", backwards)
    }

    @Test
    fun defaultSinkDoesNotCrashOnHostJvm() {
        val logger = GazeTelemetryLogger()
        logger.observe(state(GazeZone.LEFT, 0.2f), 0L)
        assertNotNull(logger.observe(state(GazeZone.LEFT, 1f, confirmed = GazeZone.LEFT), 750L))
    }

    @Test
    fun diagnosticAndCalibrationLogsThrottleAndNeverMatchConfirmRegex() {
        val confirmCap = Capture()
        val diagCap = Capture()
        val logger = GazeTelemetryLogger(
            sink = confirmCap.sink,
            diagSink = diagCap.sink,
            diagIntervalMs = 500L,
        )
        val raw0 = com.lazarus.contracts.GazeRawFrame(1_000L, 0.12f, 0.05f, 0.25f, 0.11f, 0.02f, 0.03f, -2.5f)
        val raw1 = raw0.copy(timestampMs = 1_200L)
        val raw2 = raw0.copy(timestampMs = 1_500L)

        val d0 = logger.observeDiagnostic("EMERGENCY", raw0, 0.19f, state(GazeZone.RIGHT, 0.4f), profile)
        assertNotNull(d0)
        assertNull(logger.observeDiagnostic("EMERGENCY", raw1, 0.19f, state(GazeZone.RIGHT, 0.6f), profile))
        val d2 = logger.observeDiagnostic("EMERGENCY", raw2, 0.19f, state(GazeZone.RIGHT, 0.8f), profile)
        assertNotNull(d2)

        val calibLine = logger.logCalibration(
            com.lazarus.gaze.GazeSelectorImpl.CalibrationDiagnostics(
                valid = true,
                centerSamples = 35,
                leftSamples = 34,
                rightSamples = 36,
                centerMed = -0.04f,
                leftMed = -0.17f,
                rightMed = 0.09f,
                centerUpMed = 0.08f,
                profile = profile,
            ),
        )
        assertTrue(confirmCap.events.isEmpty())
        assertEquals(3, diagCap.events.size)
        assertTrue(diagCap.events.all { it.first == GazeTelemetryLogger.DIAG_TAG })
        for (line in listOf(d0!!, d2!!, calibLine)) {
            assertFalse("diag/calib must never match confirm regex: $line", gazeRe.containsMatchIn(line))
        }
    }
}
