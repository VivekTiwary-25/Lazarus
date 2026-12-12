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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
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

/**
 * Calm, static Warm-Linen face-mesh line art shown in the Word Mode camera panel
 * before the camera starts. Pure Canvas drawing — no bitmaps, no stock imagery and
 * ZERO idle looping animation. The 9 landmark dots mirror the live [FaceOverlayCanvas]
 * anchors (forehead, glabella, temples, cheeks, mouth corners, chin).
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
            // Bottom band reserved for the CTA button + helper subtitle so the mesh is never obscured.
            val reserve = 116.dp.toPx()
            val topPad = 14.dp.toPx()
            val regionH = (size.height - reserve - topPad).coerceAtLeast(size.height * 0.40f)
            drawFaceMesh(topPad = topPad, regionHeight = regionH)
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
                minHeight = 60.dp,
                cornerRadius = 24.dp,
                fontSize = 18.sp,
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

/** Warm Linen vertical gradient + soft static sage/cream glow blobs. */
private fun DrawScope.drawIdleBackdrop() {
    if (size.width <= 0f || size.height <= 0f) return
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(LazarusColors.SolidPanel, LazarusColors.Surface),
        ),
    )
    val maxDim = maxOf(size.width, size.height)
    val tealCenter = Offset(size.width * 0.18f, size.height * 0.22f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                LazarusColors.WarmBlobTeal.copy(alpha = 0.42f),
                LazarusColors.WarmBlobTeal.copy(alpha = 0f),
            ),
            center = tealCenter,
            radius = maxDim * 0.52f,
        ),
        radius = maxDim * 0.52f,
        center = tealCenter,
    )
    val creamCenter = Offset(size.width * 0.86f, size.height * 0.70f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                LazarusColors.WarmBlobCream.copy(alpha = 0.50f),
                LazarusColors.WarmBlobCream.copy(alpha = 0f),
            ),
            center = creamCenter,
            radius = maxDim * 0.55f,
        ),
        radius = maxDim * 0.55f,
        center = creamCenter,
    )
}

private fun DrawScope.drawFaceMesh(topPad: Float, regionHeight: Float) {
    val w = size.width
    if (w <= 0f || regionHeight <= 0f) return

    // Face proportions derived from the canvas bounds (egg-shaped oval: wider brow, softer chin).
    val faceH = minOf(regionHeight * 0.92f, w * 0.80f)
    val faceW = faceH * 0.74f
    val a = faceW / 2f
    val b = faceH / 2f
    val cx = w / 2f
    val top = topPad + (regionHeight - faceH) / 2f
    val cy = top + b

    fun p(rx: Float, ry: Float) = Offset(cx + a * rx, cy + b * ry)

    // Soft sage glow behind the face
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                LazarusColors.WarmBlobSage.copy(alpha = 0.55f),
                LazarusColors.WarmBlobSage.copy(alpha = 0f),
            ),
            center = Offset(cx, cy),
            radius = faceH * 0.72f,
        ),
        radius = faceH * 0.72f,
        center = Offset(cx, cy),
    )

    val meshStroke = 1.1.dp.toPx()
    val contourStroke = 1.8.dp.toPx()
    val meshColor = LazarusColors.FocusRing.copy(alpha = 0.14f)
    val contourColor = LazarusColors.FocusRing.copy(alpha = 0.28f)
    val eyeColor = LazarusColors.FocusRing.copy(alpha = 0.34f)

    // --- Face oval contour (symmetric cubic Beziers) ---
    val oval = Path().apply {
        moveTo(cx, top)
        cubicTo(cx + a * 0.62f, top, cx + a, cy - b * 0.55f, cx + a, cy - b * 0.08f)
        cubicTo(cx + a, cy + b * 0.40f, cx + a * 0.58f, cy + b * 0.92f, cx, cy + b)
        cubicTo(cx - a * 0.58f, cy + b * 0.92f, cx - a, cy + b * 0.40f, cx - a, cy - b * 0.08f)
        cubicTo(cx - a, cy - b * 0.55f, cx - a * 0.62f, top, cx, top)
        close()
    }
    drawPath(oval, color = contourColor, style = Stroke(width = contourStroke, join = StrokeJoin.Round))

    // --- Anchor points (same 9 landmarks as the live overlay) ---
    val forehead = p(0f, -0.78f)
    val glabella = p(0f, -0.30f)
    val templeL = p(-0.90f, -0.30f)
    val templeR = p(0.90f, -0.30f)
    val cheekL = p(-0.60f, 0.18f)
    val cheekR = p(0.60f, 0.18f)
    val mouthL = p(-0.30f, 0.53f)
    val mouthR = p(0.30f, 0.53f)
    val chin = p(0f, 0.90f)
    // Supporting mesh vertices
    val noseTip = p(0f, 0.22f)
    val browLOuter = p(-0.70f, -0.36f)
    val browLPeak = p(-0.42f, -0.49f)
    val browLInner = p(-0.13f, -0.39f)
    val browROuter = p(0.70f, -0.36f)
    val browRPeak = p(0.42f, -0.49f)
    val browRInner = p(0.13f, -0.39f)
    val eyeLCenter = p(-0.40f, -0.18f)
    val eyeRCenter = p(0.40f, -0.18f)

    // --- Delicate low-poly mesh guide lines ---
    val meshEdges = listOf(
        forehead to templeL, forehead to templeR, forehead to glabella,
        forehead to browLPeak, forehead to browRPeak,
        glabella to browLInner, glabella to browRInner,
        browLOuter to templeL, browROuter to templeR,
        templeL to cheekL, templeR to cheekR,
        glabella to noseTip,
        noseTip to cheekL, noseTip to cheekR,
        noseTip to mouthL, noseTip to mouthR,
        cheekL to mouthL, cheekR to mouthR,
        mouthL to chin, mouthR to chin,
        cheekL to eyeLCenter, cheekR to eyeRCenter,
    )
    meshEdges.forEach { (from, to) ->
        drawLine(meshColor, from, to, meshStroke, StrokeCap.Round)
    }

    // Brow arches (soft quadratic curves)
    listOf(Triple(browLOuter, browLPeak, browLInner), Triple(browROuter, browRPeak, browRInner)).forEach { (o, pk, inn) ->
        val brow = Path().apply {
            moveTo(o.x, o.y)
            quadraticTo(pk.x, pk.y - b * 0.04f, inn.x, inn.y)
        }
        drawPath(brow, color = contourColor, style = Stroke(width = meshStroke * 1.4f, cap = StrokeCap.Round))
    }

    // Nose bridge + gentle nose base
    val noseBase = Path().apply {
        moveTo(noseTip.x - a * 0.13f, noseTip.y - b * 0.02f)
        quadraticTo(noseTip.x, noseTip.y + b * 0.06f, noseTip.x + a * 0.13f, noseTip.y - b * 0.02f)
    }
    drawPath(noseBase, color = contourColor, style = Stroke(width = meshStroke * 1.3f, cap = StrokeCap.Round))

    // --- Calm almond eyes with soft iris arcs ---
    val eyeHalfW = a * 0.23f
    val eyeHalfH = b * 0.085f
    listOf(eyeLCenter, eyeRCenter).forEach { e ->
        val almond = Path().apply {
            moveTo(e.x - eyeHalfW, e.y)
            cubicTo(
                e.x - eyeHalfW * 0.45f, e.y - eyeHalfH * 1.35f,
                e.x + eyeHalfW * 0.45f, e.y - eyeHalfH * 1.35f,
                e.x + eyeHalfW, e.y,
            )
            cubicTo(
                e.x + eyeHalfW * 0.45f, e.y + eyeHalfH * 1.15f,
                e.x - eyeHalfW * 0.45f, e.y + eyeHalfH * 1.15f,
                e.x - eyeHalfW, e.y,
            )
            close()
        }
        drawPath(almond, color = eyeColor, style = Stroke(width = contourStroke * 0.85f, join = StrokeJoin.Round))
        val irisR = eyeHalfH * 0.78f
        drawArc(
            color = eyeColor,
            startAngle = 200f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(e.x - irisR, e.y - irisR),
            size = Size(irisR * 2f, irisR * 2f),
            style = Stroke(width = meshStroke * 1.2f, cap = StrokeCap.Round),
        )
    }

    // --- Soft lip contour with glow halo (Lazarus reads lips) ---
    val lipMid = Offset((mouthL.x + mouthR.x) / 2f, (mouthL.y + mouthR.y) / 2f)
    val lipRx = (mouthR.x - mouthL.x) / 2f
    val lipRy = lipRx * 0.40f
    val lipPath = buildLipOutlinePath(lipMid, lipRx, lipRy)
    drawPath(
        lipPath,
        color = LazarusColors.Teal.copy(alpha = 0.18f),
        style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        lipPath,
        color = LazarusColors.Teal.copy(alpha = 0.60f),
        style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    // Gentle lip seam
    val seam = Path().apply {
        moveTo(mouthL.x + lipRx * 0.10f, lipMid.y)
        quadraticTo(lipMid.x, lipMid.y + lipRy * 0.18f, mouthR.x - lipRx * 0.10f, lipMid.y)
    }
    drawPath(seam, color = LazarusColors.Teal.copy(alpha = 0.40f), style = Stroke(width = meshStroke, cap = StrokeCap.Round))

    // --- 9 signature landmark dots (warm rim + calm core) ---
    val haloR = 6.dp.toPx()
    val rimR = 4.dp.toPx()
    val coreR = 2.5.dp.toPx()
    listOf(forehead, glabella, templeL, templeR, cheekL, cheekR, mouthL, mouthR, chin).forEachIndexed { index, c ->
        val isMouth = index == 6 || index == 7
        drawCircle(LazarusColors.Teal.copy(alpha = if (isMouth) 0.22f else 0.14f), radius = haloR, center = c)
        drawCircle(LazarusColors.SolidPanel, radius = rimR, center = c)
        drawCircle(if (isMouth) LazarusColors.Teal else LazarusColors.FocusRing, radius = coreR, center = c)
    }
}
