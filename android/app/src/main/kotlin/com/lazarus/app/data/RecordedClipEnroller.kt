package com.lazarus.app.data

import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.VsrDimensions
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class EnrollmentProgress(
    val completedClips: Int,
    val totalClips: Int,
    val enrolledWords: Int,
    val skippedClips: Int,
    val currentWordId: String?,
    val elapsedMs: Long,
)

data class EnrollmentSummary(
    val enrolledClips: Int,
    val skippedClips: Int,
    val countsByWord: Map<String, Int>,
    val elapsedMs: Long,
)

object RecordedClipEnroller {
    val CORE_25_WORD_IDS: List<String> = listOf(
        "i", "need", "want", "please", "yes", "no", "help", "pain", "water", "nurse",
        "doctor", "family", "medicine", "blanket", "cold", "hot", "breath", "cough",
        "dizzy", "tired", "toilet", "pillow", "more", "stop", "thank",
    )

    private val json = Json { ignoreUnknownKeys = true }
    private const val CROP_BYTES = 96 * 96
    private const val ART_BYTES = 128 * 4

    private fun readMeta(dir: File): ClipMetaJson? = try {
        json.decodeFromString<ClipMetaJson>(File(dir, ClipRecordingStore.META_FILE).readText(Charsets.UTF_8))
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: SecurityException) {
        null
    }

    fun readClipFromDirectory(clipDir: File): Pair<String, CapturedClip>? {
        val meta = readMeta(clipDir) ?: return null
        if (meta.frameCount <= 0 || meta.roiSize != VsrDimensions.MOUTH_ROI_SIZE ||
            meta.articulatoryDim != VsrDimensions.ARTICULATORY_DIM || !meta.peakMotionEnergy.isFinite()
        ) return null
        val cropsFile = File(clipDir, ClipRecordingStore.CROPS_FILE)
        val artFile = File(clipDir, ClipRecordingStore.ART_FILE)
        return try {
            if (!cropsFile.isFile || !artFile.isFile ||
                cropsFile.length() != meta.frameCount.toLong() * CROP_BYTES ||
                artFile.length() != meta.frameCount.toLong() * ART_BYTES
            ) return null
            val crops = ArrayList<ByteArray>()
            val arts = ArrayList<FloatArray>()
            DataInputStream(cropsFile.inputStream().buffered()).use { cropInput ->
                DataInputStream(artFile.inputStream().buffered()).use { artInput ->
                    val artBytes = ByteArray(ART_BYTES)
                    repeat(meta.frameCount) {
                        val crop = ByteArray(CROP_BYTES)
                        cropInput.readFully(crop)
                        artInput.readFully(artBytes)
                        val buffer = ByteBuffer.wrap(artBytes).order(ByteOrder.LITTLE_ENDIAN)
                        val art = FloatArray(VsrDimensions.ARTICULATORY_DIM) { buffer.float }
                        if (art.any { !it.isFinite() }) return null
                        crops.add(crop)
                        arts.add(art)
                    }
                    if (cropInput.read() != -1 || artInput.read() != -1) return null
                }
            }
            meta.wordId to CapturedClip(meta.clipId, meta.startMs, meta.endMs, crops, arts, meta.peakMotionEnergy)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    fun listClipDirectories(
        recordingsRoot: File,
        userId: String,
        split: RecordingSplit = RecordingSplit.TRAIN,
        allowedWordIds: Set<String>? = null,
    ): List<File> = ClipRecordingStore(recordingsRoot).splitDir(userId, split).listFiles().orEmpty()
        .asSequence()
        .filter { it.isDirectory }
        // Include unreadable metadata so enrollment can report corrupt clips as skipped.
        .filter { allowedWordIds == null || readMeta(it)?.wordId?.let(allowedWordIds::contains) != false }
        .sortedBy { it.name }
        .toList()

    suspend fun enrollFromDisk(
        recordingsRoot: File,
        userId: String,
        split: RecordingSplit = RecordingSplit.TRAIN,
        allowedWordIds: Set<String>? = null,
        onProgress: (EnrollmentProgress) -> Unit = {},
        enrollClip: suspend (wordId: String, clip: CapturedClip) -> Unit,
    ): EnrollmentSummary {
        val start = System.nanoTime()
        fun elapsedMs() = (System.nanoTime() - start) / 1_000_000
        val directories = listClipDirectories(recordingsRoot, userId, split, allowedWordIds)
        val counts = linkedMapOf<String, Int>()
        var skipped = 0
        var enrolled = 0
        directories.forEachIndexed { index, dir ->
            val loaded = readClipFromDirectory(dir)
            if (loaded == null) {
                skipped++
            } else {
                enrollClip(loaded.first, loaded.second)
                enrolled++
                counts[loaded.first] = (counts[loaded.first] ?: 0) + 1
            }
            onProgress(EnrollmentProgress(index + 1, directories.size, counts.size, skipped, loaded?.first, elapsedMs()))
        }
        return EnrollmentSummary(enrolled, skipped, counts.toMap(), elapsedMs())
    }
}
