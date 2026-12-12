package com.lazarus.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lazarus.app.data.ClipRecordingStore
import com.lazarus.app.data.IcuVocabData
import com.lazarus.app.data.RecordedClipEnroller
import com.lazarus.app.data.RecordingSplit
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.speech.OfflineTtsManager
import com.lazarus.app.ui.AnalyticsHistorySnapshot
import com.lazarus.app.ui.AnalyticsHistoryTracker
import com.lazarus.app.ui.AnalyticsScreen
import com.lazarus.app.ui.AnalyticsUiState
import com.lazarus.app.ui.EmergencyMenuScreen
import com.lazarus.app.ui.GazePracticeScreen
import com.lazarus.app.ui.GazePracticeSession
import com.lazarus.app.ui.RecorderScreen
import com.lazarus.app.ui.SettingsScreen
import com.lazarus.app.ui.StepwiseCalibrationSession
import com.lazarus.app.ui.VisionDebugSummary
import com.lazarus.app.ui.WordModeScreen
import com.lazarus.app.ui.components.AppDestination
import com.lazarus.app.ui.components.DemoDiagnosticsUiState
import com.lazarus.app.ui.components.FrontCameraView
import com.lazarus.app.ui.components.LazarusSidebarDrawerOverlay
import com.lazarus.app.ui.components.LazarusTopBar
import com.lazarus.app.ui.components.StepwiseCalibrationOverlay
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.app.ui.components.WarmStaticBlobBackdrop
import com.lazarus.app.ui.components.supportsRealGlassBlur
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.app.ui.theme.LazarusTheme
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.SupportedLocale
import com.lazarus.vision.FaceLandmarkerEngine
import com.lazarus.vision.MouthRoiExtractor
import com.lazarus.vision.VisionStats
import com.lazarus.vsr.WordVsrEngineImpl
import com.lazarus.vsr.runAssetBenchmark
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicReference

class MainActivity : ComponentActivity() {
    private lateinit var ttsManager: OfflineTtsManager
    private lateinit var vocabData: IcuVocabData

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        ttsManager = OfflineTtsManager(this)
        vocabData = VocabRepository.loadFromAssets(this)

        val launchOptions = LaunchOptions.fromIntent(intent)

        setContent {
            LazarusTheme {
                LazarusRoot(
                    vocabData = vocabData,
                    ttsManager = ttsManager,
                    launchOptions = launchOptions,
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::ttsManager.isInitialized) {
            ttsManager.release()
        }
    }
}

/** Maps the ADB/intent launch mode onto the sidebar destination shown first. */
internal fun initialDestinationFor(initialMode: LazarusMode): AppDestination = when (initialMode) {
    LazarusMode.EMERGENCY_MENU -> AppDestination.EMERGENCY
    // The guided recorder is a caregiver tool opened from Settings.
    LazarusMode.RECORDER_MODE -> AppDestination.SETTINGS
    else -> AppDestination.WORD_MODE
}

@Composable
private fun LazarusRoot(
    vocabData: IcuVocabData,
    ttsManager: OfflineTtsManager,
    launchOptions: LaunchOptions,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // ------------------------------------------------------------------ navigation state
    var activeDestination by remember { mutableStateOf(initialDestinationFor(launchOptions.initialMode)) }
    var sidebarExpanded by remember { mutableStateOf(false) }
    var recorderOpen by remember { mutableStateOf(launchOptions.initialMode == LazarusMode.RECORDER_MODE) }
    // Word Mode camera is OFF by default; only an explicit ADB force_calib starts it at launch.
    var wordCameraActive by remember { mutableStateOf(launchOptions.forceCalibration) }
    var pendingStartCameraAfterPermission by remember { mutableStateOf(false) }
    var pendingStartForceCalib by remember { mutableStateOf(false) }

    var activeLocale by remember { mutableStateOf(SupportedLocale.EN_IN) }
    var vocabPreset by remember { mutableStateOf(VocabPreset.CORE_40) }
    var practiceSession by remember { mutableStateOf<GazePracticeSession?>(null) }
    // Camera callbacks are captured once; read live UI state through these thread-safe refs.
    val practiceRef = remember { AtomicReference<GazePracticeSession?>(null) }
    val sidebarExpandedRef = remember { AtomicReference(false) }
    val wordCameraActiveRef = remember { AtomicReference(false) }
    val activeDestinationRef = remember { AtomicReference(activeDestination) }
    val recorderOpenRef = remember { AtomicReference(recorderOpen) }
    val lastMouthCropRef = remember { AtomicReference<ByteArray?>(null) }
    var startupBenchSummary by remember { mutableStateOf<String?>(null) }

    val ttsStatus by ttsManager.status.collectAsState()

    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        // A denied request must not leave a stale "start camera" intent behind.
        if (!granted) pendingStartCameraAfterPermission = false
    }

    val telemetryFlow = remember { MutableStateFlow<FrameTelemetry?>(null) }
    val calibrationSession = remember { StepwiseCalibrationSession() }
    val calibrationState by calibrationSession.state.collectAsState()
    val statsFlow = remember { MutableStateFlow(VisionStats()) }
    val debugFlow = remember { MutableStateFlow(VisionDebugSummary()) }
    val telemetry by telemetryFlow.collectAsState()
    val visionStats by statsFlow.collectAsState()
    val visionDebug by debugFlow.collectAsState()

    val analyticsTracker = remember { AnalyticsHistoryTracker() }
    val analyticsHistoryFlow = remember { MutableStateFlow(AnalyticsHistorySnapshot()) }
    val analyticsHistory by analyticsHistoryFlow.collectAsState()

    val debugCropDir = remember { File(context.getExternalFilesDir(null), "debug_crops") }
    val recordingsRoot = remember { File(context.getExternalFilesDir(null), "recordings") }
    val recordingStore = remember { ClipRecordingStore(recordingsRoot) }

    val runtimeIoScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    val runtime = remember {
        LazarusRuntime(
            context = context,
            vocabData = vocabData,
            onSpeak = { text, locale, phraseId ->
                ttsManager.speakConfirmed(text = text, locale = locale, phraseId = phraseId)
            },
            scope = runtimeIoScope,
            userId = DEFAULT_USER_ID,
            autoCalibration = false,
            onUndoFeedbackTick = { ttsManager.playSoftTick() },
        )
    }
    DisposableEffect(runtime) {
        onDispose {
            runtime.close()
            runtimeIoScope.cancel()
        }
    }

    val uiState by runtime.controller.uiState.collectAsState()
    val speakChipProgress by runtime.controller.speakChipGazeProgress.collectAsState()
    val undoFeedbackMessage by runtime.controller.undoFeedbackMessage.collectAsState()
    val lastLatencyMs by runtime.controller.lastPredictionLatencyMs.collectAsState()
    val lastPredictionAnalytics by runtime.controller.lastPredictionAnalytics.collectAsState()
    val isGazeCalibrated by runtime.controller.isGazeCalibrated.collectAsState()
    val emergencySnapshot by runtime.emergencyGazeDriver.snapshot.collectAsState()
    val runtimeLearningStats by runtime.learningStats.collectAsState()
    val runtimeEnrolledCounts by runtime.enrolledWordCounts.collectAsState()

    val localeRef = remember { MutableStateFlow(activeLocale) }
    val selectLocale: (SupportedLocale) -> Unit = { nextLocale ->
        activeLocale = nextLocale
        localeRef.value = nextLocale
        runtime.controller.onEvent(LazarusEvent.LocaleChanged(nextLocale))
    }

    // Track TTS true -> false transitions cleanly
    LaunchedEffect(ttsStatus.isSpeaking) {
        runtime.onTtsSpeaking(ttsStatus.isSpeaking)
    }

    // Drive guided calibration timing only while the calibration overlay is visible and unobstructed.
    LaunchedEffect(
        uiState.fsmState,
        activeDestination,
        wordCameraActive,
        recorderOpen,
        sidebarExpanded,
        practiceSession,
    ) {
        if (uiState.fsmState == LazarusFsmState.CALIBRATING &&
            activeDestination == AppDestination.WORD_MODE &&
            wordCameraActive &&
            !recorderOpen &&
            !sidebarExpanded &&
            practiceSession == null
        ) {
            while (true) {
                calibrationSession.tick()
                delay(16L)
            }
        } else if (uiState.fsmState == LazarusFsmState.CALIBRATING) {
            // Never capture a target while another screen or drawer is covering the calibration.
            calibrationSession.onRedoCalibration()
        }
    }

    // Real VSR latencies feed the Analytics sparkline (engine-failure fallbacks carry null latency).
    LaunchedEffect(lastPredictionAnalytics.timestampMs) {
        val latency = lastPredictionAnalytics.latencyMs
        if (lastPredictionAnalytics.timestampMs > 0L && latency != null) {
            analyticsHistoryFlow.value = analyticsTracker.recordVsrLatency(latency)
        }
    }

    // Optional ADB startup benchmark hook: --ez run_onnx_bench true
    LaunchedEffect(launchOptions.runOnnxBench) {
        if (launchOptions.runOnnxBench) {
            launchStartupBenchmark(context) { summary ->
                startupBenchSummary = summary
            }
        }
    }

    val frameRouter = remember(runtime) {
        ModeFrameRouter(
            onWordTelemetry = { frame -> runtime.controller.onTelemetry(frame) },
            onEmergencyTelemetry = { frame ->
                runtime.emergencyGazeDriver.onTelemetry(frame) { phrase ->
                    val loc = localeRef.value
                    runtime.controller.onEvent(
                        LazarusEvent.EmergencyPhraseSelected(phrase.id, phrase.textFor(loc)),
                    )
                }
            },
            onVadSpeechStarted = {
                Log.i(TAG, "V-VAD speech started")
                runtime.controller.onEvent(LazarusEvent.VadSpeechStarted)
            },
            onVadCaptureDiscarded = {
                runtime.controller.onVadCaptureDiscarded()
            },
            onClipReady = { clip ->
                if (launchOptions.dumpCrops && clip.mouthCrops96.isNotEmpty()) {
                    val midCrop = clip.mouthCrops96[clip.mouthCrops96.size / 2]
                    val outFile = File(debugCropDir, "${clip.clipId}_mid_96x96.png")
                    MouthRoiExtractor.saveGray96Png(midCrop, outFile)
                }
                val summary = "Clip ${clip.mouthCrops96.size}f · peak %.3f".format(clip.peakMotionEnergy)
                Log.i(TAG, "V-VAD ClipReady id=${clip.clipId} frames=${clip.mouthCrops96.size} peak=${clip.peakMotionEnergy}")
                debugFlow.value = debugFlow.value.copy(
                    lastClipSummary = summary,
                    lastClipFrameCount = clip.mouthCrops96.size,
                    lastClipPeakMotion = clip.peakMotionEnergy,
                )
                runtime.controller.onClipCaptured(clip)
            },
            onVadStatus = { status, isCapturing ->
                debugFlow.value = debugFlow.value.copy(vadStatus = status, isCapturing = isCapturing)
            },
        )
    }

    // ------------------------------------------------------------------ Word Mode camera start/stop

    /**
     * Turns the Word Mode camera off and abandons any in-flight capture/candidates without
     * learning or speaking. The routing LaunchedEffect below restores the router mode afterwards.
     */
    fun stopWordCamera() {
        if (!wordCameraActive) return
        wordCameraActive = false
        wordCameraActiveRef.set(false)
        // Leaving WORD_MODE in the router resets V-VAD cleanly.
        frameRouter.setMode(LazarusMode.EMERGENCY_MENU)
        when (runtime.controller.uiState.value.fsmState) {
            LazarusFsmState.GAZE_CONFIRMING,
            LazarusFsmState.INFERRING -> runtime.controller.onEvent(LazarusEvent.RetryRequested)
            LazarusFsmState.CAPTURING_WORD -> runtime.controller.onVadCaptureDiscarded()
            else -> Unit
        }
    }

    /** Tap to start -> 5 s gaze calibration -> listening (or straight to listening with skip_calib). */
    fun startWordCamera(forceCalib: Boolean = false) {
        if (!cameraGranted) {
            pendingStartCameraAfterPermission = true
            pendingStartForceCalib = forceCalib
            permissionLauncher.launch(Manifest.permission.CAMERA)
            return
        }
        wordCameraActive = true
        if (!forceCalib && launchOptions.skipCalibration) {
            runtime.controller.skipCalibration()
        } else {
            calibrationSession.onRedoCalibration()
            runtime.controller.onEvent(LazarusEvent.StartCalibration)
        }
    }

    // Resume a camera start that was waiting on the permission dialog.
    LaunchedEffect(cameraGranted) {
        if (cameraGranted && pendingStartCameraAfterPermission) {
            pendingStartCameraAfterPermission = false
            if (activeDestination == AppDestination.WORD_MODE && !recorderOpen && practiceSession == null) {
                startWordCamera(forceCalib = pendingStartForceCalib)
            }
        }
    }

    // Emergency hands-free gaze, Recorder and Gaze Practice need the camera right away.
    LaunchedEffect(activeDestination, recorderOpen, practiceSession) {
        val needsCamera = activeDestination == AppDestination.EMERGENCY || recorderOpen || practiceSession != null
        if (needsCamera && !cameraGranted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Auto-stop: background / screen off.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) stopWordCamera()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Auto-stop: leaving the Word Mode tab, or opening Recorder / Gaze Practice.
    LaunchedEffect(activeDestination, recorderOpen, practiceSession) {
        if (activeDestination != AppDestination.WORD_MODE || recorderOpen || practiceSession != null) {
            if (wordCameraActive) stopWordCamera()
        }
    }

    // Initialize VSR engine + persisted exemplars + n-gram seeds on Dispatchers.IO
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runtime.initialize(vocabPreset, loadSavedCalibration = !launchOptions.forceCalibration)
        }
        if (launchOptions.forceCalibration) {
            recorderOpen = false
            activeDestination = AppDestination.WORD_MODE
            startWordCamera(forceCalib = true)
        }
    }

    // Keep camera-thread refs, frame routing, Emergency gaze and controller mode in sync.
    LaunchedEffect(activeDestination, wordCameraActive, sidebarExpanded, recorderOpen, practiceSession) {
        practiceRef.set(practiceSession)
        sidebarExpandedRef.set(sidebarExpanded)
        wordCameraActiveRef.set(wordCameraActive)
        activeDestinationRef.set(activeDestination)
        recorderOpenRef.set(recorderOpen)

        val effectiveMode = when {
            recorderOpen -> LazarusMode.RECORDER_MODE
            activeDestination == AppDestination.EMERGENCY -> LazarusMode.EMERGENCY_MENU
            activeDestination == AppDestination.WORD_MODE && wordCameraActive -> LazarusMode.WORD_MODE
            // Idle: neither V-VAD nor Emergency gaze runs (Emergency driver is inactive below).
            else -> LazarusMode.EMERGENCY_MENU
        }
        frameRouter.setMode(effectiveMode)
        // Normal Word/Emergency gaze routing is paused while the practice overlay or drawer is open.
        runtime.emergencyGazeDriver.setActive(
            activeDestination == AppDestination.EMERGENCY && !recorderOpen && !sidebarExpanded && practiceSession == null,
        )
        val controllerMode = when {
            recorderOpen -> LazarusMode.RECORDER_MODE
            activeDestination == AppDestination.EMERGENCY -> LazarusMode.EMERGENCY_MENU
            else -> LazarusMode.WORD_MODE
        }
        runtime.controller.onEvent(LazarusEvent.ModeChanged(controllerMode))
    }

    val vsrImpl = runtime.engine as? WordVsrEngineImpl
    var localEnrolledCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(runtimeEnrolledCounts) {
        localEnrolledCounts = runtimeEnrolledCounts
    }

    fun newPracticeSession() = GazePracticeSession(
        profile = runtime.gazeSelector.getCalibrationProfile(),
        onSpeakPrompt = { prompt -> ttsManager.speakConfirmed(text = prompt, locale = SupportedLocale.EN_IN) },
    )

    val diagnosticsCoordinator = remember(runtime) {
        DiagnosticsCoordinator(
            scope = scope,
            enroller = { onProgress ->
                val impl = vsrImpl ?: error("Enrollment requires WordVsrEngineImpl")
                // Clear prior seed exemplars so repeated enrollments stay idempotent while preserving confirmed learning
                impl.clearSeedExemplars(DEFAULT_USER_ID)
                // Always enroll all recorded Core-40 words so switching Core-40 <-> Core-25 works instantly
                val allowed = vocabData.core40Words.toSet()
                val summary = RecordedClipEnroller.enrollFromDisk(
                    recordingsRoot = recordingsRoot,
                    userId = DEFAULT_USER_ID,
                    split = RecordingSplit.TRAIN,
                    allowedWordIds = allowed,
                    onProgress = onProgress,
                ) { wordId, clip ->
                    impl.enrollSeedClip(DEFAULT_USER_ID, wordId, clip)
                }
                val updatedCounts = impl.enrolledWordCounts()
                withContext(Dispatchers.Main) {
                    localEnrolledCounts = updatedCounts
                }
                summary
            },
            benchmark = {
                try {
                    runAssetBenchmark(context, ONNX_INT8_ASSET)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    throw RuntimeException(t.message ?: t.javaClass.simpleName, t)
                }
            },
            onEngineModeSelected = { mode ->
                scope.launch(Dispatchers.IO) {
                    runtime.initialize(vocabPreset, mode)
                }
            },
            onVocabPresetSelected = { preset ->
                vocabPreset = preset
                scope.launch(Dispatchers.IO) {
                    runtime.initialize(preset, runtime.controller.uiState.value.engineMode)
                }
            },
            onRecalibrateGaze = {
                recorderOpen = false
                activeDestination = AppDestination.WORD_MODE
                calibrationSession.onRedoCalibration()
                startWordCamera(forceCalib = true)
            },
            onClearSentence = {
                runtime.controller.clearSentence()
            },
            onOpenGazePractice = {
                stopWordCamera()
                sidebarExpanded = false
                val session = newPracticeSession()
                practiceRef.set(session)
                practiceSession = session
            },
        )
    }
    val diagCoordState by diagnosticsCoordinator.state.collectAsState()

    var hasLiveLearningUpdate by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.learningStats) {
        if (uiState.learningStats.totalConfirmedWords > 0 || uiState.learningStats.rollingTop1History.isNotEmpty()) {
            hasLiveLearningUpdate = true
        }
    }
    LaunchedEffect(undoFeedbackMessage) {
        if (undoFeedbackMessage != null) hasLiveLearningUpdate = true
    }
    val effectiveLearningStats = if (hasLiveLearningUpdate) {
        uiState.learningStats
    } else {
        runtimeLearningStats
    }
    val effectiveUiState = uiState.copy(
        locale = activeLocale,
        learningStats = effectiveLearningStats,
    )
    val enrolledWordsCount = localEnrolledCounts.count { it.value > 0 }
    val enrolledClipsCount = localEnrolledCounts.values.sum()
    val pretrainedAvailable = vsrImpl?.isPretrainedAvailable() == true
    val pretrainedModelLabel = vsrImpl?.pretrainedModelLabel() ?: "unavailable"
    val benchmarkSummary = diagCoordState.lastBenchmarkSummary ?: startupBenchSummary
    val diagnosticsUiState = DemoDiagnosticsUiState(
        engineMode = effectiveUiState.engineMode,
        vocabPreset = vocabPreset,
        pretrainedModelLabel = pretrainedModelLabel,
        pretrainedAvailable = pretrainedAvailable,
        enrolledWordsCount = enrolledWordsCount,
        enrolledClipsCount = enrolledClipsCount,
        confirmedPicksCount = effectiveLearningStats.totalConfirmedWords,
        isEnrolling = diagCoordState.isEnrolling,
        enrollProgressText = diagCoordState.enrollProgressText,
        isBenchmarking = diagCoordState.isBenchmarking,
        lastBenchmarkSummary = benchmarkSummary,
        lastLatencyMs = lastLatencyMs,
        gazeCalibrated = isGazeCalibrated,
    )

    val faceEngine = remember(cameraGranted) {
        if (!cameraGranted) {
            null
        } else {
            FaceLandmarkerEngine(
                context = context,
                onTelemetry = { frame ->
                    telemetryFlow.value = frame
                    analyticsHistoryFlow.value = analyticsTracker.recordLipEnergy(frame.lipMotionEnergy, frame.timestampMs)
                    frame.mouthCrop96Gray?.let { lastMouthCropRef.set(it) }
                    val practice = practiceRef.get()
                    if (practice != null) {
                        practice.onTelemetry(frame)
                    } else if (!sidebarExpandedRef.get()) {
                        val destination = activeDestinationRef.get()
                        if (!recorderOpenRef.get() &&
                            destination == AppDestination.WORD_MODE &&
                            wordCameraActiveRef.get() &&
                            runtime.controller.uiState.value.fsmState == LazarusFsmState.CALIBRATING
                        ) {
                            calibrationSession.onTelemetry(frame)
                        }
                        val shouldRoute = recorderOpenRef.get() ||
                            destination == AppDestination.EMERGENCY ||
                            (destination == AppDestination.WORD_MODE && wordCameraActiveRef.get())
                        if (shouldRoute) {
                            val lipVadEnabled = runtime.controller.uiState.value.fsmState.isLipVadEnabled
                            frameRouter.onFrame(frame, lipVadEnabled = lipVadEnabled)
                        }
                    }
                },
                onStats = { stats ->
                    statsFlow.value = stats
                    analyticsHistoryFlow.value = analyticsTracker.recordVisionStats(stats)
                },
            ).also { engine ->
                if (launchOptions.dumpCrops) {
                    engine.requestDebugCropDump(debugCropDir, count = 3, prefix = "auto") { lastFile ->
                        debugFlow.value = debugFlow.value.copy(savedCropMessage = "Saved ${lastFile.name}")
                    }
                }
            }
        }
    }

    DisposableEffect(faceEngine) {
        onDispose {
            faceEngine?.close()
            frameRouter.setMode(LazarusMode.EMERGENCY_MENU)
        }
    }

    val submitCameraImage: (ImageProxy) -> Unit = { proxy ->
        val engine = faceEngine
        if (engine != null) engine.submit(proxy) else proxy.close()
    }

    val saveDebugCropAction: () -> Unit = {
        val crop = lastMouthCropRef.get()
        val engine = faceEngine
        when {
            crop == null && engine == null -> {
                debugFlow.value = debugFlow.value.copy(
                    savedCropMessage = "Camera permission needed to capture a 96×96 mouth crop",
                )
            }
            crop == null -> {
                debugFlow.value = debugFlow.value.copy(
                    savedCropMessage = "Queued — start Word Mode camera to capture 96×96 mouth crop",
                )
            }
            crop.size == MOUTH_CROP_BYTES -> {
                scope.launch {
                    val outFile = File(debugCropDir, "manual_${System.currentTimeMillis()}_96x96.png")
                    val saved = withContext(Dispatchers.IO) {
                        debugCropDir.mkdirs()
                        MouthRoiExtractor.saveGray96Png(crop, outFile)
                    }
                    debugFlow.value = debugFlow.value.copy(
                        savedCropMessage = if (saved) "Saved ${outFile.name}" else "Could not save ${outFile.name}",
                    )
                }
            }
            else -> {
                debugFlow.value = debugFlow.value.copy(
                    savedCropMessage = "Last crop was ${crop.size} bytes (expected $MOUTH_CROP_BYTES); not saved",
                )
            }
        }
        engine?.requestDebugCropDump(debugCropDir, count = 3, prefix = "manual") { file ->
            debugFlow.value = debugFlow.value.copy(savedCropMessage = "Saved ${file.name}")
        }
    }

    val analyticsUiState = AnalyticsUiState(
        visionStats = visionStats,
        faceDetected = uiState.faceDetected,
        lipsTracked = uiState.lipsTracked,
        eyesTracked = uiState.eyesTracked,
        fsmState = uiState.fsmState,
        vadStatus = visionDebug.vadStatus,
        isCapturing = visionDebug.isCapturing,
        currentLipEnergy = telemetry?.lipMotionEnergy ?: 0f,
        lastClipFrameCount = visionDebug.lastClipFrameCount,
        lastClipPeakMotion = visionDebug.lastClipPeakMotion,
        lastClipSummary = visionDebug.lastClipSummary,
        savedCropMessage = visionDebug.savedCropMessage,
        lastPrediction = lastPredictionAnalytics,
        lastVsrLatencyMs = lastLatencyMs,
        learningStats = effectiveLearningStats,
        enrolledWordsCount = enrolledWordsCount,
        enrolledClipsCount = enrolledClipsCount,
        engineMode = effectiveUiState.engineMode,
        vocabPreset = vocabPreset,
        pretrainedModelLabel = pretrainedModelLabel,
        gazeCalibrated = isGazeCalibrated,
        calibrationProfile = runtime.gazeSelector.getCalibrationProfile(),
        usbConnected = effectiveUiState.usbConnected,
        isBenchmarking = diagCoordState.isBenchmarking,
        lastBenchmarkSummary = benchmarkSummary,
        history = analyticsHistory,
    )

    val activePractice = practiceSession
    if (activePractice != null) {
        // Practice owns the only FrontCameraView while open (normal screens are not composed).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LazarusColors.Surface)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            GazePracticeScreen(
                session = activePractice,
                saveDir = context.getExternalFilesDir(null) ?: context.filesDir,
                cameraGranted = cameraGranted,
                onCameraImage = submitCameraImage,
                onRunAgain = {
                    val next = newPracticeSession()
                    practiceRef.set(next)
                    practiceSession = next
                },
                onClose = {
                    ttsManager.stop()
                    practiceRef.set(null)
                    practiceSession = null
                },
            )
        }
        return
    }

    val rootHazeState = rememberHazeState()
    val glassEnabled = remember { supportsRealGlassBlur() }
    val liveWordCameraOnScreen =
        activeDestination == AppDestination.WORD_MODE && wordCameraActive && !recorderOpen && cameraGranted
    val emergencyCameraOn = activeDestination == AppDestination.EMERGENCY && !recorderOpen && cameraGranted
    val selectDestination: (AppDestination) -> Unit = { dest ->
        recorderOpen = false
        activeDestination = dest
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LazarusColors.Surface),
    ) {
        WarmStaticBlobBackdrop(
            modifier = Modifier
                .fillMaxSize()
                .then(if (glassEnabled) Modifier.hazeSource(state = rootHazeState) else Modifier),
        )

        // Hidden 1.dp front-camera feed for hands-free Emergency gaze dwell. It is a sibling of the
        // hazeSource layers (never inside one), so Emergency cards keep real glass blur behind the
        // drawer while the live camera stays out of every Haze graphics layer.
        if (emergencyCameraOn) {
            FrontCameraView(
                onImage = submitCameraImage,
                modifier = Modifier.size(1.dp).alpha(0f),
            )
        }

        // Full-width base layout: no permanent sidebar rail. The only collapsed sidebar control is
        // the floating Liquid Glass toggle inside LazarusTopBar; the drawer overlays on top.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .then(
                    // Never register the live Word/Recorder camera inside a hazeSource layer.
                    // All non-camera screens (Word idle, Emergency, Analytics, Settings) blur cleanly
                    // behind the floating Liquid Glass sidebar.
                    if (glassEnabled && !liveWordCameraOnScreen && !recorderOpen) {
                        Modifier.hazeSource(state = rootHazeState, zIndex = 1f)
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            LazarusTopBar(
                onOpenSidebar = { sidebarExpanded = true },
                hazeState = rootHazeState,
            )
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    recorderOpen -> RecorderScreen(
                        userId = DEFAULT_USER_ID,
                        coreWords = vocabData.core40Words,
                        cameraGranted = cameraGranted,
                        telemetry = telemetry,
                        visionStats = visionStats,
                        recordingStore = recordingStore,
                        onRequestCameraPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onCameraImage = submitCameraImage,
                        onStartCaptureBuffer = { frameRouter.startRecorderCapture() },
                        onStopCaptureBuffer = { frameRouter.stopRecorderCapture() },
                        onBackToSettings = { recorderOpen = false },
                    )

                    activeDestination == AppDestination.WORD_MODE -> WordModeScreen(
                        uiState = effectiveUiState,
                        speakChipGazeProgress = speakChipProgress,
                        cameraGranted = cameraGranted,
                        telemetry = telemetry,
                        visionStats = visionStats,
                        visionDebug = visionDebug,
                        enrolledWordsCount = enrolledWordsCount,
                        // Requesting permission from Word Mode means "start the camera once granted".
                        onRequestCameraPermission = { startWordCamera(forceCalib = false) },
                        onCameraImage = submitCameraImage,
                        onSaveDebugCrops = saveDebugCropAction,
                        onManualHoldStart = { frameRouter.manualHoldStart() },
                        onManualHoldEnd = { frameRouter.manualHoldEnd() },
                        onLocaleSelected = selectLocale,
                        onCandidateTapped = { idx ->
                            hasLiveLearningUpdate = true
                            runtime.controller.onEvent(LazarusEvent.CardConfirmed(idx, viaTouch = true))
                        },
                        onRetryTapped = { runtime.controller.onEvent(LazarusEvent.RetryRequested) },
                        onDismissNotSure = { runtime.controller.dismissNotSure() },
                        onSkipCalibration = { runtime.controller.skipCalibration() },
                        onUndo = {
                            hasLiveLearningUpdate = true
                            runtime.controller.onEvent(LazarusEvent.UndoRequested)
                        },
                        onSpeakTap = { runtime.controller.onEvent(LazarusEvent.SpeakRequested) },
                        onOpenSosMenu = { selectDestination(AppDestination.EMERGENCY) },
                        cameraActive = wordCameraActive,
                        undoFeedbackMessage = undoFeedbackMessage,
                        onStartCamera = { startWordCamera(forceCalib = false) },
                        onStopCamera = { stopWordCamera() },
                        onOpenSettings = { selectDestination(AppDestination.SETTINGS) },
                        calibrationContent = {
                            StepwiseCalibrationOverlay(
                                state = calibrationState,
                                onReady = calibrationSession::onReady,
                                onNext = calibrationSession::onNext,
                                onRedoStep = calibrationSession::onRedoStep,
                                onRedoCalibration = calibrationSession::onRedoCalibration,
                                onTestNext = calibrationSession::onTestNext,
                                onDone = {
                                    calibrationSession.onDone()?.let { profile ->
                                        runtime.controller.onEvent(LazarusEvent.CalibrationCompleted(profile))
                                        scope.launch(Dispatchers.IO) {
                                            runCatching { runtime.onCalibrationCompleted() }
                                                .onFailure { Log.w(TAG, "Failed to persist gaze calibration", it) }
                                        }
                                    }
                                },
                                onSkip = {
                                    calibrationSession.onSkip()
                                    runtime.controller.skipCalibration()
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        },
                    )

                    activeDestination == AppDestination.EMERGENCY -> EmergencyMenuScreen(
                        phrases = vocabData.emergencyPhrases,
                        locale = activeLocale,
                        ttsStatus = ttsStatus,
                        onLocaleSelected = selectLocale,
                        onPhraseConfirmed = { phrase ->
                            runtime.controller.onEvent(
                                LazarusEvent.EmergencyPhraseSelected(phrase.id, phrase.textFor(activeLocale)),
                            )
                        },
                        onStopSpeaking = { ttsManager.stop() },
                        gazeState = emergencySnapshot.gazeState,
                        gazeSlotPhrases = emergencySnapshot.visiblePhrases,
                        gazePageIndex = emergencySnapshot.currentPage,
                        gazeTotalPages = emergencySnapshot.totalPages,
                        onNextGazePage = { runtime.emergencyGazeDriver.nextPage() },
                    )

                    activeDestination == AppDestination.ANALYTICS -> AnalyticsScreen(
                        state = analyticsUiState,
                        onSaveCrop = saveDebugCropAction,
                        onRunBenchmark = { diagnosticsCoordinator.runOnnxBenchmark() },
                    )

                    activeDestination == AppDestination.SETTINGS -> SettingsScreen(
                        activeLocale = activeLocale,
                        ttsStatus = ttsStatus,
                        diagnosticsState = diagnosticsUiState,
                        onLocaleSelected = selectLocale,
                        onOpenRecorder = { recorderOpen = true },
                        onEnrollClips = { diagnosticsCoordinator.enrollRecordedClips() },
                        onRecalibrateGaze = { diagnosticsCoordinator.recalibrateGaze() },
                        onOpenGazePractice = { diagnosticsCoordinator.openGazePractice() },
                        onEngineModeSelected = { diagnosticsCoordinator.setEngineMode(it) },
                        onVocabPresetSelected = { diagnosticsCoordinator.setVocabPreset(it) },
                        onClearSentence = { diagnosticsCoordinator.clearSentence() },
                    )
                }
            }
        }

        LazarusSidebarDrawerOverlay(
            expanded = sidebarExpanded,
            activeDestination = activeDestination,
            onSelectDestination = selectDestination,
            onDismiss = { sidebarExpanded = false },
            hazeState = rootHazeState,
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
        )
    }
}

private const val TAG = "LAZARUS_APP"
private const val DEFAULT_USER_ID = "vivek"
private const val ONNX_INT8_ASSET = "models/vsr_encoder_int8.onnx"
private const val MOUTH_CROP_BYTES = 96 * 96
