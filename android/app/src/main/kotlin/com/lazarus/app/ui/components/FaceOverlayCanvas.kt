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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.VsrDimensions

/**
 * Hero-spec camera overlay matching Lazarus_Hero.jpg:
 * - Subtle viewfinder corner brackets
 * - Teal face box + "FACE LOCKED" badge
 * - 9 subtle teal dots with white rims (mapped to mirrored FILL_CENTER front preview)
 * - Optional live 96x96 mouth crop inset (upright, un-mirrored) for direct visual sanity checks
 */
@Composable
fun FaceOverlayCanvas(
    telemetry: FrameTelemetry?,
    frameAspect: Float,
    showMouthCropPreview: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Outer white viewfinder corner brackets
            val pad = 12.dp.toPx()
            val len = 18.dp.toPx()
            val bracketStroke = 2.dp.toPx()
            val bracketColor = Color.White.copy(alpha = 0.65f)
            // Top-left
            drawLine(bracketColor, Offset(pad, pad), Offset(pad + len, pad), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(pad, pad), Offset(pad, pad + len), bracketStroke, StrokeCap.Round)
            // Top-right
            drawLine(bracketColor, Offset(w - pad, pad), Offset(w - pad - len, pad), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(w - pad, pad), Offset(w - pad, pad + len), bracketStroke, StrokeCap.Round)
            // Bottom-left
            drawLine(bracketColor, Offset(pad, h - pad), Offset(pad + len, h - pad), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(pad, h - pad), Offset(pad, h - pad - len), bracketStroke, StrokeCap.Round)
            // Bottom-right
            drawLine(bracketColor, Offset(w - pad, h - pad), Offset(w - pad - len, h - pad), bracketStroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(w - pad, h - pad), Offset(w - pad, h - pad - len), bracketStroke, StrokeCap.Round)

            if (telemetry == null || !telemetry.faceDetected) return@Canvas

            // Map upright un-mirrored normalized coords [0,1] into mirrored FILL_CENTER PreviewView coords.
            val viewAspect = if (h > 0f) w / h else frameAspect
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

            // Teal face bounding box
            if (telemetry.faceBoxNorm.size == 4) {
                val leftRaw = mapX(telemetry.faceBoxNorm[2]) // mirrored
                val rightRaw = mapX(telemetry.faceBoxNorm[0])
                val top = mapY(telemetry.faceBoxNorm[1]).coerceIn(6f, h - 6f)
                val bottom = mapY(telemetry.faceBoxNorm[3]).coerceIn(6f, h - 6f)
                val left = leftRaw.coerceIn(6f, w - 6f)
                val right = rightRaw.coerceIn(6f, w - 6f)
                if (right > left + 12f && bottom > top + 12f) {
                    val boxStroke = 2.5.dp.toPx()
                    drawRect(
                        color = LazarusColors.Teal,
                        topLeft = Offset(left, top),
                        size = androidx.compose.ui.geometry.Size(right - left, bottom - top),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = boxStroke),
                    )
                }
            }

            // 9 neutral teal dots with crisp white rims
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
        }

        // Live 96x96 upright un-mirrored mouth crop preview thumbnail (top-left)
        val cropBytes = telemetry?.mouthCrop96Gray
        if (showMouthCropPreview && cropBytes != null && cropBytes.size == VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE) {
            val cropBitmap = remember(telemetry.timestampMs) {
                val size = VsrDimensions.MOUTH_ROI_SIZE
                val pixels = IntArray(size * size) { idx ->
                    val v = cropBytes[idx].toInt() and 0xFF
                    (0xFF shl 24) or (v shl 16) or (v shl 8) or v
                }
                Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(LazarusColors.Navy.copy(alpha = 0.8f))
                    .border(1.dp, LazarusColors.Teal, RoundedCornerShape(10.dp))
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
                    color = LazarusColors.Teal,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Bottom-right "FACE LOCKED" / "SEARCHING" pill matching Lazarus_Hero.jpg
        val locked = telemetry?.faceDetected == true
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (locked) LazarusColors.Teal else LazarusColors.Navy.copy(alpha = 0.8f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = if (locked) "FACE LOCKED" else "FINDING FACE",
                color = if (locked) LazarusColors.Navy else Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.7.sp,
            )
        }
    }
}
