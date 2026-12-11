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

        // In upright un-mirrored front-camera coordinates:
        // - Person's RIGHT eye (image-left): outer corner 33, inner corner 133, iris center 468
        // - Person's LEFT eye (image-right): inner corner 362, outer corner 263, iris center 473
        val spanR = xs[133] - xs[33]
        val spanL = xs[263] - xs[362]

        val irisRatio = if (kotlin.math.abs(spanR) > EPS && kotlin.math.abs(spanL) > EPS) {
            val posR = ((xs[468] - xs[33]) / spanR) * 2f - 1f
            val posL = ((xs[473] - xs[362]) / spanL) * 2f - 1f
            // Negate so moving pupils toward image-left (user looking to their RIGHT) yields +1.0,
            // matching (lookRightBlendshape - lookLeftBlendshape).
            (-0.5f * (posR + posL)).coerceIn(-1.5f, 1.5f)
        } else {
            0f
        }

        val lookLeft = 0.5f * ((blendshapes["eyeLookOutLeft"] ?: 0f) + (blendshapes["eyeLookInRight"] ?: 0f))
        val lookRight = 0.5f * ((blendshapes["eyeLookInLeft"] ?: 0f) + (blendshapes["eyeLookOutRight"] ?: 0f))
        val lookUp = 0.5f * ((blendshapes["eyeLookUpLeft"] ?: 0f) + (blendshapes["eyeLookUpRight"] ?: 0f))
        val blinkLeft = (blendshapes["eyeBlinkLeft"] ?: 0f).coerceIn(0f, 1f)
        val blinkRight = (blendshapes["eyeBlinkRight"] ?: 0f).coerceIn(0f, 1f)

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
        val yawRad = if (r02.isFinite() && r22.isFinite() && (r02 * r02 + r22 * r22) > 1e-6) {
            atan2(r02, r22)
        } else {
            asin((-m[2].toDouble()).coerceIn(-1.0, 1.0))
        }
        return Math.toDegrees(yawRad).toFloat().coerceIn(-90f, 90f)
    }
}
