package com.lazarus.app

import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LazarusUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class AppSkeletonTest {
    @Test
    fun initialUiStateStartsInCalibrating() {
        val uiState = LazarusUiState()
        assertEquals(LazarusFsmState.CALIBRATING, uiState.fsmState)
    }
}
