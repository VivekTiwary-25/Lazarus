package com.lazarus.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.Bed
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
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
import com.lazarus.app.ui.components.localeAccessibilityLabel
import com.lazarus.app.ui.components.rememberReducedMotionEnabled
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.contracts.SupportedLocale
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun emergencyGazeSlotContentDescription(slotLabel: String, phraseText: String): String =
    "$slotLabel gaze slot: $phraseText"

internal fun emergencyGazeNextPageContentDescription(pageIndex: Int, totalPages: Int): String =
    "Next emergency gaze page, page ${pageIndex + 1} of $totalPages"

private val URGENT_PHRASE_IDS = setOf("P01", "P04", "P05")

// Chonky clay card geometry. One tap of the Up/Down buttons scrolls exactly one grid row
// (card min height + inter-row spacing) so cards never overshoot.
private val EmergencyCardMinHeight = 144.dp
private val EmergencyGridSpacing = 12.dp
private val EmergencyRowScrollStep = EmergencyCardMinHeight + EmergencyGridSpacing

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
    // Kept for caller compatibility; language switching now lives in Caregiver Settings.
    onLocaleSelected: (SupportedLocale) -> Unit = {},
    onPhraseConfirmed: (EmergencyPhrase) -> Unit,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier,
    gazeState: GazeUiState? = null,
    gazeSlotPhrases: List<EmergencyPhrase> = emptyList(),
    gazePageIndex: Int = 0,
    gazeTotalPages: Int = 3,
    onNextGazePage: () -> Unit = {},
) {
    val gridState = rememberLazyGridState()
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotionEnabled()
    val density = LocalDensity.current
    val rowStepPx = with(density) { EmergencyRowScrollStep.toPx() }

    fun scrollRows(deltaPx: Float) {
        coroutineScope.launch {
            if (reducedMotion) gridState.scrollBy(deltaPx) else gridState.animateScrollBy(deltaPx)
        }
    }

    // Static warm backdrop only: the hidden 1.dp FrontCameraView lives outside this screen,
    // so there is zero glass over the live camera.
    LazarusWarmBackdropBox(modifier = modifier.fillMaxSize()) { _, hazeState ->
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            EmergencyHeader(
                hazeState = hazeState,
                locale = locale,
                isSpeaking = ttsStatus.isSpeaking,
                onStopSpeaking = onStopSpeaking,
            )

            // Compact status strip only while speaking or on error (no idle diagnostics).
            if (ttsStatus.isSpeaking || ttsStatus.lastError != null) {
                EmergencySpeechStatusStrip(ttsStatus = ttsStatus)
            }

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

            // 8 chonky high-contrast Emergency phrase clay cards (2-column grid)
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(EmergencyGridSpacing),
                verticalArrangement = Arrangement.spacedBy(EmergencyGridSpacing),
            ) {
                items(phrases, key = { it.id }) { phrase ->
                    EmergencyPhraseCard(
                        phrase = phrase,
                        locale = locale,
                        isUrgent = phrase.id in URGENT_PHRASE_IDS,
                        isCurrentlySpoken = ttsStatus.isSpeaking && ttsStatus.lastSpokenText == phrase.textFor(locale),
                        onClick = { onPhraseConfirmed(phrase) },
                    )
                }
            }

            // Tap-only Up / Down scroll buttons, pinned below the grid (no gaze zone wired).
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EmergencyScrollButton(
                    text = "Scroll Up",
                    icon = Icons.Rounded.KeyboardArrowUp,
                    contentDesc = "Scroll emergency phrases up",
                    enabled = gridState.canScrollBackward,
                    onClick = { scrollRows(-rowStepPx) },
                    modifier = Modifier.weight(1f),
                )
                EmergencyScrollButton(
                    text = "Scroll Down",
                    icon = Icons.Rounded.KeyboardArrowDown,
                    contentDesc = "Scroll emergency phrases down",
                    enabled = gridState.canScrollForward,
                    onClick = { scrollRows(rowStepPx) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun EmergencyHeader(
    hazeState: HazeState,
    locale: SupportedLocale,
    isSpeaking: Boolean,
    onStopSpeaking: () -> Unit,
) {
    LazarusGlassOverlay(hazeState = hazeState, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Emergency Phrases",
                    color = LazarusColors.PrimaryText,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Tap or gaze any phrase to speak aloud",
                    color = LazarusColors.SecondaryText,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ActiveLanguageBadge(locale = locale)
            if (isSpeaking) {
                LazarusClayCard(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "Stop speaking" },
                    containerColor = LazarusColors.ClaySpeakButton,
                    contentColor = LazarusColors.SpeakLabel,
                    shape = RoundedCornerShape(22.dp),
                    cornerRadius = 22.dp,
                    border = BorderStroke(1.dp, LazarusColors.FocusRing),
                    shadowElevation = 5.dp,
                    onClick = onStopSpeaking,
                ) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            tint = LazarusColors.SpeakLabel,
                            modifier = Modifier.size(22.dp),
                        )
                        Text("Stop", color = LazarusColors.SpeakLabel, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/** Read-only active-language badge (switching lives in Caregiver Settings). */
@Composable
private fun ActiveLanguageBadge(locale: SupportedLocale) {
    val label = when (locale) {
        SupportedLocale.EN_IN -> "EN"
        SupportedLocale.HI_IN -> "हिंदी"
        SupportedLocale.KN_IN -> "ಕನ್ನಡ"
    }
    Box(
        modifier = Modifier
            .background(LazarusColors.StatusLockedBg, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { contentDescription = "Active language: ${localeAccessibilityLabel(locale)}" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = LazarusColors.StatusLockedText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun EmergencySpeechStatusStrip(ttsStatus: OfflineTtsStatus) {
    val hasError = ttsStatus.lastError != null && !ttsStatus.isSpeaking
    val bg = if (hasError) LazarusColors.SoftAmberBg else LazarusColors.ClayCardTop1
    val borderColor = if (hasError) LazarusColors.SoftAmberBorder else LazarusColors.FocusRing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(16.dp))
            .border(1.5.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = if (hasError) Icons.Rounded.Warning else Icons.AutoMirrored.Rounded.VolumeUp,
            contentDescription = null,
            tint = if (hasError) LazarusColors.PrimaryText else borderColor,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = if (hasError) {
                ttsStatus.lastError.orEmpty()
            } else {
                "Speaking: ${ttsStatus.lastSpokenText.orEmpty()}"
            },
            color = LazarusColors.PrimaryText,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val upActive = gazeState?.activeZone == GazeZone.UP_RETRY
            // Full-width >=52.dp next-page banner ABOVE the three >=96.dp slot cards.
            GazePill(
                label = "Look ↑ Next Page (${pageIndex + 1}/$totalPages)",
                active = upActive,
                progress = if (upActive) gazeState?.dwellProgress ?: 0f else 0f,
                confirmed = gazeState?.confirmedZone == GazeZone.UP_RETRY,
                contentDesc = emergencyGazeNextPageContentDescription(pageIndex, totalPages),
                onClick = onNextPage,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                centered = true,
            )
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 96.dp),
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
    val showRing = active && boundedProgress > 0f
    LazarusClayCard(
        modifier = modifier,
        containerColor = if (active) LazarusColors.ClayCardTop1 else LazarusColors.ClayCardDefault,
        shape = RoundedCornerShape(20.dp),
        cornerRadius = 20.dp,
        border = BorderStroke(
            if (active) 2.5.dp else 1.dp,
            if (active) LazarusColors.FocusRing else LazarusColors.Border,
        ),
        pressed = pressed,
        shadowElevation = 5.dp,
        onClick = {
            pulse()
            onClick()
        },
    ) {
        // Semantics live on the inner node so they merge into the card's clickable Button node.
        if (centered) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center)
                    .padding(horizontal = 36.dp, vertical = 12.dp)
                    .semantics {
                        contentDescription = contentDesc
                        if (boundedProgress > 0f) {
                            progressBarRangeInfo = ProgressBarRangeInfo(boundedProgress, 0f..1f)
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = label,
                    color = LazarusColors.FocusRing,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showRing) {
                GazeDwellRing(
                    progress = boundedProgress,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
                    .padding(start = 9.dp, end = 9.dp, top = 9.dp, bottom = 12.dp)
                    .semantics {
                        contentDescription = contentDesc
                        if (boundedProgress > 0f) {
                            progressBarRangeInfo = ProgressBarRangeInfo(boundedProgress, 0f..1f)
                        }
                    },
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = label,
                        color = LazarusColors.FocusRing,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (showRing) {
                        GazeDwellRing(
                            progress = boundedProgress,
                            ringSize = 20.dp,
                        )
                    }
                }
                if (detail != null) {
                    Text(
                        text = detail,
                        color = LazarusColors.PrimaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 16.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (cue != null) {
                    Text(
                        text = cue,
                        color = LazarusColors.SecondaryText,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth(boundedProgress)
                .height(6.dp)
                .background(LazarusColors.FocusRing),
        )
    }
}

/** Crisp circular dwell ring (FocusRing arc on a SolidPanel disk), matching Word Mode. */
@Composable
private fun GazeDwellRing(
    progress: Float,
    modifier: Modifier = Modifier,
    ringSize: androidx.compose.ui.unit.Dp = 24.dp,
) {
    val boundedProgress = progress.coerceIn(0f, 1f)
    Canvas(modifier = modifier.size(ringSize)) {
        val stroke = 3.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawCircle(color = LazarusColors.SolidPanel, radius = size.minDimension / 2f)
        drawArc(
            color = LazarusColors.Border,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(stroke),
        )
        drawArc(
            color = LazarusColors.FocusRing,
            startAngle = -90f,
            sweepAngle = 360f * boundedProgress,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(stroke, cap = StrokeCap.Round),
        )
    }
}

/** Big tap-only clay scroll button (no gaze zone; the 4 gaze zones are already in use). */
@Composable
private fun EmergencyScrollButton(
    text: String,
    icon: ImageVector,
    contentDesc: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = if (enabled) LazarusColors.ClayCardDefault else LazarusColors.SolidPanel
    val content = if (enabled) LazarusColors.PrimaryText else LazarusColors.SecondaryText
    val border = if (enabled) BorderStroke(2.dp, LazarusColors.FocusRing) else BorderStroke(1.dp, LazarusColors.Border)
    LazarusClayCard(
        modifier = modifier
            .heightIn(min = 58.dp)
            .semantics { contentDescription = contentDesc },
        containerColor = container,
        contentColor = content,
        shape = RoundedCornerShape(22.dp),
        cornerRadius = 22.dp,
        border = border,
        enabled = enabled,
        shadowElevation = 6.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(28.dp),
            )
            Text(
                text = text,
                color = content,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
    // Urgent cards keep SosContainer/SosText even while speaking (never replaced by mint).
    val container = when {
        isUrgent -> LazarusColors.SosContainer
        isCurrentlySpoken -> LazarusColors.ClayCardTop1
        else -> LazarusColors.ClayCardDefault
    }
    val accent = if (isUrgent) LazarusColors.SosText else LazarusColors.FocusRing
    val border = when {
        isCurrentlySpoken && isUrgent -> BorderStroke(3.dp, LazarusColors.SosText)
        isCurrentlySpoken -> BorderStroke(3.dp, LazarusColors.FocusRing)
        isUrgent -> BorderStroke(1.5.dp, LazarusColors.SosText.copy(alpha = 0.55f))
        else -> BorderStroke(1.dp, LazarusColors.Border)
    }
    val (pressed, pulse) = rememberClayPulse(autoTrigger = isCurrentlySpoken)

    LazarusClayCard(
        modifier = Modifier.fillMaxWidth().heightIn(min = EmergencyCardMinHeight),
        containerColor = container,
        contentColor = LazarusColors.PrimaryText,
        shape = RoundedCornerShape(22.dp),
        cornerRadius = 22.dp,
        border = border,
        pressed = pressed,
        shadowElevation = 6.dp,
        onClick = {
            pulse()
            onClick()
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = EmergencyCardMinHeight)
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
                        .size(38.dp)
                        .background(
                            if (isUrgent) LazarusColors.SolidPanel else LazarusColors.StatusLockedBg,
                            RoundedCornerShape(12.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = iconForPhrase(phrase.triggerWord),
                        contentDescription = phrase.triggerWord,
                        tint = accent,
                        modifier = Modifier.size(24.dp),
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
