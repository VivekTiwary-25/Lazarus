package com.lazarus.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.CalibrationPhase
import com.lazarus.app.ui.CalibrationTarget
import com.lazarus.app.ui.CalibrationTestStatus
import com.lazarus.app.ui.StepwiseCalibrationState
import kotlin.math.floor

// Local Warm Linen palette for the guided calibration surface.
private object CalibrationClay {
    val Linen = Color(0xFFF7F1E6)
    val Card = Color(0xFFFFFBF5)
    val Clay = Color(0xFFDBBEA4)
    val DeepClay = Color(0xFF664632)
    val Ink = Color(0xFF30251F)
    val Border = Color(0xFF8A7564)
    val Track = Color(0xFFD5C7B8)
    val Green = Color(0xFF10321F)
    val SoftGreen = Color(0xFFE6EEDF)
    val Warning = Color(0xFF653C1D)
    val SoftWarning = Color(0xFFF1E1C9)
}

private val TestMiddleTargets = listOf(
    CalibrationTarget.LEFT,
    CalibrationTarget.CENTRE,
    CalibrationTarget.RIGHT,
)

/** Patient-paced setup. Timing, samples, and profile application belong to the session. */
@Composable
fun StepwiseCalibrationOverlay(
    state: StepwiseCalibrationState,
    onReady: () -> Unit,
    onNext: () -> Unit,
    onRedoStep: () -> Unit,
    onRedoCalibration: () -> Unit,
    onTestNext: () -> Unit,
    onDone: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Compose supplies the system animation-duration scale through its coroutine context.
    // Progress is drawn directly, never animated or pulsed a second time by the UI.
    val reducedMotion =
        (rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
    val testing = state.phase == CalibrationPhase.TEST
    val complete = state.phase == CalibrationPhase.COMPLETE

    Surface(modifier = modifier.fillMaxSize(), color = CalibrationClay.Linen) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
            val headerHeight = maxHeight * 0.22f
            val targetHeight = (maxHeight * if (testing) 0.43f else 0.34f)
                .coerceAtLeast(if (testing) 216.dp else 112.dp)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Column(
                    modifier = Modifier.fillMaxWidth().height(headerHeight)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = when {
                            testing -> "Try your gaze"
                            complete -> "Gaze setup complete"
                            else -> "Gaze setup · ${state.target.ordinal + 1} of 4"
                        },
                        modifier = Modifier.semantics { heading() },
                        color = CalibrationClay.Ink,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = when {
                            testing -> state.testTarget?.let { "Look at the highlighted ${it.label()} target" }
                                ?: "All targets checked. You can finish or try again."
                            complete -> "Your gaze settings are ready."
                            else -> state.target.instruction()
                        },
                        color = CalibrationClay.Ink,
                        fontSize = 22.sp,
                        textAlign = TextAlign.Center,
                    )
                }

                if (testing) {
                    CalibrationTestBoard(state, reducedMotion, Modifier.fillMaxWidth().height(targetHeight))
                } else {
                    // Fixed height and alignment across all four capture phases: neither a
                    // warning nor a longer retry message moves the dot while eyes settle.
                    Box(
                        modifier = Modifier.fillMaxWidth().height(targetHeight).padding(8.dp),
                        contentAlignment = state.target.alignment(),
                    ) {
                        CalibrationTargetMarker(state, reducedMotion)
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!complete) {
                        CalibrationStatus(state)
                        if (!state.faceDetected) {
                            CalibrationNotice("Face not detected — face the camera")
                        }
                        state.message?.let { CalibrationNotice(it) }
                    }
                    when (state.phase) {
                        CalibrationPhase.WAIT_READY -> {
                            CalibrationButton("Ready", onReady)
                        }
                        CalibrationPhase.COUNTDOWN, CalibrationPhase.CAPTURING -> Unit
                        CalibrationPhase.CAPTURED -> {
                            CalibrationButton("Next", onNext, enabled = state.captureValid)
                            CalibrationSecondaryButton("Redo step", onRedoStep)
                            if (!state.captureValid || state.message != null) {
                                CalibrationButton("Redo calibration", onRedoCalibration, primary = false)
                            }
                        }
                        CalibrationPhase.TEST -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CalibrationButton(
                                    "Redo calibration", onRedoCalibration,
                                    primary = false, modifier = Modifier.weight(1f),
                                )
                                CalibrationButton(
                                    "Done", onDone, enabled = state.profile != null,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            CalibrationSecondaryButton(
                                "Next target", onTestNext, enabled = state.testTarget != null,
                            )
                        }
                        CalibrationPhase.COMPLETE -> {
                            CalibrationButton("Done", onDone, enabled = state.profile != null)
                            CalibrationSecondaryButton("Redo calibration", onRedoCalibration)
                        }
                    }
                    if (!testing && !complete) {
                        CalibrationSecondaryButton("Skip (use default)", onSkip)
                    }
                }
            }
        }
    }
}

@Composable
private fun CalibrationStatus(state: StepwiseCalibrationState) {
    val captured = state.phase == CalibrationPhase.CAPTURED && state.captureValid
    val text = when (state.phase) {
        CalibrationPhase.WAIT_READY -> "Take your time. Tap Ready when you are comfortable."
        CalibrationPhase.COUNTDOWN -> "Get comfortable. Capture starts after 1."
        CalibrationPhase.CAPTURING -> "Hold your gaze on the dot."
        CalibrationPhase.CAPTURED -> if (captured) "✓ Captured" else "Let's try this step again. Keep your face in view and look at the dot."
        CalibrationPhase.TEST -> "Hold your gaze until the ring fills. Use Next target to move on."
        CalibrationPhase.COMPLETE -> "Your gaze settings are ready."
    }
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = if (captured) CalibrationClay.Green else CalibrationClay.Ink,
        fontSize = if (captured) 24.sp else 20.sp,
        fontWeight = if (captured) FontWeight.Bold else FontWeight.Normal,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun CalibrationNotice(message: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = CalibrationClay.SoftWarning,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, CalibrationClay.Warning),
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = CalibrationClay.Warning,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CalibrationTargetMarker(state: StepwiseCalibrationState, reducedMotion: Boolean) {
    val counting = state.phase == CalibrationPhase.COUNTDOWN
    val capturing = state.phase == CalibrationPhase.CAPTURING
    val captured = state.phase == CalibrationPhase.CAPTURED && state.captureValid
    val progress = when {
        counting && reducedMotion -> (3 - state.countdown.coerceIn(1, 3)) / 3f
        counting || capturing -> motionAwareProgress(state.progress, reducedMotion)
        captured -> 1f
        else -> 0f
    }
    Box(
        modifier = Modifier.size(104.dp).semantics(mergeDescendants = true) {
            contentDescription = "${state.target.label()} target"
            if (counting) liveRegion = LiveRegionMode.Polite
        },
        contentAlignment = Alignment.Center,
    ) {
        if (counting || capturing || captured) {
            CalibrationRing(
                progress = progress,
                description = if (counting) "Countdown" else "Capture progress",
                color = if (captured) CalibrationClay.Green else CalibrationClay.DeepClay,
                modifier = Modifier.fillMaxSize(),
            )
        }
        when {
            counting -> Text(
                text = state.countdown.coerceIn(1, 3).toString(),
                color = CalibrationClay.Ink,
                fontSize = 38.sp,
                fontWeight = FontWeight.Bold,
            )
            captured -> Text("✓", color = CalibrationClay.Green, fontSize = 40.sp, fontWeight = FontWeight.Bold)
            else -> Canvas(Modifier.size(44.dp)) {
                drawCircle(CalibrationClay.Clay)
                drawCircle(CalibrationClay.DeepClay, radius = 12.dp.toPx())
                drawCircle(CalibrationClay.Linen, radius = 4.dp.toPx())
            }
        }
    }
}

@Composable
private fun CalibrationTestBoard(
    state: StepwiseCalibrationState,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalibrationTestCard(
            CalibrationTarget.UP, state, reducedMotion,
            modifier = Modifier.fillMaxWidth().weight(0.8f),
            banner = true,
        )
        Row(
            modifier = Modifier.fillMaxWidth().weight(1.2f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TestMiddleTargets.forEach { target ->
                CalibrationTestCard(target, state, reducedMotion, Modifier.weight(1f).fillMaxSize())
            }
        }
    }
}

@Composable
private fun CalibrationTestCard(
    target: CalibrationTarget,
    state: StepwiseCalibrationState,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    banner: Boolean = false,
) {
    val highlighted = state.testTarget == target
    val active = state.gazeState.activeZone == target.zone
    val status = state.testResults[target] ?: CalibrationTestStatus.WAITING
    val statusText = when (status) {
        CalibrationTestStatus.LANDED -> "✓ Landed"
        CalibrationTestStatus.WAITING -> "Waiting…"
        CalibrationTestStatus.MISSED -> "Missed"
    }
    val progress = if (active) motionAwareProgress(state.gazeState.dwellProgress, reducedMotion) else 0f
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "${target.label()} test target"
            stateDescription = "${if (highlighted) "Highlighted. " else ""}$statusText"
        },
        color = if (highlighted) CalibrationClay.Clay else CalibrationClay.Card,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            if (highlighted) 3.dp else 1.dp,
            if (highlighted) CalibrationClay.DeepClay else CalibrationClay.Border,
        ),
    ) {
        if (banner) {
            Row(
                modifier = Modifier.padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                CalibrationCardLabel(target)
                CalibrationCardStatus(statusText, status)
                CalibrationRing(progress, "${target.label()} dwell", Modifier.size(40.dp))
            }
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
            ) {
                CalibrationCardLabel(target)
                CalibrationRing(progress, "${target.label()} dwell", Modifier.size(40.dp))
                CalibrationCardStatus(statusText, status)
            }
        }
    }
}

@Composable
private fun CalibrationCardLabel(target: CalibrationTarget) {
    Text(
        target.label(), color = CalibrationClay.Ink, fontSize = 22.sp,
        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
    )
}

@Composable
private fun CalibrationCardStatus(text: String, status: CalibrationTestStatus) {
    Text(
        text = text,
        color = if (status == CalibrationTestStatus.LANDED) CalibrationClay.Green else CalibrationClay.Ink,
        fontSize = 18.sp,
        fontWeight = if (status == CalibrationTestStatus.LANDED) FontWeight.Bold else FontWeight.Normal,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun CalibrationRing(
    progress: Float,
    description: String,
    modifier: Modifier = Modifier,
    color: Color = CalibrationClay.DeepClay,
) {
    val bounded = progress.coerceIn(0f, 1f)
    Canvas(modifier.semantics {
        contentDescription = description
        progressBarRangeInfo = ProgressBarRangeInfo(bounded, 0f..1f)
    }) {
        val strokeWidth = 4.dp.toPx()
        val diameter = size.minDimension - strokeWidth
        val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
        val arcSize = Size(diameter, diameter)
        drawArc(
            CalibrationClay.Track, -90f, 360f, false,
            topLeft, arcSize, style = Stroke(strokeWidth),
        )
        drawArc(
            color, -90f, 360f * bounded, false,
            topLeft, arcSize, style = Stroke(strokeWidth, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun CalibrationButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 60.dp),
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) CalibrationClay.DeepClay else CalibrationClay.Clay,
            contentColor = if (primary) CalibrationClay.Card else CalibrationClay.Ink,
            disabledContainerColor = CalibrationClay.Track,
            disabledContentColor = CalibrationClay.Ink,
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
    ) {
        Text(label, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

@Composable
private fun CalibrationSecondaryButton(
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    TextButton(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) {
        Text(label, color = CalibrationClay.Ink, fontSize = 18.sp, textAlign = TextAlign.Center)
    }
}

private fun CalibrationTarget.label(): String = when (this) {
    CalibrationTarget.CENTRE -> "Centre"
    CalibrationTarget.LEFT -> "Left"
    CalibrationTarget.RIGHT -> "Right"
    CalibrationTarget.UP -> "Up"
}

private fun CalibrationTarget.instruction(): String = when (this) {
    CalibrationTarget.CENTRE -> "Look straight at the centre dot"
    CalibrationTarget.LEFT -> "Look to the left dot"
    CalibrationTarget.RIGHT -> "Look to the right dot"
    CalibrationTarget.UP -> "Look up at the top dot"
}

private fun CalibrationTarget.alignment(): Alignment = when (this) {
    CalibrationTarget.CENTRE -> Alignment.Center
    CalibrationTarget.LEFT -> Alignment.CenterStart
    CalibrationTarget.RIGHT -> Alignment.CenterEnd
    CalibrationTarget.UP -> Alignment.TopCenter
}

private fun motionAwareProgress(progress: Float, reducedMotion: Boolean): Float {
    val bounded = progress.coerceIn(0f, 1f)
    return if (reducedMotion) floor(bounded * 4f) / 4f else bounded
}
