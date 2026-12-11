package com.lazarus.vision

import com.lazarus.contracts.CapturedClip
import java.util.UUID

/**
 * Visual Voice Activity Detection (V-VAD) with a 5-frame circular pre-roll buffer
 * so initial silent bilabials (p/b/m) are never clipped (Doc 01 §5, Agent A §3).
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
    private var consecutiveBelow = 0
    private var capturing = false
    private var manualMode = false

    val isCapturing: Boolean get() = capturing
    val currentFrameCount: Int get() = activeFrames.size

    fun reset() {
        preRoll.clear()
        activeFrames.clear()
        consecutiveAbove = 0
        consecutiveBelow = 0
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
        consecutiveBelow = 0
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
        val frame = BufferedFrame(timestampMs, mouthCrop96, articulatory128, lipMotionEnergy)

        if (!capturing) {
            preRoll.addLast(frame)
            while (preRoll.size > preRollFrames) preRoll.removeFirst()

            if (!autoTriggerEnabled) {
                consecutiveAbove = 0
                return VadEvent.Idle
            }

            if (lipMotionEnergy >= startThreshold) {
                consecutiveAbove++
                if (consecutiveAbove >= startTriggerFrames) {
                    capturing = true
                    manualMode = false
                    consecutiveAbove = 0
                    consecutiveBelow = 0
                    activeFrames.clear()
                    activeFrames.addAll(preRoll)
                    return VadEvent.SpeechStarted(manual = false)
                }
            } else {
                consecutiveAbove = 0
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
        if (!capturing) {
            preRoll.clear()
            consecutiveAbove = 0
            return VadEvent.Idle
        }
        return finishCapture()
    }

    private fun finishCapture(): VadEvent {
        val frames = activeFrames.toList()
        capturing = false
        manualMode = false
        consecutiveAbove = 0
        consecutiveBelow = 0
        activeFrames.clear()
        preRoll.clear()

        if (frames.size < minClipFrames) {
            return VadEvent.DiscardedTooShort(frames.size)
        }

        var peakEnergy = 0f
        val crops = ArrayList<ByteArray>(frames.size)
        val arts = ArrayList<FloatArray>(frames.size)
        for (f in frames) {
            if (f.energy > peakEnergy) peakEnergy = f.energy
            crops.add(f.crop96)
            arts.add(f.art128)
        }

        val clip = CapturedClip(
            clipId = "clip-${UUID.randomUUID().toString().take(8)}",
            startMs = frames.first().timestampMs,
            endMs = frames.last().timestampMs,
            mouthCrops96 = crops,
            articulatorySeq = arts,
            peakMotionEnergy = peakEnergy,
        )
        return VadEvent.ClipReady(clip)
    }

    companion object {
        const val DEFAULT_START_THRESHOLD = 0.085f
        const val DEFAULT_END_THRESHOLD = 0.045f
        const val DEFAULT_PRE_ROLL_FRAMES = 5
        const val DEFAULT_START_TRIGGER_FRAMES = 3
        const val DEFAULT_END_SILENCE_FRAMES = 7
        const val DEFAULT_MIN_CLIP_FRAMES = 10
        const val DEFAULT_MAX_CLIP_FRAMES = 45
    }
}
