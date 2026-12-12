package com.lazarus.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.CalibrationStep

internal fun calibrationInstructionFor(step: CalibrationStep): String = when (step) {
    CalibrationStep.CENTER -> "Look at the CENTRE dot"
    CalibrationStep.LEFT -> "Look LEFT"
    CalibrationStep.RIGHT -> "Look RIGHT"
    CalibrationStep.COMPLETE -> "Calibrated ✓"
}

/**
 * Warm Linen calibration sheet. Painted on a static warm backdrop (no Haze sampling, so the
 * live camera is never blurred). The target has NO idle/looping animation: calm concentric
 * rings are static, with only a single one-shot settle when the step changes (skipped under
 * reduced motion). Target geometry (CenterStart / Center / CenterEnd) is unchanged.
 */
@Composable
fun GazeCalibrationOverlay(
    step: CalibrationStep,
    progress: Float,
    faceDetected: Boolean,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val instruction = calibrationInstructionFor(step)
    val targetAlignment = when (step) {
        CalibrationStep.LEFT -> Alignment.CenterStart
        CalibrationStep.RIGHT -> Alignment.CenterEnd
        CalibrationStep.CENTER, CalibrationStep.COMPLETE -> Alignment.Center
    }

    // One-shot settle (0 -> 1) per step change; never loops.
    val settle = remember { Animatable(1f) }
    LaunchedEffect(step, reducedMotion) {
        if (reducedMotion) {
            settle.snapTo(1f)
        } else {
            settle.snapTo(0f)
            settle.animateTo(1f, tween(durationMillis = 450, easing = FastOutSlowInEasing))
        }
    }

    val clampedProgress = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clampedProgress,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 220),
        label = "CalibrationProgress",
    )

    val sheetShape = RoundedCornerShape(26.dp)
    Surface(
        modifier = modifier.fillMaxSize(),
        color = LazarusColors.SolidPanel,
        shape = sheetShape,
        border = BorderStroke(1.dp, LazarusColors.Border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            WarmStaticBlobBackdrop(modifier = Modifier.matchParentSize())
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(LazarusColors.FrostedBackdropOverlay),
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "5-second gaze setup",
                    color = LazarusColors.FocusRing,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = instruction,
                    color = LazarusColors.PrimaryText,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = targetAlignment,
                ) {
                    Canvas(
                        modifier = Modifier
                            .size(72.dp)
                            .semantics { contentDescription = instruction },
                    ) {
                        val s = settle.value
                        // Calm static halo + ring; on step change the outer ring settles inward once.
                        val haloRadius = (30f + (1f - s) * 6f).dp.toPx()
                        drawCircle(
                            color = LazarusColors.FocusRing.copy(alpha = 0.10f),
                            radius = haloRadius,
                        )
                        drawCircle(
                            color = LazarusColors.FocusRing.copy(alpha = 0.35f),
                            radius = 24.dp.toPx(),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                        drawCircle(
                            color = LazarusColors.ClayCardTop1,
                            radius = 18.dp.toPx(),
                        )
                        drawCircle(
                            color = LazarusColors.FocusRing,
                            radius = 12.dp.toPx(),
                        )
                        drawCircle(
                            color = LazarusColors.SpeakLabel,
                            radius = 4.dp.toPx(),
                        )
                    }
                }

                if (!faceDetected) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(LazarusColors.SoftAmberBg)
                            .border(1.5.dp, LazarusColors.SoftAmberBorder, RoundedCornerShape(50))
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = LazarusColors.Amber,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Face not detected — face the camera",
                            color = LazarusColors.PrimaryText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                // Chunky clay progress track.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(LazarusColors.ClayCardDefault)
                        .border(1.dp, LazarusColors.Border, RoundedCornerShape(6.dp))
                        .progressSemantics(clampedProgress),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(animatedProgress)
                            .clip(RoundedCornerShape(6.dp))
                            .background(LazarusColors.FocusRing),
                    )
                }

                LazarusClayButton(
                    text = "Skip (use default)",
                    onClick = onSkip,
                    icon = Icons.Rounded.SkipNext,
                    containerColor = LazarusColors.ClayCardDefault,
                    contentColor = LazarusColors.PrimaryText,
                    borderColor = LazarusColors.Border,
                    minHeight = 52.dp,
                    fontSize = 15.sp,
                )
            }
        }
    }
}
