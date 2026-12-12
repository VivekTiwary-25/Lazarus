package com.lazarus.vision

import com.lazarus.contracts.CapturedClip
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Visual Voice Activity Detection (V-VAD) with a circular pre-roll buffer, hysteresis burst
 * trigger, and peak-centred padding to align live clips with the 34-frame Recorder window.
 *
 * Also supports explicit manual capture ([startManualCapture] / [stopManualCapture])
 * for the Data Recorder screen and "Hold to Mouth" fallback button.
 */
class VisualVad(
    val startThreshold: Float = DEFAULT_START_THRESHOLD,
    val endThreshold: Float = DEFAULT_END_THRESHOLD,
    val preRollFrames: Int = DEFAULT_PRE_ROLL_FRAMES,
    val startTriggerFrames: Int = DEFAULT_START_TRIGGER_FRAMES,
    val endSilenceFrames: Int = DEFAULT_END_SILENCE_FRAMES,
    val minClipFrames: Int = DEFAULT_MIN_CLIP_FRAMES,
    val maxClipFrames: Int = DEFAULT_MAX_CLIP_FRAMES,
    val burstPeakThreshold: Float = DEFAULT_BURST_PEAK_THRESHOLD,
    val targetPadFrames: Int = DEFAULT_TARGET_PAD_FRAMES,
    val minClipPeakEnergy: Float = DEFAULT_MIN_CLIP_PEAK_ENERGY,
    val warmupFrames: Int = DEFAULT_WARMUP_FRAMES,
    val maxClipBrightnessJump: Float = DEFAULT_MAX_CLIP_BRIGHTNESS_JUMP,
    val faceLossGraceFrames: Int = DEFAULT_FACE_LOSS_GRACE_FRAMES,
) {
    private data class BufferedFrame(
        val timestampMs: Long,
        val crop96: ByteArray,
        val art128: FloatArray,
        val energy: Float,
    )

    sealed interface VadEvent {
        data object Idle : VadEvent
        data class SpeechStarted(val manual: Boolean) : VadEvent
        data class Capturing(val frameCount: Int, val energy: Float) : VadEvent
        data class ClipReady(val clip: CapturedClip) : VadEvent
        data class DiscardedTooShort(val frameCount: Int) : VadEvent
    }

    private val preRoll = ArrayDeque<BufferedFrame>(preRollFrames + 1)
    private val activeFrames = ArrayList<BufferedFrame>(maxClipFrames)
    private var consecutiveAbove = 0
    private var consecutiveActive = 0
    private var activeBurstPeak = 0f
    private var consecutiveBelow = 0
    private var consecutiveFaceLost = 0
    private var warmupRemaining = warmupFrames.coerceAtLeast(0)
    private var capturing = false
    private var manualMode = false

    val isCapturing: Boolean get() = capturing
    val currentFrameCount: Int get() = activeFrames.size

    fun reset() {
        preRoll.clear()
        activeFrames.clear()
        consecutiveAbove = 0
        consecutiveActive = 0
        activeBurstPeak = 0f
        consecutiveBelow = 0
        consecutiveFaceLost = 0
        warmupRemaining = warmupFrames.coerceAtLeast(0)
        capturing = false
        manualMode = false
    }

    fun startManualCapture() {
        activeFrames.clear()
        for (f in preRoll) {
            activeFrames.add(f)
        }
        capturing = true
        manualMode = true
        consecutiveAbove = 0
        consecutiveActive = 0
        activeBurstPeak = 0f
        consecutiveBelow = 0
        consecutiveFaceLost = 0
        warmupRemaining = 0
    }

    fun stopManualCapture(): VadEvent {
        if (!capturing) return VadEvent.Idle
        return finishCapture()
    }

    /**
     * Feed one tracked frame when lip VAD is enabled.
     * Call [onFaceLost] if face tracking drops mid-capture.
     */
    fun feed(
        timestampMs: Long,
        mouthCrop96: ByteArray,
        articulatory128: FloatArray,
        lipMotionEnergy: Float,
        autoTriggerEnabled: Boolean = true,
    ): VadEvent {
        consecutiveFaceLost = 0
        val frame = BufferedFrame(timestampMs, mouthCrop96, articulatory128, lipMotionEnergy)

        if (!capturing) {
            preRoll.addLast(frame)
            while (preRoll.size > preRollFrames) preRoll.removeFirst()

            if (warmupRemaining > 0) {
                warmupRemaining--
                consecutiveAbove = 0
                consecutiveActive = 0
                activeBurstPeak = 0f
                return VadEvent.Idle
            }

            if (!autoTriggerEnabled) {
                consecutiveAbove = 0
                consecutiveActive = 0
                activeBurstPeak = 0f
                return VadEvent.Idle
            }

            if (lipMotionEnergy >= startThreshold) {
                consecutiveAbove++
            } else {
                consecutiveAbove = 0
            }
            if (lipMotionEnergy >= endThreshold) {
                consecutiveActive++
                if (lipMotionEnergy > activeBurstPeak) activeBurstPeak = lipMotionEnergy
            } else {
                consecutiveActive = 0
                activeBurstPeak = 0f
            }

            val sustainedTrigger = consecutiveAbove >= startTriggerFrames
            val burstTrigger = consecutiveActive >= startTriggerFrames && activeBurstPeak >= burstPeakThreshold
            if (sustainedTrigger || burstTrigger) {
                capturing = true
                manualMode = false
                consecutiveAbove = 0
                consecutiveActive = 0
                activeBurstPeak = 0f
                consecutiveBelow = 0
                activeFrames.clear()
                activeFrames.addAll(preRoll)
                return VadEvent.SpeechStarted(manual = false)
            }
            return VadEvent.Idle
        }

        // Currently capturing
        activeFrames.add(frame)

        if (activeFrames.size >= maxClipFrames) {
            return finishCapture()
        }

        if (!manualMode) {
            if (lipMotionEnergy < endThreshold) {
                consecutiveBelow++
                if (consecutiveBelow >= endSilenceFrames) {
                    return finishCapture()
                }
            } else {
                consecutiveBelow = 0
            }
        }

        return VadEvent.Capturing(activeFrames.size, lipMotionEnergy)
    }

    fun onFaceLost(): VadEvent {
        consecutiveFaceLost++
        if (consecutiveFaceLost <= faceLossGraceFrames.coerceAtLeast(0)) {
            return if (capturing) VadEvent.Capturing(activeFrames.size, 0f) else VadEvent.Idle
        }
        consecutiveFaceLost = 0
        if (!capturing) {
            preRoll.clear()
            consecutiveAbove = 0
            consecutiveActive = 0
            activeBurstPeak = 0f
            warmupRemaining = warmupFrames.coerceAtLeast(0)
            return VadEvent.Idle
        }
        val event = finishCapture()
        warmupRemaining = warmupFrames.coerceAtLeast(0)
        return event
    }

    private fun finishCapture(): VadEvent {
        val wasManual = manualMode
        val frames = activeFrames.toList()
        capturing = false
        manualMode = false
        consecutiveAbove = 0
        consecutiveActive = 0
        activeBurstPeak = 0f
        consecutiveBelow = 0
        activeFrames.clear()
        preRoll.clear()

        if (frames.size < minClipFrames) {
            return VadEvent.DiscardedTooShort(frames.size)
        }

        var peakEnergy = 0f
        var peakIndex = 0
        for (i in frames.indices) {
            val energy = frames[i].energy
            if (energy > peakEnergy) {
                peakEnergy = energy
                peakIndex = i
            }
        }
        if (!wasManual && peakEnergy < minClipPeakEnergy) {
            return VadEvent.Idle
        }
        if (!wasManual && maxClipBrightnessJump > 0f && computeBrightnessSpan(frames) > maxClipBrightnessJump) {
            return VadEvent.Idle
        }

        val outCount = if (targetPadFrames > 0) targetPadFrames else frames.size
        val crops = ArrayList<ByteArray>(outCount)
        val arts = ArrayList<FloatArray>(outCount)
        var outStartMs = frames.first().timestampMs
        var outEndMs = frames.last().timestampMs
        if (targetPadFrames > 0 && frames.size < targetPadFrames) {
            val need = targetPadFrames - frames.size
            val desiredPeak = (0.50f * (targetPadFrames - 1)).roundToInt()
            val prePad = (desiredPeak - peakIndex).coerceIn(0, need)
            val postPad = need - prePad
            val first = frames.first()
            val last = frames.last()
            repeat(prePad) {
                crops.add(first.crop96)
                arts.add(first.art128)
            }
            for (f in frames) {
                crops.add(f.crop96)
                arts.add(f.art128)
            }
            repeat(postPad) {
                crops.add(last.crop96)
                arts.add(last.art128)
            }
        } else if (targetPadFrames > 0 && frames.size > targetPadFrames) {
            val desiredPeak = (0.50f * (targetPadFrames - 1)).roundToInt()
            val start = (peakIndex - desiredPeak).coerceIn(0, frames.size - targetPadFrames)
            val endExclusive = start + targetPadFrames
            outStartMs = frames[start].timestampMs
            outEndMs = frames[endExclusive - 1].timestampMs
            for (i in start until endExclusive) {
                val f = frames[i]
                crops.add(f.crop96)
                arts.add(f.art128)
            }
        } else {
            for (f in frames) {
                crops.add(f.crop96)
                arts.add(f.art128)
            }
        }

        val clip = CapturedClip(
            clipId = "clip-${UUID.randomUUID().toString().take(8)}",
            startMs = outStartMs,
            endMs = outEndMs,
            mouthCrops96 = crops,
            articulatorySeq = arts,
            peakMotionEnergy = peakEnergy,
        )
        return VadEvent.ClipReady(clip)
    }

    private fun computeBrightnessSpan(frames: List<BufferedFrame>): Float {
        var minMean = Float.POSITIVE_INFINITY
        var maxMean = Float.NEGATIVE_INFINITY
        for (frame in frames) {
            val crop = frame.crop96
            if (crop.isEmpty()) continue
            var sum = 0L
            for (b in crop) sum += (b.toInt() and 0xFF)
            val mean = sum.toFloat() / crop.size
            if (mean < minMean) minMean = mean
            if (mean > maxMean) maxMean = mean
        }
        return if (minMean <= maxMean) maxMean - minMean else 0f
    }

    companion object {
        const val DEFAULT_START_THRESHOLD = 0.110f
        const val DEFAULT_END_THRESHOLD = 0.055f
        const val DEFAULT_BURST_PEAK_THRESHOLD = 0.20f
        const val DEFAULT_PRE_ROLL_FRAMES = 12
        const val DEFAULT_START_TRIGGER_FRAMES = 3
        const val DEFAULT_END_SILENCE_FRAMES = 7
        const val DEFAULT_MIN_CLIP_FRAMES = 10
        const val DEFAULT_MAX_CLIP_FRAMES = 45
        const val DEFAULT_TARGET_PAD_FRAMES = 34
        const val DEFAULT_MIN_CLIP_PEAK_ENERGY = 0.125f
        const val DEFAULT_WARMUP_FRAMES = 15
        const val DEFAULT_MAX_CLIP_BRIGHTNESS_JUMP = 30f
        const val DEFAULT_FACE_LOSS_GRACE_FRAMES = 3
    }
}
