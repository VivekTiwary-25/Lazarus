package com.lazarus.app.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.RemoveRedEye
import androidx.compose.material.icons.rounded.Videocam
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.ui.components.LocaleSelectorPill
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.SupportedLocale

/**
 * Hero-layout Word Mode shell (Step 1).
 * Camera + MediaPipe (Step 2), VSR Engines (Steps 4-5), Gaze (Step 6), and Online Learning (Step 7)
 * plug directly into these slots without changing the visual structure.
 */
@Composable
fun WordModeShellScreen(
    locale: SupportedLocale,
    sentenceWords: List<String>,
    demoCandidates: List<String>,
    learnedCount: Int,
    onLocaleSelected: (SupportedLocale) -> Unit,
    onCandidateConfirmed: (String) -> Unit,
    onUndo: () -> Unit,
    onSpeakConfirmed: (String) -> Unit,
    onOpenSosMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spokenSentence = VocabRepository.formatSentenceForLocale(sentenceWords, locale)

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Camera preview card slot (Step 2 wires live CameraX + MediaPipe + 9 dots here)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFFE9EEF5))
                .border(1.dp, LazarusColors.Border, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(20.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(LazarusColors.CardWhite),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = null,
                        tint = LazarusColors.TealDeep,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Text(
                    text = "Front Camera & Face Tracking",
                    color = LazarusColors.Navy,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Step 2 wires live CameraX + MediaPipe 9-dot overlay & 96×96 mouth ROI here.\nTap any candidate card below to test offline sentence speech now.",
                    color = LazarusColors.MutedText,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    lineHeight = 17.sp,
                )
            }

            // Bottom-right status pill matching Lazarus_Hero.jpg
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(LazarusColors.Navy.copy(alpha = 0.85f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "STEP 1 SHELL",
                    color = LazarusColors.Teal,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                )
            }
        }

        // Status row: Lips / Eyes status + Language selector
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
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Lips ·", color = LazarusColors.MutedText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text("Eyes ·", color = LazarusColors.MutedText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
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
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.RemoveRedEye,
                    contentDescription = null,
                    tint = LazarusColors.TealDeep,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "← left · • centre · right →",
                    color = LazarusColors.MutedText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Top-3 Candidate Cards: Left (Top-2), Centre (Top-1, highlighted), Right (Top-3)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val leftWord = demoCandidates.getOrNull(1) ?: "pain"
            val centerWord = demoCandidates.getOrNull(0) ?: "water"
            val rightWord = demoCandidates.getOrNull(2) ?: "nurse"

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
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (sentenceWords.isEmpty()) "Tap words above to build a sentence" else sentenceWords.joinToString(" → "),
                    color = if (sentenceWords.isEmpty()) LazarusColors.MutedText else LazarusColors.Navy,
                    fontSize = 15.sp,
                    fontWeight = if (sentenceWords.isEmpty()) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (sentenceWords.isNotEmpty() && locale != SupportedLocale.EN_IN) {
                    Text(
                        text = spokenSentence,
                        color = LazarusColors.TealDeep,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (sentenceWords.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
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
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Speak sentence",
                    tint = if (canSpeak) Color.White else LazarusColors.MutedText,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Speak",
                    color = if (canSpeak) Color.White else LazarusColors.MutedText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // "Learning your lips" strip matching Lazarus_Hero.jpg
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(LazarusColors.SoftMint)
                .padding(horizontal = 14.dp, vertical = 10.dp),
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
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (learnedCount > 0) "Learning your lips (+$learnedCount)" else "Learning your lips",
                    color = LazarusColors.Navy,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Canvas(modifier = Modifier.width(64.dp).height(20.dp)) {
                val path = Path().apply {
                    moveTo(0f, size.height * 0.85f)
                    lineTo(size.width * 0.35f, size.height * 0.65f)
                    lineTo(size.width * 0.65f, size.height * 0.45f)
                    lineTo(size.width, size.height * 0.2f)
                }
                drawPath(
                    path = path,
                    color = LazarusColors.TealDeep,
                    style = Stroke(width = 5f, cap = StrokeCap.Round),
                )
                drawCircle(
                    color = LazarusColors.TealDeep,
                    radius = 5f,
                    center = Offset(size.width, size.height * 0.2f),
                )
            }
        }

        // Full-width SOS · Call nurse bar matching Lazarus_Hero.jpg
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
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
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "SOS · Call nurse",
                color = LazarusColors.AccentRedDeep,
                fontSize = 16.sp,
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
            .height(84.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (highlighted) LazarusColors.SoftMint else LazarusColors.CardWhite)
            .border(
                width = if (highlighted) 2.dp else 1.dp,
                color = if (highlighted) LazarusColors.Teal else LazarusColors.Border,
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = slotNumber,
            color = if (highlighted) LazarusColors.TealDeep else LazarusColors.MutedText,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = word,
            color = LazarusColors.Navy,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
