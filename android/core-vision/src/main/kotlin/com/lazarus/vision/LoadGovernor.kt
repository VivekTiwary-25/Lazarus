package com.lazarus.vision

/**
 * Adaptive frame-gap governor adapted from CPR-Coach (LoadGovernor.kt).
 * Starts at ~30 fps (30 ms gap) and steps down only under high latency or thermal stress.
 */
class LoadGovernor(startStep: Int = 0) {
    var step: Int = startStep.coerceIn(0, GAPS_MS.lastIndex)
        private set
    val gapMs: Long get() = GAPS_MS[step]

    private val times = ArrayDeque<Long>()
    private val latencies = ArrayDeque<Long>()
    private var lastChangeMs = NEVER
    private var lastUpdateMs = 0L

    fun update(
        nowMs: Long,
        latencyMs: Long?,
        thermalStatus: Int,
        batteryTempC: Float = Float.NaN,
    ): Long {
        if (nowMs <= 0L || nowMs < lastUpdateMs) return gapMs
        lastUpdateMs = nowMs
        if (latencyMs != null && latencyMs >= 0) {
            times.addLast(nowMs)
            latencies.addLast(latencyMs)
        }
        while (times.isNotEmpty() && (nowMs - times.first() > WINDOW_MS || times.size > MAX_SAMPLES)) {
            times.removeFirst()
            latencies.removeFirst()
        }
        if (lastChangeMs == NEVER) lastChangeMs = nowMs
        val median = median()
        val enough = latencies.size >= MIN_SAMPLES
        val sinceChange = nowMs - lastChangeMs
        val thermalLimited = batteryTempC.isFinite() &&
            (batteryTempC >= HOT_BATTERY_TEMP_C || thermalStatus >= THERMAL_CRITICAL)
        var target = step
        if (thermalLimited) {
            target = maxOf(step, if (thermalStatus >= THERMAL_SEVERE) GAPS_MS.lastIndex else 1)
        }
        if (enough && median > HIGH_LATENCY_MS && sinceChange >= DOWN_HOLD_MS) {
            target = maxOf(target, step + 1)
        }
        if (target > step) {
            move(target.coerceAtMost(GAPS_MS.lastIndex), nowMs)
        } else if (!thermalLimited && enough && median < LOW_LATENCY_MS &&
            sinceChange >= UP_HOLD_MS && step > 0
        ) {
            move(step - 1, nowMs)
        }
        return gapMs
    }

    private fun move(newStep: Int, nowMs: Long) {
        if (newStep == step) return
        step = newStep
        lastChangeMs = nowMs
        times.clear()
        latencies.clear()
    }

    private fun median(): Long =
        if (latencies.isEmpty()) 0L else latencies.sorted()[latencies.size / 2]

    companion object {
        private const val NEVER = Long.MIN_VALUE
        val GAPS_MS = longArrayOf(30L, 45L, 65L)
        const val HOT_BATTERY_TEMP_C = 41f
        const val THERMAL_SEVERE = 3
        const val THERMAL_CRITICAL = 4
        const val HIGH_LATENCY_MS = 120L
        const val LOW_LATENCY_MS = 65L
        const val WINDOW_MS = 4_000L
        const val MAX_SAMPLES = 60
        const val MIN_SAMPLES = 8
        const val DOWN_HOLD_MS = 4_000L
        const val UP_HOLD_MS = 30_000L
    }
}
