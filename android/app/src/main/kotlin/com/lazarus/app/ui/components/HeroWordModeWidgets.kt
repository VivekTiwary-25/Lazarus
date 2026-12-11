package com.lazarus.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.WordCandidate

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

@Composable
fun HeroTop3CandidateRow(
    candidates: List<WordCandidate>,
    gazeState: GazeUiState,
    isGazeConfirming: Boolean,
    onTapCandidate: (candidateIndex: Int) -> Unit,
    onTapRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val orderedCandidates = remember(candidates) { slotOrderForCandidates(candidates) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroCandidateSlots.forEachIndexed { slot, (candidateIndex, zone) ->
                val candidate = orderedCandidates[slot]
                val isCenter = zone == GazeZone.CENTER
                val active = isGazeConfirming && gazeState.activeZone == zone
                Surface(
                    onClick = { onTapCandidate(candidateIndex) },
                    enabled = candidate != null,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    shape = RoundedCornerShape(18.dp),
                    color = if (isCenter) LazarusColors.SoftMint else LazarusColors.CardWhite,
                    border = BorderStroke(
                        if (isCenter) 2.dp else 1.dp,
                        if (isCenter) LazarusColors.TealDeep else LazarusColors.Border,
                    ),
                    shadowElevation = if (isCenter) 5.dp else 0.dp,
                ) {
                    Column(
                        modifier = Modifier.heightIn(min = 152.dp).padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    ) {
                        Text(
                            text = "Top-${candidateIndex + 1}",
                            color = LazarusColors.TealDeep,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = candidate?.text ?: "—",
                            color = LazarusColors.Navy,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            if (candidate != null && active && gazeState.dwellProgress > 0f) {
                                HeroDwellRing(gazeState.dwellProgress, "Confirm ${candidate.text}")
                            }
                        }
                        if (candidate != null && isCenter && active && !gazeState.centerArmed) {
                            Text(
                                text = "Hold or glance to arm",
                                modifier = Modifier.background(
                                    LazarusColors.CardWhite,
                                    RoundedCornerShape(10.dp),
                                ).padding(horizontal = 6.dp, vertical = 4.dp),
                                color = LazarusColors.Navy,
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
        TextButton(onClick = onTapRetry, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Look ↑ to retry", color = LazarusColors.TealDeep, fontSize = 13.sp)
                if (isGazeConfirming && gazeState.activeZone == GazeZone.UP_RETRY && gazeState.dwellProgress > 0f) {
                    HeroDwellRing(gazeState.dwellProgress, "Retry word")
                }
            }
        }
    }
}

@Composable
private fun HeroDwellRing(progress: Float, description: String) {
    val boundedProgress = progress.coerceIn(0f, 1f)
    Canvas(
        Modifier.size(28.dp).semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo(boundedProgress, 0f..1f)
        },
    ) {
        val stroke = 3.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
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
            color = LazarusColors.TealDeep,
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
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = LazarusColors.SoftAmberBg,
        border = BorderStroke(1.dp, LazarusColors.SoftAmberBorder),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Not sure — try again", color = LazarusColors.Navy, fontWeight = FontWeight.Bold)
                mapNotSureReason(reason)?.let {
                    Text(it, color = LazarusColors.Navy, fontSize = 13.sp)
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = "Dismiss message", tint = LazarusColors.Navy)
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
    val hasSentence = sentenceWords.isNotEmpty()
    val sentence = remember(sentenceWords) { sentenceWords.joinToString(" ") }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = LazarusColors.CardWhite,
        border = BorderStroke(1.dp, LazarusColors.Border),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Your sentence", color = LazarusColors.MutedText, fontSize = 12.sp)
                    Text(
                        text = if (hasSentence) sentence else "Mouth a word to begin",
                        color = LazarusColors.Navy,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 20.sp,
                    )
                    if (hasSentence && locale != SupportedLocale.EN_IN) {
                        Text(localizedPreview, color = LazarusColors.TealDeep, fontSize = 16.sp)
                    }
                }
                if (canUndo) {
                    IconButton(onClick = onUndo) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, "Undo last word", tint = LazarusColors.Navy)
                    }
                }
            }
            Button(
                onClick = onSpeakTap,
                enabled = hasSentence,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LazarusColors.Navy, contentColor = Color.White),
            ) {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(if (isSpeaking) "Speaking…" else "Speak", fontWeight = FontWeight.Bold)
            }
            if (hasSentence) {
                Surface(
                    onClick = onSpeakTap,
                    shape = RoundedCornerShape(14.dp),
                    color = LazarusColors.SoftMint,
                    border = BorderStroke(1.dp, LazarusColors.MintBorder),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Look ↑ to speak", color = LazarusColors.Navy, fontSize = 14.sp)
                        LinearProgressIndicator(
                            progress = { speakChipGazeProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = LazarusColors.TealDeep,
                            trackColor = LazarusColors.Border,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LearningLipsMeterCard(stats: LearningMeterStats, modifier: Modifier = Modifier) {
    val points = remember(stats.rollingTop1History) { computeSparklinePoints(stats.rollingTop1History) }
    val hasHistory = stats.rollingTop1History.isNotEmpty()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = LazarusColors.CardWhite,
        border = BorderStroke(1.dp, LazarusColors.Border),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Learning your lips", color = LazarusColors.Navy, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(
                text = if (stats.totalConfirmedWords > 0) "+${stats.totalConfirmedWords} words learned" else "Ready to adapt",
                color = LazarusColors.TealDeep,
                fontSize = 14.sp,
            )
            Canvas(
                modifier = Modifier.fillMaxWidth().height(44.dp).semantics {
                    contentDescription = if (hasHistory) "Recent Top-1 accuracy" else "No learning history yet"
                },
            ) {
                val inset = 3.dp.toPx()
                val width = (size.width - 2 * inset).coerceAtLeast(0f)
                val height = (size.height - 2 * inset).coerceAtLeast(0f)
                for (index in 1 until points.size) {
                    val from = points[index - 1]
                    val to = points[index]
                    drawLine(
                        color = if (hasHistory) LazarusColors.TealDeep else LazarusColors.Border,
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
