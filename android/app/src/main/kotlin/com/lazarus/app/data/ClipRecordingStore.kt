package com.lazarus.app.data

import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.VsrDimensions
import com.lazarus.vision.MouthRoiExtractor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class RecordingSplit(val dirName: String, val label: String, val defaultTargetReps: Int) {
    TRAIN("train", "Train", 5),
    TEST("test", "Test", 2),
    OOV("oov", "OOV", 2),
}

@Serializable
data class ClipMetaJson(
    @SerialName("clip_id") val clipId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("split") val split: String,
    @SerialName("word_id") val wordId: String,
    @SerialName("rep") val rep: Int,
    @SerialName("frame_count") val frameCount: Int,
    @SerialName("roi_size") val roiSize: Int = VsrDimensions.MOUTH_ROI_SIZE,
    @SerialName("articulatory_dim") val articulatoryDim: Int = VsrDimensions.ARTICULATORY_DIM,
    @SerialName("start_ms") val startMs: Long,
    @SerialName("end_ms") val endMs: Long,
    @SerialName("peak_motion_energy") val peakMotionEnergy: Float,
    @SerialName("eye_to_mouth_scale_ratio") val eyeToMouthScaleRatio: Float = MouthRoiExtractor.EYE_TO_MOUTH_SCALE_RATIO,
)

data class SavedClipRecord(
    val dir: File,
    val meta: ClipMetaJson,
)

data class LoadedRecordedClip(
    val meta: ClipMetaJson,
    val clip: CapturedClip,
)

/**
 * Local on-device silent-speech clip storage matching the canonical format shared with
 * `ml-python/eval_suite.py`:
 *   `<root>/<userId>/<split>/<wordId>_rep<NN>_<startMs>/`
 *     - meta.json
 *     - crops96.bin (N * 96 * 96 uint8 row-major grayscale)
 *     - art128.bin  (N * 128 little-endian IEEE-754 float32)
 *     - mid_96x96.png (midpoint visual verification PNG)
 *
 * Recordings stay strictly on-device / local pull only — NEVER committed to git.
 */
class ClipRecordingStore(private val rootDir: File) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun splitDir(userId: String, split: RecordingSplit): File =
        File(File(rootDir, sanitize(userId)), split.dirName)

    fun saveClip(
        userId: String,
        split: RecordingSplit,
        wordId: String,
        rep: Int,
        clip: CapturedClip,
        saveMidPng: Boolean = true,
    ): SavedClipRecord {
        val frameCount = minOf(clip.mouthCrops96.size, clip.articulatorySeq.size)
        require(frameCount > 0) { "Cannot save empty clip" }

        val cleanUser = sanitize(userId)
        val cleanWord = sanitize(wordId)
        val clipId = "${cleanWord}_rep${rep.toString().padStart(2, '0')}_${clip.startMs}"
        val clipDir = File(splitDir(cleanUser, split), clipId)
        clipDir.mkdirs()

        // 1. crops96.bin: N * 96 * 96 uint8
        val cropBytesPerFrame = VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE
        val cropsOut = ByteArray(frameCount * cropBytesPerFrame)
        for (i in 0 until frameCount) {
            val crop = clip.mouthCrops96[i]
            require(crop.size == cropBytesPerFrame) { "Expected $cropBytesPerFrame crop bytes, got ${crop.size}" }
            System.arraycopy(crop, 0, cropsOut, i * cropBytesPerFrame, cropBytesPerFrame)
        }
        File(clipDir, CROPS_FILE).writeBytes(cropsOut)

        // 2. art128.bin: N * 128 little-endian float32
        val artDim = VsrDimensions.ARTICULATORY_DIM
        val artBuf = ByteBuffer.allocate(frameCount * artDim * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frameCount) {
            val feat = clip.articulatorySeq[i]
            require(feat.size == artDim) { "Expected $artDim articulatory floats, got ${feat.size}" }
            for (v in feat) artBuf.putFloat(v)
        }
        File(clipDir, ART_FILE).writeBytes(artBuf.array())

        // 3. mid_96x96.png (optional in pure host-JVM tests where android.graphics.Bitmap is stubbed)
        if (saveMidPng) {
            val midCrop = clip.mouthCrops96[frameCount / 2]
            MouthRoiExtractor.saveGray96Png(midCrop, File(clipDir, MID_PNG_FILE))
        }

        // 4. meta.json
        val meta = ClipMetaJson(
            clipId = clipId,
            userId = cleanUser,
            split = split.dirName,
            wordId = cleanWord,
            rep = rep,
            frameCount = frameCount,
            startMs = clip.startMs,
            endMs = clip.endMs,
            peakMotionEnergy = clip.peakMotionEnergy,
        )
        File(clipDir, META_FILE).writeText(json.encodeToString(meta), Charsets.UTF_8)
        return SavedClipRecord(clipDir, meta)
    }

    fun countTakesByWord(userId: String, split: RecordingSplit): Map<String, Int> {
        val dir = splitDir(userId, split)
        if (!dir.isDirectory) return emptyMap()
        val counts = LinkedHashMap<String, Int>()
        dir.listFiles()?.forEach { child ->
            if (!child.isDirectory) return@forEach
            val metaFile = File(child, META_FILE)
            if (!metaFile.isFile) return@forEach
            val meta = runCatching { json.decodeFromString<ClipMetaJson>(metaFile.readText(Charsets.UTF_8)) }.getOrNull()
                ?: return@forEach
            counts[meta.wordId] = (counts[meta.wordId] ?: 0) + 1
        }
        return counts
    }

    fun deleteLastTake(userId: String, split: RecordingSplit, wordId: String): Boolean {
        val dir = splitDir(userId, split)
        if (!dir.isDirectory) return false
        val cleanWord = sanitize(wordId)
        val matching = dir.listFiles().orEmpty()
            .filter { it.isDirectory && File(it, META_FILE).isFile }
            .mapNotNull { folder ->
                val meta = runCatching {
                    json.decodeFromString<ClipMetaJson>(File(folder, META_FILE).readText(Charsets.UTF_8))
                }.getOrNull()
                if (meta?.wordId == cleanWord) folder to meta else null
            }
            .sortedByDescending { it.second.startMs }
        val latest = matching.firstOrNull()?.first ?: return false
        return latest.deleteRecursively()
    }

    fun loadSavedClips(userId: String, split: RecordingSplit): List<LoadedRecordedClip> {
        val dir = splitDir(userId, split)
        if (!dir.isDirectory) return emptyList()
        val cropBytesPerFrame = VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE
        val artDim = VsrDimensions.ARTICULATORY_DIM

        return dir.listFiles().orEmpty()
            .filter { it.isDirectory }
            .sortedBy { it.name }
            .mapNotNull { folder ->
                val metaFile = File(folder, META_FILE)
                val cropsFile = File(folder, CROPS_FILE)
                val artFile = File(folder, ART_FILE)
                if (!metaFile.isFile || !cropsFile.isFile || !artFile.isFile) return@mapNotNull null

                runCatching {
                    val meta = json.decodeFromString<ClipMetaJson>(metaFile.readText(Charsets.UTF_8))
                    val rawCrops = cropsFile.readBytes()
                    val rawArt = artFile.readBytes()
                    if (rawCrops.size != meta.frameCount * cropBytesPerFrame) return@runCatching null
                    if (rawArt.size != meta.frameCount * artDim * 4) return@runCatching null

                    val crops = ArrayList<ByteArray>(meta.frameCount)
                    for (i in 0 until meta.frameCount) {
                        crops.add(rawCrops.copyOfRange(i * cropBytesPerFrame, (i + 1) * cropBytesPerFrame))
                    }
                    val bb = ByteBuffer.wrap(rawArt).order(ByteOrder.LITTLE_ENDIAN)
                    val arts = ArrayList<FloatArray>(meta.frameCount)
                    for (i in 0 until meta.frameCount) {
                        val arr = FloatArray(artDim)
                        for (j in 0 until artDim) arr[j] = bb.float
                        arts.add(arr)
                    }
                    LoadedRecordedClip(
                        meta = meta,
                        clip = CapturedClip(
                            clipId = meta.clipId,
                            startMs = meta.startMs,
                            endMs = meta.endMs,
                            mouthCrops96 = crops,
                            articulatorySeq = arts,
                            peakMotionEnergy = meta.peakMotionEnergy,
                        ),
                    )
                }.getOrNull()
            }
    }

    private fun sanitize(value: String): String =
        value.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_").ifEmpty { "default" }

    companion object {
        const val META_FILE = "meta.json"
        const val CROPS_FILE = "crops96.bin"
        const val ART_FILE = "art128.bin"
        const val MID_PNG_FILE = "mid_96x96.png"

        val OOV_PROMPTS = listOf(
            "elephant", "computer", "bangalore", "umbrella", "bicycle",
            "guitar", "hospital", "telephone", "chocolate", "mountain",
            "airplane", "penguin", "camera", "keyboard", "notebook",
            "yawn", "smile", "swallow", "blink_only", "neutral_still",
        )
    }
}
