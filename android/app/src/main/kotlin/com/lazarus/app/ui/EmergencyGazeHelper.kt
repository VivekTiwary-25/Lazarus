package com.lazarus.app.ui

import com.lazarus.app.data.EmergencyPhrase
import com.lazarus.contracts.GazeZone

/**
 * Three-slot emergency menu. Pass only GazeSelector's one-tick confirmedZone events:
 * the selector owns dwell timing and the Centre Re-Arm Rule, not this pager.
 * A confirmed left/centre/right event returns a phrase immediately; up only pages.
 */
class EmergencyGazePager(phrases: List<EmergencyPhrase>) {
    private val pages: List<List<EmergencyPhrase>>

    var currentPage: Int = 0
        private set

    val totalPages: Int get() = pages.size

    init {
        val byId = phrases.associateBy { it.id }
        require(phrases.size == 8 && byId.keys == setOf("P01", "P02", "P03", "P04", "P05", "P06", "P07", "P08")) {
            "Emergency gaze menu requires exactly one of each phrase P01 through P08"
        }
        // Resolve by stable ID, never by input ordering or translated display text.
        pages = listOf(
            listOf(byId.getValue("P01"), byId.getValue("P02"), byId.getValue("P03")),
            listOf(byId.getValue("P04"), byId.getValue("P05"), byId.getValue("P06")),
            listOf(byId.getValue("P07"), byId.getValue("P08"), byId.getValue("P03")),
        )
    }

    fun visibleSlotPhrases(): List<EmergencyPhrase> = pages[currentPage]

    fun nextPage() {
        currentPage = (currentPage + 1) % totalPages
    }

    fun prevPage() {
        currentPage = (currentPage + totalPages - 1) % totalPages
    }

    fun handleConfirmedZone(zone: GazeZone): EmergencyPhrase? = when (zone) {
        GazeZone.LEFT -> pages[currentPage][0]
        GazeZone.CENTER -> pages[currentPage][1]
        GazeZone.RIGHT -> pages[currentPage][2]
        GazeZone.UP_RETRY -> {
            nextPage()
            null
        }
        GazeZone.DOWN_SPEAK, GazeZone.NONE -> null
    }
}
