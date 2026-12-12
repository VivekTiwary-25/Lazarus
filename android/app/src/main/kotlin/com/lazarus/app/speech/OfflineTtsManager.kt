package com.lazarus.app.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.lazarus.contracts.SupportedLocale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class OfflineTtsStatus(
    val initialized: Boolean = false,
    val offlineVoiceReady: Map<SupportedLocale, Boolean> = emptyMap(),
    val clipFallbackAvailable: Map<SupportedLocale, Boolean> = emptyMap(),
    val voiceDetails: Map<SupportedLocale, String> = emptyMap(),
    val isSpeaking: Boolean = false,
    val lastSpokenText: String? = null,
    val lastSpokenLocale: SupportedLocale? = null,
    val lastError: String? = null,
)

/**
 * 100% offline multilingual TTS manager (en-IN, hi-IN, kn-IN).
 *
 * - For Emergency Phrases ([phraseId] != null): plays bundled Piper/MMS offline WAV clips
 *   (`assets/clips/<lang>/<phraseId>.wav`) directly via AudioTrack so Airplane Mode playback is
 *   instant and immune to missing Google Speech Services voice packs.
 * - For arbitrary Word Mode sentences: uses Android's built-in offline [TextToSpeech], verified
 *   strictly against `isNetworkConnectionRequired == false` and excluding `"notInstalled"` voices.
 *
 * Safety invariant: [speakConfirmed] must ONLY be invoked after explicit user confirmation
 * (gaze dwell or direct tap). Raw lip-reading predictions must NEVER call into this class.
 */
class OfflineTtsManager(context: Context) {
    private val appContext = context.applicationContext
    private val clipExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LAZARUS_CLIP_AUDIO").apply { isDaemon = true }
    }

    private val _status = MutableStateFlow(OfflineTtsStatus())
    val status: StateFlow<OfflineTtsStatus> = _status.asStateFlow()

    private var tts: TextToSpeech? = null
    private val installedLocales = HashMap<SupportedLocale, Locale>()
    private val audioLock = Any()
    private var activeTrack: AudioTrack? = null
    @Volatile private var released = false

    init {
        val clipMap = SupportedLocale.entries.associateWith { hasClipFolder(it) }
        _status.update { it.copy(clipFallbackAvailable = clipMap) }

        tts = TextToSpeech(appContext) { initCode ->
            if (released) return@TextToSpeech
            if (initCode != TextToSpeech.SUCCESS) {
                Log.e(TAG, "Android TextToSpeech init failed: code=$initCode")
                _status.update { it.copy(initialized = false, lastError = "TTS init failed ($initCode)") }
                return@TextToSpeech
            }
            configureTts()
        }
    }

    private fun configureTts() {
        val engine = tts ?: return
        engine.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        engine.setSpeechRate(0.95f)
        engine.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    Log.i(TAG, "TTS utterance start id=$utteranceId")
                    _status.update { it.copy(isSpeaking = true, lastError = null) }
                }

                override fun onDone(utteranceId: String?) {
                    Log.i(TAG, "TTS utterance done id=$utteranceId")
                    _status.update { it.copy(isSpeaking = false) }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    Log.e(TAG, "TTS utterance error id=$utteranceId")
                    _status.update { it.copy(isSpeaking = false, lastError = "Speech error") }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    Log.e(TAG, "TTS utterance error id=$utteranceId code=$errorCode")
                    val hint = if (errorCode == TextToSpeech.ERROR_NOT_INSTALLED_YET) {
                        "Offline TTS voice pack not downloaded on phone (code=-7)"
                    } else {
                        "Speech error ($errorCode)"
                    }
                    _status.update { it.copy(isSpeaking = false, lastError = hint) }
                }
            },
        )

        val allVoices = runCatching { engine.voices.orEmpty() }.getOrElse { emptySet() }
        val readyMap = LinkedHashMap<SupportedLocale, Boolean>()
        val detailMap = LinkedHashMap<SupportedLocale, String>()

        for (supported in SupportedLocale.entries) {
            val targetLocale = Locale.forLanguageTag(supported.bcp47Tag)
            val chosen = pickInstalledOfflineVoice(allVoices, targetLocale)
            val avail = engine.isLanguageAvailable(targetLocale)
            if (chosen != null) {
                installedLocales[supported] = chosen.locale
                readyMap[supported] = true
                detailMap[supported] = "${chosen.name} (${chosen.features.joinToString(",")})"
                Log.i(TAG, "Offline voice INSTALLED ${supported.bcp47Tag} -> ${chosen.name} features=${chosen.features}")
            } else if (avail >= TextToSpeech.LANG_AVAILABLE) {
                installedLocales[supported] = targetLocale
                readyMap[supported] = false
                detailMap[supported] = "Lang code=$avail (check offline pack)"
                Log.w(TAG, "Offline voice UNVERIFIED ${supported.bcp47Tag}: isLanguageAvailable=$avail")
            } else {
                readyMap[supported] = false
                detailMap[supported] = "Not installed (code=$avail)"
                Log.w(TAG, "Offline voice MISSING ${supported.bcp47Tag}: isLanguageAvailable=$avail")
            }
        }

        _status.update {
            it.copy(
                initialized = true,
                offlineVoiceReady = readyMap,
                voiceDetails = detailMap,
            )
        }
    }

    /**
     * Speaks explicitly confirmed text offline.
     *
     * For Emergency Phrases ([phraseId] != null), prefers bundled offline Piper/MMS WAV clips
     * (`assets/clips/<lang>/<phraseId>.wav`) for guaranteed Airplane Mode playback across all
     * 3 languages (EN/HI/KN). Falls back to Android [TextToSpeech] for built sentences.
     */
    fun speakConfirmed(
        text: String,
        locale: SupportedLocale,
        phraseId: String? = null,
    ) {
        val clean = text.trim()
        if (clean.isEmpty() || released) return

        stop()

        if (phraseId != null && tryPlayBundledClip(phraseId, locale, clean)) {
            return
        }

        val engine = tts
        if (engine == null || !_status.value.initialized) {
            Log.w(TAG, "speakConfirmed dropped: TTS not initialized yet")
            _status.update { it.copy(lastError = "TTS still initializing") }
            return
        }

        val targetLocale = installedLocales[locale] ?: Locale.forLanguageTag(locale.bcp47Tag)
        // Use setLanguage so Google TTS resolves its actually-downloaded default local voice
        // instead of selecting an undownloaded voice entry that fails with ERROR_NOT_INSTALLED_YET (-7).
        val langResult = engine.setLanguage(targetLocale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Fall back to English if a locale pack isn't downloaded yet, and surface a clear status.
            val msg = "Offline ${locale.bcp47Tag} TTS pack not installed on this phone"
            Log.w(TAG, msg)
            _status.update { it.copy(lastError = msg, isSpeaking = false) }
            return
        }

        val utteranceId = "lazarus-${UUID.randomUUID()}"
        val params = Bundle()
        Log.i(TAG, "speakConfirmed TTS locale=${targetLocale.toLanguageTag()} activeVoice=${engine.voice?.name} len=${clean.length}")
        _status.update {
            it.copy(
                isSpeaking = true,
                lastSpokenText = clean,
                lastSpokenLocale = locale,
                lastError = null,
            )
        }
        val queued = engine.speak(clean, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (queued != TextToSpeech.SUCCESS) {
            Log.e(TAG, "engine.speak failed code=$queued")
            _status.update { it.copy(isSpeaking = false, lastError = "TTS speak failed ($queued)") }
        }
    }

    /**
     * Plays a brief, gentle offline tick sound (~55 ms, non-TTS) for non-speech feedback such as
     * eyes-closed undo. Never alters [_status] speech state or interrupts [speakConfirmed].
     */
    fun playSoftTick() {
        if (released) return
        Thread(
            {
                runCatching {
                    val sampleRate = SOFT_TICK_SAMPLE_RATE
                    val pcm = softTickPcmBytes
                    val minBuf = AudioTrack.getMinBufferSize(
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                    )
                    val track = AudioTrack.Builder()
                        .setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build(),
                        )
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setSampleRate(sampleRate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build(),
                        )
                        .setBufferSizeInBytes(maxOf(minBuf, pcm.size))
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build()
                    try {
                        if (track.state == AudioTrack.STATE_INITIALIZED) {
                            track.write(pcm, 0, pcm.size)
                            track.play()
                            Thread.sleep(SOFT_TICK_WAIT_MS)
                        }
                    } finally {
                        runCatching {
                            if (track.state == AudioTrack.STATE_INITIALIZED) {
                                track.stop()
                            }
                        }
                        runCatching { track.release() }
                    }
                }.onFailure { t ->
                    Log.w(TAG, "Soft tick playback failed", t)
                }
            },
            "LAZARUS_UNDO_TICK",
        ).apply { isDaemon = true }.start()
    }

    fun stop() {
        runCatching { tts?.stop() }
        synchronized(audioLock) {
            activeTrack?.let { track ->
                runCatching {
                    if (track.state == AudioTrack.STATE_INITIALIZED) {
                        track.pause()
                        track.flush()
                        track.stop()
                    }
                }
                runCatching { track.release() }
            }
            activeTrack = null
        }
        _status.update { it.copy(isSpeaking = false) }
    }

    fun release() {
        if (released) return
        released = true
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        clipExecutor.shutdownNow()
    }

    private fun pickInstalledOfflineVoice(voices: Set<Voice>, target: Locale): Voice? {
        val offline = voices.filter { voice ->
            !voice.isNetworkConnectionRequired &&
                voice.features.none { feat ->
                    feat.equals(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED, ignoreCase = true) ||
                        feat.contains("notInstalled", ignoreCase = true)
                }
        }
        val exact = offline.filter {
            it.locale.language.equals(target.language, ignoreCase = true) &&
                it.locale.country.equals(target.country, ignoreCase = true)
        }
        if (exact.isNotEmpty()) return exact.maxByOrNull { it.quality }
        val byLang = offline.filter { it.locale.language.equals(target.language, ignoreCase = true) }
        return byLang.maxByOrNull { it.quality }
    }

    private fun langCode(locale: SupportedLocale): String = when (locale) {
        SupportedLocale.EN_IN -> "en"
        SupportedLocale.HI_IN -> "hi"
        SupportedLocale.KN_IN -> "kn"
    }

    private fun hasClipFolder(locale: SupportedLocale): Boolean {
        val list = runCatching { appContext.assets.list("clips/${langCode(locale)}") }.getOrNull()
        return !list.isNullOrEmpty()
    }

    private fun tryPlayBundledClip(phraseId: String, locale: SupportedLocale, displayText: String): Boolean {
        val assetPath = "clips/${langCode(locale)}/$phraseId.wav"
        val wavBytes = runCatching {
            appContext.assets.open(assetPath).use { it.readBytes() }
        }.getOrNull() ?: return false

        val pcm = parseMonoPcm16Wav(wavBytes) ?: return false
        Log.i(TAG, "Playing bundled offline WAV clip $assetPath (${pcm.sampleRate} Hz, ${pcm.pcmBytes.size} B)")
        _status.update {
            it.copy(
                isSpeaking = true,
                lastSpokenText = displayText,
                lastSpokenLocale = locale,
                lastError = null,
            )
        }
        clipExecutor.execute {
            playPcm16(pcm.pcmBytes, pcm.sampleRate, assetPath)
        }
        return true
    }

    private fun playPcm16(pcmBytes: ByteArray, sampleRate: Int, tagPath: String) {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuf, pcmBytes.size))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        synchronized(audioLock) {
            if (released) {
                track.release()
                return
            }
            activeTrack = track
        }
        try {
            track.write(pcmBytes, 0, pcmBytes.size)
            val totalFrames = pcmBytes.size / 2
            track.play()
            val expectedMs = (totalFrames * 1000L / sampleRate) + 400L
            val deadline = System.currentTimeMillis() + expectedMs
            while (!released && System.currentTimeMillis() < deadline) {
                if (track.state != AudioTrack.STATE_INITIALIZED || track.playState != AudioTrack.PLAYSTATE_PLAYING) break
                if (track.playbackHeadPosition >= totalFrames) break
                Thread.sleep(25L)
            }
            Log.i(TAG, "Finished offline WAV clip $tagPath")
        } catch (t: Throwable) {
            Log.e(TAG, "Bundled WAV playback failed for $tagPath", t)
        } finally {
            synchronized(audioLock) {
                if (activeTrack === track) activeTrack = null
            }
            runCatching { track.stop() }
            runCatching { track.release() }
            _status.update { it.copy(isSpeaking = false) }
        }
    }

    private data class WavPcm(val sampleRate: Int, val pcmBytes: ByteArray)

    private fun parseMonoPcm16Wav(bytes: ByteArray): WavPcm? {
        if (bytes.size < 44) return null
        val stream = ByteArrayInputStream(bytes)
        val header = ByteArray(12)
        if (stream.read(header) != 12) return null
        if (String(header, 0, 4) != "RIFF" || String(header, 8, 4) != "WAVE") return null

        var sampleRate = 0
        var channels = 0
        var bitsPerSample = 0
        var data: ByteArray? = null
        val chunkHeader = ByteArray(8)
        while (stream.read(chunkHeader) == 8) {
            val id = String(chunkHeader, 0, 4)
            val size = ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (size < 0 || size > bytes.size) return null
            val payload = ByteArray(size)
            if (stream.read(payload) != size) return null
            if (size % 2 == 1) stream.read()
            when (id) {
                "fmt " -> if (size >= 16) {
                    val bb = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
                    val audioFormat = bb.short.toInt() and 0xFFFF
                    channels = bb.short.toInt() and 0xFFFF
                    sampleRate = bb.int
                    bb.int
                    bb.short
                    bitsPerSample = bb.short.toInt() and 0xFFFF
                    if (audioFormat != 1) return null
                }
                "data" -> data = payload
            }
        }
        if (channels != 1 || bitsPerSample != 16 || sampleRate <= 0 || data == null) return null
        return WavPcm(sampleRate, data)
    }

    private companion object {
        const val TAG = "LAZARUS_TTS"
        const val SOFT_TICK_SAMPLE_RATE = 22_050
        const val SOFT_TICK_DURATION_MS = 55
        const val SOFT_TICK_WAIT_MS = 75L
        const val SOFT_TICK_FREQ_HZ = 660.0
        const val SOFT_TICK_AMPLITUDE = 7_200.0

        val softTickPcmBytes: ByteArray by lazy {
            val sampleCount = (SOFT_TICK_SAMPLE_RATE * SOFT_TICK_DURATION_MS) / 1000
            val buf = ByteBuffer.allocate(sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
            val denom = (sampleCount - 1).coerceAtLeast(1).toDouble()
            for (i in 0 until sampleCount) {
                val env = 0.5 * (1.0 - cos(2.0 * PI * i / denom))
                val wave = sin(2.0 * PI * SOFT_TICK_FREQ_HZ * i / SOFT_TICK_SAMPLE_RATE)
                val sample = (SOFT_TICK_AMPLITUDE * env * wave).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                buf.putShort(sample.toShort())
            }
            buf.array()
        }
    }
}
