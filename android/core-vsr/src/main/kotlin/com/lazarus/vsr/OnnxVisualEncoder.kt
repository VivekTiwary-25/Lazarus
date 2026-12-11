package com.lazarus.vsr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.util.Log
import com.lazarus.contracts.VsrDimensions
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.util.Collections
import kotlin.math.floor
import kotlin.math.sqrt

interface VisualEmbeddingExtractor {
    val isAvailable: Boolean
    val modelLabel: String
    fun encode(mouthCrops96: List<ByteArray>): FloatArray?
    fun close()
}

object OnnxVisualPreprocessor {
    // Legacy fixed mean retained for compatibility; packTensor subtracts the clip mean
    // for venue lighting invariance.
    const val MEAN = 0.421f
    const val STD = 0.165f
    const val INPUT_NAME = "video"
    const val OUTPUT_NAME = "embedding"
    val INPUT_SHAPE = longArrayOf(1L, 1L, 29L, 88L, 88L)

    fun sampleFrameIndices(frameCount: Int, targetFrames: Int = VsrDimensions.VISUAL_FRAMES): IntArray {
        if (frameCount <= 0) return IntArray(0)
        if (frameCount == 1 || targetFrames == 1) return IntArray(targetFrames)
        return IntArray(targetFrames) { i ->
            floor(i.toDouble() * (frameCount - 1) / (targetFrames - 1) + 0.5).toInt().coerceIn(0, frameCount - 1)
        }
    }

    fun packTensor(mouthCrops96: List<ByteArray>): FloatArray {
        val size = VsrDimensions.MOUTH_ROI_SIZE
        val cropSize = VsrDimensions.VISUAL_CROP_SIZE
        require(mouthCrops96.isNotEmpty()) { "At least one mouth crop is required" }
        require(mouthCrops96.all { it.size == size * size }) { "Each mouth crop must be 96x96" }
        val offset = (size - cropSize) / 2
        val sampledFrames = sampleFrameIndices(mouthCrops96.size)
        var pixelSum = 0.0
        for (frame in sampledFrames) {
            val crop = mouthCrops96[frame]
            for (y in offset until offset + cropSize) {
                for (x in offset until offset + cropSize) {
                    pixelSum += crop[y * size + x].toInt() and 0xff
                }
            }
        }
        val clipMean = (pixelSum / (VsrDimensions.VISUAL_FRAMES.toDouble() * cropSize * cropSize * 255.0)).toFloat()
        val tensor = FloatArray(VsrDimensions.VISUAL_FRAMES * cropSize * cropSize)
        var out = 0
        for (frame in sampledFrames) {
            val crop = mouthCrops96[frame]
            for (y in offset until offset + cropSize) {
                for (x in offset until offset + cropSize) {
                    tensor[out++] = ((crop[y * size + x].toInt() and 0xff) / 255f - clipMean) / STD
                }
            }
        }
        return tensor
    }

    fun l2Normalize(vec: FloatArray): FloatArray {
        var sum = 0.0
        for (value in vec) sum += value.toDouble() * value
        if (sum > 0.0) {
            val norm = sqrt(sum)
            for (i in vec.indices) vec[i] = (vec[i] / norm).toFloat()
        }
        return vec
    }
}

class OnnxVisualEncoder(
    context: Context,
    preferredAssetPaths: List<String> = DEFAULT_ASSET_PATHS,
    private val intraOpThreads: Int = 4,
    // Measured on RMX3392 (Dimensity 920) with vsr_encoder_int8.onnx (20 runs):
    // CPU EP median=317.3ms vs XNNPACK EP median=413.2ms (XNNPACK overhead on QLinear/ConvInteger INT8 ops).
    private val useXnnpack: Boolean = false,
) : VisualEmbeddingExtractor {
    companion object {
        val DEFAULT_ASSET_PATHS = listOf("models/vsr_encoder_int8.onnx", "models/vsr_encoder_fp32.onnx")
        private const val TAG = "LAZARUS_ONNX"
    }

    private val lock = Any()
    private var session: OrtSession? = null
    private var environment: OrtEnvironment? = null
    private var activeExecutionProvider: String = "unavailable"
    val executionProvider: String get() = activeExecutionProvider
    override val modelLabel: String
    override val isAvailable: Boolean get() = synchronized(lock) { session != null }

    init {
        val assetPath = preferredAssetPaths.firstOrNull { path ->
            try {
                context.assets.open(path).use { }
                true
            } catch (_: IOException) {
                false
            }
        }
        modelLabel = assetPath ?: "unavailable"
        if (assetPath == null) {
            Log.w(TAG, "No visual encoder model asset available")
        } else {
            try {
                val modelFile = cacheAsset(context, assetPath)
                val env = OrtEnvironment.getEnvironment()
                var provider = "CPU"
                val created = OrtSession.SessionOptions().use { options ->
                    options.setIntraOpNumThreads(intraOpThreads)
                    options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    if (useXnnpack) {
                        try {
                            options.addXnnpack(mapOf("intra_op_num_threads" to intraOpThreads.toString()))
                            provider = "XNNPACK"
                        } catch (e: Throwable) {
                            Log.w(TAG, "Unable to enable XNNPACK; falling back to CPU EP", e)
                        }
                    }
                    env.createSession(modelFile.absolutePath, options)
                }
                environment = env
                session = created
                activeExecutionProvider = provider
                Log.i(TAG, "Visual encoder ready model=$modelLabel ep=$executionProvider threads=$intraOpThreads")
            } catch (e: Exception) {
                Log.w(TAG, "Unable to initialize visual encoder: $assetPath", e)
            }
        }
    }

    private fun cacheAsset(context: Context, assetPath: String): File {
        val directory = File(context.filesDir, "onnx_models")
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create model directory" }
        val file = File(directory, assetPath.substringAfterLast('/'))
        val updateTime = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val assetLength = try {
            context.assets.openFd(assetPath).use { it.length }
        } catch (_: IOException) {
            context.assets.open(assetPath).use { input ->
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                }
                total
            }
        }
        if (!file.isFile || file.lastModified() != updateTime || file.length() != assetLength) {
            val temp = File.createTempFile("encoder-", ".tmp", directory)
            try {
                context.assets.open(assetPath).use { input -> temp.outputStream().use { input.copyTo(it) } }
                check(temp.setLastModified(updateTime)) { "Cannot timestamp model asset" }
                check(temp.renameTo(file)) { "Cannot install model asset" }
            } finally {
                temp.delete()
            }
        }
        return file
    }

    override fun encode(mouthCrops96: List<ByteArray>): FloatArray? = synchronized(lock) {
        val activeSession = session ?: return@synchronized null
        val env = checkNotNull(environment)
        val start = System.nanoTime()
        try {
            val tensorData = OnnxVisualPreprocessor.packTensor(mouthCrops96)
            OnnxTensor.createTensor(env, FloatBuffer.wrap(tensorData), OnnxVisualPreprocessor.INPUT_SHAPE).use { input ->
                activeSession.run(Collections.singletonMap(OnnxVisualPreprocessor.INPUT_NAME, input)).use { result ->
                    val value = result.get(OnnxVisualPreprocessor.OUTPUT_NAME).orElseThrow {
                        IllegalStateException("Missing embedding output")
                    }.value
                    val embedding = when (value) {
                        is Array<*> -> {
                            require(value.size == 1 && value[0] is FloatArray) { "Expected [1, 768] embedding" }
                            value[0] as FloatArray
                        }
                        is FloatBuffer -> FloatArray(value.remaining()).also { value.get(it) }
                        else -> throw IllegalStateException("Unexpected embedding output type")
                    }
                    require(embedding.size == VsrDimensions.VISUAL_EMBEDDING_DIM) { "Expected 768 embedding values" }
                    OnnxVisualPreprocessor.l2Normalize(embedding)
                }
            }
        } finally {
            Log.i(TAG, "Visual encoder elapsed ${(System.nanoTime() - start) / 1_000_000} ms")
        }
    }

    override fun close() = synchronized(lock) {
        val activeSession = session
        session = null
        environment = null
        activeSession?.close()
        Unit
    }
}
