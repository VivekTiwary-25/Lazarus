package com.lazarus.vsr

import com.lazarus.contracts.VsrEngineMode
import kotlin.math.exp

data class OovThresholds(
    val minFrames: Int = 8,
    val minMotionEnergy: Float = 0.125f,
    val tauSimEngineB: Float = 0.993f,
    val tauSimEngineA: Float = 0.821f,
    val tauSimHybrid: Float = 0.855f,
    val tauMinMargin: Float = 0.0005f,
    val tauTop3SoftmaxMass: Float = 0.08f,
    val softmaxTemperature: Float = 0.12f,
    val tauMinMarginEngineB: Float = 0.0002f,
    val tauTop3SoftmaxMassEngineB: Float = 0.075f,
) {
    init {
        require(minFrames >= 0)
        require(minMotionEnergy.isFinite() && minMotionEnergy >= 0f)
        require(listOf(tauSimEngineB, tauSimEngineA, tauSimHybrid).all { it.isFinite() && it in -1f..1f })
        require(tauMinMargin.isFinite() && tauMinMargin >= 0f)
        require(tauTop3SoftmaxMass.isFinite() && tauTop3SoftmaxMass in 0f..1f)
        require(tauMinMarginEngineB.isFinite() && tauMinMarginEngineB >= 0f)
        require(tauTop3SoftmaxMassEngineB.isFinite() && tauTop3SoftmaxMassEngineB in 0f..1f)
        require(softmaxTemperature.isFinite() && softmaxTemperature > 0f)
    }
}

class OovRejectionGate(@Volatile var thresholds: OovThresholds = OovThresholds()) {
    fun evaluate(
        frameCount: Int,
        peakMotionEnergy: Float,
        mode: VsrEngineMode,
        sortedVisualSims: List<Float>,
    ): String? {
        val config = thresholds
        if (sortedVisualSims.isEmpty()) return "NO_ENROLLED_WORDS"
        if (frameCount < config.minFrames) return "TOO_SHORT"
        if (!peakMotionEnergy.isFinite() || peakMotionEnergy < config.minMotionEnergy) return "LOW_MOTION"
        val minimumSimilarity = when (mode) {
            VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY -> config.tauSimEngineB
            VsrEngineMode.PRETRAINED_ONLY -> config.tauSimEngineA
            VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY -> config.tauSimHybrid
        }
        if (sortedVisualSims.any { !it.isFinite() } || sortedVisualSims[0] < minimumSimilarity) {
            return "LOW_SIMILARITY"
        }
        if (sortedVisualSims.size < 3) return null
        val top = sortedVisualSims[0]
        val engineBOnly = mode == VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY
        val minMargin = if (engineBOnly) minOf(config.tauMinMargin, config.tauMinMarginEngineB) else config.tauMinMargin
        if (top - sortedVisualSims[1] < minMargin) return "FLAT_MARGIN"
        var totalMass = 0.0
        var top3Mass = 0.0
        for (i in sortedVisualSims.indices) {
            val mass = exp((sortedVisualSims[i].toDouble() - top) / config.softmaxTemperature)
            totalMass += mass
            if (i < 3) top3Mass += mass
        }
        val minMass = if (engineBOnly) minOf(config.tauTop3SoftmaxMass, config.tauTop3SoftmaxMassEngineB) else config.tauTop3SoftmaxMass
        return if (top3Mass / totalMass < minMass) "FLAT_MARGIN" else null
    }
}
