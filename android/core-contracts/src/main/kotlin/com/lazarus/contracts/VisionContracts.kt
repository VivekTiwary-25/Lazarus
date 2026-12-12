package com.lazarus.contracts

data class FrameTelemetry(
    val timestampMs: Long,
    val faceDetected: Boolean,
    val lipsTracked: Boolean,
    val eyesTracked: Boolean,
    val faceBoxNorm: FloatArray,           // [left, top, right, bottom] in [0,1]
    val nineNeutralDotsNorm: FloatArray,   // 9x2 = 18 floats for non-creepy UI overlay (Hero spec)
    val lipMotionEnergy: Float,            // scalar >= 0 for V-VAD
    val mouthCrop96Gray: ByteArray?,       // 96*96 = 9216 uint8 bytes (aligned, upright, un-mirrored)
    val articulatory128: FloatArray?,      // 128-D L2-normalized feature vector (Engine B)
    val gazeRawSignal: GazeRawFrame?
)

data class GazeRawFrame(
    val timestampMs: Long,
    val irisHorizontalRatio: Float,        // [-1.0 = far left, 0.0 = center, +1.0 = far right]
    val lookLeftBlendshape: Float,         // mean(eyeLookOutLeft, eyeLookInRight)
    val lookRightBlendshape: Float,        // mean(eyeLookInLeft, eyeLookOutRight)
    val lookUpBlendshape: Float,           // mean(eyeLookUpLeft, eyeLookUpRight)
    val blinkLeft: Float,                  // eyeBlinkLeft [0,1]
    val blinkRight: Float,                 // eyeBlinkRight [0,1]
    val headYawDeg: Float,                 // from facialTransformationMatrixes
    val lookDownBlendshape: Float = 0f,    // mean(eyeLookDownLeft, eyeLookDownRight) for Look-Down Speak
)

data class CapturedClip(
    val clipId: String,
    val startMs: Long,
    val endMs: Long,
    val mouthCrops96: List<ByteArray>,     // N frames (12..45), each 9216 bytes
    val articulatorySeq: List<FloatArray>, // N frames, each 128 floats
    val peakMotionEnergy: Float
)
