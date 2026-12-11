package com.lazarus.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.lazarus.app.data.IcuVocabData
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.speech.OfflineTtsManager
import com.lazarus.app.ui.EmergencyMenuScreen
import com.lazarus.app.ui.VisionDebugSummary
import com.lazarus.app.ui.WordModeScreen
import com.lazarus.app.ui.components.LazarusTopBar
import com.lazarus.app.ui.components.ModeTabRow
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.app.ui.theme.LazarusTheme
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.SupportedLocale
import com.lazarus.vision.FaceLandmarkerEngine
import com.lazarus.vision.MouthRoiExtractor
import com.lazarus.vision.VisionStats
import com.lazarus.vision.VisualVad
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

class MainActivity : ComponentActivity() {
    private lateinit var ttsManager: OfflineTtsManager
    private lateinit var vocabData: IcuVocabData

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ttsManager = OfflineTtsManager(this)
        vocabData = VocabRepository.loadFromAssets(this)

        // Optional debug launch extra: --es start_mode word|emergency|recorder, --ez dump_crops true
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

    // Thread-safe flows updated from MediaPipe's callback thread
    val telemetryFlow = remember { MutableStateFlow<FrameTelemetry?>(null) }
    val statsFlow = remember { MutableStateFlow(VisionStats()) }
    val debugFlow = remember { MutableStateFlow(VisionDebugSummary()) }
    val telemetry by telemetryFlow.collectAsState()
    val visionStats by statsFlow.collectAsState()
    val visionDebug by debugFlow.collectAsState()

    val vadLock = remember { Any() }
    val visualVad = remember { VisualVad() }
    val debugCropDir = remember { File(context.getExternalFilesDir(null), "debug_crops") }

    // Create & tear down MediaPipe FaceLandmarkerEngine cleanly when Word Mode is active with Camera permission.
    val faceEngine = remember(cameraGranted, activeMode == LazarusMode.WORD_MODE) {
        if (!cameraGranted || activeMode != LazarusMode.WORD_MODE) {
            null
        } else {
            FaceLandmarkerEngine(
                context = context,
                onTelemetry = { frame ->
                    telemetryFlow.value = frame
                    val event = synchronized(vadLock) {
                        val crop = frame.mouthCrop96Gray
                        val art = frame.articulatory128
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
                            Log.i(TAG, "V-VAD ClipReady id=${clip.clipId} frames=${clip.mouthCrops96.size} peak=${clip.peakMotionEnergy} saved=${outFile.name}")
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
        }
    }

    // Prompt camera permission once on entering Word Mode if not granted
    LaunchedEffect(activeMode, cameraGranted) {
        if (activeMode == LazarusMode.WORD_MODE && !cameraGranted) {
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
                        if (engine != null) {
                            engine.submit(proxy)
                        } else {
                            proxy.close()
                        }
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
                        if (sentenceWords.isNotEmpty()) {
                            sentenceWords.removeAt(sentenceWords.lastIndex)
                        }
                    },
                    onSpeakConfirmed = { spokenText ->
                        ttsManager.speakConfirmed(text = spokenText, locale = activeLocale)
                    },
                    onOpenSosMenu = { activeMode = LazarusMode.EMERGENCY_MENU },
                )

                LazarusMode.RECORDER_MODE,
                LazarusMode.ADVANCED_USB_MODE -> RecorderPlaceholderCard(
                    coreWordCount = vocabData.core40Words.size,
                )
            }
        }
    }
}

@Composable
private fun RecorderPlaceholderCard(coreWordCount: Int) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(20.dp))
            .background(LazarusColors.CardWhite)
            .border(1.dp, LazarusColors.Border, RoundedCornerShape(20.dp))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Data Recorder (Step 3)",
                color = LazarusColors.Navy,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Loaded $coreWordCount Core ICU words from icu_vocab_v1.json.\nWill record aligned 96×96 mouth crops and 128-D articulatory clips locally next in Step 3.",
                color = LazarusColors.MutedText,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
            )
        }
    }
}

private const val TAG = "LAZARUS_APP"
