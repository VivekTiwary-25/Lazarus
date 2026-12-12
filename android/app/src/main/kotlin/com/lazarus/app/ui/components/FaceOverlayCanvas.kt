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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.VsrDimensions
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Builds a graceful symmetric lip outline centred on [center] with the mouth corners at
 * (center.x - [rx], center.y) and (center.x + [rx], center.y): an upper cupid's-bow pair of
 * cubic Beziers plus one smooth lower-lip Bezier. Caller applies any rotation.
 * Shared by the live [FaceOverlayCanvas] and the static [IdleFaceMeshIllustration].
 */
internal fun buildLipOutlinePath(center: Offset, rx: Float, ry: Float): Path {
    val cx = center.x
    val cy = center.y
    return Path().apply {
        moveTo(cx - rx, cy)
        // Upper lip, left half -> cupid's bow dip
        cubicTo(
            cx - rx * 0.55f, cy - ry * 1.05f,
            cx - rx * 0.20f, cy - ry * 1.02f,
            cx, cy - ry * 0.62f,
        )
        // Upper lip, right half
        cubicTo(
            cx + rx * 0.20f, cy - ry * 1.02f,
            cx + rx * 0.55f, cy - ry * 1.05f,
            cx + rx, cy,
        )
        // Smooth full lower lip back to the left corner
        cubicTo(
            cx + rx * 0.60f, cy + ry * 1.32f,
            cx - rx * 0.60f, cy + ry * 1.32f,
            cx - rx, cy,
        )
        close()
    }
}

/**
 * Calm camera overlay drawn in mirrored FILL_CENTER preview coordinates:
 * - Subtle warm viewfinder corner brackets
 * - Optional face box (Recorder only, [showFaceBox])
 * - 9 landmark dots with warm halo + cream rim + teal core
 * - Live soft lip outline glow driven by real `lipMotionEnergy` while V-VAD listens/captures
 * - Optional small dwell rings at the eyes while gaze-confirming
 * - Optional 96x96 mouth crop inset ([showMouthCropPreview]) and status pill ([showStatusBadge])
 *
 * ZERO looping animation: every visual is a pure function of the latest telemetry frame.
 */
@Composable
fun FaceOverlayCanvas(
    telemetry: FrameTelemetry?,
    frameAspect: Float,
    showMouthCropPreview: Boolean,
    modifier: Modifier = Modifier,
    showStatusBadge: Boolean = false,
    showFaceBox: Boolean = false,
    isListeningLips: Boolean = false,
    isCapturingLips: Boolean = false,
    gazeState: GazeUiState? = null,
    isGazeConfirming: Boolean = false,
) {
    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // 1. Subtle warm viewfinder corner brackets
            val pad = 12.dp.toPx()
            val len = 18.dp.toPx()
            val bracketStroke = 2.2.dp.toPx()
            val bracketColor = LazarusColors.SolidPanel.copy(alpha = 0.55f)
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

            val dots = telemetry.nineNeutralDotsNorm
            val hasAllDots = dots.size >= 18
            fun dot(index: Int): Offset = Offset(mapX(dots[index * 2]), mapY(dots[index * 2 + 1]))

            val lipsActive = isListeningLips || isCapturingLips

            // 3a. Ultra-subtle jawline / cheek hairlines between key anchors
            if (hasAllDots) {
                val hairColor = LazarusColors.SolidPanel.copy(alpha = 0.14f)
                val hairStroke = 1.dp.toPx()
                val chain = intArrayOf(2, 4, 6, 8, 7, 5, 3)
                for (k in 1 until chain.size) {
                    drawLine(hairColor, dot(chain[k - 1]), dot(chain[k]), hairStroke, StrokeCap.Round)
                }
                drawLine(hairColor, dot(0), dot(1), hairStroke, StrokeCap.Round)
            }

            // 4. Soft lip outline glow while V-VAD is listening / capturing (driven by live lip motion).
            if (lipsActive && telemetry.lipsTracked && hasAllDots) {
                val p6 = dot(6)
                val p7 = dot(7)
                // Normalize so `left` is the smaller x to avoid an upside-down lip after mirroring.
                val left = if (p6.x <= p7.x) p6 else p7
                val right = if (p6.x <= p7.x) p7 else p6
                val dx = right.x - left.x
                val dy = right.y - left.y
                val dist = hypot(dx, dy)
                if (dist > 4f) {
                    val mid = Offset((left.x + right.x) * 0.5f, (left.y + right.y) * 0.5f)
                    val rx = dist * 0.54f
                    val ry = rx * (0.34f + (telemetry.lipMotionEnergy * 2.2f).coerceIn(0f, 0.26f))
                    val thetaDeg = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
                    val lipPath = buildLipOutlinePath(mid, rx, ry)
                    rotate(degrees = thetaDeg, pivot = mid) {
                        drawPath(
                            path = lipPath,
                            color = LazarusColors.Teal.copy(alpha = if (isCapturingLips) 0.45f else 0.24f),
                            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        drawPath(
                            path = lipPath,
                            color = LazarusColors.WarmBlobTeal.copy(alpha = if (isCapturingLips) 0.65f else 0.40f),
                            style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                        drawPath(
                            path = lipPath,
                            color = LazarusColors.SolidPanel.copy(alpha = if (isCapturingLips) 0.95f else 0.78f),
                            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                        )
                    }
                }
            }

            // 3b. 9 landmark dots: soft halo + crisp cream rim + calm teal core
            val haloR = 6.5.dp.toPx()
            val warmHaloR = 7.5.dp.toPx()
            val rimR = 4.dp.toPx()
            val coreR = 2.5.dp.toPx()
            val rimColor = LazarusColors.SolidPanel.copy(alpha = 0.92f)
            var i = 0
            while (i + 1 < dots.size) {
                val px = mapX(dots[i])
                val py = mapY(dots[i + 1])
                if (px in 0f..w && py in 0f..h) {
                    val c = Offset(px, py)
                    val dotIndex = i / 2
                    val isMouthCorner = dotIndex == 6 || dotIndex == 7
                    if (isMouthCorner && lipsActive) {
                        drawCircle(LazarusColors.WarmBlobCream.copy(alpha = 0.42f), radius = warmHaloR, center = c)
                        drawCircle(LazarusColors.Teal.copy(alpha = 0.36f), radius = haloR, center = c)
                    } else {
                        drawCircle(LazarusColors.Teal.copy(alpha = 0.24f), radius = haloR, center = c)
                    }
                    drawCircle(rimColor, radius = rimR, center = c)
                    drawCircle(LazarusColors.Teal, radius = coreR, center = c)
                }
                i += 2
            }

            // 5. Small dwell rings at the eyes while gaze-confirming.
            if (isGazeConfirming && gazeState != null && gazeState.dwellProgress > 0.02f &&
                telemetry.eyesTracked && hasAllDots
            ) {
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
                        color = LazarusColors.SolidPanel.copy(alpha = 0.32f),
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

        // 6. Live 96x96 upright un-mirrored mouth crop preview thumbnail (Recorder only)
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

        // 7. "FACE LOCKED" / "FINDING FACE" status pill (Recorder only)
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
