package com.lazarus.gaze

import com.lazarus.contracts.GazeRawFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EyesClosedUndoDetectorTest {

    private fun frame(
        ts: Long,
        blinkLeft: Float = 0.05f,
        blinkRight: Float = 0.05f,
        lookDown: Float = 0f,
    ) = GazeRawFrame(
        timestampMs = ts,
        irisHorizontalRatio = 0f,
        lookLeftBlendshape = 0f,
        lookRightBlendshape = 0f,
        lookUpBlendshape = 0f,
        headYawDeg = 0f,
        blinkLeft = blinkLeft,
        blinkRight = blinkRight,
        lookDownBlendshape = lookDown,
    )

    @Test
    fun normalAndRepeatedBlinksNeverTrigger() {
        val detector = EyesClosedUndoDetector()
        var ts = 1_000L
        var triggers = 0

        // Prime open eyes
        repeat(5) {
            ts += 33L
            if (detector.update(frame(ts), enabled = true).triggered) triggers++
        }

        // Run 10 blinks across typical and slow blink durations (165 ms, 330 ms, 560 ms).
        val blinkDurationsFrames = listOf(5, 10, 17, 6, 12, 15, 5, 8, 17, 10)
        for (closedFrames in blinkDurationsFrames) {
            repeat(closedFrames) {
                ts += 33L
                val st = detector.update(frame(ts, blinkLeft = 0.90f, blinkRight = 0.90f), enabled = true)
                if (st.triggered) triggers++
            }
            repeat(8) {
                ts += 33L
                val st = detector.update(frame(ts, blinkLeft = 0.05f, blinkRight = 0.05f), enabled = true)
                if (st.triggered) triggers++
            }
        }
        assertEquals("Normal blinks must never trigger eyes-closed undo", 0, triggers)
    }

    @Test
    fun singleEyeWinkAndLookingDownNeverTrigger() {
        val detector = EyesClosedUndoDetector()
        var ts = 1_000L
        var triggers = 0

        // Open eyes first
        repeat(3) {
            ts += 33L
            detector.update(frame(ts), enabled = true)
        }
        // 3.0 s single-eye wink
        repeat(95) {
            ts += 33L
            if (detector.update(frame(ts, blinkLeft = 0.92f, blinkRight = 0.08f), enabled = true).triggered) {
                triggers++
            }
        }
        // 3.0 s looking down (eyelids slightly lower, below closed threshold)
        repeat(95) {
            ts += 33L
            if (detector.update(frame(ts, blinkLeft = 0.35f, blinkRight = 0.35f, lookDown = 0.75f), enabled = true).triggered) {
                triggers++
            }
        }
        assertEquals(0, triggers)
    }

    @Test
    fun twoSecondBothEyesClosedTriggersOnceAndNotEarly() {
        val detector = EyesClosedUndoDetector()
        var ts = 1_000L

        // Open baseline
        repeat(3) {
            ts += 33L
            assertFalse(detector.update(frame(ts), enabled = true).triggered)
        }

        val closedStartTs = ts + 33L
        var triggerAtMs = -1L
        var triggers = 0

        // Feed 2.3 s of closed eyes at 30 fps (33 ms steps)
        repeat(70) {
            ts += 33L
            val st = detector.update(frame(ts, blinkLeft = 0.85f, blinkRight = 0.85f), enabled = true)
            if (st.triggered) {
                triggers++
                triggerAtMs = ts - closedStartTs
            }
        }

        assertEquals(1, triggers)
        assertTrue(
            "Expected trigger near 2000 ms (got $triggerAtMs ms)",
            triggerAtMs in 1_950L..2_100L,
        )
    }

    @Test
    fun holdingSixSecondsTriggersOnlyOnceUntilEyesReopen() {
        val detector = EyesClosedUndoDetector()
        var ts = 1_000L

        // Open baseline
        repeat(3) {
            ts += 33L
            detector.update(frame(ts), enabled = true)
        }

        // Hold both eyes closed continuously for 6.0 s (182 frames * 33 ms)
        var firstHoldTriggers = 0
        repeat(182) {
            ts += 33L
            if (detector.update(frame(ts, blinkLeft = 0.88f, blinkRight = 0.86f), enabled = true).triggered) {
                firstHoldTriggers++
            }
        }
        assertEquals("Holding 6 s must still trigger only once", 1, firstHoldTriggers)

        // Slight flutter above openThreshold (0.42) must NOT re-arm
        repeat(6) {
            ts += 33L
            assertFalse(detector.update(frame(ts, blinkLeft = 0.42f, blinkRight = 0.42f), enabled = true).triggered)
        }
        repeat(80) {
            ts += 33L
            assertFalse(detector.update(frame(ts, blinkLeft = 0.88f, blinkRight = 0.88f), enabled = true).triggered)
        }

        // Reopen both eyes below openThreshold -> re-arms for a fresh 2.0 s closure
        repeat(3) {
            ts += 33L
            val st = detector.update(frame(ts, blinkLeft = 0.10f, blinkRight = 0.10f), enabled = true)
            assertFalse(st.triggered)
            assertTrue(st.armed)
        }

        var secondHoldTriggers = 0
        repeat(70) {
            ts += 33L
            if (detector.update(frame(ts, blinkLeft = 0.85f, blinkRight = 0.85f), enabled = true).triggered) {
                secondHoldTriggers++
            }
        }
        assertEquals("Second closure after reopening must trigger once", 1, secondHoldTriggers)
    }

    @Test
    fun disabledOrAlreadyClosedOnEnableNeverTriggers() {
        val detector = EyesClosedUndoDetector()
        var ts = 1_000L

        // Disabled for 3.0 s with eyes closed -> never triggers
        repeat(95) {
            ts += 33L
            assertFalse(detector.update(frame(ts, blinkLeft = 0.90f, blinkRight = 0.90f), enabled = false).triggered)
        }

        // Now enable while eyes are STILL closed -> must NOT trigger until eyes reopen
        repeat(95) {
            ts += 33L
            assertFalse(detector.update(frame(ts, blinkLeft = 0.90f, blinkRight = 0.90f), enabled = true).triggered)
        }

        // Open eyes, then close for 2.0 s -> triggers once
        repeat(3) {
            ts += 33L
            detector.update(frame(ts, blinkLeft = 0.05f, blinkRight = 0.05f), enabled = true)
        }
        var triggers = 0
        repeat(70) {
            ts += 33L
            if (detector.update(frame(ts, blinkLeft = 0.90f, blinkRight = 0.90f), enabled = true).triggered) {
                triggers++
            }
        }
        assertEquals(1, triggers)
    }

    @Test
    fun faceLossMidClosureRequiresEyesReopenBeforeArming() {
        val detector = EyesClosedUndoDetector()
        var ts = 1_000L

        repeat(3) {
            ts += 33L
            detector.update(frame(ts), enabled = true)
        }
        // Close for 1.0 s, then lose face
        repeat(30) {
            ts += 33L
            assertFalse(detector.update(frame(ts, blinkLeft = 0.85f, blinkRight = 0.85f), enabled = true).triggered)
        }
        detector.onFaceLost()

        // Face returns with eyes still shut -> must wait for open before counting
        repeat(90) {
            ts += 33L
            assertFalse(detector.update(frame(ts, blinkLeft = 0.85f, blinkRight = 0.85f), enabled = true).triggered)
        }
    }
}
