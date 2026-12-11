package com.lazarus.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Wc
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.data.EmergencyPhrase
import com.lazarus.app.speech.OfflineTtsStatus
import com.lazarus.app.ui.components.LazarusClayCard
import com.lazarus.app.ui.components.LazarusGlassOverlay
import com.lazarus.app.ui.components.LazarusWarmBackdropBox
import com.lazarus.app.ui.components.LocaleSelectorPill
import com.lazarus.app.ui.components.rememberReducedMotionEnabled
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.contracts.SupportedLocale
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay

internal fun emergencyGazeSlotContentDescription(slotLabel: String, phraseText: String): String =
    "$slotLabel gaze slot: $phraseText"

internal fun emergencyGazeNextPageContentDescription(pageIndex: Int, totalPages: Int): String =
    "Next emergency gaze page, page ${pageIndex + 1} of $totalPages"

/**
 * Post-confirm tactile press-in only (no idle looping animation near gaze targets).
 * Returns `(pressed, trigger)`: [trigger] (called on tap) or a rising edge of [autoTrigger]
 * (gaze/TTS confirm) holds `pressed = true` for ~200 ms, skipped under system reduced motion.
 */
@Composable
private fun rememberClayPulse(autoTrigger: Boolean): Pair<Boolean, () -> Unit> {
    val reducedMotion = rememberReducedMotionEnabled()
    var tick by remember { mutableIntStateOf(0) }
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(autoTrigger) { if (autoTrigger) tick++ }
    LaunchedEffect(tick) {
        if (tick > 0 && !reducedMotion) {
            pressed = true
            delay(200)
            pressed = false
        }
    }
    return pressed to { tick++ }
}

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
    // Static warm backdrop only: the hidden 1.dp FrontCameraView lives outside this screen,
    // so there is zero glass over the live camera.
    LazarusWarmBackdropBox(modifier = modifier.fillMaxSize()) { _, hazeState ->
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row (glass): title + language pill
            LazarusGlassOverlay(hazeState = hazeState, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Emergency Phrases",
                            color = LazarusColors.PrimaryText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Tap any card to speak aloud offline",
                            color = LazarusColors.SecondaryText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    LocaleSelectorPill(selected = locale, onSelect = onLocaleSelected)
                }
            }

            // Real-time offline TTS status banner (solid panel for text readability)
            OfflineVoiceDiagnosticStrip(ttsStatus = ttsStatus, activeLocale = locale, onStopSpeaking = onStopSpeaking)

            if (gazeSlotPhrases.size == 3) {
                HandsFreeGazeBar(
                    hazeState = hazeState,
                    phrases = gazeSlotPhrases,
                    locale = locale,
                    gazeState = gazeState,
                    pageIndex = gazePageIndex,
                    totalPages = gazeTotalPages,
                    onPhraseConfirmed = onPhraseConfirmed,
                    onNextPage = onNextGazePage,
                )
            }

            // 8 high-contrast Emergency phrase clay cards (2-column grid)
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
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
}

@Composable
private fun HandsFreeGazeBar(
    hazeState: HazeState,
    phrases: List<EmergencyPhrase>,
    locale: SupportedLocale,
    gazeState: GazeUiState?,
    pageIndex: Int,
    totalPages: Int,
    onPhraseConfirmed: (EmergencyPhrase) -> Unit,
    onNextPage: () -> Unit,
) {
    LazarusGlassOverlay(hazeState = hazeState, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val upActive = gazeState?.activeZone == GazeZone.UP_RETRY
            // Full-width >=48.dp next-page banner ABOVE the three >=88.dp slot cards.
            GazePill(
                label = "Look ↑ Next Page (${pageIndex + 1}/$totalPages)",
                active = upActive,
                progress = if (upActive) gazeState?.dwellProgress ?: 0f else 0f,
                confirmed = gazeState?.confirmedZone == GazeZone.UP_RETRY,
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
                        active = active,
                        progress = if (active) gazeState?.dwellProgress ?: 0f else 0f,
                        confirmed = gazeState?.confirmedZone == zones[index],
                        contentDesc = emergencyGazeSlotContentDescription(slotNames[index], phraseText),
                        onClick = { onPhraseConfirmed(phrase) },
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 88.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun GazePill(
    label: String,
    active: Boolean,
    progress: Float,
    confirmed: Boolean,
    contentDesc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    cue: String? = null,
    centered: Boolean = false,
) {
    val boundedProgress = progress.coerceIn(0f, 1f)
    val (pressed, pulse) = rememberClayPulse(autoTrigger = confirmed)
    LazarusClayCard(
        modifier = modifier,
        containerColor = if (active) LazarusColors.ClayCardTop1 else LazarusColors.ClayCardDefault,
        shape = RoundedCornerShape(14.dp),
        cornerRadius = 14.dp,
        border = BorderStroke(
            if (active) 2.dp else 1.dp,
            if (active) LazarusColors.FocusRing else LazarusColors.Border,
        ),
        pressed = pressed,
        shadowElevation = 2.dp,
        onClick = {
            pulse()
            onClick()
        },
    ) {
        // Semantics live on the inner node so they merge into the card's clickable Button node.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(if (centered) Alignment.Center else Alignment.TopStart)
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .semantics {
                    contentDescription = contentDesc
                    if (boundedProgress > 0f) {
                        progressBarRangeInfo = ProgressBarRangeInfo(boundedProgress, 0f..1f)
                    }
                },
            horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                color = LazarusColors.FocusRing,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(
                    text = detail,
                    color = LazarusColors.PrimaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (cue != null) {
                Text(cue, color = LazarusColors.SecondaryText, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth(boundedProgress)
                .height(5.dp)
                .background(LazarusColors.FocusRing),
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
        ttsStatus.isSpeaking -> LazarusColors.ClayCardTop1
        else -> LazarusColors.SolidPanel
    }
    val borderColor = when {
        ttsStatus.lastError != null -> LazarusColors.SoftAmberBorder
        ttsStatus.isSpeaking -> LazarusColors.FocusRing
        else -> LazarusColors.Border
    }
    val shape = RoundedCornerShape(14.dp)

    LazarusClayCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = bgColor,
        shape = shape,
        cornerRadius = 14.dp,
        border = BorderStroke(if (ttsStatus.isSpeaking) 2.dp else 1.dp, borderColor),
        shadowElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                        imageVector = if (ttsStatus.lastError != null) Icons.Rounded.Warning else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = if (ttsStatus.isSpeaking) LazarusColors.FocusRing else LazarusColors.PrimaryText,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = when {
                            ttsStatus.isSpeaking -> "Speaking: ${ttsStatus.lastSpokenText.orEmpty()}"
                            ttsStatus.lastError != null -> ttsStatus.lastError
                            !ttsStatus.initialized -> "Initializing offline speech engine…"
                            activeReady -> "Offline ${activeLocale.bcp47Tag} voice ready"
                            else -> "Offline ${activeLocale.bcp47Tag} pack not detected (testing fallback)"
                        },
                        color = LazarusColors.PrimaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (ttsStatus.isSpeaking) {
                    LazarusClayCard(
                        containerColor = LazarusColors.ClaySpeakButton,
                        contentColor = LazarusColors.SpeakLabel,
                        shape = RoundedCornerShape(50),
                        cornerRadius = 20.dp,
                        border = null,
                        shadowElevation = 3.dp,
                        onClick = onStopSpeaking,
                        modifier = Modifier.semantics { contentDescription = "Stop speaking" },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = null,
                                tint = LazarusColors.SpeakLabel,
                                modifier = Modifier.size(18.dp),
                            )
                            Text("Stop", color = LazarusColors.SpeakLabel, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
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
                        color = if (ready || clip) LazarusColors.FocusRing else LazarusColors.SecondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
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
    // Urgent cards keep rose/burgundy even while speaking (never replaced by mint).
    val container = when {
        isUrgent -> LazarusColors.SosContainer
        isCurrentlySpoken -> LazarusColors.ClayCardTop1
        else -> LazarusColors.ClayCardDefault
    }
    val accent = if (isUrgent) LazarusColors.SosText else LazarusColors.FocusRing
    val border = when {
        isCurrentlySpoken -> BorderStroke(3.dp, LazarusColors.FocusRing)
        isUrgent -> BorderStroke(1.5.dp, LazarusColors.SosText.copy(alpha = 0.55f))
        else -> BorderStroke(1.dp, LazarusColors.Border)
    }
    val (pressed, pulse) = rememberClayPulse(autoTrigger = isCurrentlySpoken)

    LazarusClayCard(
        modifier = Modifier.fillMaxWidth().height(132.dp),
        containerColor = container,
        contentColor = LazarusColors.PrimaryText,
        border = border,
        pressed = pressed,
        onClick = {
            pulse()
            onClick()
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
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
                        .background(
                            if (isUrgent) LazarusColors.SosContainer else LazarusColors.StatusLockedBg,
                            RoundedCornerShape(10.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = iconForPhrase(phrase.triggerWord),
                        contentDescription = phrase.triggerWord,
                        tint = accent,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isCurrentlySpoken) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Speaking…",
                            color = accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    } else {
                        if (isUrgent) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = "Urgent",
                                tint = accent,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = phrase.triggerWord.uppercase(),
                            color = accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        )
                    }
                }
            }

            Column {
                Text(
                    text = phrase.textFor(locale),
                    color = LazarusColors.PrimaryText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 22.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (locale != SupportedLocale.EN_IN) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = phrase.enIn,
                        color = LazarusColors.SecondaryText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
