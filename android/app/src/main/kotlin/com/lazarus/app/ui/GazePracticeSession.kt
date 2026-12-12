package com.lazarus.app.ui

import com.lazarus.app.data.GazeTelemetryLogger
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeCalibrationProfile
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.GazeUiState
import com.lazarus.contracts.GazeZone
import com.lazarus.gaze.GazeSelectorImpl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.nio.charset.StandardCharsets
import kotlin.random.Random

enum class PracticePhase { READY, TRIALS, MIDAS, SUMMARY }

enum class TrialOutcome { HIT, MISS, TIMEOUT }

data class PracticeTrialResult(
    val trialNumber: Int,
    val target: GazeZone,
    val outcome: TrialOutcome,
    /** Zone the selector confirmed; null for TIMEOUT. */
    val confirmedZone: GazeZone?,
    /** Dwell-onset -> confirm latency from the `LAZARUS_GAZE confirm` line; null for TIMEOUT. */
    val latencyMs: Long?,
    /** Trial start -> confirm/timeout, on the frame clock. */
    val trialElapsedMs: Long,
    /** True when a CENTER confirm fired while Centre Re-Arm had not armed yet. */
    val centreRearmViolation: Boolean,
)

data class PracticeZoneStat(val zone: GazeZone, val hits: Int, val total: Int)

data class PracticeSummary(
    val hits: Int,
    val totalTrials: Int,
    val zoneStats: List<PracticeZoneStat>,
    /** Median dwell-onset -> confirm latency over HIT trials only; null when there were no hits. */
    val medianLatencyMs: Long?,
    val centreRearmViolations: Int,
    val midasPicks: Int,
    val midasElapsedMs: Long,
    /** True only when the whole 60 s window ran (not skipped early). */
    val midasCompleted: Boolean,
    val results: List<PracticeTrialResult>,
) {
    val hitRate: Float get() = if (totalTrials == 0) 0f else hits.toFloat() / totalTrials

    /** PASS requires the full window with zero accidental picks; an early skip is never a PASS. */
    val midasPass: Boolean get() = midasCompleted && midasPicks == 0
}

data class GazePracticeUiState(
    val phase: PracticePhase = PracticePhase.READY,
    /** 1-based index of the current/last trial. */
    val trialNumber: Int = 0,
    val totalTrials: Int = GazePracticeSession.TRIAL_COUNT,
    val target: GazeZone? = null,
    val inFeedback: Boolean = false,
    val lastOutcome: TrialOutcome? = null,
    val lastConfirmedZone: GazeZone? = null,
    val trialsHitsSoFar: Int = 0,
    val gaze: GazeUiState = GazeUiState(GazeZone.NONE, 0f, null, false, centerArmed = false),
    val midasRemainingMs: Long = GazePracticeSession.MIDAS_DURATION_MS,
    val midasPicks: Int = 0,
    val summary: PracticeSummary? = null,
    val savedPath: String? = null,
    val savedLogPath: String? = null,
    val saveError: String? = null,
)

data class SavedPractice(val jsonFile: File, val diagLogFile: File)

/**
 * Pure-Kotlin Gaze Practice state machine (host-JVM testable; no Android types).
 *
 * Owns its own [GazeSelectorImpl] initialised with [profile] (the active calibration) and a real
 * [GazeTelemetryLogger] that captures `LAZARUS_GAZE confirm` and `LAZARUS_GAZE_DIAG diag` lines in
 * memory (also forwarded to logcat). Time is the frame clock: callers pass frame timestamps via
 * [onGazeFrame]/[onTelemetry] and a monotonic `nowMs` via [start]/[tick] (same clock, e.g. uptimeMillis).
 *
 * Phases: TRIALS (20 balanced shuffled trials) -> MIDAS (60 s accidental-pick window) -> SUMMARY.
 */
class GazePracticeSession(
    val profile: GazeCalibrationProfile,
    private val onSpeakPrompt: (String) -> Unit = {},
    random: Random = Random.Default,
    trialOrder: List<GazeZone>? = null,
    private val trialTimeoutMs: Long = TRIAL_TIMEOUT_MS,
    private val feedbackPauseMs: Long = FEEDBACK_PAUSE_MS,
    private val midasDurationMs: Long = MIDAS_DURATION_MS,
    diagIntervalMs: Long = GazeTelemetryLogger.DEFAULT_DIAG_INTERVAL_MS,
) {
    val trialOrder: List<GazeZone> = trialOrder ?: balancedTrialOrder(random)

    init {
        require(this.trialOrder.size == TRIAL_COUNT) { "Gaze practice needs exactly $TRIAL_COUNT trials" }
        require(this.trialOrder.all { it in PRACTICE_ZONES }) { "Trial targets must be LEFT/CENTER/RIGHT/UP_RETRY" }
    }

    private val lock = Any()
    private val selector = GazeSelectorImpl(profile)
    private val logLines = ArrayList<String>()
    private val logger = GazeTelemetryLogger(
        sink = { tag, msg -> record(tag, msg) },
        diagSink = { tag, msg -> record(tag, msg) },
        diagIntervalMs = diagIntervalMs,
    )

    private val results = ArrayList<PracticeTrialResult>(TRIAL_COUNT)
    private val midasPickZones = ArrayList<GazeZone>()
    private var phase = PracticePhase.READY
    private var trialIndex = -1
    private var trialStartMs = 0L
    private var feedbackUntilMs: Long? = null
    private var lastOutcome: TrialOutcome? = null
    private var lastConfirmedZone: GazeZone? = null
    private var midasStartMs = 0L
    private var midasElapsedMs = 0L
    private var midasCompleted = false
    private var lastObservedCenterArmed = false
    private var lastGaze = GazeUiState(GazeZone.NONE, 0f, null, false, centerArmed = false)
    private var summary: PracticeSummary? = null
    private var saved: SavedPractice? = null
    private var saveError: String? = null
    private var clockMs = 0L

    private val mutableState = MutableStateFlow(GazePracticeUiState())
    val state: StateFlow<GazePracticeUiState> = mutableState.asStateFlow()

    private fun record(tag: String, msg: String) {
        synchronized(lock) { logLines.add(msg) }
        GazeTelemetryLogger.DEFAULT_LOGCAT_SINK(tag, msg)
    }

    /** All captured LAZARUS_GAZE and LAZARUS_GAZE_DIAG lines, in emission order. */
    fun capturedLogLines(): List<String> = synchronized(lock) { logLines.toList() }

    fun trialResults(): List<PracticeTrialResult> = synchronized(lock) { results.toList() }

    /** Begins trial 1 (and speaks its prompt). Ignored if already started. */
    fun start(nowMs: Long) {
        val prompt = synchronized(lock) {
            if (phase != PracticePhase.READY) return
            clockMs = nowMs
            phase = PracticePhase.TRIALS
            beginTrial(0, nowMs).also { publish() }
        }
        onSpeakPrompt(prompt)
    }

    /** Advances timeouts, feedback pauses and the Midas window without needing a camera frame. */
    fun tick(nowMs: Long) {
        val prompt = synchronized(lock) { advance(nowMs).also { publish() } }
        prompt?.let(onSpeakPrompt)
    }

    fun onTelemetry(frame: FrameTelemetry) {
        val raw = frame.gazeRawSignal
        if (!frame.faceDetected || raw == null) {
            onFaceLost(frame.timestampMs)
        } else {
            onGazeFrame(raw)
        }
    }

    fun onFaceLost(nowMs: Long) {
        val prompt = synchronized(lock) {
            advance(nowMs).also {
                selector.onFaceLost()
                logger.reset()
                lastObservedCenterArmed = false
                lastGaze = GazeUiState(GazeZone.NONE, 0f, null, false, centerArmed = false)
                publish()
            }
        }
        prompt?.let(onSpeakPrompt)
    }

    fun onGazeFrame(raw: GazeRawFrame) {
        val prompt = synchronized(lock) {
            val p = advance(raw.timestampMs)
            processGaze(raw)
            publish()
            p
        }
        prompt?.let(onSpeakPrompt)
    }

    /** Skip/Finish button during MIDAS: ends the check early (never reported as a PASS). */
    fun finishMidas(nowMs: Long) {
        synchronized(lock) {
            if (phase != PracticePhase.MIDAS) return
            clockMs = maxOf(clockMs, nowMs)
            midasElapsedMs = (clockMs - midasStartMs).coerceIn(0L, midasDurationMs)
            midasCompleted = midasElapsedMs >= midasDurationMs
            enterSummary()
            publish()
        }
    }

    /**
     * Writes `practice_<epochMs>.json` and `practice_<epochMs>_diag.log` into [dir] once the session
     * reached SUMMARY. Repeated calls return the first result.
     */
    fun saveTo(dir: File, epochMs: Long = System.currentTimeMillis()): Result<SavedPractice> {
        synchronized(lock) {
            saved?.let { return Result.success(it) }
            val s = summary ?: return Result.failure(IllegalStateException("Practice has not finished"))
            val outcome = runCatching {
                check(dir.isDirectory || dir.mkdirs()) { "Cannot create ${dir.path}" }
                val json = File(dir, "practice_$epochMs.json")
                val log = File(dir, "practice_${epochMs}_diag.log")
                json.writeText(PRETTY_JSON.encodeToString(JsonElement.serializer(), buildJson(epochMs, s, log.name)), StandardCharsets.UTF_8)
                log.writeText(logLines.joinToString("\n", postfix = if (logLines.isEmpty()) "" else "\n"), StandardCharsets.UTF_8)
                SavedPractice(json, log)
            }
            outcome.onSuccess {
                saved = it
                saveError = null
            }.onFailure { saveError = it.message ?: it.javaClass.simpleName }
            publish()
            return outcome
        }
    }

    // ------------------------------------------------------------------ internals (lock held)

    /** Returns a TTS prompt to speak after the lock is released, if a phase/trial just began. */
    private fun advance(nowMs: Long): String? {
        if (nowMs > clockMs) clockMs = nowMs
        val now = clockMs
        return when (phase) {
            PracticePhase.READY, PracticePhase.SUMMARY -> null
            PracticePhase.TRIALS -> {
                val until = feedbackUntilMs
                if (until != null) {
                    if (now >= until) nextAfterFeedback(now) else null
                } else {
                    if (now - trialStartMs >= trialTimeoutMs) finishTrial(TrialOutcome.TIMEOUT, null, null, false, now)
                    null
                }
            }
            PracticePhase.MIDAS -> {
                if (now - midasStartMs >= midasDurationMs) {
                    midasElapsedMs = midasDurationMs
                    midasCompleted = true
                    enterSummary()
                }
                null
            }
        }
    }

    private fun nextAfterFeedback(now: Long): String {
        val next = trialIndex + 1
        return if (next < TRIAL_COUNT) {
            beginTrial(next, now)
        } else {
            phase = PracticePhase.MIDAS
            midasStartMs = now
            feedbackUntilMs = null
            selector.resetDwell()
            logger.reset()
            lastObservedCenterArmed = false
            MIDAS_PROMPT
        }
    }

    private fun beginTrial(index: Int, now: Long): String {
        trialIndex = index
        trialStartMs = now
        feedbackUntilMs = null
        lastOutcome = null
        lastConfirmedZone = null
        selector.resetDwell() // also re-requires Centre Re-Arm
        logger.reset()
        lastObservedCenterArmed = false
        return promptFor(trialOrder[index])
    }

    private fun processGaze(raw: GazeRawFrame) {
        val inTrial = phase == PracticePhase.TRIALS && feedbackUntilMs == null
        val inMidas = phase == PracticePhase.MIDAS
        val active = inTrial || inMidas
        val state = selector.processFrame(raw, selectionActive = active)
        lastGaze = state
        if (!active) return

        val logged = loggedGazeState(state)
        val confirmLine = logger.observe(logged, raw.timestampMs)
        logger.observeDiagnostic(
            mode = if (inTrial) "PRACTICE_TRIAL" else "PRACTICE_MIDAS",
            raw = raw,
            fused = selector.lastFusedSignal(),
            state = logged,
            profile = selector.getCalibrationProfile(),
        )
        val confirmed = state.confirmedZone?.takeIf { it != GazeZone.NONE } ?: return
        val violation = isCentreRearmViolation(confirmed, logged.centerArmed)
        val latency = confirmLine?.let(::parseElapsedMs)
        if (inTrial) {
            val target = trialOrder[trialIndex]
            val outcome = if (confirmed == target) TrialOutcome.HIT else TrialOutcome.MISS
            finishTrial(outcome, confirmed, latency, violation, clockMs)
        } else {
            midasPickZones.add(confirmed)
            if (violation) midasViolations++
        }
    }

    private var midasViolations = 0

    /** A confirm reports `centerArmed=false` by construction; remember the last live armed flag (as EmergencyGazeDriver does). */
    private fun loggedGazeState(g: GazeUiState): GazeUiState {
        if (g.confirmedZone == null) {
            lastObservedCenterArmed = g.centerArmed
            return g
        }
        val armed = lastObservedCenterArmed || g.centerArmed
        lastObservedCenterArmed = false
        return g.copy(centerArmed = armed)
    }

    private fun finishTrial(
        outcome: TrialOutcome,
        confirmed: GazeZone?,
        latencyMs: Long?,
        violation: Boolean,
        now: Long,
    ) {
        results.add(
            PracticeTrialResult(
                trialNumber = trialIndex + 1,
                target = trialOrder[trialIndex],
                outcome = outcome,
                confirmedZone = confirmed,
                latencyMs = latencyMs,
                trialElapsedMs = (now - trialStartMs).coerceAtLeast(0L),
                centreRearmViolation = violation,
            ),
        )
        lastOutcome = outcome
        lastConfirmedZone = confirmed
        feedbackUntilMs = now + feedbackPauseMs
        selector.resetDwell()
        logger.reset()
        lastObservedCenterArmed = false
    }

    private fun enterSummary() {
        phase = PracticePhase.SUMMARY
        feedbackUntilMs = null
        val hits = results.count { it.outcome == TrialOutcome.HIT }
        val zoneStats = PRACTICE_ZONES.map { zone ->
            val zoneResults = results.filter { it.target == zone }
            PracticeZoneStat(zone, zoneResults.count { it.outcome == TrialOutcome.HIT }, zoneResults.size)
        }
        summary = PracticeSummary(
            hits = hits,
            totalTrials = TRIAL_COUNT,
            zoneStats = zoneStats,
            medianLatencyMs = median(results.filter { it.outcome == TrialOutcome.HIT }.mapNotNull { it.latencyMs }),
            centreRearmViolations = results.count { it.centreRearmViolation } + midasViolations,
            midasPicks = midasPickZones.size,
            midasElapsedMs = midasElapsedMs,
            midasCompleted = midasCompleted,
            results = results.toList(),
        )
    }

    private fun publish() {
        val remaining = when (phase) {
            PracticePhase.MIDAS -> (midasDurationMs - (clockMs - midasStartMs)).coerceIn(0L, midasDurationMs)
            PracticePhase.SUMMARY -> (midasDurationMs - midasElapsedMs).coerceAtLeast(0L)
            else -> midasDurationMs
        }
        mutableState.value = GazePracticeUiState(
            phase = phase,
            trialNumber = if (phase == PracticePhase.READY) 0 else (trialIndex + 1).coerceAtLeast(1),
            totalTrials = TRIAL_COUNT,
            target = if (phase == PracticePhase.TRIALS && trialIndex >= 0) trialOrder[trialIndex] else null,
            inFeedback = feedbackUntilMs != null,
            lastOutcome = lastOutcome,
            lastConfirmedZone = lastConfirmedZone,
            trialsHitsSoFar = results.count { it.outcome == TrialOutcome.HIT },
            gaze = lastGaze,
            midasRemainingMs = remaining,
            midasPicks = midasPickZones.size,
            summary = summary,
            savedPath = saved?.jsonFile?.absolutePath,
            savedLogPath = saved?.diagLogFile?.absolutePath,
            saveError = saveError,
        )
    }

    private fun buildJson(epochMs: Long, s: PracticeSummary, diagLogName: String): JsonObject = buildJsonObject {
        put("schema", "lazarus_gaze_practice_v1")
        put("epochMs", epochMs)
        put("diagLogFile", diagLogName)
        put("note", "Prototype tested on healthy volunteers; not a medical device.")
        put(
            "calibrationProfile",
            buildJsonObject {
                put("centerBaseline", profile.centerBaseline)
                put("leftThreshold", profile.leftThreshold)
                put("rightThreshold", profile.rightThreshold)
                put("upThreshold", profile.upThreshold)
                put("dwellDurationMs", profile.dwellDurationMs)
                put("centerSettleGraceMs", profile.centerSettleGraceMs)
            },
        )
        put("hits", s.hits)
        put("totalTrials", s.totalTrials)
        put("hitRate", s.hitRate)
        put("medianHitLatencyMs", s.medianLatencyMs?.let { JsonPrimitive(it) } ?: JsonNull)
        put("centreRearmViolations", s.centreRearmViolations)
        put(
            "perZone",
            buildJsonObject {
                s.zoneStats.forEach { z ->
                    put(z.zone.name, buildJsonObject { put("hits", z.hits); put("total", z.total) })
                }
            },
        )
        put(
            "midas",
            buildJsonObject {
                put("durationMs", midasDurationMs)
                put("elapsedMs", s.midasElapsedMs)
                put("completed", s.midasCompleted)
                put("accidentalPicks", s.midasPicks)
                put("pass", s.midasPass)
                put("pickZones", buildJsonArray { midasPickZones.forEach { add(JsonPrimitive(it.name)) } })
            },
        )
        put(
            "trials",
            buildJsonArray {
                s.results.forEach { r ->
                    add(
                        buildJsonObject {
                            put("trial", r.trialNumber)
                            put("target", r.target.name)
                            put("outcome", r.outcome.name)
                            put("confirmedZone", r.confirmedZone?.let { JsonPrimitive(it.name) } ?: JsonNull)
                            put("latencyMs", r.latencyMs?.let { JsonPrimitive(it) } ?: JsonNull)
                            put("trialElapsedMs", r.trialElapsedMs)
                            put("centreRearmViolation", r.centreRearmViolation)
                        },
                    )
                }
            },
        )
    }

    companion object {
        const val TRIAL_COUNT = 20
        const val TRIALS_PER_ZONE = 5
        const val TRIAL_TIMEOUT_MS = 8_000L
        const val FEEDBACK_PAUSE_MS = 900L
        const val MIDAS_DURATION_MS = 60_000L
        const val MIDAS_PROMPT = "Look around and blink naturally for 60 seconds"

        val PRACTICE_ZONES: List<GazeZone> =
            listOf(GazeZone.LEFT, GazeZone.CENTER, GazeZone.RIGHT, GazeZone.UP_RETRY)

        private val PRETTY_JSON = Json { prettyPrint = true }
        private val ELAPSED_REGEX = Regex("""elapsedMs=(\d+)""")

        /** 5 trials of each of LEFT, CENTER, RIGHT, UP_RETRY, shuffled. */
        fun balancedTrialOrder(random: Random = Random.Default): List<GazeZone> =
            PRACTICE_ZONES.flatMap { zone -> List(TRIALS_PER_ZONE) { zone } }.shuffled(random)

        fun promptFor(zone: GazeZone): String = when (zone) {
            GazeZone.LEFT -> "Look Left"
            GazeZone.CENTER -> "Look Centre"
            GazeZone.RIGHT -> "Look Right"
            GazeZone.UP_RETRY -> "Look Up"
            GazeZone.DOWN_SPEAK, GazeZone.NONE -> ""
        }

        /** A CENTER confirm is only legitimate once Centre Re-Arm has armed. */
        fun isCentreRearmViolation(confirmed: GazeZone, centerArmedAtConfirm: Boolean): Boolean =
            confirmed == GazeZone.CENTER && !centerArmedAtConfirm

        internal fun parseElapsedMs(line: String): Long? = ELAPSED_REGEX.find(line)?.groupValues?.get(1)?.toLongOrNull()

        internal fun median(values: List<Long>): Long? {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
        }
    }
}
