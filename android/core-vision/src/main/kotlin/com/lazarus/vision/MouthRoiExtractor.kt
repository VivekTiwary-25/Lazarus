package com.lazarus.vision

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.lazarus.contracts.VsrDimensions
import java.io.File
import java.io.FileOutputStream
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Exact 96x96 grayscale mouth ROI similarity-affine extractor matching Doc 03 §2:
 * 1. Anchors from upright, un-mirrored MediaPipe 478 landmarks:
 *    - Left eye center (image-left): mean(33, 133)
 *    - Right eye center (image-right): mean(362, 263)
 *    - Mouth center: mean(61, 291, 13, 14)
 * 2. Compute eye-line angle theta = atan2(yR - yL, xR - xL) and inter-ocular distance dEye.
 * 3. Scale s = 48.0 / (0.55 * dEye) so mouth width (~0.55 * dEye) spans ~48 px inside 96x96.
 * 4. Similarity warp mapping mouth center -> (48, 48), rotating by -theta, scaling by s,
 *    using bilinear filtering (Paint.FILTER_BITMAP_FLAG).
 * 5. Exact BT.601 grayscale: Y = (0.299 * R + 0.587 * G + 0.114 * B) in [0, 255].
 */
class MouthRoiExtractor {
    private val warpBitmap: Bitmap = Bitmap.createBitmap(ROI_SIZE, ROI_SIZE, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(warpBitmap)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val pixelBuf = IntArray(ROI_SIZE * ROI_SIZE)

    data class AlignmentGeometry(
        val eyeLeftX: Float,
        val eyeLeftY: Float,
        val eyeRightX: Float,
        val eyeRightY: Float,
        val mouthX: Float,
        val mouthY: Float,
        val eyeDistancePx: Float,
        val eyeAngleRad: Float,
        val scale: Float,
    )

    fun extract(
        uprightBitmap: Bitmap,
        xs: FloatArray,
        ys: FloatArray,
    ): Pair<ByteArray, AlignmentGeometry>? {
        if (xs.size < 468 || ys.size < 468) return null
        val w = uprightBitmap.width.toFloat()
        val h = uprightBitmap.height.toFloat()
        val geom = computeGeometry(xs, ys, w, h) ?: return null

        matrix.reset()
        matrix.postTranslate(-geom.mouthX, -geom.mouthY)
        matrix.postRotate(-Math.toDegrees(geom.eyeAngleRad.toDouble()).toFloat())
        matrix.postScale(geom.scale, geom.scale)
        matrix.postTranslate(ROI_HALF, ROI_HALF)

        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(uprightBitmap, matrix, paint)
        warpBitmap.getPixels(pixelBuf, 0, ROI_SIZE, 0, 0, ROI_SIZE, ROI_SIZE)

        val gray = ByteArray(ROI_SIZE * ROI_SIZE)
        for (i in pixelBuf.indices) {
            val px = pixelBuf[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val y = (0.299f * r + 0.587f * g + 0.114f * b).toInt().coerceIn(0, 255)
            gray[i] = y.toByte()
        }
        return gray to geom
    }

    companion object {
        const val ROI_SIZE = VsrDimensions.MOUTH_ROI_SIZE
        const val ROI_HALF = ROI_SIZE / 2f
        const val EYE_TO_MOUTH_SCALE_RATIO = 0.78f

        /**
         * Pure-Kotlin geometry calculation (also directly unit-testable on host JVM).
         */
        fun computeGeometry(
            xs: FloatArray,
            ys: FloatArray,
            frameWidth: Float,
            frameHeight: Float,
        ): AlignmentGeometry? {
            if (xs.size < 400 || ys.size < 400 || frameWidth <= 1f || frameHeight <= 1f) return null
            val eyeLeftX = ((xs[33] + xs[133]) * 0.5f) * frameWidth
            val eyeLeftY = ((ys[33] + ys[133]) * 0.5f) * frameHeight
            val eyeRightX = ((xs[362] + xs[263]) * 0.5f) * frameWidth
            val eyeRightY = ((ys[362] + ys[263]) * 0.5f) * frameHeight
            val mouthX = ((xs[61] + xs[291] + xs[13] + xs[14]) * 0.25f) * frameWidth
            val mouthY = ((ys[61] + ys[291] + ys[13] + ys[14]) * 0.25f) * frameHeight

            val dx = eyeRightX - eyeLeftX
            val dy = eyeRightY - eyeLeftY
            val dEye = hypot(dx.toDouble(), dy.toDouble()).toFloat()
            if (!dEye.isFinite() || dEye < 8f) return null

            val theta = atan2(dy.toDouble(), dx.toDouble()).toFloat()
            // Inter-pupillary distance dEye is ~1.18x mouth width; 0.78*dEye puts mouth width at ~52px
            // inside 96x96 so wide vowels and chin stay cleanly inside the 88x88 center crop (LRW parity).
            val scale = (ROI_HALF / (EYE_TO_MOUTH_SCALE_RATIO * dEye)).coerceIn(0.15f, 8.0f)
            return AlignmentGeometry(
                eyeLeftX = eyeLeftX,
                eyeLeftY = eyeLeftY,
                eyeRightX = eyeRightX,
                eyeRightY = eyeRightY,
                mouthX = mouthX,
                mouthY = mouthY,
                eyeDistancePx = dEye,
                eyeAngleRad = theta,
                scale = scale,
            )
        }

        /** Saves a 96x96 uint8 grayscale ByteArray as a PNG for visual orientation inspection. */
        fun saveGray96Png(gray96: ByteArray, file: File): Boolean {
            if (gray96.size != ROI_SIZE * ROI_SIZE) return false
            return runCatching {
                file.parentFile?.mkdirs()
                val argb = IntArray(ROI_SIZE * ROI_SIZE) { i ->
                    val v = gray96[i].toInt() and 0xFF
                    (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                }
                val bmp = Bitmap.createBitmap(argb, ROI_SIZE, ROI_SIZE, Bitmap.Config.ARGB_8888)
                try {
                    FileOutputStream(file).use { out ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                } finally {
                    bmp.recycle()
                }
                true
            }.getOrDefault(false)
        }
    }
}
