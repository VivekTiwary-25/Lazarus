package com.lazarus.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrimaryFaceLockTest {

    private fun box(index: Int, cx: Float, cy: Float, w: Float, h: Float) =
        PrimaryFaceLock.FaceCandidate(
            index = index,
            minX = cx - w * 0.5f,
            minY = cy - h * 0.5f,
            maxX = cx + w * 0.5f,
            maxY = cy + h * 0.5f,
        )

    @Test
    fun ignoresSmallBackgroundFacesAndInvalidBoxes() {
        val lock = PrimaryFaceLock()
        val distant = box(0, cx = 0.50f, cy = 0.45f, w = 0.08f, h = 0.09f)
        val nanBox = PrimaryFaceLock.FaceCandidate(1, Float.NaN, 0.2f, 0.6f, 0.6f)
        val inverted = PrimaryFaceLock.FaceCandidate(2, 0.7f, 0.2f, 0.4f, 0.6f)

        assertNull(lock.select(listOf(distant, nanBox, inverted)))
        assertFalse(lock.isLocked)
    }

    @Test
    fun initialLockPrefersLargestMostCentralForegroundUser() {
        val lock = PrimaryFaceLock()
        val distantBystander = box(0, cx = 0.48f, cy = 0.42f, w = 0.09f, h = 0.11f)
        val sideBystander = box(1, cx = 0.85f, cy = 0.45f, w = 0.22f, h = 0.28f)
        val centerUser = box(2, cx = 0.50f, cy = 0.50f, w = 0.26f, h = 0.34f)

        val sel = lock.select(listOf(distantBystander, sideBystander, centerUser))
        assertNotNull(sel)
        assertEquals(2, sel!!.index)
        assertFalse(sel.faceSwitched)
        assertTrue(lock.isLocked)
    }

    @Test
    fun lockedUserNeverHijackedWhenBystanderWalksInOrIndicesReorder() {
        val lock = PrimaryFaceLock()
        val user0 = box(0, cx = 0.50f, cy = 0.50f, w = 0.26f, h = 0.34f)
        val initial = lock.select(listOf(user0))
        assertEquals(0, initial?.index)

        // Larger bystander enters at index 0 while MediaPipe shifts the locked user to index 1.
        val largeBystander = box(0, cx = 0.80f, cy = 0.48f, w = 0.34f, h = 0.44f)
        val userMovedSlightly = box(1, cx = 0.52f, cy = 0.51f, w = 0.26f, h = 0.35f)
        val tracked = lock.select(listOf(largeBystander, userMovedSlightly))

        assertNotNull(tracked)
        assertEquals(1, tracked!!.index)
        assertFalse("Tracking the same face across reordered indices must not flag faceSwitched", tracked.faceSwitched)
    }

    @Test
    fun briefOcclusionDoesNotJumpToBystanderAndReacquiresSameUser() {
        val lock = PrimaryFaceLock(unlockAfterMissedFrames = 5)
        val user = box(0, cx = 0.50f, cy = 0.50f, w = 0.26f, h = 0.34f)
        val bystander = box(0, cx = 0.82f, cy = 0.48f, w = 0.24f, h = 0.30f)
        assertEquals(0, lock.select(listOf(user))?.index)

        // User briefly occluded for 4 frames while bystander remains visible on the side.
        repeat(4) { step ->
            assertNull("Frame $step must not hijack onto side bystander", lock.select(listOf(bystander)))
            assertEquals(step + 1, lock.currentMissedFrames)
        }

        // User reappears on frame 5 -> re-matches smoothly without face switch.
        val resumed = lock.select(listOf(bystander, box(1, cx = 0.51f, cy = 0.49f, w = 0.26f, h = 0.34f)))
        assertNotNull(resumed)
        assertEquals(1, resumed!!.index)
        assertFalse(resumed.faceSwitched)
        assertEquals(0, lock.currentMissedFrames)
    }

    @Test
    fun sustainedAbsenceUnlocksAndFlagsFaceSwitchedForNewUser() {
        val lock = PrimaryFaceLock(unlockAfterMissedFrames = 5)
        val userA = box(0, cx = 0.48f, cy = 0.50f, w = 0.26f, h = 0.34f)
        val userB = box(0, cx = 0.80f, cy = 0.48f, w = 0.26f, h = 0.34f)
        assertEquals(0, lock.select(listOf(userA))?.index)

        repeat(4) {
            assertNull(lock.select(listOf(userB)))
        }
        // 5th consecutive missed frame unlocks userA and acquires userB with faceSwitched=true.
        val switched = lock.select(listOf(userB))
        assertNotNull(switched)
        assertEquals(0, switched!!.index)
        assertTrue(switched.faceSwitched)

        // Subsequent frames on userB are steady (faceSwitched=false).
        val steady = lock.select(listOf(userB))
        assertNotNull(steady)
        assertFalse(steady!!.faceSwitched)
    }
}
