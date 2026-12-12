package com.lazarus.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// --- Concept 1 palette (self-contained; dark calm-teal viewfinder) ---
private val ViewfinderTop = Color(0xFF0E2F2D)
private val ViewfinderMid = Color(0xFF123A37)
private val ViewfinderBottom = Color(0xFF0B2624)
private val AmbientGlow = Color(0xFF1F6A62)
private val LineInk = Color(0xFFEDF4F2)
private val MouthInk = Color(0xFFC5DDD9)
private val FacePlate = Color(0xFF133E3B)
private val ScanTeal = Color(0xFF35D1C3)
private val ScanCore = Color(0xFF7CF0E4)
private val ScanGlow = Color(0xFF2EC4B6)
private val BadgeFill = Color(0xFF25A598)
private val BadgeInk = Color(0xFF0D2C2A)
private val CtaTeal = Color(0xFF1F6A62)
private val HelperInk = Color(0xFFA5C5C0)

/** Cubic-Bézier factor that makes a quarter-circle elbow. */
private const val ArcKappa = 0.5523f

/**
 * Concept 1 — Precision Face-ID Scanner. Shown in the Word Mode camera panel before the
 * camera starts: four rounded viewfinder brackets frame a calm head-and-shoulders outline.
 * A teal scan bar crosses it at eye level, and a ready-check badge sits in the lower-right corner.
 *
 * Pure Canvas drawing: no bitmaps, no stock imagery and ZERO idle looping animation.
 */
@Composable
fun IdleFaceMeshIllustration(
    onStartCamera: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .semantics { contentDescription = "Start camera and lip reading" }
            .clickable(role = Role.Button, onClick = onStartCamera),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawViewfinderBackdrop()
            // Bottom band reserved for the CTA button + helper subtitle so the scanner never collides with it.
            val reserve = 116.dp.toPx()
            val topPad = 14.dp.toPx()
            val regionH = size.height - reserve - topPad
            drawScannerScene(topPad = topPad, regionHeight = regionH)
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LazarusClayButton(
                text = "Tap to Start",
                onClick = onStartCamera,
                modifier = Modifier.fillMaxWidth().widthIn(max = 320.dp),
                icon = Icons.Rounded.PhotoCamera,
                containerColor = CtaTeal,
                contentColor = Color.White,
                borderColor = Color.Transparent,
                minHeight = 60.dp,
                cornerRadius = 30.dp,
                fontSize = 18.sp,
            )
            Text(
                text = "5 s eye setup, then lip reading",
                color = HelperInk,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Deep pine-teal vertical gradient filling the whole panel. */
private fun DrawScope.drawViewfinderBackdrop() {
    if (size.width <= 0f || size.height <= 0f) return
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(ViewfinderTop, ViewfinderMid, ViewfinderBottom),
        ),
    )
}

private fun DrawScope.drawScannerScene(topPad: Float, regionHeight: Float) {
    val w = size.width
    if (w <= 0f || regionHeight <= 0f) return

    // Side of the square scanner region; every proportion below derives from it.
    val s = minOf(regionHeight * 0.92f, w * 0.72f)
    if (s < 48.dp.toPx()) return
    val cx = w / 2f
    val cy = topPad + regionHeight / 2f
    val left = cx - s / 2f
    val top = cy - s / 2f

    // --- Soft static ambient glow behind the silhouette ---
    val glowR = s * 0.78f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(AmbientGlow.copy(alpha = 0.26f), AmbientGlow.copy(alpha = 0f)),
            center = Offset(cx, cy),
            radius = glowR,
        ),
        radius = glowR,
        center = Offset(cx, cy),
    )

    // Helpers mapping fractions of the scanner square to pixels.
    fun x(f: Float) = cx + f * s
    fun y(f: Float) = top + f * s

    // --- Head geometry ---
    val hw = 0.20f // half head width (fraction of s)
    val headTopF = 0.12f
    val chinF = 0.64f
    val scanF = 0.37f
    val headPath = buildHeadPath(cx = cx, s = s, top = top, hw = hw, headTopF = headTopF, chinF = chinF)

    val lineStroke = 2.7.dp.toPx()
    val roundStroke = Stroke(width = lineStroke, cap = StrokeCap.Round, join = StrokeJoin.Round)

    // --- Neck + shoulders (drawn first so the face plate hides the tops of the neck lines) ---
    val bodyBrush = Brush.verticalGradient(
        colors = listOf(LineInk, LineInk.copy(alpha = 0.35f)),
        startY = y(chinF - 0.02f),
        endY = y(0.92f),
    )
    listOf(-1f, 1f).forEach { side ->
        val body = Path().apply {
            moveTo(x(side * 0.092f), y(chinF - 0.05f))
            lineTo(x(side * 0.096f), y(0.72f))
            cubicTo(
                x(side * 0.105f), y(0.77f),
                x(side * 0.22f), y(0.765f),
                x(side * 0.27f), y(0.83f),
            )
            quadraticTo(x(side * 0.29f), y(0.87f), x(side * 0.295f), y(0.92f))
        }
        drawPath(body, brush = bodyBrush, style = roundStroke)
    }

    // --- Ears, tucked below the scan line (face plate covers their inner ends) ---
    listOf(-1f, 1f).forEach { side ->
        val ear = Path().apply {
            moveTo(x(side * hw * 0.96f), y(0.405f))
            cubicTo(
                x(side * hw * 1.22f), y(0.392f),
                x(side * hw * 1.25f), y(0.492f),
                x(side * hw * 0.88f), y(0.488f),
            )
        }
        drawPath(ear, color = LineInk, style = roundStroke)
    }

    // --- Face plate: a faint lift over the backdrop that also masks overlaps ---
    drawPath(headPath, color = FacePlate)

    // --- Static volumetric scan glow, clipped to the face ---
    val scanY = y(scanF)
    clipPath(headPath) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(ScanGlow.copy(alpha = 0.28f), ScanGlow.copy(alpha = 0f)),
                startY = scanY,
                endY = scanY + s * 0.40f,
            ),
            topLeft = Offset(x(-0.5f), scanY),
            size = Size(s, s * 0.40f),
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(ScanGlow.copy(alpha = 0f), ScanGlow.copy(alpha = 0.16f)),
                startY = scanY - s * 0.08f,
                endY = scanY,
            ),
            topLeft = Offset(x(-0.5f), scanY - s * 0.08f),
            size = Size(s, s * 0.08f),
        )
    }

    // --- Head outline ---
    drawPath(headPath, color = LineInk, style = roundStroke)

    // --- Calm neutral mouth line (no eyes, nose or cheeks) ---
    val mouthY = y(0.555f)
    val mouth = Path().apply {
        moveTo(x(-0.055f), mouthY)
        quadraticTo(cx, mouthY + s * 0.006f, x(0.055f), mouthY)
    }
    drawPath(
        mouth,
        color = MouthInk.copy(alpha = 0.78f),
        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // --- Biometric scan bar across eye / temple level ---
    val scanStart = Offset(x(-0.30f), scanY)
    val scanEnd = Offset(x(0.30f), scanY)
    // Soft horizontal bloom, fading out at both ends.
    drawLine(
        brush = Brush.horizontalGradient(
            colors = listOf(
                ScanTeal.copy(alpha = 0f),
                ScanTeal.copy(alpha = 0.26f),
                ScanTeal.copy(alpha = 0.26f),
                ScanTeal.copy(alpha = 0f),
            ),
            startX = x(-0.36f),
            endX = x(0.36f),
        ),
        start = Offset(x(-0.36f), scanY),
        end = Offset(x(0.36f), scanY),
        strokeWidth = 10.dp.toPx(),
        cap = StrokeCap.Round,
    )
    drawLine(ScanTeal, scanStart, scanEnd, strokeWidth = 2.8.dp.toPx(), cap = StrokeCap.Round)
    drawLine(
        ScanCore.copy(alpha = 0.7f),
        Offset(x(-0.27f), scanY),
        Offset(x(0.27f), scanY),
        strokeWidth = 1.2.dp.toPx(),
        cap = StrokeCap.Round,
    )

    // --- Four rounded viewfinder corner brackets ---
    drawCornerBrackets(left = left, top = top, side = s)

    // --- Ready-check badge, lower-right inside the bracket ---
    drawReadyBadge(center = Offset(x(0.395f), y(0.895f)), radius = s * 0.065f)
}

/**
 * Closed head outline: semicircular cranium dome, sides that taper smoothly into the jaw,
 * and a softly rounded chin. Symmetric about [cx].
 */
private fun buildHeadPath(cx: Float, s: Float, top: Float, hw: Float, headTopF: Float, chinF: Float): Path {
    val r = hw * s
    val headTop = top + headTopF * s
    val domeCy = headTop + r
    val chinY = top + chinF * s
    val jawSpan = chinY - domeCy
    val chinHalf = r * 0.30f
    return Path().apply {
        moveTo(cx - r, domeCy)
        arcTo(
            rect = Rect(cx - r, headTop, cx + r, headTop + 2f * r),
            startAngleDegrees = 180f,
            sweepAngleDegrees = 180f,
            forceMoveTo = false,
        )
        // Right side: near-vertical temple flowing into a tapered jaw.
        cubicTo(
            cx + r, domeCy + jawSpan * 0.55f,
            cx + r * 0.70f, chinY - jawSpan * 0.04f,
            cx + chinHalf, chinY - jawSpan * 0.01f,
        )
        // Rounded chin.
        quadraticTo(cx, chinY + jawSpan * 0.035f, cx - chinHalf, chinY - jawSpan * 0.01f)
        // Left side, mirrored.
        cubicTo(
            cx - r * 0.70f, chinY - jawSpan * 0.04f,
            cx - r, domeCy + jawSpan * 0.55f,
            cx - r, domeCy,
        )
        close()
    }
}

/** Face-ID-style brackets: straight arms joined by a smooth quarter-circle elbow. */
private fun DrawScope.drawCornerBrackets(left: Float, top: Float, side: Float) {
    val arm = side * 0.20f
    val rc = side * 0.085f
    val k = 1f - ArcKappa
    val stroke = Stroke(width = 3.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    val half = side / 2f
    val cx = left + half
    val cy = top + half
    listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f).forEach { (sx, sy) ->
        val px = cx + sx * half
        val py = cy + sy * half
        val bracket = Path().apply {
            moveTo(px, py - sy * arm)
            lineTo(px, py - sy * rc)
            cubicTo(
                px, py - sy * rc * k,
                px - sx * rc * k, py,
                px - sx * rc, py,
            )
            lineTo(px - sx * arm, py)
        }
        drawPath(bracket, color = LineInk, style = stroke)
    }
}

/** Solid calm-teal disc with a crisp dark checkmark. */
private fun DrawScope.drawReadyBadge(center: Offset, radius: Float) {
    if (radius <= 0f) return
    drawCircle(BadgeFill, radius = radius, center = center)
    val check = Path().apply {
        moveTo(center.x - radius * 0.42f, center.y + radius * 0.02f)
        lineTo(center.x - radius * 0.12f, center.y + radius * 0.32f)
        lineTo(center.x + radius * 0.44f, center.y - radius * 0.30f)
    }
    drawPath(
        check,
        color = BadgeInk,
        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}
