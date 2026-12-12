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
import com.lazarus.app.data.ClipRecordingStore
import com.lazarus.app.data.IcuVocabData
import com.lazarus.app.data.RecordedClipEnroller
import com.lazarus.app.data.RecordingSplit
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.speech.OfflineTtsManager
import com.lazarus.app.ui.EmergencyMenuScreen
import com.lazarus.app.ui.RecorderScreen
import com.lazarus.app.ui.StepwiseCalibrationSession
import com.lazarus.app.ui.components.StepwiseCalibrationOverlay
import com.lazarus.app.ui.VisionDebugSummary
import com.lazarus.app.ui.WordModeScreen
import com.lazarus.app.ui.components.DemoDiagnosticsUiState
import com.lazarus.app.ui.components.FrontCameraView
import com.lazarus.app.ui.components.LazarusTopBar
import com.lazarus.app.ui.components.ModeTabRow
import com.lazarus.app.ui.components.VocabPreset
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.app.ui.theme.LazarusTheme
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.vision.FaceLandmarkerEngine
import com.lazarus.vision.MouthRoiExtractor
import com.lazarus.vision.VisionStats
import com.lazarus.vsr.WordVsrEngineImpl
import com.lazarus.vsr.runAssetBenchmark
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

class MainActivity : ComponentActivity() {
    private lateinit var ttsManager: OfflineTtsManager
    private lateinit var vocabData: IcuVocabData

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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

@Composable
private fun LazarusRoot(
    vocabData: IcuVocabData,
    ttsManager: OfflineTtsManager,
    launchOptions: LaunchOptions,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeMode by remember { mutableStateOf(launchOptions.initialMode) }
    var activeLocale by remember { mutableStateOf(SupportedLocale.EN_IN) }
    var vocabPreset by remember { mutableStateOf(VocabPreset.CORE_40) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var startupBenchSummary by remember { mutableStateOf<String?>(null) }

    val ttsStatus by ttsManager.status.collectAsState()

    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
    }

    val telemetryFlow = remember { MutableStateFlow<FrameTelemetry?>(null) }
    val calibrationSession = remember { StepwiseCalibrationSession() }
    val calibrationState by calibrationSession.state.collectAsState()
    val statsFlow = remember { MutableStateFlow(VisionStats()) }
    val debugFlow = remember { MutableStateFlow(VisionDebugSummary()) }
    val telemetry by telemetryFlow.collectAsState()
    val visionStats by statsFlow.collectAsState()
    val visionDebug by debugFlow.collectAsState()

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
    val lastLatencyMs by runtime.controller.lastPredictionLatencyMs.collectAsState()
    val isGazeCalibrated by runtime.controller.isGazeCalibrated.collectAsState()
    val emergencySnapshot by runtime.emergencyGazeDriver.snapshot.collectAsState()
    val runtimeLearningStats by runtime.learningStats.collectAsState()
    val runtimeEnrolledCounts by runtime.enrolledWordCounts.collectAsState()

    val localeRef = remember { MutableStateFlow(activeLocale) }
    val showDiagnosticsRef = remember { MutableStateFlow(false) }
    val selectLocale: (SupportedLocale) -> Unit = { nextLocale ->
        activeLocale = nextLocale
        localeRef.value = nextLocale
        runtime.controller.onEvent(LazarusEvent.LocaleChanged(nextLocale))
    }

    // Track TTS true -> false transitions cleanly
    LaunchedEffect(ttsStatus.isSpeaking) {
        runtime.onTtsSpeaking(ttsStatus.isSpeaking)
    }

    // Initialize VSR engine + persisted exemplars + n-gram seeds on Dispatchers.IO
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runtime.initialize(vocabPreset)
        }
        if (launchOptions.skipCalibration) {
            runtime.controller.skipCalibration()
        }
    }

    LaunchedEffect(uiState.fsmState, activeMode, showDiagnostics) {
        if (uiState.fsmState == LazarusFsmState.CALIBRATING &&
            activeMode == LazarusMode.WORD_MODE && !showDiagnostics
        ) {
            while (true) {
                calibrationSession.tick()
                delay(16L)
            }
        } else if (uiState.fsmState == LazarusFsmState.CALIBRATING) {
            // Never capture a target while another screen is covering the calibration.
            calibrationSession.onRedoCalibration()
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
            onClipReady = { clip ->
                if (launchOptions.dumpCrops) {
                    val midCrop = clip.mouthCrops96[clip.mouthCrops96.size / 2]
                    val outFile = File(debugCropDir, "${clip.clipId}_mid_96x96.png")
                    MouthRoiExtractor.saveGray96Png(midCrop, outFile)
                }
                val summary = "Clip ${clip.mouthCrops96.size}f · peak %.3f".format(clip.peakMotionEnergy)
                Log.i(TAG, "V-VAD ClipReady id=${clip.clipId} frames=${clip.mouthCrops96.size} peak=${clip.peakMotionEnergy}")
                debugFlow.value = debugFlow.value.copy(lastClipSummary = summary)
                runtime.controller.onClipCaptured(clip)
            },
            onVadStatus = { status, isCapturing ->
                debugFlow.value = debugFlow.value.copy(vadStatus = status, isCapturing = isCapturing)
            },
        )
    }

    LaunchedEffect(activeMode, showDiagnostics) {
        showDiagnosticsRef.value = showDiagnostics
        frameRouter.setMode(activeMode)
        runtime.emergencyGazeDriver.setActive(activeMode == LazarusMode.EMERGENCY_MENU && !showDiagnostics)
        runtime.controller.onEvent(LazarusEvent.ModeChanged(activeMode))
    }

    val vsrImpl = runtime.engine as? WordVsrEngineImpl
    var localEnrolledCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    LaunchedEffect(runtimeEnrolledCounts) {
        localEnrolledCounts = runtimeEnrolledCounts
    }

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
                showDiagnostics = false
                activeMode = LazarusMode.WORD_MODE
                calibrationSession.onRedoCalibration()
                runtime.controller.onEvent(LazarusEvent.StartCalibration)
            },
            onClearSentence = {
                runtime.controller.clearSentence()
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
    val diagnosticsUiState = DemoDiagnosticsUiState(
        engineMode = effectiveUiState.engineMode,
        vocabPreset = vocabPreset,
        pretrainedModelLabel = vsrImpl?.pretrainedModelLabel() ?: "unavailable",
        pretrainedAvailable = pretrainedAvailable,
        enrolledWordsCount = enrolledWordsCount,
        enrolledClipsCount = enrolledClipsCount,
        confirmedPicksCount = effectiveLearningStats.totalConfirmedWords,
        isEnrolling = diagCoordState.isEnrolling,
        enrollProgressText = diagCoordState.enrollProgressText,
        isBenchmarking = diagCoordState.isBenchmarking,
        lastBenchmarkSummary = diagCoordState.lastBenchmarkSummary ?: startupBenchSummary,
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
                    if (!showDiagnosticsRef.value) {
                        if (runtime.controller.uiState.value.fsmState == LazarusFsmState.CALIBRATING &&
                            runtime.controller.uiState.value.mode == LazarusMode.WORD_MODE
                        ) {
                            calibrationSession.onTelemetry(frame)
                        }
                        val lipVadEnabled = runtime.controller.uiState.value.fsmState.isLipVadEnabled
                        frameRouter.onFrame(frame, lipVadEnabled = lipVadEnabled)
                    }
                },
                onStats = { stats -> statsFlow.value = stats },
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

    LaunchedEffect(cameraGranted) {
        if (!cameraGranted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LazarusColors.Surface)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LazarusTopBar(
            usbConnected = effectiveUiState.usbConnected,
            onOpenDiagnostics = { showDiagnostics = true },
        )
        ModeTabRow(activeMode = activeMode, onSelectMode = { activeMode = it })

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeMode) {
                LazarusMode.EMERGENCY_MENU -> {
                    // Keep lightweight front-camera feed active for hands-free Emergency gaze dwell
                    if (cameraGranted) {
                        FrontCameraView(
                            onImage = { proxy ->
                                val engine = faceEngine
                                if (engine != null) engine.submit(proxy) else proxy.close()
                            },
                            modifier = Modifier.size(1.dp).alpha(0f),
                        )
                    }
                    EmergencyMenuScreen(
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
                }

                LazarusMode.WORD_MODE -> WordModeScreen(
                    uiState = effectiveUiState,
                    speakChipGazeProgress = speakChipProgress,
                    cameraGranted = cameraGranted,
                    telemetry = telemetry,
                    visionStats = visionStats,
                    visionDebug = visionDebug,
                    enrolledWordsCount = enrolledWordsCount,
                    onRequestCameraPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    onCameraImage = { proxy ->
                        val engine = faceEngine
                        if (engine != null) engine.submit(proxy) else proxy.close()
                    },
                    onSaveDebugCrops = {
                        faceEngine?.requestDebugCropDump(debugCropDir, count = 3, prefix = "manual") { file ->
                            debugFlow.value = debugFlow.value.copy(savedCropMessage = "Saved ${file.name}")
                        }
                    },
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
                    onOpenSosMenu = { activeMode = LazarusMode.EMERGENCY_MENU },
                    onOpenRecorder = { activeMode = LazarusMode.RECORDER_MODE },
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
                        )
                    },
                )

                LazarusMode.RECORDER_MODE,
                LazarusMode.ADVANCED_USB_MODE -> RecorderScreen(
                    userId = DEFAULT_USER_ID,
                    coreWords = vocabData.core40Words,
                    cameraGranted = cameraGranted,
                    telemetry = telemetry,
                    visionStats = visionStats,
                    recordingStore = recordingStore,
                    onRequestCameraPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    onCameraImage = { proxy ->
                        val engine = faceEngine
                        if (engine != null) engine.submit(proxy) else proxy.close()
                    },
                    onStartCaptureBuffer = { frameRouter.startRecorderCapture() },
                    onStopCaptureBuffer = { frameRouter.stopRecorderCapture() },
                )
            }
        }
    }

    DiagnosticsHost(
        visible = showDiagnostics,
        state = diagnosticsUiState,
        actions = diagnosticsCoordinator,
        onDismiss = { showDiagnostics = false },
    )
}

private const val TAG = "LAZARUS_APP"
private const val DEFAULT_USER_ID = "vivek"
private const val ONNX_INT8_ASSET = "models/vsr_encoder_int8.onnx"
