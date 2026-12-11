package com.lazarus.app

import com.lazarus.app.data.RecordedClipEnroller
import com.lazarus.app.data.VocabRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

class OfflineTtsAndVocabEdgeTest {
    private val assets = listOf(File("src/main/assets"), File("app/src/main/assets"))
        .firstOrNull { File(it, "icu_vocab_v1.json").isFile }
        ?: error("Could not locate app assets from ${File(".").absolutePath}")
    private val languages = listOf("en", "hi", "kn")
    private val ids = (1..8).map { "P0$it" }

    private fun vocab() = VocabRepository.parse(File(assets, "icu_vocab_v1.json").readText(Charsets.UTF_8))

    private fun validateClip(language: String, id: String) {
        val file = File(assets, "clips/$language/$id.wav")
        assertTrue("Missing clip: $file", file.isFile)
        val bytes = file.readBytes()
        fun check(condition: Boolean, message: String) = assertTrue("$file: $message", condition)
        fun u16(offset: Int): Int = (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8)
        fun u32(offset: Int): Long = (0 until 4).fold(0L) { value, i ->
            value or ((bytes[offset + i].toLong() and 0xffL) shl (8 * i))
        }
        fun tag(offset: Int): String = String(bytes, offset, 4, Charsets.US_ASCII)

        check(bytes.size >= 12, "truncated RIFF header")
        check(tag(0) == "RIFF" && tag(8) == "WAVE", "not RIFF/WAVE")
        val riffEnd = 8L + u32(4)
        check(riffEnd == bytes.size.toLong(), "RIFF size does not match file size")
        var offset = 12
        var formatOffset = -1
        var dataOffset = -1
        var dataSize = 0
        while (offset.toLong() < riffEnd) {
            check(offset.toLong() + 8 <= riffEnd, "truncated chunk header")
            val size = u32(offset + 4)
            val end = offset.toLong() + 8 + size
            val paddedEnd = end + (size and 1L)
            check(paddedEnd <= riffEnd, "truncated chunk or padding")
            when (tag(offset)) {
                "fmt " -> {
                    check(formatOffset == -1 && size >= 16, "duplicate or truncated fmt chunk")
                    formatOffset = offset + 8
                }
                "data" -> {
                    check(dataOffset == -1, "duplicate data chunk")
                    dataOffset = offset + 8
                    dataSize = size.toInt()
                }
            }
            offset = paddedEnd.toInt()
        }
        check(formatOffset >= 0 && dataOffset >= 0, "missing fmt or data chunk")
        val format = u16(formatOffset)
        val channels = u16(formatOffset + 2)
        val sampleRate = u32(formatOffset + 4)
        val byteRate = u32(formatOffset + 8)
        val blockAlign = u16(formatOffset + 12)
        val bits = u16(formatOffset + 14)
        check(format == 1, "audio is not PCM")
        check(channels in 1..2, "invalid channel count $channels")
        check(sampleRate in 8000L..48000L, "invalid sample rate $sampleRate")
        check(bits in setOf(8, 16, 24, 32), "invalid bit depth $bits")
        val sampleBytes = bits / 8
        check(blockAlign == channels * sampleBytes, "invalid block alignment")
        check(byteRate == sampleRate * blockAlign, "invalid byte rate")
        check(dataSize > 0 && dataSize % blockAlign == 0, "empty or incomplete PCM frames")
        val duration = dataSize.toDouble() / byteRate
        check(duration in 0.3..10.0, "invalid duration $duration seconds")

        var peak = 0.0
        var sumSquares = 0.0
        val sampleCount = dataSize / sampleBytes
        for (i in 0 until sampleCount) {
            val start = dataOffset + i * sampleBytes
            var raw = 0L
            for (j in 0 until sampleBytes) {
                raw = raw or ((bytes[start + j].toLong() and 0xffL) shl (8 * j))
            }
            val sample = if (bits == 8) raw - 128 else {
                val sign = 1L shl (bits - 1)
                if (raw and sign != 0L) raw - (1L shl bits) else raw
            }.toDouble()
            peak = maxOf(peak, abs(sample))
            sumSquares += sample * sample
        }
        val rms = sqrt(sumSquares / sampleCount)
        check(peak > 0 && rms > 0, "silent PCM payload")
    }

    @Test
    fun allBundledEmergencyClipsAreValidAudiblePcm() {
        for (language in languages) for (id in ids) validateClip(language, id)
    }

    @Test
    fun emergencyPhrasesHaveNativeTextAndMatchingValidClips() {
        val phrases = vocab().emergencyPhrases
        assertEquals("Emergency phrase count", ids.size, phrases.size)
        assertEquals("Emergency IDs must match exactly", ids.toSet(), phrases.map { it.id }.toSet())
        for (phrase in phrases) {
            assertTrue("${phrase.id} missing English", phrase.enIn.isNotBlank())
            assertTrue("${phrase.id} missing Hindi", phrase.hiIn.isNotBlank())
            assertTrue("${phrase.id} missing Kannada", phrase.knIn.isNotBlank())
            assertTrue("${phrase.id} missing Devanagari", phrase.hiIn.any { it in '\u0900'..'\u097f' })
            assertTrue("${phrase.id} missing Kannada script", phrase.knIn.any { it in '\u0c80'..'\u0cff' })
            for (language in languages) validateClip(language, phrase.id)
        }
    }

    @Test
    fun core25IsAUniqueStrictSubsetOfCanonicalCore40() {
        val core40 = vocab().core40Words
        val core25 = RecordedClipEnroller.CORE_25_WORD_IDS
        assertEquals(40, core40.size)
        assertEquals(40, core40.toSet().size)
        for (word in core40) {
            assertTrue("Blank or untrimmed word: '$word'", word.isNotBlank() && word == word.trim())
            assertEquals("Not lowercase: $word", word.lowercase(Locale.ROOT), word)
        }
        assertEquals(25, core25.size)
        assertEquals(25, core25.toSet().size)
        assertTrue("Core-25 must be a strict subset of Core-40", core40.toSet().containsAll(core25) && core25.size < core40.size)
        for (word in listOf("i", "need", "blanket")) {
            assertTrue("$word missing from Core-40", word in core40)
            assertTrue("$word missing from Core-25", word in core25)
        }
    }
}
