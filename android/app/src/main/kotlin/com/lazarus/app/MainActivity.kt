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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lazarus.app.data.ClipRecordingStore
import com.lazarus.app.data.IcuVocabData
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.speech.OfflineTtsManager
import com.lazarus.app.ui.EmergencyMenuScreen
import com.lazarus.app.ui.RecorderScreen
import com.lazarus.app.ui.VisionDebugSummary
import com.lazarus.app.ui.WordModeScreen
import com.lazarus.app.ui.components.LazarusTopBar
import com.lazarus.app.ui.components.ModeTabRow
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.app.ui.theme.LazarusTheme
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.SupportedLocale
import com.lazarus.vision.FaceLandmarkerEngine
import com.lazarus.vision.MouthRoiExtractor
import com.lazarus.vision.VisionStats
import com.lazarus.vision.VisualVad
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.UUID

class MainActivity : ComponentActivity() {
    private lateinit var ttsManager: OfflineTtsManager
    private lateinit var vocabData: IcuVocabData

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ttsManager = OfflineTtsManager(this)
        vocabData = VocabRepository.loadFromAssets(this)

        // Optional debug launch extras: --es start_mode word|emergency|recorder, --ez dump_crops true
        val startModeExtra = intent?.getStringExtra("start_mode")?.lowercase()
        val autoDumpCrops = intent?.getBooleanExtra("dump_crops", false) == true
        val initialMode = when (startModeExtra) {
            "emergency" -> LazarusMode.EMERGENCY_MENU
            "recorder" -> LazarusMode.RECORDER_MODE
            else -> LazarusMode.WORD_MODE
        }

        setContent {
            LazarusTheme {
                LazarusRoot(
                    vocabData = vocabData,
                    ttsManager = ttsManager,
                    initialMode = initialMode,
                    autoDumpCrops = autoDumpCrops,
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

private data class RecorderFrameItem(
    val timestampMs: Long,
    val crop96: ByteArray,
    val art128: FloatArray,
    val energy: Float,
)

@Composable
private fun LazarusRoot(
    vocabData: IcuVocabData,
    ttsManager: OfflineTtsManager,
    initialMode: LazarusMode,
    autoDumpCrops: Boolean,
) {
    val context = LocalContext.current
    var activeMode by remember { mutableStateOf(initialMode) }
    var activeLocale by remember { mutableStateOf(SupportedLocale.EN_IN) }
    val sentenceWords = remember { mutableStateListOf<String>() }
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
    val statsFlow = remember { MutableStateFlow(VisionStats()) }
    val debugFlow = remember { MutableStateFlow(VisionDebugSummary()) }
    val telemetry by telemetryFlow.collectAsState()
    val visionStats by statsFlow.collectAsState()
    val visionDebug by debugFlow.collectAsState()

    val vadLock = remember { Any() }
    val visualVad = remember { VisualVad() }
    val debugCropDir = remember { File(context.getExternalFilesDir(null), "debug_crops") }
    val recordingStore = remember {
        ClipRecordingStore(File(context.getExternalFilesDir(null), "recordings"))
    }

    // Dedicated frame buffer for guided Data Recorder captures (Step 3)
    val recorderLock = remember { Any() }
    var recorderCapturing by remember { mutableStateOf(false) }
    val recorderBuffer = remember { ArrayList<RecorderFrameItem>(64) }

    val needsCamera = activeMode == LazarusMode.WORD_MODE || activeMode == LazarusMode.RECORDER_MODE
    val modeRef = remember { MutableStateFlow(activeMode) }
    LaunchedEffect(activeMode) {
        modeRef.value = activeMode
        if (activeMode != LazarusMode.WORD_MODE) {
            synchronized(vadLock) { visualVad.reset() }
        }
    }

    val faceEngine = remember(cameraGranted, needsCamera) {
        if (!cameraGranted || !needsCamera) {
            null
        } else {
            FaceLandmarkerEngine(
                context = context,
                onTelemetry = { frame ->
                    telemetryFlow.value = frame
                    val crop = frame.mouthCrop96Gray
                    val art = frame.articulatory128

                    // Step 3 Recorder buffer capture (when active)
                    if (frame.faceDetected && crop != null && art != null) {
                        synchronized(recorderLock) {
                            if (recorderCapturing && recorderBuffer.size < 60) {
                                recorderBuffer.add(
                                    RecorderFrameItem(
                                        timestampMs = frame.timestampMs,
                                        crop96 = crop,
                                        art128 = art,
                                        energy = frame.lipMotionEnergy,
                                    ),
                                )
                            }
                        }
                    }

                    // Step 2 Word Mode V-VAD (active ONLY in WORD_MODE)
                    if (modeRef.value == LazarusMode.WORD_MODE) {
                        val event = synchronized(vadLock) {
                            if (frame.faceDetected && crop != null && art != null) {
                                visualVad.feed(
                                    timestampMs = frame.timestampMs,
                                    mouthCrop96 = crop,
                                    articulatory128 = art,
                                    lipMotionEnergy = frame.lipMotionEnergy,
                                    autoTriggerEnabled = true,
                                )
                            } else {
                                visualVad.onFaceLost()
                            }
                        }
                        when (event) {
                            is VisualVad.VadEvent.Idle -> {
                                debugFlow.value = debugFlow.value.copy(vadStatus = "Ready", isCapturing = false)
                            }
                            is VisualVad.VadEvent.SpeechStarted -> {
                                Log.i(TAG, "V-VAD speech started (manual=${event.manual})")
                                debugFlow.value = debugFlow.value.copy(vadStatus = "Capturing…", isCapturing = true)
                            }
                            is VisualVad.VadEvent.Capturing -> {
                                debugFlow.value = debugFlow.value.copy(
                                    vadStatus = "${event.frameCount}f",
                                    isCapturing = true,
                                )
                            }
                            is VisualVad.VadEvent.ClipReady -> {
                                val clip = event.clip
                                val midCrop = clip.mouthCrops96[clip.mouthCrops96.size / 2]
                                val outFile = File(debugCropDir, "${clip.clipId}_mid_96x96.png")
                                MouthRoiExtractor.saveGray96Png(midCrop, outFile)
                                val summary = "Clip ${clip.mouthCrops96.size}f · peak %.3f".format(clip.peakMotionEnergy)
                                Log.i(TAG, "V-VAD ClipReady id=${clip.clipId} frames=${clip.mouthCrops96.size} peak=${clip.peakMotionEnergy}")
                                debugFlow.value = debugFlow.value.copy(
                                    vadStatus = "Captured!",
                                    isCapturing = false,
                                    lastClipSummary = summary,
                                )
                            }
                            is VisualVad.VadEvent.DiscardedTooShort -> {
                                debugFlow.value = debugFlow.value.copy(
                                    vadStatus = "Too short (${event.frameCount}f)",
                                    isCapturing = false,
                                )
                            }
                        }
                    }
                },
                onStats = { stats -> statsFlow.value = stats },
            ).also { engine ->
                if (autoDumpCrops) {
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
            synchronized(vadLock) { visualVad.reset() }
            synchronized(recorderLock) {
                recorderCapturing = false
                recorderBuffer.clear()
            }
        }
    }

    LaunchedEffect(needsCamera, cameraGranted) {
        if (needsCamera && !cameraGranted) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val shellCandidates = remember(sentenceWords.size) {
        when (sentenceWords.size) {
            0 -> listOf("i", "need", "help")
            1 -> listOf("need", "want", "feel")
            else -> listOf("water", "blanket", "pain")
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
        LazarusTopBar(usbConnected = false)
        ModeTabRow(activeMode = activeMode, onSelectMode = { activeMode = it })

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeMode) {
                LazarusMode.EMERGENCY_MENU -> EmergencyMenuScreen(
                    phrases = vocabData.emergencyPhrases,
                    locale = activeLocale,
                    ttsStatus = ttsStatus,
                    onLocaleSelected = { activeLocale = it },
                    onPhraseConfirmed = { phrase ->
                        ttsManager.speakConfirmed(
                            text = phrase.textFor(activeLocale),
                            locale = activeLocale,
                            phraseId = phrase.id,
                        )
                    },
                    onStopSpeaking = { ttsManager.stop() },
                )

                LazarusMode.WORD_MODE -> WordModeScreen(
                    cameraGranted = cameraGranted,
                    telemetry = telemetry,
                    visionStats = visionStats,
                    visionDebug = visionDebug,
                    locale = activeLocale,
                    sentenceWords = sentenceWords,
                    candidates = shellCandidates,
                    learnedCount = 0,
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
                    onManualHoldStart = {
                        synchronized(vadLock) { visualVad.startManualCapture() }
                        debugFlow.value = debugFlow.value.copy(vadStatus = "Hold…", isCapturing = true)
                    },
                    onManualHoldEnd = {
                        val event = synchronized(vadLock) { visualVad.stopManualCapture() }
                        if (event is VisualVad.VadEvent.ClipReady) {
                            val clip = event.clip
                            val midCrop = clip.mouthCrops96[clip.mouthCrops96.size / 2]
                            val outFile = File(debugCropDir, "${clip.clipId}_manual_96x96.png")
                            MouthRoiExtractor.saveGray96Png(midCrop, outFile)
                            debugFlow.value = debugFlow.value.copy(
                                vadStatus = "Captured!",
                                isCapturing = false,
                                lastClipSummary = "Manual ${clip.mouthCrops96.size}f · peak %.3f".format(clip.peakMotionEnergy),
                            )
                        } else {
                            debugFlow.value = debugFlow.value.copy(vadStatus = "Ready", isCapturing = false)
                        }
                    },
                    onLocaleSelected = { activeLocale = it },
                    onCandidateConfirmed = { word -> sentenceWords.add(word) },
                    onUndo = {
                        if (sentenceWords.isNotEmpty()) sentenceWords.removeAt(sentenceWords.lastIndex)
                    },
                    onSpeakConfirmed = { spokenText ->
                        ttsManager.speakConfirmed(text = spokenText, locale = activeLocale)
                    },
                    onOpenSosMenu = { activeMode = LazarusMode.EMERGENCY_MENU },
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
                    onStartCaptureBuffer = {
                        synchronized(recorderLock) {
                            recorderBuffer.clear()
                            recorderCapturing = true
                        }
                    },
                    onStopCaptureBuffer = {
                        val items = synchronized(recorderLock) {
                            recorderCapturing = false
                            val copy = recorderBuffer.toList()
                            recorderBuffer.clear()
                            copy
                        }
                        if (items.isEmpty()) {
                            null
                        } else {
                            val peak = items.maxOf { it.energy }
                            CapturedClip(
                                clipId = "rec-${UUID.randomUUID().toString().take(8)}",
                                startMs = items.first().timestampMs,
                                endMs = items.last().timestampMs,
                                mouthCrops96 = items.map { it.crop96 },
                                articulatorySeq = items.map { it.art128 },
                                peakMotionEnergy = peak,
                            )
                        }
                    },
                )
            }
        }
    }
}

private const val TAG = "LAZARUS_APP"
private const val DEFAULT_USER_ID = "vivek"
