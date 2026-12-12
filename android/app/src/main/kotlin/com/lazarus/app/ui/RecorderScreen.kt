package com.lazarus.app.ui

import androidx.camera.core.ImageProxy
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.data.ClipRecordingStore
import com.lazarus.app.data.RecordingSplit
import com.lazarus.app.ui.components.FaceOverlayCanvas
import com.lazarus.app.ui.components.FrontCameraView
import com.lazarus.app.ui.components.LazarusClayCard
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.vision.VisionStats
import kotlinx.coroutines.delay

private enum class RecorderPhase { IDLE, COUNTDOWN, CAPTURING, COOL_DOWN }

/**
 * Step 3 Data Recorder screen:
 * Records N silent takes of each Core ICU word (or Test / OOV split) on-device using the exact
 * MediaPipe 96x96 grayscale mouth ROI + 128-D articulatory stream that live inference consumes.
 */
@Composable
fun RecorderScreen(
    userId: String,
    coreWords: List<String>,
    cameraGranted: Boolean,
    telemetry: FrameTelemetry?,
    visionStats: VisionStats,
    recordingStore: ClipRecordingStore,
    onRequestCameraPermission: () -> Unit,
    onCameraImage: (ImageProxy) -> Unit,
    onStartCaptureBuffer: () -> Unit,
    onStopCaptureBuffer: () -> CapturedClip?,
    modifier: Modifier = Modifier,
    onBackToSettings: (() -> Unit)? = null,
) {
    var split by remember { mutableStateOf(RecordingSplit.TRAIN) }
    var targetReps by remember(split) { mutableIntStateOf(split.defaultTargetReps) }
    val wordList = remember(split, coreWords) {
        if (split == RecordingSplit.OOV) ClipRecordingStore.OOV_PROMPTS else coreWords
    }
    var wordIndex by remember(split) { mutableIntStateOf(0) }
    var countsByWord by remember(userId, split) { mutableStateOf(recordingStore.countTakesByWord(userId, split)) }
    var autoAdvance by remember { mutableStateOf(true) }

    var phase by remember { mutableStateOf(RecorderPhase.IDLE) }
    var countdownNumber by remember { mutableIntStateOf(3) }
    var captureProgress by remember { mutableFloatStateOf(0f) }
    var statusMessage by remember { mutableStateOf("Position face in frame and tap Record") }
    var runSessionActive by remember { mutableStateOf(false) }

    val currentWord = wordList.getOrElse(wordIndex) { wordList.firstOrNull() ?: "water" }
    val currentCount = countsByWord[currentWord] ?: 0
    val totalTakes = countsByWord.values.sum()
    val totalGoal = wordList.size * targetReps

    val frameAspect = if (visionStats.analysisWidth > 0 && visionStats.analysisHeight > 0) {
        visionStats.analysisWidth.toFloat() / visionStats.analysisHeight.toFloat()
    } else {
        3f / 4f
    }

    // Guided countdown + 1.35s capture loop
    LaunchedEffect(runSessionActive, wordIndex, split) {
        if (!runSessionActive) {
            phase = RecorderPhase.IDLE
            captureProgress = 0f
            return@LaunchedEffect
        }
        while (runSessionActive) {
            val word = wordList.getOrElse(wordIndex) { break }
            val repNum = (countsByWord[word] ?: 0) + 1

            // 1. Crisp 3-2-1 prep countdown (550 ms each)
            phase = RecorderPhase.COUNTDOWN
            captureProgress = 0f
            for (n in 3 downTo 1) {
                if (!runSessionActive) break
                countdownNumber = n
                statusMessage = "Relax lips… starting in $n"
                delay(550L)
            }
            if (!runSessionActive) break

            // 2. Capture window (1350 ms @ ~25 fps -> ~30-34 frames)
            phase = RecorderPhase.CAPTURING
            statusMessage = "MOUTH \"$word\" SILENTLY NOW"
            onStartCaptureBuffer()
            val steps = 27
            val stepMs = 50L
            for (s in 1..steps) {
                if (!runSessionActive) break
                captureProgress = s.toFloat() / steps.toFloat()
                delay(stepMs)
            }
            val captured = onStopCaptureBuffer()
            captureProgress = 0f

            if (captured != null && captured.mouthCrops96.size >= 10) {
                val saved = runCatching {
                    recordingStore.saveClip(
                        userId = userId,
                        split = split,
                        wordId = word,
                        rep = repNum,
                        clip = captured,
                    )
                }.getOrNull()

                if (saved != null) {
                    val refreshed = recordingStore.countTakesByWord(userId, split)
                    countsByWord = refreshed
                    val newWordCount = refreshed[word] ?: repNum
                    statusMessage = "Saved \"$word\" #$newWordCount (${saved.meta.frameCount}f · peak %.3f)"
                        .format(saved.meta.peakMotionEnergy)

                    if (newWordCount >= targetReps) {
                        if (wordIndex + 1 < wordList.size) {
                            wordIndex += 1
                        } else {
                            statusMessage = "All ${wordList.size} ${split.label} words complete!"
                            runSessionActive = false
                            break
                        }
                    }
                } else {
                    statusMessage = "Save error — retry \"$word\""
                    runSessionActive = false
                    break
                }
            } else {
                val nFrames = captured?.mouthCrops96?.size ?: 0
                statusMessage = "Too few frames ($nFrames) — keep face locked & retry"
                runSessionActive = false
                break
            }

            if (!autoAdvance) {
                runSessionActive = false
                break
            }
            phase = RecorderPhase.COOL_DOWN
            delay(800L)
        }
        phase = RecorderPhase.IDLE
        captureProgress = 0f
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Caregiver setup back bar (only when launched from Settings)
        if (onBackToSettings != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LazarusClayCard(
                    modifier = Modifier
                        .heightIn(min = 46.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Back to Caregiver Setup"
                            role = Role.Button
                        },
                    containerColor = LazarusColors.ClayCardDefault,
                    contentColor = LazarusColors.PrimaryText,
                    shape = RoundedCornerShape(16.dp),
                    cornerRadius = 16.dp,
                    border = BorderStroke(1.dp, LazarusColors.Border),
                    enabled = !runSessionActive,
                    onClick = {
                        runSessionActive = false
                        onBackToSettings()
                    },
                ) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 46.dp)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = null,
                            tint = if (runSessionActive) LazarusColors.SecondaryText else LazarusColors.PrimaryText,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Caregiver Setup",
                            color = if (runSessionActive) LazarusColors.SecondaryText else LazarusColors.PrimaryText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = "Data Recorder",
                    color = LazarusColors.PrimaryText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
            }
        }

        // Split selector + total progress
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(LazarusColors.CardWhite)
                    .border(1.dp, LazarusColors.Border, CircleShape)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RecordingSplit.entries.forEach { sp ->
                    val selected = sp == split
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) LazarusColors.Navy else Color.Transparent)
                            .clickable(enabled = !runSessionActive) { split = sp }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = sp.label,
                            color = if (selected) Color.White else LazarusColors.MutedText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Text(
                text = "$userId · $totalTakes/$totalGoal clips",
                color = LazarusColors.TealDeep,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Camera preview with live 9-dot overlay + 96x96 ROI inset + big countdown/mouth overlay
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(LazarusColors.Navy)
                .border(
                    width = if (phase == RecorderPhase.CAPTURING) 3.dp else 1.dp,
                    color = when (phase) {
                        RecorderPhase.CAPTURING -> LazarusColors.AccentRed
                        RecorderPhase.COUNTDOWN -> LazarusColors.Teal
                        else -> LazarusColors.Border
                    },
                    shape = RoundedCornerShape(20.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (cameraGranted) {
                FrontCameraView(onImage = onCameraImage, modifier = Modifier.fillMaxSize())
                FaceOverlayCanvas(
                    telemetry = telemetry,
                    frameAspect = frameAspect,
                    showMouthCropPreview = true,
                    modifier = Modifier.fillMaxSize(),
                    showStatusBadge = true,
                    showFaceBox = true,
                )

                // Big centered countdown / prompt banner during active recording
                if (phase == RecorderPhase.COUNTDOWN || phase == RecorderPhase.CAPTURING) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 14.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (phase == RecorderPhase.CAPTURING) {
                                    LazarusColors.AccentRed.copy(alpha = 0.92f)
                                } else {
                                    LazarusColors.Navy.copy(alpha = 0.88f)
                                },
                            )
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = if (phase == RecorderPhase.COUNTDOWN) {
                                "$countdownNumber"
                            } else {
                                "MOUTH: ${currentWord.uppercase()}"
                            },
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(20.dp),
                ) {
                    Icon(Icons.Rounded.Videocam, contentDescription = null, tint = LazarusColors.Teal, modifier = Modifier.size(32.dp))
                    Text("Camera permission needed to record clips", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Button(
                        onClick = onRequestCameraPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = LazarusColors.Teal, contentColor = LazarusColors.Navy),
                    ) {
                        Text("Allow Camera", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Capture progress bar
        if (phase == RecorderPhase.CAPTURING) {
            LinearProgressIndicator(
                progress = { captureProgress },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                color = LazarusColors.AccentRed,
                trackColor = LazarusColors.SoftRedBg,
            )
        }

        // Current target word card + take progress + prev/next navigation
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(LazarusColors.CardWhite)
                .border(1.dp, LazarusColors.Border, RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                RecorderNavClayButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Previous word",
                    enabled = !runSessionActive && wordIndex > 0,
                    onClick = { wordIndex-- },
                )

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = currentWord.uppercase(),
                        color = LazarusColors.Navy,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "Word ${wordIndex + 1}/${wordList.size} · Take $currentCount / $targetReps",
                        color = if (currentCount >= targetReps) LazarusColors.TealDeep else LazarusColors.MutedText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                RecorderNavClayButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Next word",
                    enabled = !runSessionActive && wordIndex + 1 < wordList.size,
                    onClick = { wordIndex++ },
                )
            }

            // Quick scrollable word jumper pills showing done checkmarks
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(wordList) { idx, w ->
                    val cnt = countsByWord[w] ?: 0
                    val done = cnt >= targetReps
                    val active = idx == wordIndex
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                when {
                                    active -> LazarusColors.Navy
                                    done -> LazarusColors.SoftMint
                                    else -> LazarusColors.Surface
                                },
                            )
                            .border(
                                1.dp,
                                if (active) LazarusColors.Navy else if (done) LazarusColors.Teal else LazarusColors.Border,
                                CircleShape,
                            )
                            .clickable(enabled = !runSessionActive) { wordIndex = idx }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (cnt > 0) "$w ($cnt)" else w,
                            color = if (active) Color.White else if (done) LazarusColors.TealDeep else LazarusColors.Navy,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Text(
                text = statusMessage,
                color = LazarusColors.MutedText,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Bottom controls: Auto-Advance toggle + Redo + Big Record/Stop button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LazarusClayCard(
                containerColor = LazarusColors.ClayCardDefault,
                contentColor = LazarusColors.PrimaryText,
                shape = RoundedCornerShape(18.dp),
                cornerRadius = 18.dp,
                border = BorderStroke(1.dp, LazarusColors.Border),
                shadowElevation = 2.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("Auto", color = LazarusColors.PrimaryText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(6.dp))
                    Switch(
                        checked = autoAdvance,
                        onCheckedChange = { autoAdvance = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = LazarusColors.SpeakLabel,
                            checkedTrackColor = LazarusColors.ClaySpeakButton,
                        ),
                    )
                }
            }

            val redoEnabled = !runSessionActive && currentCount > 0
            val redoTint = if (redoEnabled) LazarusColors.PrimaryText else LazarusColors.SecondaryText
            LazarusClayCard(
                modifier = Modifier.heightIn(min = 56.dp),
                containerColor = LazarusColors.ClayCardDefault,
                contentColor = redoTint,
                shape = RoundedCornerShape(18.dp),
                cornerRadius = 18.dp,
                border = BorderStroke(1.dp, LazarusColors.Border),
                enabled = redoEnabled,
                onClick = {
                    if (recordingStore.deleteLastTake(userId, split, currentWord)) {
                        countsByWord = recordingStore.countTakesByWord(userId, split)
                        statusMessage = "Deleted last take of \"$currentWord\""
                    }
                },
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Redo last take", tint = redoTint, modifier = Modifier.size(20.dp))
                    Text("Redo", color = redoTint, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            val recordContainer = when {
                !cameraGranted -> LazarusColors.ClayCardDefault
                runSessionActive -> LazarusColors.SosContainer
                else -> LazarusColors.ClaySpeakButton
            }
            val recordContent = when {
                !cameraGranted -> LazarusColors.SecondaryText
                runSessionActive -> LazarusColors.SosText
                else -> LazarusColors.SpeakLabel
            }
            val recordBorder = when {
                !cameraGranted -> BorderStroke(1.dp, LazarusColors.Border)
                runSessionActive -> BorderStroke(2.dp, LazarusColors.AccentRed)
                else -> BorderStroke(1.5.dp, LazarusColors.FocusRing)
            }
            LazarusClayCard(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp),
                containerColor = recordContainer,
                contentColor = recordContent,
                shape = RoundedCornerShape(20.dp),
                cornerRadius = 20.dp,
                border = recordBorder,
                enabled = cameraGranted,
                shadowElevation = 4.dp,
                onClick = { runSessionActive = !runSessionActive },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = if (runSessionActive) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                        contentDescription = null,
                        tint = recordContent,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (runSessionActive) "Stop" else "Record (${currentWord})",
                        color = recordContent,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Chunky Option A clay circular Prev / Next word navigation button (48dp touch target). */
@Composable
private fun RecorderNavClayButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (enabled) LazarusColors.PrimaryText else LazarusColors.SecondaryText.copy(alpha = 0.6f)
    LazarusClayCard(
        modifier = Modifier.size(48.dp),
        containerColor = LazarusColors.ClayCardDefault,
        contentColor = tint,
        shape = CircleShape,
        cornerRadius = 24.dp,
        border = BorderStroke(1.dp, LazarusColors.Border),
        enabled = enabled,
        onClick = onClick,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier
                .align(Alignment.Center)
                .size(20.dp),
        )
    }
}
