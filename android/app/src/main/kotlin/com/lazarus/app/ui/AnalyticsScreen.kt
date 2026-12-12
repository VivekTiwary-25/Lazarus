package com.lazarus.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.LastPredictionAnalytics
import com.lazarus.app.ui.components.LazarusClayButton
import com.lazarus.app.ui.components.LazarusClayCard
import com.lazarus.app.ui.components.LearningLipsMeterCard
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.app.ui.components.benchmarkButtonLabel
import com.lazarus.app.ui.components.benchmarkDisplayText
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LearningMeterStats
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.contracts.WordCandidate
import com.lazarus.vision.VisionStats
import java.util.Locale

// =====================================================================================
// Pure-Kotlin, host-JVM testable history + state
// =====================================================================================

/** Immutable copy of the rolling analytics histories (oldest first). Empty = nothing measured yet. */
data class AnalyticsHistorySnapshot(
    val fpsHistory: List<Float> = emptyList(),
    val visionLatencyMsHistory: List<Float> = emptyList(),
    val vsrLatencyMsHistory: List<Float> = emptyList(),
    val lipEnergyHistory: List<Float> = emptyList(),
)

/**
 * Thread-safe fixed-size ring buffers feeding the Analytics sparklines.
 *
 * Honesty rules: only real measurements are recorded. Non-finite values, negative values and the
 * engine's "not measured yet" zeros (fps == 0, median latency == 0) are ignored rather than plotted.
 * Lip energy is throttled to one sample per [energySampleIntervalMs] so the trend covers a useful window.
 */
class AnalyticsHistoryTracker(
    private val maxSamples: Int = 24,
    private val energySampleIntervalMs: Long = 200L,
) {
    init {
        require(maxSamples > 0) { "maxSamples must be > 0" }
        require(energySampleIntervalMs >= 0L) { "energySampleIntervalMs must be >= 0" }
    }

    private val lock = Any()
    private val fps = ArrayDeque<Float>()
    private val visionLatency = ArrayDeque<Float>()
    private val vsrLatency = ArrayDeque<Float>()
    private val lipEnergy = ArrayDeque<Float>()
    private var lastEnergySampleMs: Long? = null

    fun recordVisionStats(stats: VisionStats): AnalyticsHistorySnapshot = synchronized(lock) {
        if (stats.fps.isFinite() && stats.fps > 0f) push(fps, stats.fps)
        if (stats.medianLatencyMs > 0L) push(visionLatency, stats.medianLatencyMs.toFloat())
        snapshotLocked()
    }

    fun recordVsrLatency(latencyMs: Long): AnalyticsHistorySnapshot = synchronized(lock) {
        if (latencyMs >= 0L) push(vsrLatency, latencyMs.toFloat())
        snapshotLocked()
    }

    fun recordLipEnergy(energy: Float, timestampMs: Long): AnalyticsHistorySnapshot = synchronized(lock) {
        if (energy.isFinite() && energy >= 0f) {
            val last = lastEnergySampleMs
            // Accept the first sample, any sample past the interval, or a clock that went backwards.
            if (last == null || timestampMs < last || timestampMs - last >= energySampleIntervalMs) {
                push(lipEnergy, energy)
                lastEnergySampleMs = timestampMs
            }
        }
        snapshotLocked()
    }

    fun snapshot(): AnalyticsHistorySnapshot = synchronized(lock) { snapshotLocked() }

    private fun push(buffer: ArrayDeque<Float>, value: Float) {
        buffer.addLast(value)
        while (buffer.size > maxSamples) buffer.removeFirst()
    }

    private fun snapshotLocked() = AnalyticsHistorySnapshot(
        fpsHistory = fps.toList(),
        visionLatencyMsHistory = visionLatency.toList(),
        vsrLatencyMsHistory = vsrLatency.toList(),
        lipEnergyHistory = lipEnergy.toList(),
    )
}

data class AnalyticsUiState(
    val visionStats: VisionStats = VisionStats(),
    val faceDetected: Boolean = false,
    val lipsTracked: Boolean = false,
    val eyesTracked: Boolean = false,
    val fsmState: LazarusFsmState = LazarusFsmState.CALIBRATING,
    val vadStatus: String = "Idle",
    val isCapturing: Boolean = false,
    val currentLipEnergy: Float = 0f,
    val lastClipFrameCount: Int? = null,
    val lastClipPeakMotion: Float? = null,
    val lastClipSummary: String? = null,
    val savedCropMessage: String? = null,
    val lastPrediction: LastPredictionAnalytics = LastPredictionAnalytics(),
    val lastVsrLatencyMs: Long? = null,
    val learningStats: LearningMeterStats = LearningMeterStats(0, emptyList()),
    val enrolledWordsCount: Int = 0,
    val enrolledClipsCount: Int = 0,
    val engineMode: VsrEngineMode = VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY,
    val vocabPreset: VocabPreset = VocabPreset.CORE_40,
    val pretrainedModelLabel: String = "unavailable",
    val gazeCalibrated: Boolean = false,
    val calibrationProfile: GazeCalibrationProfile? = null,
    val usbConnected: Boolean = false,
    val isBenchmarking: Boolean = false,
    val lastBenchmarkSummary: String? = null,
    val history: AnalyticsHistorySnapshot = AnalyticsHistorySnapshot(),
)

// ----------------------------------------------------------------- pure formatting helpers

private const val NO_VALUE = "—"

internal fun analyticsFormatFixed(value: Float?, decimals: Int): String =
    if (value == null || !value.isFinite()) NO_VALUE else String.format(Locale.US, "%.${decimals}f", value)

internal fun analyticsFpsText(fps: Float): String =
    if (!fps.isFinite() || fps <= 0f) NO_VALUE else String.format(Locale.US, "%.1f fps", fps)

internal fun analyticsMsText(latencyMs: Long?): String =
    if (latencyMs == null || latencyMs < 0L) NO_VALUE else "$latencyMs ms"

internal fun analyticsEngineLabel(mode: VsrEngineMode): String = when (mode) {
    VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY -> "Hybrid A+B"
    VsrEngineMode.PRETRAINED_ONLY -> "Engine A (pretrained)"
    VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY -> "Engine B (articulatory)"
}

/**
 * Normalises a sparkline history to `0f..1f` (1 = top). Non-finite samples are dropped.
 * With [autoScale] the series is stretched over its own `min..max`; an all-equal series becomes a
 * flat mid line. Without it values are assumed already in `0..1` and are clamped.
 */
internal fun analyticsNormalizeSparkline(values: List<Float>, autoScale: Boolean): List<Float> {
    val finite = values.filter { it.isFinite() }
    if (finite.isEmpty()) return emptyList()
    if (!autoScale) return finite.map { it.coerceIn(0f, 1f) }
    val min = finite.min()
    val max = finite.max()
    val range = max - min
    if (range < 1e-6f) return finite.map { 0.5f }
    return finite.map { ((it - min) / range).coerceIn(0f, 1f) }
}

/**
 * Bar fractions for the ranked Top-3 rows. Non-negative scores are proportional to the best score;
 * signed (log-domain) scores are min-max scaled with a visible floor so every row keeps a sliver.
 */
internal fun analyticsScoreBarFractions(candidates: List<WordCandidate>): List<Float> {
    if (candidates.isEmpty()) return emptyList()
    val scores = candidates.map { if (it.score.isFinite()) it.score else Float.NaN }
    val finite = scores.filter { !it.isNaN() }
    if (finite.isEmpty()) return scores.map { 0f }
    val max = finite.max()
    val min = finite.min()
    return scores.map { s ->
        when {
            s.isNaN() -> 0f
            min >= 0f && max > 0f -> (s / max).coerceIn(0f, 1f)
            max - min > 1e-6f -> (0.15f + 0.85f * (s - min) / (max - min)).coerceIn(0f, 1f)
            else -> 1f
        }
    }
}

// =====================================================================================
// Composables
// =====================================================================================

@Composable
fun AnalyticsScreen(
    state: AnalyticsUiState,
    onSaveCrop: () -> Unit,
    onRunBenchmark: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AnalyticsHeader(usbConnected = state.usbConnected)
        VisionPerformanceGroup(state)
        FaceTrackingGroup(state)
        LastPredictionGroup(state.lastPrediction)
        LearningGroup(state)
        GazeCalibrationGroup(state.gazeCalibrated, state.calibrationProfile)
        TechnicalToolsGroup(state, onSaveCrop = onSaveCrop, onRunBenchmark = onRunBenchmark)
    }
}

@Composable
private fun AnalyticsHeader(usbConnected: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Analytics & Diagnostics",
            color = LazarusColors.PrimaryText,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        StatusPill(
            text = if (usbConnected) "USB Connected" else "Offline",
            icon = if (usbConnected) Icons.Rounded.Usb else Icons.Rounded.WifiOff,
            background = if (usbConnected) LazarusColors.StatusLockedBg else LazarusColors.SolidPanel,
            foreground = if (usbConnected) LazarusColors.StatusLockedText else LazarusColors.SecondaryText,
            borderColor = if (usbConnected) LazarusColors.MintBorder else LazarusColors.Border,
        )
    }
}

// ----------------------------------------------------------------- Group 1

@Composable
private fun VisionPerformanceGroup(state: AnalyticsUiState) {
    val stats = state.visionStats
    val history = state.history
    val hasVisionLatency = stats.medianLatencyMs > 0L
    val resolution = if (stats.analysisWidth > 0 && stats.analysisHeight > 0) {
        "${stats.analysisWidth}×${stats.analysisHeight}"
    } else {
        null
    }

    AnalyticsGroup(title = "Vision & Inference Performance", icon = Icons.Rounded.Speed) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ClayStatTile(
                label = "GPU / FPS",
                value = analyticsFpsText(stats.fps),
                caption = listOfNotNull(stats.delegate, resolution).joinToString(" · "),
                icon = Icons.Rounded.Memory,
                sparkline = history.fpsHistory,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            ClayStatTile(
                label = "Vision ms",
                value = if (hasVisionLatency) "${stats.medianLatencyMs} ms" else NO_VALUE,
                caption = if (hasVisionLatency && stats.p90LatencyMs > 0L) "p90 ${stats.p90LatencyMs} ms" else "median / frame",
                icon = Icons.Rounded.Timer,
                sparkline = history.visionLatencyMsHistory,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ClayStatTile(
                label = "VSR ms",
                value = analyticsMsText(state.lastVsrLatencyMs),
                caption = "last prediction",
                icon = Icons.Rounded.Insights,
                sparkline = history.vsrLatencyMsHistory,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            ClayStatTile(
                label = "Engine",
                value = analyticsEngineLabel(state.engineMode),
                caption = "${state.vocabPreset.label} · ${state.pretrainedModelLabel.substringAfterLast('/')}",
                icon = Icons.Rounded.Tune,
                valueFontSize = 16.sp,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

// ----------------------------------------------------------------- Group 2

@Composable
private fun FaceTrackingGroup(state: AnalyticsUiState) {
    AnalyticsGroup(title = "Face Tracking & V-VAD", icon = Icons.Rounded.Face) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TrackingChip("Face", Icons.Rounded.Face, state.faceDetected, Modifier.weight(1f))
            TrackingChip("Lips", Icons.Rounded.RecordVoiceOver, state.lipsTracked, Modifier.weight(1f))
            TrackingChip("Eyes", Icons.Rounded.Visibility, state.eyesTracked, Modifier.weight(1f))
        }

        LazarusClayCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = LazarusColors.FocusRing,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (state.isCapturing) "V-VAD · ${state.vadStatus} (capturing)" else "V-VAD · ${state.vadStatus}",
                            color = LazarusColors.PrimaryText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    StatusPill(
                        text = state.fsmState.name,
                        icon = null,
                        background = LazarusColors.SolidPanel,
                        foreground = LazarusColors.PrimaryText,
                        borderColor = LazarusColors.FocusRing,
                        monospace = true,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "Lip energy",
                            color = LazarusColors.SecondaryText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = analyticsFormatFixed(state.currentLipEnergy, 3),
                            color = LazarusColors.PrimaryText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    MiniSparklineCanvas(
                        values = state.history.lipEnergyHistory,
                        modifier = Modifier
                            .weight(1f)
                            .height(34.dp),
                    )
                }
                state.lastClipSummary?.let {
                    Text(
                        text = it,
                        color = LazarusColors.SecondaryText,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ClayStatTile(
                label = "Last Clip Frames",
                value = state.lastClipFrameCount?.let { "${it}f" } ?: NO_VALUE,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            ClayStatTile(
                label = "Peak Motion",
                value = analyticsFormatFixed(state.lastClipPeakMotion, 3),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun TrackingChip(label: String, icon: ImageVector, tracked: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    val bg = if (tracked) LazarusColors.StatusLockedBg else LazarusColors.SolidPanel
    val fg = if (tracked) LazarusColors.StatusLockedText else LazarusColors.SecondaryText
    val status = if (tracked) "Locked" else "Idle"
    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, if (tracked) LazarusColors.MintBorder else LazarusColors.Border, shape)
            .padding(horizontal = 6.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$label $status" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
            Text(text = label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = if (tracked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = status,
                color = fg,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

// ----------------------------------------------------------------- Group 3

@Composable
private fun LastPredictionGroup(prediction: LastPredictionAnalytics) {
    AnalyticsGroup(title = "Last Prediction & OOV Gate", icon = Icons.Rounded.Insights) {
        when (prediction.accepted) {
            true -> GatePill(
                text = prediction.gateDecision,
                icon = Icons.Rounded.CheckCircle,
                background = LazarusColors.StatusLockedBg,
                foreground = LazarusColors.StatusLockedText,
                borderColor = LazarusColors.MintBorder,
            )
            false -> GatePill(
                text = prediction.gateDecision,
                icon = Icons.Rounded.WarningAmber,
                background = LazarusColors.SoftAmberBg,
                foreground = LazarusColors.PrimaryText,
                borderColor = LazarusColors.SoftAmberBorder,
            )
            null -> GatePill(
                text = prediction.gateDecision,
                icon = Icons.Rounded.RadioButtonUnchecked,
                background = LazarusColors.SolidPanel,
                foreground = LazarusColors.SecondaryText,
                borderColor = LazarusColors.Border,
            )
        }

        if (prediction.top3.isNotEmpty()) {
            val fractions = remember(prediction.top3) { analyticsScoreBarFractions(prediction.top3) }
            val slotLabels = listOf("Top-1 · Centre", "Top-2 · Left", "Top-3 · Right")
            prediction.top3.take(3).forEachIndexed { index, candidate ->
                CandidateRankRow(
                    slotLabel = slotLabels[index],
                    candidate = candidate,
                    barFraction = fractions.getOrElse(index) { 0f },
                    highlighted = index == 0,
                )
            }
        }

        if (prediction.accepted == false && prediction.maxSimilarity != null) {
            ReadoutLine("Peak similarity: ${analyticsFormatFixed(prediction.maxSimilarity, 3)}")
        }
        if (prediction.accepted != null) {
            ReadoutLine("Latency: ${analyticsMsText(prediction.latencyMs)}")
        }
    }
}

@Composable
private fun GatePill(text: String, icon: ImageVector, background: Color, foreground: Color, borderColor: Color) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(1.5.dp, borderColor, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Gate decision: $text" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = foreground, modifier = Modifier.size(22.dp))
        Text(
            text = text,
            color = foreground,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CandidateRankRow(
    slotLabel: String,
    candidate: WordCandidate,
    barFraction: Float,
    highlighted: Boolean,
) {
    LazarusClayCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = if (highlighted) LazarusColors.ClayCardTop1 else LazarusColors.ClayCardDefault,
        border = BorderStroke(if (highlighted) 1.5.dp else 1.dp, if (highlighted) LazarusColors.FocusRing else LazarusColors.Border),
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = slotLabel,
                        color = LazarusColors.SecondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        text = candidate.text,
                        color = LazarusColors.PrimaryText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = analyticsFormatFixed(candidate.score, 3),
                    color = LazarusColors.PrimaryText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
            }
            ScoreBar(fraction = barFraction)
            Text(
                text = "sim ${analyticsFormatFixed(candidate.visualSimilarity, 3)}   lm ${analyticsFormatFixed(candidate.lmLogProb, 2)}",
                color = LazarusColors.SecondaryText,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}

@Composable
private fun ScoreBar(fraction: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(CircleShape)
            .background(LazarusColors.SolidPanel)
            .border(1.dp, LazarusColors.Border, CircleShape),
    ) {
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(f)
                    .clip(CircleShape)
                    .background(LazarusColors.FocusRing),
            )
        }
    }
}

// ----------------------------------------------------------------- Group 4

@Composable
private fun LearningGroup(state: AnalyticsUiState) {
    AnalyticsGroup(title = "Learning Your Lips & Exemplars", icon = Icons.Rounded.School) {
        LearningLipsMeterCard(stats = state.learningStats)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ClayStatTile(
                label = "Enrolled Words",
                value = state.enrolledWordsCount.toString(),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            ClayStatTile(
                label = "Exemplar Clips",
                value = state.enrolledClipsCount.toString(),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            ClayStatTile(
                label = "Confirmed Learned",
                value = state.learningStats.totalConfirmedWords.toString(),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

// ----------------------------------------------------------------- Group 5

@Composable
private fun GazeCalibrationGroup(gazeCalibrated: Boolean, profile: GazeCalibrationProfile?) {
    AnalyticsGroup(
        title = "Gaze Calibration",
        icon = Icons.Rounded.Visibility,
        trailing = {
            StatusPill(
                text = if (gazeCalibrated) "Calibrated" else "Default Profile",
                icon = if (gazeCalibrated) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                background = if (gazeCalibrated) LazarusColors.StatusLockedBg else LazarusColors.SolidPanel,
                foreground = if (gazeCalibrated) LazarusColors.StatusLockedText else LazarusColors.SecondaryText,
                borderColor = if (gazeCalibrated) LazarusColors.MintBorder else LazarusColors.Border,
            )
        },
    ) {
        if (profile == null) {
            ReadoutLine("No calibration profile loaded")
        } else {
            LazarusClayCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CalibrationReadout("Centre", analyticsFormatFixed(profile.centerBaseline, 3))
                    CalibrationReadout("Left", analyticsFormatFixed(profile.leftThreshold, 3))
                    CalibrationReadout("Right", analyticsFormatFixed(profile.rightThreshold, 3))
                    CalibrationReadout("Up", analyticsFormatFixed(profile.upThreshold, 3))
                    CalibrationReadout("Dwell", "${profile.dwellDurationMs}ms")
                }
            }
        }
    }
}

@Composable
private fun CalibrationReadout(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = LazarusColors.SecondaryText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.width(84.dp),
        )
        Text(
            text = value,
            color = LazarusColors.PrimaryText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
        )
    }
}

// ----------------------------------------------------------------- Group 6

@Composable
private fun TechnicalToolsGroup(
    state: AnalyticsUiState,
    onSaveCrop: () -> Unit,
    onRunBenchmark: () -> Unit,
) {
    AnalyticsGroup(title = "Technical Tools", icon = Icons.Rounded.Build) {
        LazarusClayButton(
            text = "Save Mouth Crop (96×96)",
            onClick = onSaveCrop,
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.CameraAlt,
        )
        state.savedCropMessage?.let { ReadoutLine(it) }
        LazarusClayButton(
            text = benchmarkButtonLabel(state.isBenchmarking),
            onClick = onRunBenchmark,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isBenchmarking,
            containerColor = LazarusColors.ClayCardDefault,
            contentColor = LazarusColors.PrimaryText,
        )
        ReadoutLine(benchmarkDisplayText(state.isBenchmarking, state.lastBenchmarkSummary))
    }
}

// ----------------------------------------------------------------- shared building blocks

@Composable
private fun AnalyticsGroup(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    LazarusClayCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = LazarusColors.SolidPanel,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = LazarusColors.FocusRing,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = title,
                    color = LazarusColors.PrimaryText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun ClayStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    icon: ImageVector? = null,
    sparkline: List<Float>? = null,
    valueFontSize: TextUnit = 22.sp,
) {
    val hasValue = value != NO_VALUE
    LazarusClayCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = LazarusColors.FocusRing,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = label,
                    color = LazarusColors.SecondaryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                color = if (hasValue) LazarusColors.PrimaryText else LazarusColors.SecondaryText,
                fontSize = valueFontSize,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!caption.isNullOrBlank()) {
                Text(
                    text = caption,
                    color = LazarusColors.SecondaryText,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (sparkline != null) {
                MiniSparklineCanvas(
                    values = sparkline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp),
                )
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    icon: ImageVector?,
    background: Color,
    foreground: Color,
    borderColor: Color,
    monospace: Boolean = false,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(background)
            .border(1.dp, borderColor, shape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, tint = foreground, modifier = Modifier.size(14.dp))
        }
        Text(
            text = text,
            color = foreground,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = if (monospace) FontFamily.Monospace else null,
            maxLines = 1,
        )
    }
}

@Composable
private fun ReadoutLine(text: String) {
    Text(
        text = text,
        color = LazarusColors.SecondaryText,
        fontSize = 13.sp,
        fontFamily = FontFamily.Monospace,
    )
}

/**
 * Static (non-animated) sparkline. Non-empty histories draw a crisp `FocusRing` line over a soft
 * translucent fill; an empty history draws a calm dashed neutral baseline in `Border`.
 */
@Composable
fun MiniSparklineCanvas(
    values: List<Float>,
    modifier: Modifier = Modifier,
    autoScale: Boolean = true,
) {
    val normalized = remember(values, autoScale) { analyticsNormalizeSparkline(values, autoScale) }
    val hasData = normalized.isNotEmpty()
    Canvas(
        modifier = modifier.semantics {
            contentDescription = if (hasData) "Trend of last ${normalized.size} samples" else "No data yet"
        },
    ) {
        val inset = 2.dp.toPx()
        val width = size.width - 2f * inset
        val height = size.height - 2f * inset
        if (width <= 0f || height <= 0f) return@Canvas

        if (!hasData) {
            val y = size.height / 2f
            drawLine(
                color = LazarusColors.Border,
                start = Offset(inset, y),
                end = Offset(inset + width, y),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
            )
            return@Canvas
        }

        val points = if (normalized.size == 1) {
            val y = inset + (1f - normalized[0]) * height
            listOf(Offset(inset, y), Offset(inset + width, y))
        } else {
            val last = normalized.lastIndex.toFloat()
            normalized.mapIndexed { index, v ->
                Offset(inset + width * (index / last), inset + (1f - v) * height)
            }
        }

        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
        }
        val fill = Path().apply {
            moveTo(points.first().x, inset + height)
            for (p in points) lineTo(p.x, p.y)
            lineTo(points.last().x, inset + height)
            close()
        }
        drawPath(
            path = fill,
            brush = Brush.verticalGradient(
                colors = listOf(
                    LazarusColors.FocusRing.copy(alpha = 0.18f),
                    LazarusColors.FocusRing.copy(alpha = 0.02f),
                ),
                startY = inset,
                endY = inset + height,
            ),
        )
        drawPath(
            path = line,
            color = LazarusColors.FocusRing,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
