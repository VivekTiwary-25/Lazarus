package com.lazarus.app

import com.lazarus.app.data.ClipRecordingStore
import com.lazarus.app.data.RecordingSplit
import com.lazarus.contracts.CapturedClip
import com.lazarus.contracts.VsrDimensions
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ClipRecordingStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun savesCountsReloadsAndDeletesRecordedClips() {
        val store = ClipRecordingStore(tempFolder.newFolder("recordings"))
        val cropSize = VsrDimensions.MOUTH_ROI_SIZE * VsrDimensions.MOUTH_ROI_SIZE
        val artDim = VsrDimensions.ARTICULATORY_DIM

        val crops = List(12) { frameIdx ->
            ByteArray(cropSize) { px -> ((frameIdx * 7 + px) and 0xFF).toByte() }
        }
        val arts = List(12) { frameIdx ->
            FloatArray(artDim) { d -> (frameIdx + d * 0.01f) }
        }
        val clip = CapturedClip(
            clipId = "test-clip",
            startMs = 1733920000100L,
            endMs = 1733920000600L,
            mouthCrops96 = crops,
            articulatorySeq = arts,
            peakMotionEnergy = 0.25f,
        )

        val saved = store.saveClip("vivek", RecordingSplit.TRAIN, "water", 1, clip, saveMidPng = false)
        val metaJson = java.io.File(saved.dir, "meta.json").readText()
        assertTrue(metaJson.contains("\"roi_size\": 96"))
        assertTrue(metaJson.contains("\"articulatory_dim\": 128"))
        assertTrue(metaJson.contains("\"eye_to_mouth_scale_ratio\": 0.78"))
        assertEquals(12, saved.meta.frameCount)
        assertEquals(1, store.countTakesByWord("vivek", RecordingSplit.TRAIN)["water"])

        val loaded = store.loadSavedClips("vivek", RecordingSplit.TRAIN)
        assertEquals(1, loaded.size)
        assertEquals("water", loaded[0].meta.wordId)
        assertEquals(12, loaded[0].clip.mouthCrops96.size)
        assertArrayEquals(crops[5], loaded[0].clip.mouthCrops96[5])
        assertArrayEquals(arts[5], loaded[0].clip.articulatorySeq[5], 1e-6f)

        assertTrue(store.deleteLastTake("vivek", RecordingSplit.TRAIN, "water"))
        assertEquals(null, store.countTakesByWord("vivek", RecordingSplit.TRAIN)["water"])
    }
}
