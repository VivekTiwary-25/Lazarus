package com.lazarus.app

import com.lazarus.app.data.VocabRepository
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.FrameTelemetry
import com.lazarus.contracts.GazeRawFrame
import com.lazarus.contracts.LazarusEvent
import com.lazarus.contracts.LazarusFsmState
import com.lazarus.contracts.LazarusMode
import com.lazarus.contracts.SupportedLocale
import com.lazarus.contracts.VsrEngineMode
import com.lazarus.gaze.GazeSelectorImpl
import com.lazarus.lm.IcuNgramLm
import com.lazarus.vsr.InMemoryPersonalizationRepository
import com.lazarus.vsr.VisualEmbeddingExtractor
import com.lazarus.vsr.WordVsrEngineImpl
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Deterministic JVM simulation, not a phone test or a measurement of real-face accuracy. */
class FinishLineFlowSimulationTest {
    private class MarkerEncoder : VisualEmbeddingExtractor {
        override val isAvailable = true
        override val modelLabel = "deterministic simulation"
        override fun encode(mouthCrops96: List<ByteArray>): FloatArray {
            val marker = mouthCrops96.first()[0].toInt() and 0xff
            return FloatArray(768) { if (it == marker) 1f else 0f }
        }
        override fun close() = Unit
    }

    private fun clip(marker: Int): CapturedClip {
        val signature = FloatArray(128) { if (it == marker) 1f else 0f }
        return CapturedClip(
            "clip-$marker", 0L, 500L,
            List(12) { byteArrayOf(marker.toByte()) },
            List(12) { signature.copyOf() }, 0.8f,
        )
    }

    @Test
    fun threeIntegratedCyclesPreserveSafetyAndReverseLearning() = runBlocking {
        val asset = listOf(File("src/main/assets/icu_vocab_v1.json"), File("app/src/main/assets/icu_vocab_v1.json"))
            .first { it.isFile }
        val vocab = VocabRepository.parse(asset.readText(Charsets.UTF_8))
        val words = listOf("i", "need", "blanket", "water", "help")
        assertTrue(vocab.core40Words.containsAll(words))
        val repository = InMemoryPersonalizationRepository()
        val lm = IcuNgramLm()
        val engine = WordVsrEngineImpl(repository, lm, MarkerEncoder())
        val selector = GazeSelectorImpl()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val spoken = mutableListOf<Triple<String, SupportedLocale, String?>>()
        val controller = LazarusStateController(engine, selector, { text, locale, id ->
            spoken += Triple(text, locale, id)
        }, scope)
        var ts = 10_000L
        fun feed(duration: Long, iris: Float = 0f, left: Float = 0f, right: Float = 0f) {
            val end = ts + duration
            while (ts < end) {
                ts += 33
                val gaze = GazeRawFrame(ts, iris, left, right, 0f, 0f, 0f, 0f)
                controller.onTelemetry(FrameTelemetry(ts, true, true, true, floatArrayOf(0.2f, 0.2f, 0.8f, 0.8f),
                    FloatArray(18), 0f, null, null, gaze))
            }
        }
        fun capture(marker: Int, expected: String) {
            controller.onEvent(LazarusEvent.VadSpeechStarted)
            controller.onClipCaptured(clip(marker))
            val ui = controller.uiState.value
            assertEquals(LazarusFsmState.GAZE_CONFIRMING, ui.fsmState)
            assertEquals(expected, ui.top3Candidates[0].wordId)
        }
        try {
            engine.initialize(VsrEngineMode.HYBRID_PRETRAINED_PLUS_ARTICULATORY, vocab.core40Words)
            engine.loadSeedSentences(vocab.ngramSeedSentences)
            words.forEachIndexed { index, word -> engine.enrollSeedClip("vivek", word, clip(index)) }
            repeat(3) {
                assertTrue(controller.uiState.value.sentenceWords.isEmpty())
                assertFalse(controller.uiState.value.isSpeaking)
                controller.onEvent(LazarusEvent.StartCalibration)
                feed(1500)
                feed(1500, -0.8f, 0.8f)
                feed(1700, 0.8f, right = 0.8f)
                assertTrue(controller.isGazeCalibrated.value)
                assertTrue(selector.lastCalibrationValid)
                assertTrue(selector.getCalibrationProfile().leftThreshold < selector.getCalibrationProfile().centerBaseline)
                assertEquals(LazarusFsmState.LISTENING_LIPS, controller.uiState.value.fsmState)

                controller.onEvent(LazarusEvent.ModeChanged(LazarusMode.EMERGENCY_MENU))
                val emergency = vocab.emergencyPhrases.first { it.id == "P02" }
                val beforeEmergency = spoken.size
                controller.onEvent(LazarusEvent.EmergencyPhraseSelected(emergency.id, emergency.enIn))
                assertEquals(beforeEmergency + 1, spoken.size)
                assertEquals(Triple(emergency.enIn, SupportedLocale.EN_IN, emergency.id), spoken.last())
                controller.onEvent(LazarusEvent.SpeechFinished)
                controller.onEvent(LazarusEvent.ModeChanged(LazarusMode.WORD_MODE))
                val beforeWords = spoken.size

                feed(300)
                capture(0, "i")
                feed(1200) // Longer than dwell, shorter than settle grace plus dwell.
                assertEquals(LazarusFsmState.GAZE_CONFIRMING, controller.uiState.value.fsmState)
                assertTrue(controller.uiState.value.sentenceWords.isEmpty())
                assertEquals(beforeWords, spoken.size)
                feed(1300) // Settling arms centre; a subsequent dwell confirms Top-1.
                assertEquals(listOf("i"), controller.uiState.value.sentenceWords)
                assertEquals(beforeWords, spoken.size)

                capture(1, "need")
                controller.onEvent(LazarusEvent.CardConfirmed(0, viaTouch = true))
                assertEquals(listOf("i", "need"), controller.uiState.value.sentenceWords)
                val countsBefore = repository.loadNgramCounts("vivek").toSet()
                val scoreBefore = lm.scoreNextWords(listOf("i", "need"), vocab.core40Words)
                val personalBefore = repository.loadExemplars("vivek").count { !it.isSeed }
                val statsBefore = controller.uiState.value.learningStats.totalConfirmedWords
                capture(2, "blanket")
                controller.onEvent(LazarusEvent.CardConfirmed(0, viaTouch = true))
                assertEquals(listOf("i", "need", "blanket"), controller.uiState.value.sentenceWords)
                assertEquals(personalBefore + 1, repository.loadExemplars("vivek").count { !it.isSeed })
                assertEquals(statsBefore + 1, controller.uiState.value.learningStats.totalConfirmedWords)
                assertTrue(lm.scoreNextWords(listOf("i", "need"), vocab.core40Words).getValue("blanket") > scoreBefore.getValue("blanket"))
                assertEquals(beforeWords, spoken.size)
                controller.onEvent(LazarusEvent.SpeakRequested)
                // English sentence formatting capitalizes the first word in the production UI.
                assertEquals(Triple("I need blanket", SupportedLocale.EN_IN, null), spoken.last())
                assertEquals(beforeWords + 1, spoken.size)
                controller.onEvent(LazarusEvent.SpeechFinished)

                controller.onEvent(LazarusEvent.UndoRequested)
                assertEquals(listOf("i", "need"), controller.uiState.value.sentenceWords)
                assertEquals(personalBefore, repository.loadExemplars("vivek").count { !it.isSeed })
                assertEquals(statsBefore, controller.uiState.value.learningStats.totalConfirmedWords)
                assertEquals(countsBefore, repository.loadNgramCounts("vivek").toSet())
                assertEquals(scoreBefore, lm.scoreNextWords(listOf("i", "need"), vocab.core40Words))

                val beforeOov = spoken.size
                controller.onEvent(LazarusEvent.VadSpeechStarted)
                controller.onClipCaptured(clip(20))
                assertEquals("LOW_SIMILARITY", controller.uiState.value.notSureReason)
                assertEquals(LazarusFsmState.LISTENING_LIPS, controller.uiState.value.fsmState)
                assertEquals(listOf("i", "need"), controller.uiState.value.sentenceWords)
                assertEquals(beforeOov, spoken.size)
                controller.onEvent(LazarusEvent.SpeakRequested)
                assertEquals(Triple("I need", SupportedLocale.EN_IN, null), spoken.last())
                controller.onEvent(LazarusEvent.SpeechFinished)
                controller.dismissNotSure()
                controller.clearSentence()
                assertTrue(controller.uiState.value.sentenceWords.isEmpty())
                assertFalse(controller.uiState.value.canUndo)
                assertNull(controller.uiState.value.notSureReason)
            }
        } finally {
            scope.cancel()
            engine.close()
        }
    }
}
