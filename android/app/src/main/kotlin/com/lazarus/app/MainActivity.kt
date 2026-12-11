package com.lazarus.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazarus.app.data.IcuVocabData
import com.lazarus.app.data.VocabRepository
import com.lazarus.app.speech.OfflineTtsManager
import com.lazarus.app.ui.EmergencyMenuScreen
import com.lazarus.app.ui.WordModeShellScreen
import com.lazarus.app.ui.components.LazarusTopBar
import com.lazarus.app.ui.components.ModeTabRow
import com.lazarus.app.ui.theme.LazarusColors
import com.lazarus.app.ui.theme.LazarusTheme
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.SupportedLocale

class MainActivity : ComponentActivity() {
    private lateinit var ttsManager: OfflineTtsManager
    private lateinit var vocabData: IcuVocabData

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ttsManager = OfflineTtsManager(this)
        vocabData = VocabRepository.loadFromAssets(this)

        setContent {
            LazarusTheme {
                LazarusRoot(
                    vocabData = vocabData,
                    ttsManager = ttsManager,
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
) {
    // Step 1 opens directly on Emergency Phrase Menu so offline EN/HI/KN TTS is immediately demoable.
    var activeMode by remember { mutableStateOf(LazarusMode.EMERGENCY_MENU) }
    var activeLocale by remember { mutableStateOf(SupportedLocale.EN_IN) }
    val sentenceWords = remember { mutableStateListOf<String>() }
    val ttsStatus by ttsManager.status.collectAsState()

    // Simple context-aware word suggestions for testing the Step 1 Word Mode sentence bar
    // (clearly labeled as shell; real VSR + N-gram LM wire in Steps 4-7).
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
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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

                LazarusMode.WORD_MODE -> WordModeShellScreen(
                    locale = activeLocale,
                    sentenceWords = sentenceWords,
                    demoCandidates = shellCandidates,
                    learnedCount = 0,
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
                text = "Loaded $coreWordCount Core ICU words from icu_vocab_v1.json.\nWill record aligned 96×96 mouth crops and 128-D articulatory clips locally right after Step 2 camera tracking is verified.",
                color = LazarusColors.MutedText,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
            )
        }
    }
}
