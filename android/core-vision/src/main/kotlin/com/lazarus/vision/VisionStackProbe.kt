package com.lazarus.vision

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.lazarus.contracts.FrameTelemetry

/**
 * Compile & linkage probe for CameraX and MediaPipe Tasks Vision (FaceLandmarker).
 * No live camera session is started here; this verifies the exact SDK APIs compile.
 */
object VisionStackProbe {
    const val DEFAULT_FACE_LANDMARKER_ASSET = "models/face_landmarker.task"

    fun buildFaceLandmarkerOptions(
        modelAssetPath: String = DEFAULT_FACE_LANDMARKER_ASSET
    ): FaceLandmarker.FaceLandmarkerOptions {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath(modelAssetPath)
            .build()
        return FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(1)
            .setOutputFaceBlendshapes(true)
            .setOutputFacialTransformationMatrixes(true)
            .build()
    }

    fun buildCameraPreview(): Preview = Preview.Builder().build()

    fun buildImageAnalysis(): ImageAnalysis = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()

    fun emptyTelemetry(timestampMs: Long): FrameTelemetry = FrameTelemetry(
        timestampMs = timestampMs,
        faceDetected = false,
        lipsTracked = false,
        eyesTracked = false,
        faceBoxNorm = floatArrayOf(0f, 0f, 0f, 0f),
        nineNeutralDotsNorm = FloatArray(18),
        lipMotionEnergy = 0f,
        mouthCrop96Gray = null,
        articulatory128 = null,
        gazeRawSignal = null
    )
}
