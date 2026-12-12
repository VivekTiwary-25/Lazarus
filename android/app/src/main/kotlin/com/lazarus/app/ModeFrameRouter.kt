package com.lazarus.app

import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.LazarusMode
import com.lazarus.vision.VisualVad
import java.util.UUID
import kotlin.math.abs

/** Routes camera frames to the active mode without depending on Android APIs. */
class ModeFrameRouter(
    private val visualVad: VisualVad = VisualVad(),
    private val onWordTelemetry: (FrameTelemetry) -> Unit = {},
    private val onEmergencyTelemetry: (FrameTelemetry) -> Unit = {},
    private val onVadSpeechStarted: () -> Unit = {},
    private val onVadCaptureDiscarded: () -> Unit = {},
    private val onClipReady: (CapturedClip) -> Unit = {},
    private val onVadStatus: (String, isCapturing: Boolean) -> Unit = { _, _ -> },
    private val maxVadHeadYawDeg: Float = DEFAULT_MAX_VAD_HEAD_YAW_DEG,
) {
    private data class RecorderFrameItem(
        val timestampMs: Long,
        val crop96: ByteArray,
        val art128: FloatArray,
        val energy: Float,
    )

    private val lock = Any()
    private var mode = LazarusMode.WORD_MODE
    private var vadActive = false
    private var recorderCapturing = false
    private val recorderBuffer = ArrayList<RecorderFrameItem>(MAX_RECORDER_FRAMES)

    /** Sets the active mode and clears V-VAD state when leaving Word Mode. */
    fun setMode(mode: LazarusMode) = synchronized(lock) {
        if (this.mode == LazarusMode.WORD_MODE && mode != LazarusMode.WORD_MODE) {
            visualVad.reset()
            vadActive = false
        }
        this.mode = mode
    }

    /** Route one frame using the current mode and current lip-VAD enablement. */
    fun onFrame(frame: FrameTelemetry, lipVadEnabled: Boolean) = synchronized(lock) {
        when (mode) {
            LazarusMode.WORD_MODE -> {
                onWordTelemetry(frame)
                if (!lipVadEnabled) {
                    visualVad.reset()
                    if (vadActive) {
                        vadActive = false
                        onVadCaptureDiscarded()
                    }
                    onVadStatus("Ready", false)
                } else {
                    val crop = frame.mouthCrop96Gray
                    val art = frame.articulatory128
                    handleVadEvent(
                        if (frame.faceDetected && crop != null && art != null) {
                            val yawDeg = frame.gazeRawSignal?.headYawDeg
                            val frontalEnough = yawDeg == null || !yawDeg.isFinite() || abs(yawDeg) <= maxVadHeadYawDeg
                            visualVad.feed(
                                timestampMs = frame.timestampMs,
                                mouthCrop96 = crop,
                                articulatory128 = art,
                                lipMotionEnergy = frame.lipMotionEnergy,
                                autoTriggerEnabled = frontalEnough,
                            )
                        } else {
                            visualVad.onFaceLost()
                        },
                    )
                }
            }
            LazarusMode.EMERGENCY_MENU -> onEmergencyTelemetry(frame)
            else -> {
                val crop = frame.mouthCrop96Gray
                val art = frame.articulatory128
                if (frame.faceDetected && crop != null && art != null && recorderCapturing && recorderBuffer.size < MAX_RECORDER_FRAMES) {
                    recorderBuffer.add(
                        RecorderFrameItem(
                            timestampMs = frame.timestampMs,
                            crop96 = crop,
                            art128 = art,
                            energy = frame.lipMotionEnergy,
                        ),
                    )
                }
            }
        }
    }

    /** Begin a fresh guided recorder capture. */
    fun startRecorderCapture() = synchronized(lock) {
        recorderBuffer.clear()
        recorderCapturing = true
    }

    /** Stop capture and return the buffered clip, or null when no usable frames were collected. */
    fun stopRecorderCapture(): CapturedClip? = synchronized(lock) {
        recorderCapturing = false
        if (recorderBuffer.isEmpty()) {
            null
        } else {
            val items = recorderBuffer.toList()
            recorderBuffer.clear()
            CapturedClip(
                clipId = "rec-${UUID.randomUUID().toString().take(8)}",
                startMs = items.first().timestampMs,
                endMs = items.last().timestampMs,
                mouthCrops96 = items.map { it.crop96 },
                articulatorySeq = items.map { it.art128 },
                peakMotionEnergy = items.maxOf { it.energy },
            )
        }
    }

    /** Start explicit manual V-VAD capture (the hold-to-mouth fallback). */
    fun manualHoldStart() = synchronized(lock) {
        if (mode != LazarusMode.WORD_MODE) return@synchronized
        visualVad.startManualCapture()
        vadActive = true
        onVadSpeechStarted()
        onVadStatus("Capturing…", true)
    }

    /** End explicit manual V-VAD capture and publish its clip/status, if any. */
    fun manualHoldEnd() = synchronized(lock) {
        if (mode != LazarusMode.WORD_MODE) return@synchronized
        handleVadEvent(visualVad.stopManualCapture())
    }

    private fun handleVadEvent(event: VisualVad.VadEvent) {
        when (event) {
            VisualVad.VadEvent.Idle -> {
                if (vadActive) {
                    vadActive = false
                    onVadCaptureDiscarded()
                }
                onVadStatus("Ready", false)
            }
            is VisualVad.VadEvent.SpeechStarted -> {
                vadActive = true
                onVadSpeechStarted()
                onVadStatus("Capturing…", true)
            }
            is VisualVad.VadEvent.Capturing -> {
                vadActive = true
                onVadStatus("${event.frameCount}f", true)
            }
            is VisualVad.VadEvent.ClipReady -> {
                vadActive = false
                onClipReady(event.clip)
                onVadStatus("Captured!", false)
            }
            is VisualVad.VadEvent.DiscardedTooShort -> {
                if (vadActive) {
                    vadActive = false
                    onVadCaptureDiscarded()
                }
                onVadStatus("Too short (${event.frameCount}f)", false)
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_VAD_HEAD_YAW_DEG = 18f
        private const val MAX_RECORDER_FRAMES = 60
    }
}
