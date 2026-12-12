package com.lazarus.vision

import com.lazarus.contracts.GazeRawFrame
import kotlin.math.asin
import kotlin.math.atan2

/**
 * Extracts [GazeRawFrame] from upright, un-mirrored MediaPipe FaceLandmarker output
 * (478 landmarks including iris 468/473, 52 blendshapes, and 4x4 facial transformation matrix).
 *
 * Sign convention (matches VisionContracts.kt):
 * - User looks past LEFT edge of phone  -> negative [GazeRawFrame.irisHorizontalRatio], high [lookLeftBlendshape]
 * - User looks at CENTER of phone       -> ~0
 * - User looks past RIGHT edge of phone -> positive [GazeRawFrame.irisHorizontalRatio], high [lookRightBlendshape]
 */
object GazeRawExtractor {
    private const val EPS = 1e-5f

    fun extract(
        timestampMs: Long,
        xs: FloatArray,
        ys: FloatArray,
        blendshapes: Map<String, Float>,
        transformMatrix4x4: FloatArray?,
    ): GazeRawFrame? {
        if (xs.size < 474 || ys.size < 474) return null

        // Front-camera bitmap after rotationDegrees=270 (verified on RMX3392 16:27 CALIB log):
        // - Image-left eye: outer corner 33, inner corner 133, iris center 468
        // - Image-right eye: inner corner 362, outer corner 263, iris center 473
        // Looking toward Screen LEFT shifts irises toward x -> 0 (negative posR/posL -> negative irisRatio)
        // and raises eyeLookInLeft/eyeLookOutRight; looking toward Screen RIGHT shifts irises toward x -> 1
        // (positive posR/posL -> positive irisRatio) and raises eyeLookOutLeft/eyeLookInRight.
        val coordinates = intArrayOf(33, 133, 468, 362, 263, 473)
        val irisRatio = if (coordinates.all { xs[it].isFinite() }) {
            val spanR = xs[133].toDouble() - xs[33].toDouble()
            val spanL = xs[263].toDouble() - xs[362].toDouble()
            if (spanR > EPS && spanL > EPS) {
                val posR = ((xs[468].toDouble() - xs[33]) / spanR) * 2.0 - 1.0
                val posL = ((xs[473].toDouble() - xs[362]) / spanL) * 2.0 - 1.0
                (0.5 * (posR + posL)).coerceIn(-1.5, 1.5).toFloat()
            } else 0f
        } else 0f

        fun blend(name: String): Float = blendshapes[name]?.takeIf { it.isFinite() } ?: 0f
        fun average(a: String, b: String): Float =
            (0.5 * (blend(a).toDouble() + blend(b).toDouble())).coerceIn(0.0, 1.0).toFloat()
        val lookLeft = average("eyeLookInLeft", "eyeLookOutRight")
        val lookRight = average("eyeLookOutLeft", "eyeLookInRight")
        val lookUp = average("eyeLookUpLeft", "eyeLookUpRight")
        val lookDown = average("eyeLookDownLeft", "eyeLookDownRight")
        val blinkLeft = blend("eyeBlinkLeft").coerceIn(0f, 1f)
        val blinkRight = blend("eyeBlinkRight").coerceIn(0f, 1f)

        val headYawDeg = extractYawDeg(transformMatrix4x4)

        return GazeRawFrame(
            timestampMs = timestampMs,
            irisHorizontalRatio = irisRatio,
            lookLeftBlendshape = lookLeft.coerceIn(0f, 1f),
            lookRightBlendshape = lookRight.coerceIn(0f, 1f),
            lookUpBlendshape = lookUp.coerceIn(0f, 1f),
            blinkLeft = blinkLeft,
            blinkRight = blinkRight,
            headYawDeg = headYawDeg,
            lookDownBlendshape = lookDown.coerceIn(0f, 1f),
        )
    }

    /**
     * MediaPipe facialTransformationMatrixes returns a 4x4 column-major matrix (16 floats).
     * Extracts horizontal yaw in degrees.
     */
    internal fun extractYawDeg(m: FloatArray?): Float {
        if (m == null || m.size < 16) return 0f
        // Column-major 4x4 rotation block: R(0,2) = m[8], R(2,2) = m[10], R(0,0) = m[0], R(2,0) = m[2]
        val r02 = m[8].toDouble()
        val r22 = m[10].toDouble()
        if (!r02.isFinite() || !r22.isFinite() || !m[2].isFinite()) return 0f
        val yawRad = if ((r02 * r02 + r22 * r22) > 1e-6) {
            atan2(r02, r22)
        } else {
            asin((-m[2].toDouble()).coerceIn(-1.0, 1.0))
        }
        return Math.toDegrees(yawRad).toFloat().coerceIn(-90f, 90f)
    }
}
