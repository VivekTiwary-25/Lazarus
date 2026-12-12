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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.MainActivity
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.ui.components.FaceOverlayCanvas
import com.lazarus.app.ui.components.FrontCameraView
import com.lazarus.app.ui.components.GazeCalibrationOverlay
import com.lazarus.app.ui.components.HeroRetryHintPill
import com.lazarus.app.ui.components.HeroSentenceBar
import com.lazarus.app.ui.components.HeroTop3CandidateRow
import com.lazarus.app.ui.components.IdleFaceMeshIllustration
import com.lazarus.app.ui.components.LazarusClayButton
import com.lazarus.app.ui.components.LazarusClayCard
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
    val lastClipFrameCount: Int? = null,
    val lastClipPeakMotion: Float? = null,
)

internal fun sosBarContentDescription(): String = "SOS Call nurse"

internal fun holdToMouthContentDescription(isCapturing: Boolean): String =
    if (isCapturing) "Capturing lip motion" else "Hold to mouth word"

/**
 * Clean patient-facing Word Mode:
 * 1. One big camera panel (idle face-mesh illustration -> live camera + calm overlay, with
 *    Retry hint at the top and the Top-3 clay cards at the bottom so face/eyes/lips stay visible).
 * 2. Sentence bar + Undo + big Speak button.
 * 3. Rose clay SOS bar (ONLY opens the Emergency menu).
 *
 * Debug telemetry (fps/latency, crop saving, ROI thumbnail, clip readouts, language switcher,
 * learning meter) intentionally lives outside this screen. Locale/debug callbacks are kept for
 * caller compatibility.
 */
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
    onSaveDebugCrops: () -> Unit = {},
    onManualHoldStart: () -> Unit = {},
    onManualHoldEnd: () -> Unit = {},
    onLocaleSelected: (SupportedLocale) -> Unit = {},
    onCandidateTapped: (candidateIndex: Int) -> Unit,
    onRetryTapped: () -> Unit,
    onDismissNotSure: () -> Unit,
    onSkipCalibration: () -> Unit,
    onUndo: () -> Unit,
    onSpeakTap: () -> Unit,
    onOpenSosMenu: () -> Unit,
    onOpenRecorder: () -> Unit = {},
    modifier: Modifier = Modifier,
    cameraActive: Boolean = false,
    onStartCamera: () -> Unit = {},
    onStopCamera: () -> Unit = {},
    onOpenSettings: () -> Unit = onOpenRecorder,
) {
    val isGazeConfirming = uiState.fsmState == LazarusFsmState.GAZE_CONFIRMING
    val isCalibrating = uiState.fsmState == LazarusFsmState.CALIBRATING
    val isCapturingLips = uiState.fsmState == LazarusFsmState.CAPTURING_WORD || visionDebug.isCapturing
    val showCandidates = isGazeConfirming || uiState.top3Candidates.isNotEmpty()
    val frameAspect = if (visionStats.analysisWidth > 0 && visionStats.analysisHeight > 0) {
        visionStats.analysisWidth.toFloat() / visionStats.analysisHeight.toFloat()
    } else {
        3f / 4f
    }
    val panelShape = RoundedCornerShape(26.dp)
    val liveCamera = cameraActive && cameraGranted

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. ONE BIG CAMERA PANEL — live camera is NEVER wrapped in Haze/glass (SurfaceView / PERFORMANCE mode).
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .heightIn(min = 260.dp)
                .clip(panelShape)
                .background(if (liveCamera) LazarusColors.PrimaryText else LazarusColors.SolidPanel)
                .border(
                    width = if (liveCamera && isCapturingLips) 3.dp else 2.dp,
                    color = if (liveCamera && isCapturingLips) LazarusColors.FocusRing else LazarusColors.Border,
                    shape = panelShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            when {
                !cameraActive -> IdleFaceMeshIllustration(
                    onStartCamera = { if (cameraGranted) onStartCamera() else onRequestCameraPermission() },
                    modifier = Modifier.fillMaxSize(),
                )

                !cameraGranted -> CameraPermissionPrompt(
                    onRequestCameraPermission = onRequestCameraPermission,
                    onNotNow = onStopCamera,
                    modifier = Modifier.fillMaxSize(),
                )

                else -> {
                    FrontCameraView(
                        onImage = onCameraImage,
                        modifier = Modifier.fillMaxSize(),
                    )
                    FaceOverlayCanvas(
                        telemetry = telemetry,
                        frameAspect = frameAspect,
                        showMouthCropPreview = false,
                        showStatusBadge = false,
                        showFaceBox = false,
                        isListeningLips = uiState.fsmState.isLipVadEnabled,
                        isCapturingLips = isCapturingLips,
                        gazeState = uiState.gazeState,
                        isGazeConfirming = isGazeConfirming,
                        modifier = Modifier.fillMaxSize(),
                    )

                    if (isCalibrating) {
                        GazeCalibrationOverlay(
                            step = uiState.calibrationStep,
                            progress = uiState.calibrationProgress,
                            faceDetected = uiState.faceDetected,
                            onSkip = onSkipCalibration,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val notSureVisible = uiState.notSureReason != null

                        // Top-center slot: Not-sure banner OR Retry hint (right where the user looks UP).
                        if (notSureVisible || showCandidates) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .padding(top = 10.dp, start = 12.dp, end = 12.dp),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                if (notSureVisible) {
                                    NotSureRejectionBanner(
                                        reason = uiState.notSureReason,
                                        onDismiss = onDismissNotSure,
                                    )
                                } else {
                                    HeroRetryHintPill(
                                        gazeState = uiState.gazeState,
                                        isGazeConfirming = isGazeConfirming,
                                        onTapRetry = onRetryTapped,
                                    )
                                }
                            }
                        }

                        // Bottom slot: Top-3 cards (LEFT=Top-2 / CENTRE=Top-1 / RIGHT=Top-3) or calm status pill.
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            when {
                                showCandidates -> HeroTop3CandidateRow(
                                    candidates = uiState.top3Candidates,
                                    gazeState = uiState.gazeState,
                                    isGazeConfirming = isGazeConfirming,
                                    onTapCandidate = onCandidateTapped,
                                    onTapRetry = onRetryTapped,
                                    modifier = Modifier.fillMaxWidth(),
                                    confirmedWordCount = uiState.sentenceWords.size,
                                    showRetryHint = false,
                                )

                                uiState.fsmState == LazarusFsmState.INFERRING -> CameraStatusPill(
                                    text = "Reading lips…",
                                )

                                enrolledWordsCount == 0 -> CameraStatusPill(
                                    text = "No words enrolled — open Settings",
                                    onClick = onOpenSettings,
                                )
                            }
                        }

                        // Top-left: manual hold-to-mouth fallback (only while lip V-VAD is listening).
                        if (uiState.fsmState.isLipVadEnabled && !notSureVisible && !showCandidates) {
                            HoldToMouthButton(
                                isCapturing = visionDebug.isCapturing,
                                onManualHoldStart = onManualHoldStart,
                                onManualHoldEnd = onManualHoldEnd,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp),
                            )
                        }

                        // Top-right: small unobtrusive Stop Camera button (tap-only; hidden while calibrating).
                        if (!notSureVisible) {
                            LazarusClayCard(
                                onClick = onStopCamera,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .size(44.dp)
                                    .semantics {
                                        contentDescription = "Stop camera"
                                        role = Role.Button
                                    },
                                containerColor = LazarusColors.SolidPanel,
                                contentColor = LazarusColors.PrimaryText,
                                shape = RoundedCornerShape(14.dp),
                                cornerRadius = 14.dp,
                                border = BorderStroke(1.dp, LazarusColors.Border),
                                shadowElevation = 4.dp,
                            ) {
                                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.VideocamOff,
                                        contentDescription = null,
                                        tint = LazarusColors.PrimaryText,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Sentence bar + Undo + big Speak button (word picks never speak).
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

        // 3. Chunky rose clay SOS bar -> ONLY opens the Emergency Phrase Menu.
        LazarusClayCard(
            onClick = onOpenSosMenu,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .semantics {
                    contentDescription = sosBarContentDescription()
                    role = Role.Button
                },
            shape = RoundedCornerShape(22.dp),
            cornerRadius = 22.dp,
            containerColor = LazarusColors.SosContainer,
            contentColor = LazarusColors.SosText,
            border = BorderStroke(1.5.dp, LazarusColors.SosText.copy(alpha = 0.70f)),
            shadowElevation = 5.dp,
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
                    modifier = Modifier.size(24.dp),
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
}

@Composable
private fun CameraPermissionPrompt(
    onRequestCameraPermission: () -> Unit,
    onNotNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(LazarusColors.SolidPanel)
            .padding(horizontal = 22.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
    ) {
        Icon(
            imageVector = Icons.Rounded.Videocam,
            contentDescription = null,
            tint = LazarusColors.FocusRing,
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = "Front camera needed for lip & gaze tracking",
            color = LazarusColors.PrimaryText,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "All video stays on this device. Nothing is uploaded or recorded unless you use Data Recorder.",
            color = LazarusColors.SecondaryText,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
        LazarusClayButton(
            text = "Allow Camera",
            onClick = onRequestCameraPermission,
            modifier = Modifier.widthIn(min = 200.dp),
            icon = Icons.Rounded.Videocam,
        )
        TextButton(onClick = onNotNow) {
            Text(
                text = "Not now",
                color = LazarusColors.SecondaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Opaque SolidPanel capsule shown in the camera panel's bottom slot (static, no idle motion). */
@Composable
private fun CameraStatusPill(
    text: String,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(20.dp)
    Surface(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(shape)
                        .clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        shape = shape,
        color = LazarusColors.SolidPanel,
        contentColor = LazarusColors.PrimaryText,
        border = BorderStroke(1.dp, LazarusColors.Border),
        tonalElevation = 0.dp,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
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
                text = text,
                color = LazarusColors.PrimaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
            )
        }
    }
}

/** Press-and-hold manual mouthing fallback for when automatic lip V-VAD misses a word. */
@Composable
private fun HoldToMouthButton(
    isCapturing: Boolean,
    onManualHoldStart: () -> Unit,
    onManualHoldEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(shape)
            .background(if (isCapturing) LazarusColors.ClaySpeakButton else LazarusColors.SolidPanel)
            .border(1.dp, if (isCapturing) LazarusColors.FocusRing else LazarusColors.Border, shape)
            .semantics {
                contentDescription = holdToMouthContentDescription(isCapturing)
                role = Role.Button
            }
            .pointerInput(onManualHoldStart, onManualHoldEnd) {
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
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isCapturing) Icons.Rounded.RecordVoiceOver else Icons.Rounded.TouchApp,
            contentDescription = null,
            tint = if (isCapturing) LazarusColors.SpeakLabel else LazarusColors.PrimaryText,
            modifier = Modifier.size(22.dp),
        )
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
    // Step 2 has no external camera-session owner, so it keeps its own start/stop state.
    var cameraActive by rememberSaveable { mutableStateOf(false) }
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
        cameraActive = cameraActive,
        onStartCamera = { cameraActive = true },
        onStopCamera = { cameraActive = false },
    )
}
