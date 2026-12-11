package com.lazarus.app.ui

import android.content.Intent
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.MainActivity
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.ui.components.FaceOverlayCanvas
import com.lazarus.app.ui.components.FrontCameraView
import com.lazarus.app.ui.components.GazeCalibrationOverlay
import com.lazarus.app.ui.components.HeroSentenceBar
import com.lazarus.app.ui.components.HeroTop3CandidateRow
import com.lazarus.app.ui.components.LazarusClayCard
import com.lazarus.app.ui.components.LazarusGlassBar
import com.lazarus.app.ui.components.LearningLipsMeterCard
import com.lazarus.app.ui.components.LocaleSelectorPill
import com.lazarus.app.ui.components.NotSureRejectionBanner
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LazarusUiState
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.SupportedLocale
import com.lazarus.vision.VisionStats

data class VisionDebugSummary(
    val vadStatus: String = "Idle",
    val isCapturing: Boolean = false,
    val lastClipSummary: String? = null,
    val savedCropMessage: String? = null,
)

internal fun sosBarContentDescription(): String = "SOS Call nurse"

internal fun holdToMouthContentDescription(isCapturing: Boolean): String =
    if (isCapturing) "Capturing lip motion" else "Hold to mouth word"

@Composable
fun WordModeScreen(
    uiState: LazarusUiState,
    speakChipGazeProgress: Float,
    cameraGranted: Boolean,
    telemetry: FrameTelemetry?,
    visionStats: VisionStats,
    visionDebug: VisionDebugSummary,
    enrolledWordsCount: Int,
    onRequestCameraPermission: () -> Unit,
    onCameraImage: (ImageProxy) -> Unit,
    onSaveDebugCrops: () -> Unit,
    onManualHoldStart: () -> Unit,
    onManualHoldEnd: () -> Unit,
    onLocaleSelected: (SupportedLocale) -> Unit,
    onCandidateTapped: (candidateIndex: Int) -> Unit,
    onRetryTapped: () -> Unit,
    onDismissNotSure: () -> Unit,
    onSkipCalibration: () -> Unit,
    onUndo: () -> Unit,
    onSpeakTap: () -> Unit,
    onOpenSosMenu: () -> Unit,
    onOpenRecorder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lipsOk = uiState.lipsTracked
    val eyesOk = uiState.eyesTracked
    val isGazeConfirming = uiState.fsmState == LazarusFsmState.GAZE_CONFIRMING
    val frameAspect = if (visionStats.analysisWidth > 0 && visionStats.analysisHeight > 0) {
        visionStats.analysisWidth.toFloat() / visionStats.analysisHeight.toFloat()
    } else {
        3f / 4f
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Live Camera Feed Card — NEVER wrapped in Haze/glass so PreviewView stays SurfaceView / PERFORMANCE mode.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.68f)
                    .heightIn(min = 168.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(LazarusColors.PrimaryText)
                    .border(
                        width = if (visionDebug.isCapturing) 2.5.dp else 1.5.dp,
                        color = if (visionDebug.isCapturing) LazarusColors.FocusRing else LazarusColors.Border,
                        shape = RoundedCornerShape(20.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (cameraGranted) {
                    FrontCameraView(
                        onImage = onCameraImage,
                        modifier = Modifier.fillMaxSize(),
                    )
                    FaceOverlayCanvas(
                        telemetry = telemetry,
                        frameAspect = frameAspect,
                        showMouthCropPreview = true,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Top-right opaque SolidPanel telemetry capsules (never translucent dark patches)
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (visionStats.fps > 0f) {
                            Text(
                                text = "${visionStats.delegate} %.0ffps · %dms".format(
                                    visionStats.fps,
                                    visionStats.medianLatencyMs,
                                ),
                                color = LazarusColors.PrimaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(LazarusColors.SolidPanel)
                                    .border(1.dp, LazarusColors.Border, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(LazarusColors.SolidPanel)
                                .border(1.dp, LazarusColors.FocusRing, RoundedCornerShape(10.dp))
                                .semantics {
                                    contentDescription = "Save mouth crops"
                                    role = Role.Button
                                }
                                .clickable(role = Role.Button, onClick = onSaveDebugCrops)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = LazarusColors.FocusRing,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "Save Crop",
                                color = LazarusColors.PrimaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    // Bottom-left opaque status pill (colour + icon + word, never colour alone)
                    val energy = telemetry?.lipMotionEnergy ?: 0f
                    val faceLockedListening = lipsOk && eyesOk && !visionDebug.isCapturing
                    val statusBg = when {
                        visionDebug.isCapturing -> LazarusColors.ClaySpeakButton
                        faceLockedListening -> LazarusColors.StatusLockedBg
                        else -> LazarusColors.SolidPanel
                    }
                    val statusFg = when {
                        visionDebug.isCapturing -> LazarusColors.SpeakLabel
                        faceLockedListening -> LazarusColors.StatusLockedText
                        else -> LazarusColors.PrimaryText
                    }
                    val statusBorder = when {
                        visionDebug.isCapturing -> LazarusColors.FocusRing
                        faceLockedListening -> LazarusColors.MintBorder
                        else -> LazarusColors.Border
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(statusBg)
                            .border(1.dp, statusBorder, RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = when {
                                    visionDebug.isCapturing -> Icons.Rounded.FiberManualRecord
                                    faceLockedListening -> Icons.Rounded.CheckCircle
                                    else -> Icons.Rounded.Face
                                },
                                contentDescription = null,
                                tint = statusFg,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = when {
                                    visionDebug.isCapturing -> "MOUTHING · ${visionDebug.vadStatus}"
                                    faceLockedListening -> "FACE LOCKED · LISTENING"
                                    else -> "VAD %.3f · ${visionDebug.vadStatus}".format(energy)
                                },
                                color = statusFg,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val note = visionDebug.savedCropMessage ?: visionDebug.lastClipSummary
                        if (note != null) {
                            Text(
                                text = note,
                                color = statusFg,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Surface(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(10.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = LazarusColors.SolidPanel,
                        border = BorderStroke(1.dp, LazarusColors.Border),
                        tonalElevation = 0.dp,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                            modifier = Modifier.padding(18.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = null,
                                tint = LazarusColors.FocusRing,
                                modifier = Modifier.size(34.dp),
                            )
                            Text(
                                text = "Front camera needed for lip & gaze tracking",
                                color = LazarusColors.PrimaryText,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "All video stays 100% on-device. Nothing is uploaded or recorded unless you use Data Recorder.",
                                color = LazarusColors.SecondaryText,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                            )
                            Button(
                                onClick = onRequestCameraPermission,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LazarusColors.ClaySpeakButton,
                                    contentColor = LazarusColors.SpeakLabel,
                                ),
                            ) {
                                Text("Allow Camera", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Status row: Lips ✓ Eyes ✓ + Hold-to-Mouth fallback + Language pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val trackingReady = lipsOk && eyesOk
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (trackingReady) LazarusColors.StatusLockedBg else LazarusColors.SolidPanel)
                            .border(
                                1.dp,
                                if (trackingReady) LazarusColors.MintBorder else LazarusColors.Border,
                                CircleShape,
                            )
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (trackingReady) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.RadioButtonUnchecked
                            },
                            contentDescription = null,
                            tint = if (trackingReady) LazarusColors.StatusLockedText else LazarusColors.SecondaryText,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (lipsOk) "Lips ✓" else "Lips ·",
                            color = if (lipsOk) LazarusColors.StatusLockedText else LazarusColors.SecondaryText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = if (eyesOk) "Eyes ✓" else "Eyes ·",
                            color = if (eyesOk) LazarusColors.StatusLockedText else LazarusColors.SecondaryText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    // Manual Hold-to-Mouth fallback button (opaque disabled state, icon + word)
                    val holdBg = when {
                        isGazeConfirming -> LazarusColors.ClayCardDefault
                        visionDebug.isCapturing -> LazarusColors.ClaySpeakButton
                        else -> LazarusColors.SolidPanel
                    }
                    val holdFg = when {
                        isGazeConfirming -> LazarusColors.SecondaryText
                        visionDebug.isCapturing -> LazarusColors.SpeakLabel
                        else -> LazarusColors.PrimaryText
                    }
                    val holdBorder = when {
                        visionDebug.isCapturing -> LazarusColors.FocusRing
                        else -> LazarusColors.Border
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(holdBg)
                            .border(1.dp, holdBorder, CircleShape)
                            .semantics {
                                contentDescription = holdToMouthContentDescription(visionDebug.isCapturing)
                                role = Role.Button
                                if (isGazeConfirming) disabled()
                            }
                            .pointerInput(isGazeConfirming, onManualHoldStart, onManualHoldEnd) {
                                if (!isGazeConfirming) {
                                    detectTapGestures(
                                        onPress = {
                                            onManualHoldStart()
                                            try {
                                                tryAwaitRelease()
                                            } finally {
                                                onManualHoldEnd()
                                            }
                                        },
                                    )
                                }
                            }
                            .padding(horizontal = 6.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = if (visionDebug.isCapturing) {
                                Icons.Rounded.RecordVoiceOver
                            } else {
                                Icons.Rounded.TouchApp
                            },
                            contentDescription = null,
                            tint = holdFg,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (visionDebug.isCapturing) "Capturing…" else "Hold Mouth",
                            color = holdFg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                LocaleSelectorPill(selected = uiState.locale, onSelect = onLocaleSelected)
            }

            // Hero Top-3 + Sentence + Learning meter (compact vertical spacing to keep smoke controls above the fold)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1.32f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (enrolledWordsCount == 0 && uiState.fsmState != LazarusFsmState.CALIBRATING) {
                    LazarusGlassBar(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = "No words enrolled yet. Open Data Recorder or Diagnostics to enroll."
                                role = Role.Button
                            }
                            .clickable(role = Role.Button, onClick = onOpenRecorder),
                        shape = RoundedCornerShape(14.dp),
                        blurRadius = 16.dp,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = LazarusColors.FocusRing,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "No words enrolled yet — record in Recorder or open Settings → Enroll",
                                color = LazarusColors.PrimaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                if (uiState.notSureReason != null) {
                    NotSureRejectionBanner(
                        reason = uiState.notSureReason,
                        onDismiss = onDismissNotSure,
                    )
                }
                HeroTop3CandidateRow(
                    candidates = uiState.top3Candidates,
                    gazeState = uiState.gazeState,
                    isGazeConfirming = isGazeConfirming,
                    onTapCandidate = onCandidateTapped,
                    onTapRetry = onRetryTapped,
                    confirmedWordCount = uiState.sentenceWords.size,
                )
                HeroSentenceBar(
                    sentenceWords = uiState.sentenceWords,
                    localizedPreview = VocabRepository.formatSentenceForLocale(uiState.sentenceWords, uiState.locale),
                    locale = uiState.locale,
                    canUndo = uiState.canUndo,
                    isSpeaking = uiState.isSpeaking,
                    speakChipGazeProgress = speakChipGazeProgress,
                    onUndo = onUndo,
                    onSpeakTap = onSpeakTap,
                )
                LearningLipsMeterCard(stats = uiState.learningStats)
            }

            // Full-width calm clinical SOS bar -> ONLY opens Emergency Phrase Menu
            LazarusClayCard(
                onClick = onOpenSosMenu,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .semantics {
                        contentDescription = sosBarContentDescription()
                        role = Role.Button
                    },
                shape = RoundedCornerShape(16.dp),
                cornerRadius = 16.dp,
                containerColor = LazarusColors.SosContainer,
                contentColor = LazarusColors.SosText,
                border = BorderStroke(1.5.dp, LazarusColors.SosText.copy(alpha = 0.70f)),
                shadowElevation = 2.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Emergency,
                        contentDescription = null,
                        tint = LazarusColors.SosText,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "SOS · Call nurse",
                        color = LazarusColors.SosText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        if (uiState.fsmState == LazarusFsmState.CALIBRATING) {
            GazeCalibrationOverlay(
                step = uiState.calibrationStep,
                progress = uiState.calibrationProgress,
                faceDetected = uiState.faceDetected,
                onSkip = onSkipCalibration,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Step-2 compatibility only: its shell word strings are not recognition results.
 * Calibration, rejection and dwell events require the state-driven overload.
 */
@Composable
fun WordModeScreen(
    cameraGranted: Boolean,
    telemetry: FrameTelemetry?,
    visionStats: VisionStats,
    visionDebug: VisionDebugSummary,
    locale: SupportedLocale,
    sentenceWords: List<String>,
    candidates: List<String>,
    learnedCount: Int,
    onRequestCameraPermission: () -> Unit,
    onCameraImage: (ImageProxy) -> Unit,
    onSaveDebugCrops: () -> Unit,
    onManualHoldStart: () -> Unit,
    onManualHoldEnd: () -> Unit,
    onLocaleSelected: (SupportedLocale) -> Unit,
    onCandidateConfirmed: (String) -> Unit,
    onUndo: () -> Unit,
    onSpeakConfirmed: (String) -> Unit,
    onOpenSosMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // MainActivity still owns a mutable state list; HeroSentenceBar memoizes by list equality.
    val sentenceSnapshot = sentenceWords.toList()
    WordModeScreen(
        uiState = LazarusUiState(
            fsmState = if (visionDebug.isCapturing) LazarusFsmState.CAPTURING_WORD else LazarusFsmState.LISTENING_LIPS,
            locale = locale,
            faceDetected = telemetry?.faceDetected == true,
            lipsTracked = telemetry?.lipsTracked == true,
            eyesTracked = telemetry?.eyesTracked == true,
            sentenceWords = sentenceSnapshot,
            canUndo = sentenceWords.isNotEmpty(),
            learningStats = LearningMeterStats(learnedCount, emptyList()),
        ),
        speakChipGazeProgress = 0f,
        cameraGranted = cameraGranted,
        telemetry = telemetry,
        visionStats = visionStats,
        visionDebug = visionDebug,
        // Step 2 has no enrollment repository; unknown is not the same as zero.
        enrolledWordsCount = -1,
        onRequestCameraPermission = onRequestCameraPermission,
        onCameraImage = onCameraImage,
        onSaveDebugCrops = onSaveDebugCrops,
        onManualHoldStart = onManualHoldStart,
        onManualHoldEnd = onManualHoldEnd,
        onLocaleSelected = onLocaleSelected,
        onCandidateTapped = { index -> candidates.getOrNull(index)?.let(onCandidateConfirmed) },
        // Step 2 can only stop/reset capture; calibration and rejection are never shown here.
        onRetryTapped = onManualHoldEnd,
        onDismissNotSure = onManualHoldEnd,
        onSkipCalibration = onManualHoldEnd,
        onUndo = onUndo,
        onSpeakTap = { onSpeakConfirmed(VocabRepository.formatSentenceForLocale(sentenceSnapshot, locale)) },
        onOpenSosMenu = onOpenSosMenu,
        onOpenRecorder = {
            context.startActivity(Intent(context, MainActivity::class.java).putExtra("start_mode", "recorder"))
        },
        modifier = modifier,
    )
}
