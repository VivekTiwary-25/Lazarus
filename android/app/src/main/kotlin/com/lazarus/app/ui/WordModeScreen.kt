package com.lazarus.app.ui

import androidx.camera.core.ImageProxy
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.ui.components.FaceOverlayCanvas
import com.lazarus.app.ui.components.FrontCameraView
import com.lazarus.app.ui.components.LocaleSelectorPill
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.SupportedLocale
import com.lazarus.vision.VisionStats

data class VisionDebugSummary(
    val vadStatus: String = "Idle",
    val isCapturing: Boolean = false,
    val lastClipSummary: String? = null,
    val savedCropMessage: String? = null,
)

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
    val spokenSentence = VocabRepository.formatSentenceForLocale(sentenceWords, locale)
    val lipsOk = telemetry?.lipsTracked == true
    val eyesOk = telemetry?.eyesTracked == true
    val frameAspect = if (visionStats.analysisWidth > 0 && visionStats.analysisHeight > 0) {
        visionStats.analysisWidth.toFloat() / visionStats.analysisHeight.toFloat()
    } else {
        3f / 4f
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Live Camera Feed Card + Hero 9-dot Face Overlay + 96x96 ROI thumbnail
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(LazarusColors.Navy)
                .border(
                    width = if (visionDebug.isCapturing) 2.dp else 1.dp,
                    color = if (visionDebug.isCapturing) LazarusColors.Teal else LazarusColors.Border,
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

                // Top-right live FPS + Save Crop button
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (visionStats.fps > 0f) {
                        Text(
                            text = "${visionStats.delegate} %.0ffps · %dms".format(visionStats.fps, visionStats.medianLatencyMs),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(LazarusColors.Navy.copy(alpha = 0.75f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(LazarusColors.Navy.copy(alpha = 0.85f))
                            .border(1.dp, LazarusColors.Teal, RoundedCornerShape(8.dp))
                            .clickable(onClick = onSaveDebugCrops)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = "Save mouth crops",
                            tint = LazarusColors.Teal,
                            modifier = Modifier.size(13.dp),
                        )
                        Text("Save Crop", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Bottom-left V-VAD motion energy + capture indicator
                val energy = telemetry?.lipMotionEnergy ?: 0f
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(LazarusColors.Navy.copy(alpha = 0.8f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (visionDebug.isCapturing) "MOUTHING · ${visionDebug.vadStatus}" else "VAD %.3f · ${visionDebug.vadStatus}".format(energy),
                        color = if (visionDebug.isCapturing) LazarusColors.Teal else Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    val note = visionDebug.savedCropMessage ?: visionDebug.lastClipSummary
                    if (note != null) {
                        Text(
                            text = note,
                            color = LazarusColors.SoftMint,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = LazarusColors.Teal,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "Front camera needed for lip & gaze tracking",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "All video stays 100% on-device. Nothing is uploaded or recorded unless you use Data Recorder.",
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = onRequestCameraPermission,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LazarusColors.Teal,
                            contentColor = LazarusColors.Navy,
                        ),
                    ) {
                        Text("Allow Camera", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Status row: Lips ✓ Eyes ✓ + Hold-to-Mouth fallback + Language pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(LazarusColors.CardWhite)
                        .border(1.dp, LazarusColors.Border, CircleShape)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (lipsOk) "Lips ✓" else "Lips ·",
                        color = if (lipsOk) LazarusColors.TealDeep else LazarusColors.MutedText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (eyesOk) "Eyes ✓" else "Eyes ·",
                        color = if (eyesOk) LazarusColors.TealDeep else LazarusColors.MutedText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                // Manual Hold-to-Mouth fallback button (Doc 01 §5)
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (visionDebug.isCapturing) LazarusColors.Teal else LazarusColors.CardWhite)
                        .border(1.dp, if (visionDebug.isCapturing) LazarusColors.TealDeep else LazarusColors.Border, CircleShape)
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onPress = {
                                    onManualHoldStart()
                                    tryAwaitRelease()
                                    onManualHoldEnd()
                                },
                            )
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = if (visionDebug.isCapturing) "Capturing…" else "Hold Mouth",
                        color = LazarusColors.Navy,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            LocaleSelectorPill(selected = locale, onSelect = onLocaleSelected)
        }

        // Gaze hint header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Choose a word",
                color = LazarusColors.Navy,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RemoveRedEye,
                    contentDescription = null,
                    tint = LazarusColors.TealDeep,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "← left · • centre · right →",
                    color = LazarusColors.MutedText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Top-3 Candidate Cards: Left = index 1 (Top-2), Centre = index 0 (Top-1), Right = index 2 (Top-3)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val leftWord = candidates.getOrNull(1) ?: "pain"
            val centerWord = candidates.getOrNull(0) ?: "water"
            val rightWord = candidates.getOrNull(2) ?: "nurse"

            CandidateWordCard(
                slotNumber = "1",
                word = leftWord,
                highlighted = false,
                onClick = { onCandidateConfirmed(leftWord) },
                modifier = Modifier.weight(1f),
            )
            CandidateWordCard(
                slotNumber = "2",
                word = centerWord,
                highlighted = true,
                onClick = { onCandidateConfirmed(centerWord) },
                modifier = Modifier.weight(1f),
            )
            CandidateWordCard(
                slotNumber = "3",
                word = rightWord,
                highlighted = false,
                onClick = { onCandidateConfirmed(rightWord) },
                modifier = Modifier.weight(1f),
            )
        }

        // Sentence Bar + Undo + Explicit Speak button (NEVER auto-speaks)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(LazarusColors.CardWhite)
                .border(1.dp, LazarusColors.Border, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (sentenceWords.isEmpty()) "Mouth a word or tap cards above" else sentenceWords.joinToString(" → "),
                    color = if (sentenceWords.isEmpty()) LazarusColors.MutedText else LazarusColors.Navy,
                    fontSize = 14.sp,
                    fontWeight = if (sentenceWords.isEmpty()) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sentenceWords.isNotEmpty() && locale != SupportedLocale.EN_IN) {
                    Text(
                        text = spokenSentence,
                        color = LazarusColors.TealDeep,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (sentenceWords.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(LazarusColors.Surface)
                        .border(1.dp, LazarusColors.Border, RoundedCornerShape(10.dp))
                        .clickable(onClick = onUndo),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Undo,
                        contentDescription = "Undo word",
                        tint = LazarusColors.Navy,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            val canSpeak = sentenceWords.isNotEmpty()
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (canSpeak) LazarusColors.Navy else LazarusColors.Border)
                    .clickable(enabled = canSpeak) { onSpeakConfirmed(spokenSentence) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Speak sentence",
                    tint = if (canSpeak) Color.White else LazarusColors.MutedText,
                    modifier = Modifier.size(17.dp),
                )
                Text(
                    text = "Speak",
                    color = if (canSpeak) Color.White else LazarusColors.MutedText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // "Learning your lips" strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(LazarusColors.SoftMint)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = LazarusColors.TealDeep,
                    modifier = Modifier.size(17.dp),
                )
                Text(
                    text = if (learnedCount > 0) "Learning your lips (+$learnedCount)" else "Learning your lips",
                    color = LazarusColors.Navy,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Canvas(modifier = Modifier.width(60.dp).height(18.dp)) {
                val path = Path().apply {
                    moveTo(0f, size.height * 0.85f)
                    lineTo(size.width * 0.35f, size.height * 0.65f)
                    lineTo(size.width * 0.65f, size.height * 0.45f)
                    lineTo(size.width, size.height * 0.2f)
                }
                drawPath(
                    path = path,
                    color = LazarusColors.TealDeep,
                    style = Stroke(width = 4.5f, cap = StrokeCap.Round),
                )
                drawCircle(
                    color = LazarusColors.TealDeep,
                    radius = 4.5f,
                    center = Offset(size.width, size.height * 0.2f),
                )
            }
        }

        // Full-width SOS · Call nurse bar -> opens Emergency Phrase Menu (confirmed by Vivek)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(LazarusColors.SoftRedBg)
                .border(1.dp, LazarusColors.SoftRedBorder, RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenSosMenu),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Emergency,
                contentDescription = null,
                tint = LazarusColors.AccentRedDeep,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "SOS · Call nurse",
                color = LazarusColors.AccentRedDeep,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun CandidateWordCard(
    slotNumber: String,
    word: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .height(78.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (highlighted) LazarusColors.SoftMint else LazarusColors.CardWhite)
            .border(
                width = if (highlighted) 2.dp else 1.dp,
                color = if (highlighted) LazarusColors.Teal else LazarusColors.Border,
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = slotNumber,
            color = if (highlighted) LazarusColors.TealDeep else LazarusColors.MutedText,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = word,
            color = LazarusColors.Navy,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
