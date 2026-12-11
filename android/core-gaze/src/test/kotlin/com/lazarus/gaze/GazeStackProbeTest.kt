package com.lazarus.gaze

import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class GazeStackProbeTest {
    @Test
    fun stubSelectorReturnsNeutralState() {
        val selector = StubGazeSelector()
        val state = selector.processFrame(
            frame = GazeRawFrame(0L, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            selectionActive = false
        )
        assertEquals(GazeZone.NONE, state.activeZone)
        assertEquals(750L, selector.currentProfile().dwellDurationMs)
    }
}
