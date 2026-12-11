package com.lazarus.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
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

@Composable
fun GazeCalibrationOverlay(
    step: CalibrationStep,
    progress: Float,
    faceDetected: Boolean,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pulse by rememberInfiniteTransition(label = "Calibration glow").animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "Target pulse",
    )
    val instruction = calibrationInstructionFor(step)
    val targetAlignment = when (step) {
        CalibrationStep.LEFT -> Alignment.CenterStart
        CalibrationStep.RIGHT -> Alignment.CenterEnd
        CalibrationStep.CENTER, CalibrationStep.COMPLETE -> Alignment.Center
    }
    Surface(
        modifier = modifier.fillMaxSize(),
        color = LazarusColors.Navy.copy(alpha = 0.96f),
        shape = RoundedCornerShape(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("5-second gaze setup", color = LazarusColors.Teal, fontSize = 14.sp)
            Text(
                text = instruction,
                color = LazarusColors.CardWhite,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = targetAlignment) {
                Canvas(
                    modifier = Modifier.size(72.dp).semantics { contentDescription = instruction },
                ) {
                    drawCircle(LazarusColors.Teal.copy(alpha = 0.08f + pulse * 0.10f), radius = (28f + pulse * 6f).dp.toPx())
                    drawCircle(LazarusColors.Teal.copy(alpha = 0.2f + pulse * 0.1f), radius = 23.dp.toPx())
                    drawCircle(LazarusColors.Teal, radius = 12.dp.toPx())
                    drawCircle(LazarusColors.Navy, radius = 4.dp.toPx())
                }
            }
            if (!faceDetected) {
                Surface(color = LazarusColors.SoftAmberBg, shape = RoundedCornerShape(12.dp)) {
                    Text(
                        "Face not detected — face the camera",
                        modifier = Modifier.padding(12.dp),
                        color = LazarusColors.Navy,
                        textAlign = TextAlign.Center,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = LazarusColors.Teal,
                trackColor = LazarusColors.MutedText,
            )
            TextButton(onClick = onSkip) {
                Text("Skip (use default)", color = LazarusColors.CardWhite, fontSize = 14.sp)
            }
        }
    }
}
