package com.lazarus.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.WordCandidate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val HeroCandidateSlots = listOf(1 to GazeZone.LEFT, 0 to GazeZone.CENTER, 2 to GazeZone.RIGHT)

/** Keeps empty slots in place: a missing Top-2 must never move Top-1 to the left. */
internal fun slotOrderForCandidates(candidates: List<WordCandidate>): List<WordCandidate?> =
    HeroCandidateSlots.map { (index, _) -> candidates.getOrNull(index) }

internal fun mapNotSureReason(reason: String?): String? = when (reason) {
    "TOO_SHORT" -> "Clip too short"
    "LOW_MOTION" -> "Mouth a bit clearer"
    "LOW_SIMILARITY", "FLAT_MARGIN" -> "Word not recognized"
    "NO_ENROLLED_WORDS" -> "Enroll words in Recorder first"
    else -> null // Unknown engine codes are not useful patient-facing instructions.
}

/** Normalized canvas coordinates (y=0 at the top); empty history is a neutral baseline. */
internal fun computeSparklinePoints(history: List<Float>): List<Offset> = when (history.size) {
    0 -> listOf(Offset(0f, 0.5f), Offset(1f, 0.5f))
    1 -> {
        val y = 1f - history[0].coerceIn(0f, 1f)
        listOf(Offset(0f, y), Offset(1f, y))
    }
    else -> history.mapIndexed { index, value ->
        Offset(index.toFloat() / history.lastIndex, 1f - value.coerceIn(0f, 1f))
    }
}

/**
 * Chunky opaque clay capsule "Look ↑ to retry" hint (tappable fallback). Shows a dwell ring
 * while the user's gaze dwells on UP_RETRY. Static when idle (zero looping motion).
 */
@Composable
fun HeroRetryHintPill(
    gazeState: GazeUiState,
    isGazeConfirming: Boolean,
    onTapRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val retryActive = isGazeConfirming && gazeState.activeZone == GazeZone.UP_RETRY
    val shape = RoundedCornerShape(20.dp)
    Surface(
        onClick = onTapRetry,
        modifier = modifier
            .heightIn(min = 44.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "Look up to retry"
                role = Role.Button
            },
        shape = shape,
        color = LazarusColors.SolidPanel,
        contentColor = LazarusColors.FocusRing,
        border = BorderStroke(if (retryActive) 2.5.dp else 1.5.dp, LazarusColors.FocusRing),
        tonalElevation = 0.dp,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 44.dp)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = null,
                tint = LazarusColors.FocusRing,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = "Look ↑ to retry",
                color = LazarusColors.FocusRing,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
            if (retryActive && gazeState.dwellProgress > 0f) {
                HeroDwellRing(gazeState.dwellProgress, "Retry word", ringSize = 28.dp)
            }
        }
    }
}

@Composable
fun HeroTop3CandidateRow(
    candidates: List<WordCandidate>,
    gazeState: GazeUiState,
    isGazeConfirming: Boolean,
    onTapCandidate: (candidateIndex: Int) -> Unit,
    onTapRetry: () -> Unit,
    modifier: Modifier = Modifier,
    confirmedWordCount: Int = 0,
    retryAtTop: Boolean = true,
    showRetryHint: Boolean = true,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val orderedCandidates = remember(candidates) { slotOrderForCandidates(candidates) }

    // Post-confirm press-in & spring-back pulse (strictly triggered on confirm, ZERO idle motion).
    var pulsedCandidateIndex by remember { mutableStateOf<Int?>(null) }
    var pulseToken by remember { mutableIntStateOf(0) }
    var lastGazeZone by remember { mutableStateOf(GazeZone.NONE) }
    var prevConfirmedCount by remember { mutableIntStateOf(confirmedWordCount) }
    var lastTapTriggerMs by remember { mutableStateOf(0L) }

    if (isGazeConfirming && gazeState.activeZone in setOf(GazeZone.LEFT, GazeZone.CENTER, GazeZone.RIGHT)) {
        lastGazeZone = gazeState.activeZone
    }

    LaunchedEffect(confirmedWordCount) {
        val increased = confirmedWordCount > prevConfirmedCount
        prevConfirmedCount = confirmedWordCount
        if (increased && !reducedMotion) {
            val now = System.currentTimeMillis()
            if (now - lastTapTriggerMs > 180L) {
                val gazeCandidateIdx = when (lastGazeZone) {
                    GazeZone.LEFT -> 1
                    GazeZone.CENTER -> 0
                    GazeZone.RIGHT -> 2
                    else -> null
                }
                if (gazeCandidateIdx != null) {
                    pulsedCandidateIndex = gazeCandidateIdx
                    pulseToken += 1
                }
            }
        }
    }

    LaunchedEffect(pulseToken) {
        if (pulsedCandidateIndex != null) {
            delay(190L)
            pulsedCandidateIndex = null
        }
    }

    val retryPill: @Composable (Modifier) -> Unit = { pillModifier ->
        HeroRetryHintPill(
            gazeState = gazeState,
            isGazeConfirming = isGazeConfirming,
            onTapRetry = onTapRetry,
            modifier = pillModifier,
        )
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showRetryHint && retryAtTop) {
            retryPill(Modifier.align(Alignment.CenterHorizontally))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroCandidateSlots.forEachIndexed { slot, (candidateIndex, zone) ->
                val candidate = orderedCandidates[slot]
                val isCenter = zone == GazeZone.CENTER
                val active = isGazeConfirming && gazeState.activeZone == zone
                val isConfirmPulsing = pulsedCandidateIndex == candidateIndex
                val cardBorder = when {
                    active -> BorderStroke(3.dp, LazarusColors.FocusRing)
                    isCenter -> BorderStroke(1.5.dp, LazarusColors.FocusRing)
                    else -> BorderStroke(1.dp, LazarusColors.Border)
                }

                LazarusClayCard(
                    onClick = {
                        if (!reducedMotion) {
                            lastTapTriggerMs = System.currentTimeMillis()
                            pulsedCandidateIndex = candidateIndex
                            pulseToken += 1
                        }
                        onTapCandidate(candidateIndex)
                    },
                    enabled = candidate != null,
                    pressed = isConfirmPulsing,
                    modifier = Modifier
                        .weight(if (isCenter) 1.14f else 1f)
                        .fillMaxHeight(),
                    shape = RoundedCornerShape(22.dp),
                    cornerRadius = 22.dp,
                    // Opaque audited fills so labels stay legible over live camera video.
                    containerColor = if (isCenter) LazarusColors.ClayCardTop1 else LazarusColors.ClayCardDefault,
                    contentColor = LazarusColors.PrimaryText,
                    border = cardBorder,
                    shadowElevation = if (isCenter) 8.dp else 5.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 124.dp)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    ) {
                        // Rank caption + reserved dwell-ring slot (fixed height -> no layout jump).
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 34.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Top-${candidateIndex + 1}",
                                color = LazarusColors.SecondaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(start = 4.dp),
                            )
                            if (candidate != null && active && gazeState.dwellProgress > 0f) {
                                HeroDwellRing(gazeState.dwellProgress, "Confirm ${candidate.text}")
                            }
                        }
                        Text(
                            text = candidate?.text ?: "—",
                            color = if (candidate != null) LazarusColors.PrimaryText else LazarusColors.SecondaryText,
                            fontSize = if (isCenter) 22.sp else 19.sp,
                            lineHeight = if (isCenter) 26.sp else 23.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // Centre Re-Arm Rule cue stays visible whenever the user looks at Centre.
                        if (candidate != null && isCenter && active) {
                            if (!gazeState.centerArmed) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(LazarusColors.SolidPanel)
                                        .border(1.dp, LazarusColors.FocusRing, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = null,
                                        tint = LazarusColors.FocusRing,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = "Hold or glance to arm",
                                        color = LazarusColors.PrimaryText,
                                        fontSize = 12.sp,
                                        lineHeight = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(LazarusColors.StatusLockedBg)
                                        .border(1.dp, LazarusColors.MintBorder, RoundedCornerShape(10.dp))
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = LazarusColors.StatusLockedText,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = "Armed",
                                        color = LazarusColors.StatusLockedText,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (showRetryHint && !retryAtTop) {
            retryPill(Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun HeroDwellRing(progress: Float, description: String, ringSize: Dp = 34.dp) {
    val boundedProgress = progress.coerceIn(0f, 1f)
    Canvas(
        Modifier
            .size(ringSize)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(boundedProgress, 0f..1f)
            },
    ) {
        val stroke = 3.5.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawCircle(
            color = LazarusColors.SolidPanel,
            radius = size.minDimension / 2f,
        )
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

@Composable
fun NotSureRejectionBanner(
    reason: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazarusGlassBar(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        blurRadius = 18.dp,
        borderColor = LazarusColors.FocusRing.copy(alpha = 0.45f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = LazarusColors.FocusRing,
                modifier = Modifier.size(22.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Not sure — try again",
                    color = LazarusColors.PrimaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                mapNotSureReason(reason)?.let {
                    Text(
                        text = it,
                        color = LazarusColors.SecondaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss message",
                    tint = LazarusColors.PrimaryText,
                )
            }
        }
    }
}

@Composable
fun HeroSentenceBar(
    sentenceWords: List<String>,
    localizedPreview: String,
    locale: SupportedLocale,
    canUndo: Boolean,
    isSpeaking: Boolean,
    speakChipGazeProgress: Float,
    onUndo: () -> Unit,
    onSpeakTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotionEnabled()
    val hasSentence = sentenceWords.isNotEmpty()
    val sentence = remember(sentenceWords) { sentenceWords.joinToString(" ") }

    // Motion 2: Confirmed word flies into the sentence bar ONLY when sentence grows by +1.
    var prevCount by remember { mutableIntStateOf(sentenceWords.size) }
    val flyProgress = remember { Animatable(1f) }
    var isFlying by remember { mutableStateOf(false) }

    LaunchedEffect(sentenceWords) {
        val currentCount = sentenceWords.size
        val grewByOne = currentCount == prevCount + 1 && currentCount > 0
        prevCount = currentCount
        if (grewByOne && !reducedMotion) {
            isFlying = true
            flyProgress.snapTo(0f)
            flyProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.72f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
            isFlying = false
        } else {
            isFlying = false
            flyProgress.snapTo(1f)
        }
    }

    LazarusClayCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = LazarusColors.SolidPanel,
        contentColor = LazarusColors.PrimaryText,
        shape = RoundedCornerShape(24.dp),
        cornerRadius = 24.dp,
        border = BorderStroke(1.dp, LazarusColors.Border),
        shadowElevation = 5.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "Your sentence",
                        color = LazarusColors.SecondaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (isFlying && hasSentence) {
                        val p = flyProgress.value.coerceIn(0f, 1f)
                        val prefix = remember(sentenceWords) {
                            sentenceWords.dropLast(1).joinToString(" ")
                        }
                        val newestWord = sentenceWords.last()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.semantics { contentDescription = sentence },
                        ) {
                            if (prefix.isNotEmpty()) {
                                Text(
                                    text = prefix,
                                    color = LazarusColors.PrimaryText,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 20.sp,
                                    lineHeight = 26.sp,
                                )
                            }
                            Text(
                                text = newestWord,
                                color = LazarusColors.PrimaryText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp,
                                lineHeight = 26.sp,
                                modifier = Modifier
                                    .graphicsLayer {
                                        translationY = (1f - p) * 36.dp.toPx()
                                        val s = 0.85f + 0.15f * p
                                        scaleX = s
                                        scaleY = s
                                        alpha = p
                                    }
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(LazarusColors.ClayCardTop1.copy(alpha = (1f - p).coerceIn(0f, 1f)))
                                    .padding(horizontal = 4.dp),
                            )
                        }
                    } else {
                        Text(
                            text = if (hasSentence) sentence else "Mouth a word to begin",
                            color = if (hasSentence) LazarusColors.PrimaryText else LazarusColors.SecondaryText,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 20.sp,
                            lineHeight = 26.sp,
                        )
                    }
                    if (hasSentence && locale != SupportedLocale.EN_IN) {
                        Text(
                            text = localizedPreview,
                            color = LazarusColors.FocusRing,
                            fontSize = 18.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (canUndo) {
                    LazarusClayCard(
                        onClick = onUndo,
                        modifier = Modifier
                            .size(52.dp)
                            .semantics {
                                contentDescription = "Undo last word"
                                role = Role.Button
                            },
                        containerColor = LazarusColors.ClayCardDefault,
                        contentColor = LazarusColors.PrimaryText,
                        shape = RoundedCornerShape(16.dp),
                        cornerRadius = 16.dp,
                        border = BorderStroke(1.dp, LazarusColors.Border),
                        shadowElevation = 4.dp,
                    ) {
                        Box(
                            modifier = Modifier.size(52.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = null,
                                tint = LazarusColors.PrimaryText,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                    }
                }
            }

            // Primary Clay Speak button (enabled ONLY when sentence is non-empty).
            LazarusClayCard(
                onClick = onSpeakTap,
                enabled = hasSentence,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp),
                shape = RoundedCornerShape(22.dp),
                cornerRadius = 22.dp,
                containerColor = if (hasSentence) LazarusColors.ClaySpeakButton else LazarusColors.ClayCardDefault,
                contentColor = if (hasSentence) LazarusColors.SpeakLabel else LazarusColors.SecondaryText,
                border = if (hasSentence) {
                    BorderStroke(1.5.dp, LazarusColors.FocusRing)
                } else {
                    BorderStroke(1.dp, LazarusColors.Border)
                },
                shadowElevation = if (hasSentence) 7.dp else 0.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 60.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Motion 4: Soft concentric calm-teal ripple ONLY while TTS is actively speaking.
                    if (isSpeaking && !reducedMotion) {
                        SpeakActiveRippleOverlay(modifier = Modifier.matchParentSize())
                    }
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = null,
                            tint = if (hasSentence) LazarusColors.SpeakLabel else LazarusColors.SecondaryText,
                            modifier = Modifier.size(26.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (isSpeaking) "Speaking…" else "Speak",
                            color = if (hasSentence) LazarusColors.SpeakLabel else LazarusColors.SecondaryText,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Compact hands-free "Look ↑ to speak" progress pill (also tappable as fallback).
            if (hasSentence) {
                Surface(
                    onClick = onSpeakTap,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Look up to speak"
                            role = Role.Button
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = LazarusColors.ClayCardTop1,
                    border = BorderStroke(1.dp, LazarusColors.FocusRing),
                    tonalElevation = 0.dp,
                    shadowElevation = 2.dp,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 40.dp)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = null,
                            tint = LazarusColors.PrimaryText,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Look ↑ to speak",
                            color = LazarusColors.PrimaryText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                        )
                        LinearProgressIndicator(
                            progress = { speakChipGazeProgress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(8.dp)
                                .clip(CircleShape)
                                .clearAndSetSemantics {},
                            color = LazarusColors.FocusRing,
                            trackColor = LazarusColors.SolidPanel,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Mounted strictly while `isSpeaking == true && !reducedMotion`.
 * Unmounts immediately when speech completes so zero animation runs when idle.
 */
@Composable
private fun SpeakActiveRippleOverlay(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "SpeakActiveRipple")
    val ring1 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 950, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "SpeakRing1",
    )
    val ring2 = (ring1 + 0.5f) % 1f

    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val baseRadius = size.height * 0.42f
        val maxRadius = size.width * 0.48f
        listOf(ring1, ring2).forEach { phase ->
            val radius = baseRadius + (maxRadius - baseRadius) * phase
            val alpha = (1f - phase) * 0.34f
            drawCircle(
                color = LazarusColors.Teal.copy(alpha = alpha),
                radius = radius,
                center = center,
                style = Stroke(width = 2.5.dp.toPx()),
            )
        }
    }
}

@Composable
fun LearningLipsMeterCard(stats: LearningMeterStats, modifier: Modifier = Modifier) {
    val reducedMotion = rememberReducedMotionEnabled()
    val points = remember(stats.rollingTop1History) { computeSparklinePoints(stats.rollingTop1History) }
    val hasHistory = stats.rollingTop1History.isNotEmpty()

    // Smooth notch fill based on honest confirmed word count (milestone stride of 20 words).
    val targetFill = remember(stats.totalConfirmedWords) {
        if (stats.totalConfirmedWords <= 0) {
            0f
        } else {
            val remainder = stats.totalConfirmedWords % 20
            (if (remainder == 0) 20 else remainder) / 20f
        }
    }
    val animatedFill by animateFloatAsState(
        targetValue = targetFill,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 360),
        label = "LearningNotchFill",
    )

    // Motion 3: One-shot warm calm-teal/gold border glow + floating "+1" ONLY on increment.
    var prevConfirmed by remember { mutableIntStateOf(stats.totalConfirmedWords) }
    val glowAlpha = remember { Animatable(0f) }
    val plusOneProgress = remember { Animatable(0f) }
    var showPlusOne by remember { mutableStateOf(false) }

    LaunchedEffect(stats.totalConfirmedWords) {
        val current = stats.totalConfirmedWords
        val increased = current > prevConfirmed
        prevConfirmed = current
        if (increased && !reducedMotion) {
            launch {
                glowAlpha.snapTo(1f)
                glowAlpha.animateTo(0f, tween(durationMillis = 650))
            }
            launch {
                showPlusOne = true
                plusOneProgress.snapTo(0f)
                plusOneProgress.animateTo(1f, tween(durationMillis = 750))
                showPlusOne = false
            }
        }
    }

    val warmGoldGlow = Color(0xFFD49B35)
    val glowAmount = glowAlpha.value.coerceIn(0f, 1f)
    val animatedBorderColor = lerp(LazarusColors.Border, warmGoldGlow, glowAmount)

    Box(modifier = modifier.fillMaxWidth()) {
        LazarusClayCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = LazarusColors.SolidPanel,
            contentColor = LazarusColors.PrimaryText,
            shape = RoundedCornerShape(22.dp),
            cornerRadius = 22.dp,
            border = BorderStroke(1.dp + (1.5f * glowAmount).dp, animatedBorderColor),
            shadowElevation = 5.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(warmGoldGlow.copy(alpha = 0.08f * glowAmount)),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Learning your lips",
                            color = LazarusColors.PrimaryText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                        Text(
                            text = if (stats.totalConfirmedWords > 0) {
                                "+${stats.totalConfirmedWords} words learned"
                            } else {
                                "Ready to adapt"
                            },
                            color = LazarusColors.FocusRing,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    // Notch progress fill bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(LazarusColors.ClayCardDefault),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedFill.coerceIn(0f, 1f))
                                .clip(CircleShape)
                                .background(LazarusColors.FocusRing),
                        )
                    }

                    // Honest rolling Top-1 accuracy sparkline
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(22.dp)
                            .semantics {
                                contentDescription = if (hasHistory) {
                                    "Recent Top-1 accuracy"
                                } else {
                                    "No learning history yet"
                                }
                            },
                    ) {
                        val inset = 2.dp.toPx()
                        val width = (size.width - 2 * inset).coerceAtLeast(0f)
                        val height = (size.height - 2 * inset).coerceAtLeast(0f)
                        for (index in 1 until points.size) {
                            val from = points[index - 1]
                            val to = points[index]
                            drawLine(
                                color = if (hasHistory) LazarusColors.FocusRing else LazarusColors.Border,
                                start = Offset(inset + from.x * width, inset + from.y * height),
                                end = Offset(inset + to.x * width, inset + to.y * height),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                }
            }
        }

        // One-shot floating "+1" badge on confirmed word increment
        if (showPlusOne) {
            val p = plusOneProgress.value.coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 14.dp, top = 4.dp)
                    .graphicsLayer {
                        translationY = -22.dp.toPx() * p
                        alpha = (1f - p).coerceIn(0f, 1f)
                    }
                    .clip(CircleShape)
                    .background(LazarusColors.StatusLockedBg)
                    .border(1.dp, LazarusColors.FocusRing, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "+1",
                    color = LazarusColors.StatusLockedText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
