package com.lazarus.vision

import kotlin.math.PI
import kotlin.math.abs

/**
 * 1 Euro filter adapted from CPR-Coach (OneEuroFilter.kt):
 * steady when a landmark barely moves, responsive when it moves fast.
 * Not thread safe.
 */
class OneEuroFilter(
    private val minCutoffHz: Double = 1.8,
    private val beta: Double = 0.04,
    private val derivativeCutoffHz: Double = 1.0,
) {
    private var lastMs: Long? = null
    private var lastValue = 0.0
    private var lastDerivative = 0.0

    fun filter(timeMs: Long, value: Double): Double {
        val previous = lastMs
        if (!value.isFinite()) return lastValue
        if (previous == null) {
            lastMs = timeMs
            lastValue = value
            return value
        }
        if (timeMs <= previous) return lastValue
        val dt = (timeMs.toDouble() - previous.toDouble()) / 1000.0
        if (dt <= 0.0) return lastValue
        if (dt > 60.0) {
            lastMs = timeMs
            lastValue = value
            lastDerivative = 0.0
            return value
        }
        val derivative = (value - lastValue) / dt
        val nextDerivative = lastDerivative + alpha(derivativeCutoffHz, dt) * (derivative - lastDerivative)
        val cutoff = minCutoffHz + beta * abs(nextDerivative)
        val nextValue = lastValue + alpha(cutoff, dt) * (value - lastValue)
        if (!nextDerivative.isFinite() || !nextValue.isFinite()) return lastValue
        lastDerivative = nextDerivative
        lastValue = nextValue
        lastMs = timeMs
        return lastValue
    }

    fun reset() {
        lastMs = null
        lastValue = 0.0
        lastDerivative = 0.0
    }

    private fun alpha(cutoffHz: Double, dt: Double): Double {
        val tau = 1.0 / (2.0 * PI * cutoffHz)
        return 1.0 / (1.0 + tau / dt)
    }
}
