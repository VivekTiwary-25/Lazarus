package com.lazarus.app

import com.lazarus.app.data.ClipRecordingStore
import com.lazarus.app.data.EnrollmentProgress
import com.lazarus.app.data.RecordedClipEnroller
import com.lazarus.app.data.RecordingSplit
import com.lazarus.contracts.CapturedClip
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RecordedClipEnrollerTest {
    @get:Rule val temp = TemporaryFolder()

    private fun clip(start: Long) = CapturedClip(
        "original", start, start + 500,
        List(3) { f -> ByteArray(96 * 96) { (f * 23 + it).toByte() } },
        List(3) { f -> FloatArray(128) { (f - it * 0.125f) } },
        0.375f,
    )

    @Test fun roundTripFilterOrderProgressAndCorruption() = runBlocking {
        val root = temp.newFolder()
        val store = ClipRecordingStore(root)
        val water = clip(100)
        val help = clip(200)
        store.saveClip(" User ", RecordingSplit.TRAIN, "water", 1, water, false)
        store.saveClip(" User ", RecordingSplit.TRAIN, "help", 1, help, false)
        store.saveClip(" User ", RecordingSplit.TRAIN, "music", 1, clip(300), false)
        store.saveClip(" User ", RecordingSplit.TEST, "water", 1, clip(400), false)
        val broken = store.saveClip(" User ", RecordingSplit.TRAIN, "pain", 1, clip(500), false)
        File(broken.dir, "crops96.bin").writeBytes(byteArrayOf(1))
        val progress = mutableListOf<EnrollmentProgress>()
        val found = mutableListOf<String>()
        val summary = RecordedClipEnroller.enrollFromDisk(root, " User ", allowedWordIds = RecordedClipEnroller.CORE_25_WORD_IDS.toSet(), onProgress = progress::add) { word, loaded ->
            found.add(word)
            val expected = if (word == "help") help else water
            assertEquals(expected.startMs, loaded.startMs)
            assertEquals(expected.endMs, loaded.endMs)
            assertEquals(expected.peakMotionEnergy, loaded.peakMotionEnergy, 0f)
            expected.mouthCrops96.indices.forEach { i ->
                assertArrayEquals(expected.mouthCrops96[i], loaded.mouthCrops96[i])
                assertArrayEquals(expected.articulatorySeq[i], loaded.articulatorySeq[i], 0f)
            }
        }
        assertEquals(listOf("help", "water"), found)
        assertEquals(2, summary.enrolledClips)
        assertEquals(1, summary.skippedClips)
        assertEquals(mapOf("help" to 1, "water" to 1), summary.countsByWord)
        assertEquals(listOf(1, 2, 3), progress.map { it.completedClips })
        assertEquals(listOf(3, 3, 3), progress.map { it.totalClips })
        assertEquals(listOf(1, 1, 2), progress.map { it.enrolledWords })
        assertEquals(listOf(0, 1, 1), progress.map { it.skippedClips })
        assertEquals(listOf("help", null, "water"), progress.map { it.currentWordId })
        assertTrue(progress.zipWithNext().all { (a, b) -> a.elapsedMs <= b.elapsedMs })
        assertTrue(summary.elapsedMs >= progress.last().elapsedMs)
        val testWords = mutableListOf<String>()
        RecordedClipEnroller.enrollFromDisk(root, " User ", RecordingSplit.TEST) { word, _ -> testWords.add(word) }
        assertEquals(listOf("water"), testWords)
    }

    @Test fun invalidMetadataLengthsAndNonFiniteValuesAreSkipped() = runBlocking {
        val root = temp.newFolder()
        val store = ClipRecordingStore(root)
        val dirs = (1..8).map { store.saveClip("u", RecordingSplit.TRAIN, "help", it, clip(it.toLong()), false).dir }
        // ClipRecordingStore writes explicit defaults, so overwrite the existing numeric value (no duplicate keys).
        fun replaceMeta(index: Int, key: String, value: Int) {
            val file = File(dirs[index], "meta.json")
            val text = file.readText()
            val updated = text.replace(Regex("\"$key\"\\s*:\\s*-?\\d+"), "\"$key\": $value")
            assertNotEquals(text, updated)
            file.writeText(updated)
        }
        replaceMeta(0, "frame_count", 0)
        replaceMeta(1, "roi_size", 95)
        replaceMeta(2, "articulatory_dim", 127)
        File(dirs[3], "art128.bin").writeBytes(byteArrayOf(0))
        File(dirs[4], "meta.json").writeText("{")
        val art = File(dirs[5], "art128.bin")
        val bytes = art.readBytes()
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putFloat(Float.NaN)
        art.writeBytes(bytes)
        val art2 = File(dirs[6], "art128.bin")
        val bytes2 = art2.readBytes()
        ByteBuffer.wrap(bytes2).order(ByteOrder.LITTLE_ENDIAN).putFloat(Float.POSITIVE_INFINITY)
        art2.writeBytes(bytes2)
        dirs.take(7).forEach { assertNull(RecordedClipEnroller.readClipFromDirectory(it)) }
        val summary = RecordedClipEnroller.enrollFromDisk(root, "u", allowedWordIds = setOf("help")) { _, _ -> }
        assertEquals(7, summary.skippedClips)
        assertEquals(1, summary.enrolledClips)
    }

    @Test fun fallbackWordsMatchCanonicalVocabulary() {
        val ids = RecordedClipEnroller.CORE_25_WORD_IDS
        assertEquals(25, ids.size)
        assertEquals(25, ids.toSet().size)
        assertTrue(ids.all { it.matches(Regex("[a-z]+")) })
        val file = File("src/main/assets/icu_vocab_v1.json")
        val vocab = Json.parseToJsonElement(file.readText()).jsonObject
        val coreWords = vocab.getValue("core_40_words").jsonArray.map { it.jsonPrimitive.content }.toSet()
        assertTrue(ids.filterNot { it in coreWords }.toString(), ids.all { it in coreWords })
    }
}
