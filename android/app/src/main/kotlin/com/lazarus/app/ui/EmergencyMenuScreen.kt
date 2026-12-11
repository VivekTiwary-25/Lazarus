package com.lazarus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Wc
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.data.EmergencyPhrase
import com.lazarus.app.speech.OfflineTtsStatus
import com.lazarus.app.ui.components.LocaleSelectorPill
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.contracts.SupportedLocale

internal fun emergencyGazeSlotContentDescription(slotLabel: String, phraseText: String): String =
    "$slotLabel gaze slot: $phraseText"

internal fun emergencyGazeNextPageContentDescription(pageIndex: Int, totalPages: Int): String =
    "Next emergency gaze page, page ${pageIndex + 1} of $totalPages"

@Composable
fun EmergencyMenuScreen(
    phrases: List<EmergencyPhrase>,
    locale: SupportedLocale,
    ttsStatus: OfflineTtsStatus,
    onLocaleSelected: (SupportedLocale) -> Unit,
    onPhraseConfirmed: (EmergencyPhrase) -> Unit,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier,
    gazeState: GazeUiState? = null,
    gazeSlotPhrases: List<EmergencyPhrase> = emptyList(),
    gazePageIndex: Int = 0,
    gazeTotalPages: Int = 3,
    onNextGazePage: () -> Unit = {},
) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header row: title + language pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Emergency Phrases",
                    color = LazarusColors.Navy,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Tap any card to speak aloud offline",
                    color = LazarusColors.MutedText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LocaleSelectorPill(selected = locale, onSelect = onLocaleSelected)
        }

        // Real-time offline TTS status banner (honest per-language readiness)
        OfflineVoiceDiagnosticStrip(ttsStatus = ttsStatus, activeLocale = locale, onStopSpeaking = onStopSpeaking)

        if (gazeSlotPhrases.size == 3) {
            HandsFreeGazeBar(
                phrases = gazeSlotPhrases,
                locale = locale,
                gazeState = gazeState,
                pageIndex = gazePageIndex,
                totalPages = gazeTotalPages,
                onPhraseConfirmed = onPhraseConfirmed,
                onNextPage = onNextGazePage,
            )
        }

        // 8 high-contrast Emergency phrase cards (2-column grid)
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(phrases, key = { it.id }) { phrase ->
                val isUrgent = phrase.id in setOf("P01", "P04", "P05")
                EmergencyPhraseCard(
                    phrase = phrase,
                    locale = locale,
                    isUrgent = isUrgent,
                    isCurrentlySpoken = ttsStatus.isSpeaking && ttsStatus.lastSpokenText == phrase.textFor(locale),
                    onClick = { onPhraseConfirmed(phrase) },
                )
            }
        }
    }
}

@Composable
private fun HandsFreeGazeBar(
    phrases: List<EmergencyPhrase>,
    locale: SupportedLocale,
    gazeState: GazeUiState?,
    pageIndex: Int,
    totalPages: Int,
    onPhraseConfirmed: (EmergencyPhrase) -> Unit,
    onNextPage: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val upActive = gazeState?.activeZone == GazeZone.UP_RETRY
        GazePill(
            label = "Look ↑ Next Page (${pageIndex + 1}/$totalPages)",
            progress = if (upActive) gazeState?.dwellProgress ?: 0f else 0f,
            active = upActive,
            contentDesc = emergencyGazeNextPageContentDescription(pageIndex, totalPages),
            onClick = onNextPage,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            centered = true,
        )
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val zones = listOf(GazeZone.LEFT, GazeZone.CENTER, GazeZone.RIGHT)
            val labels = listOf("← Left", "• Centre", "Right →")
            val slotNames = listOf("Left", "Centre", "Right")
            phrases.forEachIndexed { index, phrase ->
                val active = gazeState?.activeZone == zones[index]
                val phraseText = phrase.textFor(locale)
                GazePill(
                    label = labels[index],
                    detail = phraseText,
                    cue = if (active && zones[index] == GazeZone.CENTER && gazeState?.centerArmed == false) {
                        "Hold or glance to arm"
                    } else null,
                    progress = if (active) gazeState?.dwellProgress ?: 0f else 0f,
                    active = active,
                    contentDesc = emergencyGazeSlotContentDescription(slotNames[index], phraseText),
                    onClick = { onPhraseConfirmed(phrase) },
                    modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 88.dp),
                )
            }
        }
    }
}

@Composable
private fun GazePill(
    label: String,
    progress: Float,
    contentDesc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    cue: String? = null,
    active: Boolean = false,
    centered: Boolean = false,
) {
    val boundedProgress = progress.coerceIn(0f, 1f)
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (active) LazarusColors.CardWhite else LazarusColors.SoftMint)
            .border(if (active) 2.dp else 1.dp, if (active) LazarusColors.TealDeep else LazarusColors.MintBorder, shape)
            .semantics {
                contentDescription = contentDesc
                role = Role.Button
                if (boundedProgress > 0f) {
                    progressBarRangeInfo = ProgressBarRangeInfo(boundedProgress, 0f..1f)
                }
            }
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(if (centered) Alignment.Center else Alignment.TopStart)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                color = LazarusColors.TealDeep,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(
                    text = detail,
                    color = LazarusColors.Navy,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (cue != null) {
                Text(cue, color = LazarusColors.MutedText, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth(boundedProgress)
                .height(5.dp)
                .background(LazarusColors.TealDeep),
        )
    }
}

@Composable
private fun OfflineVoiceDiagnosticStrip(
    ttsStatus: OfflineTtsStatus,
    activeLocale: SupportedLocale,
    onStopSpeaking: () -> Unit,
) {
    val activeReady = ttsStatus.offlineVoiceReady[activeLocale] == true ||
        ttsStatus.clipFallbackAvailable[activeLocale] == true

    val bgColor = when {
        ttsStatus.lastError != null -> LazarusColors.SoftAmberBg
        ttsStatus.isSpeaking -> LazarusColors.SoftMint
        else -> LazarusColors.CardWhite
    }
    val borderColor = when {
        ttsStatus.lastError != null -> LazarusColors.SoftAmberBorder
        ttsStatus.isSpeaking -> LazarusColors.MintBorder
        else -> LazarusColors.Border
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = null,
                    tint = if (ttsStatus.isSpeaking) LazarusColors.TealDeep else LazarusColors.Navy,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = when {
                        ttsStatus.isSpeaking -> "Speaking: ${ttsStatus.lastSpokenText.orEmpty()}"
                        ttsStatus.lastError != null -> ttsStatus.lastError
                        !ttsStatus.initialized -> "Initializing offline speech engine…"
                        activeReady -> "Offline ${activeLocale.bcp47Tag} voice ready"
                        else -> "Offline ${activeLocale.bcp47Tag} pack not detected (testing fallback)"
                    },
                    color = if (ttsStatus.lastError != null) LazarusColors.Amber else LazarusColors.Navy,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (ttsStatus.isSpeaking) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(LazarusColors.Navy)
                        .semantics {
                            contentDescription = "Stop speaking"
                            role = Role.Button
                        }
                        .clickable(role = Role.Button, onClick = onStopSpeaking)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                    Text("Stop", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Per-language offline voice badges
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SupportedLocale.entries.forEach { loc ->
                val ready = ttsStatus.offlineVoiceReady[loc] == true
                val clip = ttsStatus.clipFallbackAvailable[loc] == true
                val statusLabel = when {
                    ready && clip -> "✓"
                    clip -> "✓ WAV"
                    ready -> "✓"
                    ttsStatus.initialized -> "✗"
                    else -> "…"
                }
                val tag = when (loc) {
                    SupportedLocale.EN_IN -> "EN"
                    SupportedLocale.HI_IN -> "HI"
                    SupportedLocale.KN_IN -> "KN"
                }
                Text(
                    text = "$tag $statusLabel",
                    color = if (ready || clip) LazarusColors.TealDeep else LazarusColors.MutedText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun EmergencyPhraseCard(
    phrase: EmergencyPhrase,
    locale: SupportedLocale,
    isUrgent: Boolean,
    isCurrentlySpoken: Boolean,
    onClick: () -> Unit,
) {
    val bg = when {
        isCurrentlySpoken -> LazarusColors.SoftMint
        isUrgent -> LazarusColors.SoftRedBg
        else -> LazarusColors.CardWhite
    }
    val border = when {
        isCurrentlySpoken -> LazarusColors.Teal
        isUrgent -> LazarusColors.SoftRedBorder
        else -> LazarusColors.Border
    }
    val accent = if (isUrgent) LazarusColors.AccentRedDeep else LazarusColors.TealDeep

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(126.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .border(if (isCurrentlySpoken) 2.dp else 1.dp, border, RoundedCornerShape(18.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isUrgent) Color(0xFFFFDFE2) else LazarusColors.SoftMint),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = iconForPhrase(phrase.triggerWord),
                    contentDescription = phrase.triggerWord,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = phrase.triggerWord.uppercase(),
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
            )
        }

        Column {
            Text(
                text = phrase.textFor(locale),
                color = LazarusColors.Navy,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (locale != SupportedLocale.EN_IN) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = phrase.enIn,
                    color = LazarusColors.MutedText,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun iconForPhrase(triggerWord: String): ImageVector = when (triggerWord.lowercase()) {
    "pain" -> Icons.Rounded.Healing
    "water" -> Icons.Rounded.WaterDrop
    "nurse" -> Icons.Rounded.LocalHospital
    "help" -> Icons.Rounded.Emergency
    "breath" -> Icons.Rounded.Air
    "blanket" -> Icons.Rounded.Bed
    "toilet" -> Icons.Rounded.Wc
    "family" -> Icons.Rounded.Groups
    else -> Icons.Rounded.Emergency
}
