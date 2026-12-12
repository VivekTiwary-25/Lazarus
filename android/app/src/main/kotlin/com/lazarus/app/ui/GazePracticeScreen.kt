package com.lazarus.app.ui

import android.os.SystemClock
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.components.FrontCameraView
import com.lazarus.app.ui.components.LazarusClayCard
import com.lazarus.app.ui.components.LazarusGlassOverlay
import com.lazarus.app.ui.components.LazarusWarmBackdropBox
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.GazeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

internal val PRACTICE_BANNER_MIN_HEIGHT: Dp = 56.dp
internal val PRACTICE_CARD_MIN_HEIGHT: Dp = 96.dp

internal fun zoneLabel(zone: GazeZone?): String = when (zone) {
    GazeZone.LEFT -> "Left"
    GazeZone.CENTER -> "Centre"
    GazeZone.RIGHT -> "Right"
    GazeZone.UP_RETRY -> "Up"
    GazeZone.DOWN_SPEAK, GazeZone.NONE, null -> "—"
}

internal fun practiceProgressText(state: GazePracticeUiState): String = when (state.phase) {
    PracticePhase.READY -> "Getting ready…"
    PracticePhase.TRIALS -> "Trial ${state.trialNumber} / ${state.totalTrials}  ·  Hits ${state.trialsHitsSoFar}"
    PracticePhase.MIDAS -> "Accidental-pick check  ·  ${(state.midasRemainingMs + 999) / 1000} s left"
    PracticePhase.SUMMARY -> "Practice complete"
}

internal fun feedbackText(state: GazePracticeUiState): String? = when (state.lastOutcome) {
    TrialOutcome.HIT -> "Hit ✓"
    TrialOutcome.MISS -> "Missed — confirmed ${zoneLabel(state.lastConfirmedZone)}"
    TrialOutcome.TIMEOUT -> "Timed out"
    null -> null
}

internal fun midasResultText(summary: PracticeSummary): String = when {
    summary.midasPass -> "PASS — 0 accidental picks in 60 s"
    !summary.midasCompleted -> "INCOMPLETE — skipped at ${summary.midasElapsedMs / 1000} s, ${summary.midasPicks} picks"
    else -> "FAIL — ${summary.midasPicks} accidental picks in 60 s"
}

/**
 * Full-screen Gaze Practice (Option A Warm Linen & Calm Teal). The hidden 1.dp front camera feeds
 * FaceLandmarkerEngine -> [GazePracticeSession]; no glass is ever drawn over the camera view.
 */
@Composable
fun GazePracticeScreen(
    session: GazePracticeSession,
    saveDir: File,
    cameraGranted: Boolean,
    onCameraImage: (ImageProxy) -> Unit,
    onRunAgain: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by session.state.collectAsState()

    LaunchedEffect(session) {
        session.start(SystemClock.uptimeMillis())
        while (true) {
            session.tick(SystemClock.uptimeMillis())
            delay(TICK_INTERVAL_MS)
        }
    }
    LaunchedEffect(session, state.phase) {
        if (state.phase == PracticePhase.SUMMARY) {
            withContext(Dispatchers.IO) { session.saveTo(File(saveDir, "gaze_practice")) }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (cameraGranted) {
            // Tiny invisible preview: keeps CameraX analysis alive without covering anything.
            FrontCameraView(
                onImage = onCameraImage,
                modifier = Modifier.size(1.dp).alpha(0f),
            )
        }
        LazarusWarmBackdropBox(modifier = Modifier.fillMaxSize()) { _, hazeState ->
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LazarusGlassOverlay(hazeState = hazeState, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Gaze Practice",
                                color = LazarusColors.PrimaryText,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(practiceProgressText(state), color = LazarusColors.SecondaryText, fontSize = 14.sp)
                        }
                        if (state.phase != PracticePhase.SUMMARY) {
                            OutlinedButton(
                                onClick = onClose,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .semantics { contentDescription = "Close gaze practice" },
                            ) { Text("Close", color = LazarusColors.PrimaryText) }
                        }
                    }
                }

                if (state.phase == PracticePhase.SUMMARY) {
                    SummaryPanel(
                        state = state,
                        onRunAgain = onRunAgain,
                        onClose = onClose,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                } else {
                    ZoneTargets(state = state, modifier = Modifier.fillMaxWidth())
                    StatusPanel(
                        state = state,
                        onFinishMidas = { session.finishMidas(SystemClock.uptimeMillis()) },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private const val TICK_INTERVAL_MS = 100L

@Composable
private fun ZoneTargets(state: GazePracticeUiState, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ZoneCard(
            zone = GazeZone.UP_RETRY,
            title = "Look Up",
            state = state,
            modifier = Modifier.fillMaxWidth().heightIn(min = PRACTICE_BANNER_MIN_HEIGHT),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(GazeZone.LEFT, GazeZone.CENTER, GazeZone.RIGHT).forEach { zone ->
                ZoneCard(
                    zone = zone,
                    title = zoneLabel(zone),
                    state = state,
                    modifier = Modifier.weight(1f).heightIn(min = PRACTICE_CARD_MIN_HEIGHT),
                )
            }
        }
    }
}

@Composable
private fun ZoneCard(zone: GazeZone, title: String, state: GazePracticeUiState, modifier: Modifier = Modifier) {
    val isTarget = state.phase == PracticePhase.TRIALS && !state.inFeedback && state.target == zone
    val gazeOnZone = state.gaze.activeZone == zone && state.phase != PracticePhase.READY && !state.inFeedback
    val dwell = if (gazeOnZone) state.gaze.dwellProgress else 0f
    val showRearmCue = zone == GazeZone.CENTER && (isTarget || state.phase == PracticePhase.MIDAS) &&
        gazeOnZone && !state.gaze.centerArmed
    LazarusClayCard(
        modifier = modifier.semantics {
            contentDescription = if (isTarget) "$title target, active" else "$title zone"
        },
        containerColor = if (isTarget) LazarusColors.ClayCardTop1 else LazarusColors.ClayCardDefault,
        border = BorderStroke(if (isTarget) 3.dp else 1.dp, if (isTarget) LazarusColors.FocusRing else LazarusColors.Border),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Text(
                title,
                color = LazarusColors.PrimaryText,
                fontSize = 20.sp,
                fontWeight = if (isTarget) FontWeight.ExtraBold else FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            LinearProgressIndicator(
                progress = { dwell.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 8.dp),
                color = LazarusColors.FocusRing,
                trackColor = LazarusColors.Border,
            )
            if (zone == GazeZone.CENTER) {
                Text(
                    text = if (showRearmCue) "Look away, then back" else if (isTarget) "Armed when you return" else " ",
                    color = if (showRearmCue) LazarusColors.Amber else LazarusColors.SecondaryText,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun StatusPanel(
    state: GazePracticeUiState,
    onFinishMidas: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val feedback = if (state.inFeedback) feedbackText(state) else null
    val container = when {
        state.phase == PracticePhase.MIDAS -> LazarusColors.SolidPanel
        feedback == null -> LazarusColors.SolidPanel
        state.lastOutcome == TrialOutcome.HIT -> LazarusColors.StatusLockedBg
        else -> LazarusColors.SoftAmberBg
    }
    LazarusClayCard(modifier = modifier, containerColor = container) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            when (state.phase) {
                PracticePhase.MIDAS -> {
                    Text(
                        "Look around and blink naturally",
                        color = LazarusColors.PrimaryText,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        "${(state.midasRemainingMs + 999) / 1000} s",
                        color = LazarusColors.FocusRing,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text("Accidental picks: ${state.midasPicks}", color = LazarusColors.SecondaryText, fontSize = 16.sp)
                    Button(
                        onClick = onFinishMidas,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { contentDescription = "Skip or finish accidental pick check" },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LazarusColors.ClaySpeakButton,
                            contentColor = LazarusColors.SpeakLabel,
                        ),
                    ) { Text("Skip / Finish", fontSize = 18.sp) }
                }
                else -> {
                    val target = state.target
                    Text(
                        text = feedback ?: if (target != null) "Look ${zoneLabel(target)}" else "Getting ready…",
                        color = LazarusColors.PrimaryText,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = if (feedback != null) "Next target coming up…" else "Hold your gaze on the highlighted card",
                        color = LazarusColors.SecondaryText,
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryPanel(
    state: GazePracticeUiState,
    onRunAgain: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = state.summary
    LazarusClayCard(modifier = modifier, containerColor = LazarusColors.SolidPanel) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (summary == null) {
                    Text("Summarising…", color = LazarusColors.PrimaryText)
                } else {
                    Text(
                        "Overall hit rate: ${summary.hits} / ${summary.totalTrials} (${(summary.hitRate * 100).toInt()}%)",
                        color = LazarusColors.PrimaryText,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    summary.zoneStats.forEach { z ->
                        Text(
                            "${zoneLabel(z.zone)}: ${z.hits} / ${z.total}",
                            color = LazarusColors.PrimaryText,
                            fontSize = 17.sp,
                        )
                    }
                    Text(
                        "Median hit latency: ${summary.medianLatencyMs?.let { "$it ms" } ?: "—"}",
                        color = LazarusColors.PrimaryText,
                        fontSize = 17.sp,
                    )
                    Text(
                        "Centre Re-Arm violations: ${summary.centreRearmViolations}",
                        color = LazarusColors.PrimaryText,
                        fontSize = 17.sp,
                    )
                    Text(
                        "60 s accidental picks: ${summary.midasPicks} — ${midasResultText(summary)}",
                        color = if (summary.midasPass) LazarusColors.StatusLockedText else LazarusColors.SosText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (state.savedPath != null) {
                    Text("Saved:", color = LazarusColors.SecondaryText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(state.savedPath, color = LazarusColors.SecondaryText, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    state.savedLogPath?.let {
                        Text(it, color = LazarusColors.SecondaryText, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                } else if (state.saveError != null) {
                    Text("Save failed: ${state.saveError}", color = LazarusColors.SosText, fontSize = 14.sp)
                } else {
                    Text("Saving…", color = LazarusColors.SecondaryText, fontSize = 14.sp)
                }
                Text(
                    "Prototype tested on healthy volunteers; not a medical device.",
                    color = LazarusColors.SecondaryText,
                    fontSize = 12.sp,
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onRunAgain,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics { contentDescription = "Run gaze practice again" },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LazarusColors.ClaySpeakButton,
                        contentColor = LazarusColors.SpeakLabel,
                    ),
                ) { Text("Run Again", fontSize = 18.sp) }
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics { contentDescription = "Close gaze practice" },
                ) { Text("Close", fontSize = 18.sp, color = LazarusColors.PrimaryText) }
            }
        }
    }
}
