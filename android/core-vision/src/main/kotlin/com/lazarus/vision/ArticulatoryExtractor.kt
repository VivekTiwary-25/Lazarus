package com.lazarus.vision

import com.lazarus.contracts.VsrDimensions
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin 128-D Articulatory Feature Extractor (Doc 03 §1, Engine B):
 * - 40 dims: 20 Procrustes-normalized lip landmarks (12 outer + 8 inner), centered at mouth
 *            centroid, rotated by -eyeAngle, divided by inter-ocular distance dEye.
 * - 18 dims: MediaPipe mouth & jaw blendshapes (deterministic fixed order).
 * -  6 dims: Geometric articulatory ratios (outer MAR, inner MAR, inner lip area,
 *            upper lip thickness, lower lip thickness, lip corner asymmetry).
 * - 64 dims: Temporal first derivatives (delta = static_t - static_{t-1}).
 * Output is L2-normalized to unit length, plus scalar [lipMotionEnergy] for V-VAD.
 */
class ArticulatoryExtractor {
    private var prevStatic: FloatArray? = null
    private var prevTimestampMs: Long = Long.MIN_VALUE

    data class Output(
        val feature128: FloatArray,
        val lipMotionEnergy: Float,
        val outerMar: Float,
        val innerMar: Float,
    )

    fun reset() {
        prevStatic = null
        prevTimestampMs = Long.MIN_VALUE
    }

    /**
     * @param xs normalized landmark X coordinates in [0, 1] (length >= 468)
     * @param ys normalized landmark Y coordinates in [0, 1] (length >= 468)
     * @param aspectRatio width / height of the upright frame so X and Y share equal units
     * @param blendshapes map of MediaPipe blendshape category name -> score in [0, 1]
     */
    fun extract(
        timestampMs: Long,
        xs: FloatArray,
        ys: FloatArray,
        aspectRatio: Float,
        blendshapes: Map<String, Float>,
    ): Output? {
        if (xs.size < 410 || ys.size < 410 || aspectRatio <= 0f || !aspectRatio.isFinite()) return null

        val eyeLx = ((xs[33] + xs[133]) * 0.5f) * aspectRatio
        val eyeLy = (ys[33] + ys[133]) * 0.5f
        val eyeRx = ((xs[362] + xs[263]) * 0.5f) * aspectRatio
        val eyeRy = (ys[362] + ys[263]) * 0.5f

        val dxEye = eyeRx - eyeLx
        val dyEye = eyeRy - eyeLy
        val dEye = hypot(dxEye.toDouble(), dyEye.toDouble()).toFloat()
        if (!dEye.isFinite() || dEye < 1e-4f) return null

        val theta = atan2(dyEye.toDouble(), dxEye.toDouble())
        val cosT = cos(-theta).toFloat()
        val sinT = sin(-theta).toFloat()

        // Mouth centroid over the 20 selected lip landmarks
        var cx = 0f
        var cy = 0f
        for (idx in LIP_LANDMARKS) {
            cx += xs[idx] * aspectRatio
            cy += ys[idx]
        }
        cx /= LIP_LANDMARKS.size
        cy /= LIP_LANDMARKS.size

        val staticVec = FloatArray(STATIC_DIM)
        val invEye = 1f / dEye

        // 1. 20 Procrustes-normalized lip landmarks (40 dims)
        for (i in LIP_LANDMARKS.indices) {
            val idx = LIP_LANDMARKS[i]
            val rx = xs[idx] * aspectRatio - cx
            val ry = ys[idx] - cy
            val rotX = (rx * cosT - ry * sinT) * invEye
            val rotY = (rx * sinT + ry * cosT) * invEye
            staticVec[i * 2] = rotX
            staticVec[i * 2 + 1] = rotY
        }

        // 2. 18 MediaPipe mouth & jaw blendshapes
        var offset = 40
        for (name in MOUTH_BLENDSHAPES) {
            staticVec[offset++] = (blendshapes[name] ?: 0f).coerceIn(0f, 1f)
        }

        // 3. 6 Geometric articulatory ratios
        fun dist(a: Int, b: Int): Float {
            val dx = (xs[a] - xs[b]) * aspectRatio
            val dy = ys[a] - ys[b]
            return hypot(dx.toDouble(), dy.toDouble()).toFloat()
        }

        val outerWidth = dist(61, 291)
        val outerHeight = dist(0, 17)
        val outerMar = outerHeight / (outerWidth + EPS)

        val innerWidth = dist(78, 308)
        val innerHeight = dist(13, 14)
        val innerMar = innerHeight / (innerWidth + EPS)

        // Shoelace polygon area of the 8 inner lip points (already normalized by dEye)
        var area2 = 0f
        val innerStart = 12 // indices 12..19 in LIP_LANDMARKS
        for (k in 0 until 8) {
            val p1 = (innerStart + k) * 2
            val p2 = (innerStart + (k + 1) % 8) * 2
            area2 += staticVec[p1] * staticVec[p2 + 1] - staticVec[p2] * staticVec[p1 + 1]
        }
        val normInnerArea = abs(area2) * 0.5f

        val upperLipThickness = dist(0, 13) * invEye
        val lowerLipThickness = dist(14, 17) * invEye
        // Corner indices in LIP_LANDMARKS: 61 is index 0, 291 is index 10
        val cornerAsymmetry = staticVec[10 * 2 + 1] - staticVec[0 * 2 + 1]

        staticVec[offset++] = outerMar.coerceIn(0f, 3f)
        staticVec[offset++] = innerMar.coerceIn(0f, 3f)
        staticVec[offset++] = normInnerArea.coerceIn(0f, 2f)
        staticVec[offset++] = upperLipThickness.coerceIn(0f, 1f)
        staticVec[offset++] = lowerLipThickness.coerceIn(0f, 1f)
        staticVec[offset] = cornerAsymmetry.coerceIn(-1f, 1f)

        // 4. Temporal first derivatives (64 dims)
        val full = FloatArray(VsrDimensions.ARTICULATORY_DIM)
        System.arraycopy(staticVec, 0, full, 0, STATIC_DIM)

        val prev = prevStatic
        val validPrev = prev != null && prevTimestampMs != Long.MIN_VALUE &&
            timestampMs > prevTimestampMs && (timestampMs - prevTimestampMs) <= MAX_DELTA_GAP_MS

        var lipCoordDeltaSq = 0f
        var blendDeltaSq = 0f
        var deltaOuterMar = 0f
        var deltaInnerMar = 0f

        if (validPrev) {
            val prevArr = prev!!
            for (i in 0 until STATIC_DIM) {
                val d = staticVec[i] - prevArr[i]
                full[STATIC_DIM + i] = d
                if (i < 40) {
                    lipCoordDeltaSq += d * d
                } else if (i < 58) {
                    blendDeltaSq += d * d
                }
            }
            deltaOuterMar = abs(staticVec[58] - prevArr[58])
            deltaInnerMar = abs(staticVec[59] - prevArr[59])
        }

        prevStatic = staticVec
        prevTimestampMs = timestampMs

        // Scalar lip motion energy for Visual VAD (combines lip landmark velocity, blendshape velocity, and MAR change)
        val lipMotionEnergy = sqrt(lipCoordDeltaSq) + 0.35f * sqrt(blendDeltaSq) +
            0.5f * (deltaOuterMar + deltaInnerMar)

        // 5. L2-normalize full 128-D vector
        var normSq = 0f
        for (v in full) normSq += v * v
        val norm = sqrt(normSq)
        if (norm > EPS) {
            val invNorm = 1f / norm
            for (i in full.indices) full[i] *= invNorm
        }

        return Output(
            feature128 = full,
            lipMotionEnergy = lipMotionEnergy,
            outerMar = outerMar,
            innerMar = innerMar,
        )
    }

    companion object {
        const val STATIC_DIM = 64
        private const val EPS = 1e-5f
        private const val MAX_DELTA_GAP_MS = 500L

        // 12 outer lip landmarks + 8 inner lip landmarks (Doc 03 §1 / Agent A)
        val LIP_LANDMARKS = intArrayOf(
            61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291, 146,
            78, 81, 13, 311, 308, 402, 14, 178,
        )

        val MOUTH_BLENDSHAPES = arrayOf(
            "jawOpen",
            "jawForward",
            "jawLeft",
            "jawRight",
            "mouthClose",
            "mouthFunnel",
            "mouthPucker",
            "mouthLeft",
            "mouthRight",
            "mouthSmileLeft",
            "mouthSmileRight",
            "mouthStretchLeft",
            "mouthStretchRight",
            "mouthPressLeft",
            "mouthPressRight",
            "mouthRollLower",
            "mouthRollUpper",
            "mouthLowerDownLeft",
        )
    }
}
