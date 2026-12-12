package com.lazarus.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.theme.LazarusColors
import kotlin.math.cos
import kotlin.math.sin

private val CompanionHoneyGold = Color(0xFFD49B35)
private val CompanionCheekRose = Color(0xFFF3B8B0)

/**
 * Friendly, warm sci-fi companion shown in the Word Mode camera panel before the camera
 * starts: a chubby ceramic helper-bot with a mint visor, big sparkly eyes, rosy cheeks and a
 * gentle smile, inside a soft orbital scanner halo, plus a tiny speech-wave bubble (silent
 * speech turning into voice).
 *
 * Pure Canvas drawing — no bitmaps, no stock imagery and ZERO idle looping animation.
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
            drawIdleBackdrop()
            // Bottom band reserved for the CTA button + helper subtitle so the companion is never obscured.
            val reserve = 124.dp.toPx()
            val topPad = 12.dp.toPx()
            val regionH = (size.height - reserve - topPad).coerceAtLeast(size.height * 0.40f)
            drawCompanionScene(topPad = topPad, regionHeight = regionH)
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LazarusClayButton(
                text = "Tap to Start",
                onClick = onStartCamera,
                modifier = Modifier.widthIn(min = 220.dp, max = 360.dp),
                icon = Icons.Rounded.Videocam,
                minHeight = 64.dp,
                cornerRadius = 30.dp,
                fontSize = 19.sp,
                borderColor = Color.Transparent,
            )
            Text(
                text = "5 s eye setup, then lip reading",
                color = LazarusColors.SecondaryText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Cream-to-warm-linen vertical gradient + soft static sage / peach-cream glow blobs. */
private fun DrawScope.drawIdleBackdrop() {
    if (size.width <= 0f || size.height <= 0f) return
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(LazarusColors.SolidPanel, LazarusColors.Surface),
        ),
    )
    val maxDim = maxOf(size.width, size.height)
    drawSoftBlob(
        color = LazarusColors.WarmBlobSage,
        alpha = 0.55f,
        center = Offset(size.width * 0.16f, size.height * 0.20f),
        radius = maxDim * 0.50f,
    )
    drawSoftBlob(
        color = LazarusColors.WarmBlobCream,
        alpha = 0.55f,
        center = Offset(size.width * 0.88f, size.height * 0.68f),
        radius = maxDim * 0.52f,
    )
}

private fun DrawScope.drawSoftBlob(color: Color, alpha: Float, center: Offset, radius: Float) {
    if (radius <= 0f) return
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)),
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )
}

private fun DrawScope.drawCompanionScene(topPad: Float, regionHeight: Float) {
    val w = size.width
    if (w <= 0f || regionHeight <= 0f) return

    // Orbit radius drives every proportion so the scene scales cleanly on any panel size.
    val r = minOf(regionHeight * 0.46f, w * 0.36f)
    if (r <= 0f) return
    val cx = w / 2f
    val cy = topPad + regionHeight / 2f
    val center = Offset(cx, cy)

    // --- Soft aura glow directly behind the companion ---
    drawSoftBlob(color = LazarusColors.WarmBlobTeal, alpha = 0.45f, center = center, radius = r * 1.25f)

    // --- Orbital scanner halo ---
    val thin = 1.4.dp.toPx()
    drawCircle(
        color = LazarusColors.Teal.copy(alpha = 0.16f),
        radius = r * 0.80f,
        center = center,
        style = Stroke(width = thin),
    )
    drawCircle(
        color = LazarusColors.Teal.copy(alpha = 0.16f),
        radius = r * 0.92f,
        center = center,
        style = Stroke(width = thin),
    )
    // Dashed outer orbit arc, leaving a gap where the speech bubble floats (upper-right).
    val orbitR = r * 1.04f
    drawArc(
        color = LazarusColors.FocusRing.copy(alpha = 0.22f),
        startAngle = 345f,
        sweepAngle = 290f,
        useCenter = false,
        topLeft = Offset(cx - orbitR, cy - orbitR),
        size = Size(orbitR * 2f, orbitR * 2f),
        style = Stroke(
            width = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 7.dp.toPx())),
        ),
    )
    // Tiny floating orbital dots riding the orbits.
    listOf(
        Triple(150f, r * 1.04f, 0.45f),
        Triple(205f, r * 0.92f, 0.35f),
        Triple(62f, r * 1.04f, 0.40f),
    ).forEach { (deg, radius, alpha) ->
        val rad = Math.toRadians(deg.toDouble())
        drawCircle(
            color = LazarusColors.Teal.copy(alpha = alpha),
            radius = 2.6.dp.toPx(),
            center = Offset(cx + radius * cos(rad).toFloat(), cy + radius * sin(rad).toFloat()),
        )
    }

    // --- 4 rounded viewfinder corner brackets framing the companion ---
    val bOff = r * 1.08f
    val bLen = r * 0.20f
    val bStroke = 2.2.dp.toPx()
    val bColor = LazarusColors.FocusRing.copy(alpha = 0.35f)
    listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f).forEach { (sx, sy) ->
        val corner = Offset(cx + sx * bOff, cy + sy * bOff)
        drawLine(bColor, corner, Offset(corner.x - sx * bLen, corner.y), bStroke, StrokeCap.Round)
        drawLine(bColor, corner, Offset(corner.x, corner.y - sy * bLen), bStroke, StrokeCap.Round)
    }

    // --- 4-point star sparkles ---
    drawSparkle(Offset(cx - r * 1.14f, cy - r * 0.52f), r * 0.11f, LazarusColors.Teal.copy(alpha = 0.45f))
    drawSparkle(Offset(cx + r * 1.18f, cy + r * 0.32f), r * 0.085f, CompanionHoneyGold.copy(alpha = 0.45f))
    drawSparkle(Offset(cx - r * 0.98f, cy + r * 0.74f), r * 0.07f, CompanionHoneyGold.copy(alpha = 0.45f))
    drawSparkle(Offset(cx - r * 0.60f, cy - r * 0.62f), r * 0.06f, LazarusColors.Teal.copy(alpha = 0.45f))

    // --- Companion head geometry ---
    val headW = r * 1.15f
    val headH = headW / 1.16f
    val headLeft = cx - headW / 2f
    val headTop = cy - headH / 2f + r * 0.06f
    val headCy = headTop + headH / 2f
    val headCorner = CornerRadius(headH * 0.46f, headH * 0.46f)
    val outline = LazarusColors.FocusRing.copy(alpha = 0.35f)
    val outlineStroke = 2.2.dp.toPx()

    // Soft clay contact shadow beneath the head.
    drawOval(
        color = LazarusColors.ClayShadow.copy(alpha = 0.10f),
        topLeft = Offset(cx - headW * 0.40f, headTop + headH * 0.94f),
        size = Size(headW * 0.80f, headH * 0.14f),
    )

    // Antenna sprout (drawn first so the stem tucks behind the head).
    val antennaBaseY = headTop + headH * 0.04f
    val antennaTipY = headTop - headH * 0.20f
    drawLine(
        color = LazarusColors.FocusRing.copy(alpha = 0.45f),
        start = Offset(cx, antennaBaseY),
        end = Offset(cx, antennaTipY),
        strokeWidth = outlineStroke,
        cap = StrokeCap.Round,
    )
    val bulbR = headH * 0.065f
    drawCircle(LazarusColors.Teal, radius = bulbR, center = Offset(cx, antennaTipY))
    drawCircle(
        Color.White.copy(alpha = 0.85f),
        radius = bulbR * 0.34f,
        center = Offset(cx - bulbR * 0.32f, antennaTipY - bulbR * 0.32f),
    )

    // Mint ear-pods / headphone nubs on both sides (behind the head).
    val podW = headW * 0.13f
    val podH = headH * 0.40f
    listOf(-1f, 1f).forEach { side ->
        val podCx = cx + side * (headW / 2f + podW * 0.18f)
        val podTopLeft = Offset(podCx - podW / 2f, headCy - podH / 2f)
        val podCorner = CornerRadius(podW / 2f, podW / 2f)
        drawRoundRect(
            color = LazarusColors.ClayCardTop1,
            topLeft = podTopLeft,
            size = Size(podW, podH),
            cornerRadius = podCorner,
        )
        drawRoundRect(
            color = outline,
            topLeft = podTopLeft,
            size = Size(podW, podH),
            cornerRadius = podCorner,
            style = Stroke(width = outlineStroke * 0.9f),
        )
        drawCircle(
            color = LazarusColors.Teal,
            radius = podW * 0.17f,
            center = Offset(podCx + side * podW * 0.14f, headCy),
        )
    }

    // Warm ceramic head with a subtle clay bottom shade.
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(LazarusColors.SolidPanel, LazarusColors.SolidPanel, LazarusColors.ClayCardDefault),
            startY = headTop,
            endY = headTop + headH,
        ),
        topLeft = Offset(headLeft, headTop),
        size = Size(headW, headH),
        cornerRadius = headCorner,
    )
    drawRoundRect(
        color = outline,
        topLeft = Offset(headLeft, headTop),
        size = Size(headW, headH),
        cornerRadius = headCorner,
        style = Stroke(width = outlineStroke),
    )

    // Mint-glass visor screen with a glossy top-left sheen.
    val visorW = headW * 0.78f
    val visorH = headH * 0.60f
    val visorLeft = cx - visorW / 2f
    val visorCy = headCy - headH * 0.03f
    val visorTop = visorCy - visorH / 2f
    drawRoundRect(
        color = LazarusColors.ClayCardTop1.copy(alpha = 0.65f),
        topLeft = Offset(visorLeft, visorTop),
        size = Size(visorW, visorH),
        cornerRadius = CornerRadius(visorH * 0.48f, visorH * 0.48f),
    )
    val sheenInset = visorH * 0.12f
    drawArc(
        color = Color.White.copy(alpha = 0.75f),
        startAngle = 192f,
        sweepAngle = 42f,
        useCenter = false,
        topLeft = Offset(visorLeft + sheenInset, visorTop + sheenInset),
        size = Size(visorW - sheenInset * 2f, visorH - sheenInset * 2f),
        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round),
    )

    // Big friendly pill eyes with sparkle catchlights.
    val eyeW = visorH * 0.22f
    val eyeH = visorH * 0.40f
    val eyeCy = visorCy - visorH * 0.05f
    val eyeDx = visorW * 0.20f
    listOf(-1f, 1f).forEach { side ->
        val eyeCx = cx + side * eyeDx
        val eyeLeft = eyeCx - eyeW / 2f
        val eyeTop = eyeCy - eyeH / 2f
        drawRoundRect(
            color = LazarusColors.ClaySpeakButton,
            topLeft = Offset(eyeLeft, eyeTop),
            size = Size(eyeW, eyeH),
            cornerRadius = CornerRadius(eyeW / 2f, eyeW / 2f),
        )
        drawCircle(
            Color.White,
            radius = eyeW * 0.24f,
            center = Offset(eyeLeft + eyeW * 0.36f, eyeTop + eyeH * 0.28f),
        )
        drawCircle(
            Color.White,
            radius = eyeW * 0.11f,
            center = Offset(eyeLeft + eyeW * 0.66f, eyeTop + eyeH * 0.66f),
        )

        // Rosy cheek nestled just below and slightly outside each eye.
        val cheekW = eyeW * 1.25f
        val cheekH = eyeW * 0.62f
        val cheekCx = eyeCx + side * eyeW * 0.40f
        val cheekCy = eyeTop + eyeH + cheekH * 0.55f
        drawOval(
            color = CompanionCheekRose.copy(alpha = 0.62f),
            topLeft = Offset(cheekCx - cheekW / 2f, cheekCy - cheekH / 2f),
            size = Size(cheekW, cheekH),
        )
    }

    // Sweet gentle U-smile centred between the cheeks.
    val smileHalfW = visorW * 0.075f
    val smileY = eyeCy + eyeH * 0.62f
    val smile = Path().apply {
        moveTo(cx - smileHalfW, smileY)
        quadraticTo(cx, smileY + smileHalfW * 1.1f, cx + smileHalfW, smileY)
    }
    drawPath(
        smile,
        color = LazarusColors.FocusRing,
        style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    // --- Tiny speech-wave bubble hovering upper-right (silent speech -> voice) ---
    drawSpeechBubble(center = Offset(cx + r * 0.84f, cy - r * 0.74f), r = r)
}

/** Clean 4-point star built from four concave quadratic curves. */
private fun DrawScope.drawSparkle(center: Offset, radius: Float, color: Color) {
    if (radius <= 0f) return
    val pinch = radius * 0.16f
    val x = center.x
    val y = center.y
    val star = Path().apply {
        moveTo(x, y - radius)
        quadraticTo(x + pinch, y - pinch, x + radius, y)
        quadraticTo(x + pinch, y + pinch, x, y + radius)
        quadraticTo(x - pinch, y + pinch, x - radius, y)
        quadraticTo(x - pinch, y - pinch, x, y - radius)
        close()
    }
    drawPath(star, color = color)
}

private fun DrawScope.drawSpeechBubble(center: Offset, r: Float) {
    val bw = r * 0.44f
    val bh = r * 0.30f
    val left = center.x - bw / 2f
    val top = center.y - bh / 2f
    val corner = CornerRadius(bh * 0.48f, bh * 0.48f)
    val outline = LazarusColors.FocusRing.copy(alpha = 0.35f)
    val stroke = 1.8.dp.toPx()

    // Small rounded tail pointing down-left toward the companion.
    val tail = Path().apply {
        moveTo(left + bw * 0.22f, top + bh * 0.80f)
        lineTo(left + bw * 0.04f, top + bh * 1.30f)
        lineTo(left + bw * 0.42f, top + bh * 0.92f)
        close()
    }
    drawPath(tail, color = LazarusColors.SolidPanel)
    drawPath(tail, color = outline, style = Stroke(width = stroke, join = StrokeJoin.Round))

    drawRoundRect(
        color = LazarusColors.SolidPanel,
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = corner,
    )
    drawRoundRect(
        color = outline,
        topLeft = Offset(left, top),
        size = Size(bw, bh),
        cornerRadius = corner,
        style = Stroke(width = stroke),
    )

    // 3 calm-teal sound-wave bars.
    val barStroke = (bw * 0.10f).coerceAtLeast(2.dp.toPx())
    val innerH = bh * 0.56f
    listOf(-1 to 0.45f, 0 to 0.95f, 1 to 0.62f).forEach { (slot, frac) ->
        val bx = center.x + slot * bw * 0.22f
        val half = innerH * frac / 2f
        drawLine(
            color = if (slot == 0) LazarusColors.ClaySpeakButton else LazarusColors.Teal,
            start = Offset(bx, center.y - half),
            end = Offset(bx, center.y + half),
            strokeWidth = barStroke,
            cap = StrokeCap.Round,
        )
    }
}
