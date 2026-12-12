package com.lazarus.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.VsrDimensions
import kotlin.math.hypot

/**
 * Calm camera overlay drawn in mirrored FILL_CENTER preview coordinates:
 * - Subtle white viewfinder corner brackets
 * - Optional face box (Recorder only, [showFaceBox])
 * - The original 9 neutral teal landmark dots with crisp white rims (no halos, no hairlines,
 *   no lip outline)
 * - Optional small dwell rings at the eyes while gaze-confirming
 * - Optional 96x96 mouth crop inset ([showMouthCropPreview]) and status pill ([showStatusBadge])
 *
 * ZERO looping animation: every visual is a pure function of the latest telemetry frame.
 * [isListeningLips] / [isCapturingLips] are kept so existing callers compile unchanged.
 */
@Composable
fun FaceOverlayCanvas(
    telemetry: FrameTelemetry?,
    frameAspect: Float,
    showMouthCropPreview: Boolean,
    modifier: Modifier = Modifier,
    showStatusBadge: Boolean = false,
    showFaceBox: Boolean = false,
    @Suppress("UNUSED_PARAMETER") isListeningLips: Boolean = false,
    @Suppress("UNUSED_PARAMETER") isCapturingLips: Boolean = false,
    gazeState: GazeUiState? = null,
    isGazeConfirming: Boolean = false,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // 1. Subtle outer viewfinder corner brackets
            val pad = 12.dp.toPx()
            val len = 18.dp.toPx()
            val bracketStroke = 2.dp.toPx()
            val bracketColor = Color.White.copy(alpha = 0.65f)
            drawLine(bracketColor, Offset(pad, pad), Offset(pad + len, pad), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(pad, pad), Offset(pad, pad + len), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(w - pad, pad), Offset(w - pad - len, pad), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(w - pad, pad), Offset(w - pad, pad + len), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(pad, h - pad), Offset(pad + len, h - pad), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(pad, h - pad), Offset(pad, h - pad - len), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(w - pad, h - pad), Offset(w - pad - len, h - pad), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(w - pad, h - pad), Offset(w - pad, h - pad - len), bracketStroke, StrokeCap.Round)

            if (telemetry == null || !telemetry.faceDetected) return@Canvas
            if (frameAspect <= 0f) return@Canvas

            // Map upright un-mirrored normalized coords [0,1] into mirrored FILL_CENTER PreviewView coords.
            val viewAspect = w / h
            val scaleX: Float
            val scaleY: Float
            val offsetX: Float
            val offsetY: Float
            if (frameAspect > viewAspect) {
                // Frame is wider than view -> cropped horizontally
                scaleY = h
                scaleX = h * frameAspect
                offsetX = (w - scaleX) * 0.5f
                offsetY = 0f
            } else {
                // Frame is taller than view -> cropped vertically
                scaleX = w
                scaleY = w / frameAspect
                offsetX = 0f
                offsetY = (h - scaleY) * 0.5f
            }

            fun mapX(normX: Float): Float = offsetX + (1f - normX) * scaleX
            fun mapY(normY: Float): Float = offsetY + normY * scaleY

            // 2. Face bounding box (Recorder only)
            if (showFaceBox && telemetry.faceBoxNorm.size == 4) {
                val leftRaw = mapX(telemetry.faceBoxNorm[2]) // mirrored
                val rightRaw = mapX(telemetry.faceBoxNorm[0])
                val top = mapY(telemetry.faceBoxNorm[1]).coerceIn(6f, h - 6f)
                val bottom = mapY(telemetry.faceBoxNorm[3]).coerceIn(6f, h - 6f)
                val left = leftRaw.coerceIn(6f, w - 6f)
                val right = rightRaw.coerceIn(6f, w - 6f)
                if (right > left + 12f && bottom > top + 12f) {
                    drawRect(
                        color = LazarusColors.Teal,
                        topLeft = Offset(left, top),
                        size = Size(right - left, bottom - top),
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                }
            }

            // 3. 9 neutral teal dots with crisp white rims (exact original proven look)
            val dots = telemetry.nineNeutralDotsNorm
            val outerR = 4.dp.toPx()
            val innerR = 2.5.dp.toPx()
            var i = 0
            while (i + 1 < dots.size) {
                val px = mapX(dots[i])
                val py = mapY(dots[i + 1])
                if (px in 0f..w && py in 0f..h) {
                    drawCircle(Color.White, radius = outerR, center = Offset(px, py))
                    drawCircle(LazarusColors.Teal, radius = innerR, center = Offset(px, py))
                }
                i += 2
            }

            // 4. Small dwell rings at the eyes while gaze-confirming.
            if (isGazeConfirming && gazeState != null && gazeState.dwellProgress > 0.02f &&
                telemetry.eyesTracked && dots.size >= 18
            ) {
                fun dot(index: Int): Offset = Offset(mapX(dots[index * 2]), mapY(dots[index * 2 + 1]))
                val g = dot(1)
                val tL = dot(2)
                val tR = dot(3)
                val eyeA = Offset(g.x + (tL.x - g.x) * 0.44f, g.y + (tL.y - g.y) * 0.44f)
                val eyeB = Offset(g.x + (tR.x - g.x) * 0.44f, g.y + (tR.y - g.y) * 0.44f)
                val r = (hypot(tR.x - tL.x, tR.y - tL.y) * 0.11f).coerceIn(8.dp.toPx(), 15.dp.toPx())
                val sweep = 360f * gazeState.dwellProgress.coerceIn(0f, 1f)
                val trackStroke = 1.8.dp.toPx()
                val arcStroke = 2.2.dp.toPx()
                listOf(eyeA, eyeB).forEach { eye ->
                    drawCircle(
                        color = Color.White.copy(alpha = 0.32f),
                        radius = r,
                        center = eye,
                        style = Stroke(width = trackStroke),
                    )
                    drawArc(
                        color = LazarusColors.Teal,
                        startAngle = -90f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(eye.x - r, eye.y - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = arcStroke, cap = StrokeCap.Round),
                    )
                }
            }
        }

        // 5. Live 96x96 upright un-mirrored mouth crop preview thumbnail (Recorder only)
        val cropBytes = telemetry?.mouthCrop96Gray
        if (showMouthCropPreview && cropBytes != null &&
            cropBytes.size == VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE
        ) {
            val cropBitmap = remember(telemetry.timestampMs) {
                val roi = VsrDimensions.MOUTH_ROI_SIZE
                val pixels = IntArray(roi * roi) { idx ->
                    val v = cropBytes[idx].toInt() and 0xFF
                    (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                }
                Bitmap.createBitmap(pixels, roi, roi, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LazarusColors.SolidPanel)
                    .border(1.dp, LazarusColors.FocusRing, RoundedCornerShape(10.dp))
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    bitmap = cropBitmap,
                    contentDescription = "Aligned 96x96 mouth crop",
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(6.dp)),
                )
                Text(
                    text = "96×96 ROI",
                    color = LazarusColors.FocusRing,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // 6. "FACE LOCKED" / "FINDING FACE" status pill (Recorder only)
        if (showStatusBadge) {
            val locked = telemetry?.faceDetected == true
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (locked) LazarusColors.StatusLockedBg else LazarusColors.SolidPanel)
                    .border(
                        1.dp,
                        if (locked) LazarusColors.MintBorder else LazarusColors.Border,
                        RoundedCornerShape(10.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (locked) "FACE LOCKED" else "FINDING FACE",
                    color = if (locked) LazarusColors.StatusLockedText else LazarusColors.PrimaryText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp,
                )
            }
        }
    }
}
