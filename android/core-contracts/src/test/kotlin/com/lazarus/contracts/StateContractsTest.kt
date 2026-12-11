package com.lazarus.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StateContractsTest {
    @Test
    fun lipVadAndGazeConfirmationAreMutuallyExclusive() {
        for (state in LazarusFsmState.entries) {
            assertFalse(
                "State $state must never enable both lip V-VAD and gaze confirmation",
                state.isLipVadEnabled && state.isGazeConfirmationEnabled
            )
        }
        assertTrue(LazarusFsmState.LISTENING_LIPS.isLipVadEnabled)
        assertTrue(LazarusFsmState.GAZE_CONFIRMING.isGazeConfirmationEnabled)
        assertEquals(SupportedLocale.EN_IN, LazarusUiState().locale)
    }
}
