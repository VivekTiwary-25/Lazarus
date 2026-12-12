package com.lazarus.vision

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import com.lazarus.contracts.FrameTelemetry
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class VisionStats(
    val delegate: String = "init",
    val fps: Float = 0f,
    val medianLatencyMs: Long = 0L,
    val p90LatencyMs: Long = 0L,
    val analysisWidth: Int = 0,
    val analysisHeight: Int = 0,
)

/**
 * Single-pass MediaPipe FaceLandmarker LIVE_STREAM engine adapted from CPR-Coach's proven PoseEngine.
 *
 * Produces per-frame:
 * - Upright, un-mirrored 96x96 grayscale mouth ROI (Doc 03 §2)
 * - 128-D Procrustes-normalized articulatory feature vector + scalar lipMotionEnergy (Engine B)
 * - GazeRawFrame (478 iris landmarks + 52 blendshapes + head yaw)
 * - Smoothed 9 neutral face dots + face bounding box for Compose overlay
 */
class FaceLandmarkerEngine(
    context: Context,
    private val onTelemetry: (FrameTelemetry) -> Unit,
    private val onStats: (VisionStats) -> Unit = {},
) {
    private val appContext = context.applicationContext ?: context
    private val lifecycleLock = Any()
    @Volatile private var closed = false
    private var submitting = 0
    private var lastAcceptedMs = 0L
    private var lastTimestampMs = 0L

    private val governor = LoadGovernor()
    @Volatile private var frameGapMs = LoadGovernor.GAPS_MS[0]
    @Volatile private var thermalStatus = -1
    @Volatile private var batteryTempC = Float.NaN
    private var lastEnvMs = 0L
    private var power: PowerManager? = null
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null

    private data class SubmittedFrame(
        val bitmap: Bitmap,
        val width: Int,
        val height: Int,
    )

    private val submitted = ConcurrentHashMap<Long, SubmittedFrame>()
    private val mouthExtractor = MouthRoiExtractor()
    private val articulatoryExtractor = ArticulatoryExtractor()
    private val faceLock = PrimaryFaceLock()
    private val dotFilters = Array(NEUTRAL_DOT_INDICES.size * 2) { OneEuroFilter(minCutoffHz = 2.0, beta = 0.05) }
    private var consecutiveNoFaceFrames = 0
    @Volatile private var lastDetectedFaceCount = 0
    @Volatile private var lastSelectedFaceIdx = -1

    // Stats (guarded by statsLatencies)
    private val statsLatencies = ArrayList<Long>(128)
    private var statsStartMs = 0L
    private var cameraStatsStartMs = 0L
    private var cameraFrames = 0L
    private var analysisWidth = 0
    private var analysisHeight = 0

    // Debug crop dumper (for visual upright/un-mirrored verification)
    private val pendingDebugDumps = AtomicInteger(0)
    @Volatile private var debugDumpDir: File? = null
    @Volatile private var debugDumpPrefix: String = "crop"
    @Volatile private var onDebugDumpSaved: ((File) -> Unit)? = null

    var delegateName: String = "none"
        private set

    private val landmarker: FaceLandmarker? = try {
        createLandmarker(appContext, Delegate.GPU).also { delegateName = "GPU" }
    } catch (e: Exception) {
        Log.w(TAG, "GPU delegate unavailable, falling back to CPU", e)
        try {
            createLandmarker(appContext, Delegate.CPU).also { delegateName = "CPU" }
        } catch (cpuErr: Throwable) {
            Log.e(TAG, "FaceLandmarker unavailable on CPU too", cpuErr)
            null
        }
    } catch (e: LinkageError) {
        Log.e(TAG, "FaceLandmarker native library failed", e)
        null
    }

    init {
        Log.i(TAG, "FaceLandmarkerEngine initialized delegate=$delegateName ready=${landmarker != null}")
        try {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                power = pm
                thermalStatus = pm.currentThermalStatus
                val listener = PowerManager.OnThermalStatusChangedListener { thermalStatus = it }
                pm.addThermalStatusListener(listener)
                thermalListener = listener
            }
        } catch (e: Exception) {
            Log.w(TAG, "Thermal status unavailable", e)
        }
    }

    val isReady: Boolean get() = landmarker != null

    /**
     * Requests saving the next [count] tracked mouth crops (96x96 PNG) + 1 upright full-frame JPEG
     * into [dir] so orientation & mirroring can be verified visually.
     */
    fun requestDebugCropDump(
        dir: File,
        count: Int = 3,
        prefix: String = "mouth",
        onSaved: ((File) -> Unit)? = null,
    ) {
        debugDumpDir = dir
        debugDumpPrefix = prefix
        onDebugDumpSaved = onSaved
        pendingDebugDumps.set(count.coerceIn(1, 10))
    }

    private fun createLandmarker(context: Context, delegate: Delegate): FaceLandmarker {
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setDelegate(delegate)
                    .setModelAssetPath(MODEL_ASSET)
                    .build(),
            )
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumFaces(DEFAULT_NUM_FACES)
            .setMinFaceDetectionConfidence(0.5f)
            .setMinFacePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setOutputFaceBlendshapes(true)
            .setOutputFacialTransformationMatrixes(true)
            .setResultListener { result, _ ->
                if (closed) return@setResultListener
                try {
                    handleResult(result)
                } catch (e: Throwable) {
                    Log.e(TAG, "FaceLandmarker result listener error", e)
                }
            }
            .setErrorListener { e -> Log.e(TAG, "FaceLandmarker async error", e) }
            .build()
        return FaceLandmarker.createFromOptions(context, options)
    }

    /** Takes ownership of [image] and always closes it. */
    fun submit(image: ImageProxy) {
        val now = SystemClock.uptimeMillis()
        if (!closed) {
            synchronized(statsLatencies) {
                if (cameraStatsStartMs == 0L) cameraStatsStartMs = now else cameraFrames++
                analysisWidth = image.width
                analysisHeight = image.height
            }
        }
        val accepted = synchronized(lifecycleLock) {
            if (closed || now - lastAcceptedMs < frameGapMs) false else {
                lastAcceptedMs = now
                submitting++
                true
            }
        }
        if (!accepted) {
            image.close()
            return
        }
        try {
            detect(image)
        } catch (e: Throwable) {
            Log.e(TAG, "Face frame submission failed", e)
        } finally {
            val shouldClose = synchronized(lifecycleLock) {
                submitting--
                closed && submitting == 0
            }
            if (shouldClose) closeInBackground()
        }
    }

    private fun detect(image: ImageProxy) {
        image.use { proxy ->
            val now = SystemClock.uptimeMillis()
            if (now <= lastTimestampMs) return
            lastTimestampMs = now

            val detector = landmarker
            if (detector == null) {
                if (!closed) {
                    onTelemetry(VisionStackProbe.emptyTelemetry(now))
                }
                return
            }

            // Evict stale unreturned frames to prevent Bitmap memory buildup
            val staleKeys = submitted.keys.filter { now - it > STALE_FRAME_MS }
            for (k in staleKeys) {
                submitted.remove(k)
            }

            val rotation = proxy.imageInfo.rotationDegrees
            val raw = proxy.toBitmap()
            // Rotate upright, DO NOT horizontally mirror (canonical coordinates matching Doc 03 §2)
            val upright = if (rotation == 0) {
                raw
            } else {
                val rotMatrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, rotMatrix, false)
                if (rotated !== raw) raw.recycle()
                rotated
            }

            submitted[now] = SubmittedFrame(upright, upright.width, upright.height)
            detector.detectAsync(BitmapImageBuilder(upright).build(), now)
        }
    }

    private fun handleResult(result: FaceLandmarkerResult) {
        val ts = result.timestampMs()
        val frame = submitted.remove(ts) ?: return
        val now = SystemClock.uptimeMillis()
        val latency = (now - ts).coerceAtLeast(0L)
        runCatching { recordStats(now, latency, frame.width, frame.height) }
        runCatching { adaptGovernor(ts, latency) }

        val allFaces = result.faceLandmarks()
        val candidates = ArrayList<PrimaryFaceLock.FaceCandidate>(allFaces.size)
        for (faceIdx in allFaces.indices) {
            val lms = allFaces[faceIdx]
            if (lms.size < 468) continue
            var cMinX = 1f
            var cMinY = 1f
            var cMaxX = 0f
            var cMaxY = 0f
            for (i in 0 until lms.size) {
                val lm = lms[i]
                val x = lm.x()
                val y = lm.y()
                if (x < cMinX) cMinX = x
                if (y < cMinY) cMinY = y
                if (x > cMaxX) cMaxX = x
                if (y > cMaxY) cMaxY = y
            }
            candidates.add(PrimaryFaceLock.FaceCandidate(faceIdx, cMinX, cMinY, cMaxX, cMaxY))
        }

        val selection = faceLock.select(candidates)
        lastDetectedFaceCount = allFaces.size
        lastSelectedFaceIdx = selection?.index ?: -1
        if (selection == null) {
            consecutiveNoFaceFrames++
            if (consecutiveNoFaceFrames > FACE_LOSS_RESET_FRAMES) {
                articulatoryExtractor.reset()
                dotFilters.forEach { it.reset() }
            }
            onTelemetry(VisionStackProbe.emptyTelemetry(ts))
            return
        }
        consecutiveNoFaceFrames = 0
        if (selection.faceSwitched) {
            articulatoryExtractor.reset()
            dotFilters.forEach { it.reset() }
        }

        val selectedIndex = selection.index
        val faceLandmarks = allFaces[selectedIndex]

        val count = faceLandmarks.size
        val xs = FloatArray(count)
        val ys = FloatArray(count)
        var minX = 1f
        var minY = 1f
        var maxX = 0f
        var maxY = 0f
        for (i in 0 until count) {
            val lm = faceLandmarks[i]
            val x = lm.x()
            val y = lm.y()
            xs[i] = x
            ys[i] = y
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
        }

        // Pad face bounding box slightly to look crisp like Lazarus_Hero.jpg
        val padX = (maxX - minX) * 0.08f
        val padY = (maxY - minY) * 0.08f
        val faceBox = floatArrayOf(
            (minX - padX).coerceIn(0f, 1f),
            (minY - padY).coerceIn(0f, 1f),
            (maxX + padX).coerceIn(0f, 1f),
            (maxY + padY).coerceIn(0f, 1f),
        )

        // 9 neutral overlay dots smoothed via 1 Euro filter
        val nineDots = FloatArray(NEUTRAL_DOT_INDICES.size * 2)
        for (i in NEUTRAL_DOT_INDICES.indices) {
            val idx = NEUTRAL_DOT_INDICES[i]
            nineDots[i * 2] = dotFilters[i * 2].filter(ts, xs[idx].toDouble()).toFloat()
            nineDots[i * 2 + 1] = dotFilters[i * 2 + 1].filter(ts, ys[idx].toDouble()).toFloat()
        }

        // Parse 52 ARKit blendshapes for the locked face
        val blendMap = HashMap<String, Float>(64)
        val blendOpt = result.faceBlendshapes()
        if (blendOpt.isPresent) {
            val faceBlends = blendOpt.get().getOrNull(selectedIndex)
            if (faceBlends != null) {
                for (cat in faceBlends) {
                    blendMap[cat.categoryName()] = cat.score()
                }
            }
        }

        // Parse 4x4 facial transformation matrix for the locked face
        val matrixOpt = result.facialTransformationMatrixes()
        val transformMatrix = if (matrixOpt.isPresent) {
            matrixOpt.get().getOrNull(selectedIndex)
        } else {
            null
        }

        val aspect = frame.width.toFloat() / frame.height.toFloat()
        val roiPair = mouthExtractor.extract(frame.bitmap, xs, ys)
        val mouthCrop96 = roiPair?.first
        val geom = roiPair?.second

        val artOut = articulatoryExtractor.extract(ts, xs, ys, aspect, blendMap)
        val gazeRaw = GazeRawExtractor.extract(ts, xs, ys, blendMap, transformMatrix)

        // Optional debug crop dump for visual upright/un-mirrored verification
        if (mouthCrop96 != null && geom != null && pendingDebugDumps.get() > 0) {
            val remaining = pendingDebugDumps.decrementAndGet()
            if (remaining >= 0) {
                saveDebugSamples(frame.bitmap, mouthCrop96, geom, ts, remaining)
            }
        }

        onTelemetry(
            FrameTelemetry(
                timestampMs = ts,
                faceDetected = true,
                lipsTracked = mouthCrop96 != null && artOut != null,
                eyesTracked = gazeRaw != null,
                faceBoxNorm = faceBox,
                nineNeutralDotsNorm = nineDots,
                lipMotionEnergy = artOut?.lipMotionEnergy ?: 0f,
                mouthCrop96Gray = mouthCrop96,
                articulatory128 = artOut?.feature128,
                gazeRawSignal = gazeRaw,
            ),
        )
    }

    private fun saveDebugSamples(
        uprightFrame: Bitmap,
        crop96: ByteArray,
        geom: MouthRoiExtractor.AlignmentGeometry,
        ts: Long,
        remaining: Int,
    ) {
        val dir = debugDumpDir ?: return
        dir.mkdirs()
        val cropFile = File(dir, "${debugDumpPrefix}_${ts}_96x96.png")
        MouthRoiExtractor.saveGray96Png(crop96, cropFile)
        val dumpLine = java.lang.String.format(
            java.util.Locale.US,
            "Saved debug mouth crop %s | frame=%dx%d eyeL=(%.1f,%.1f) eyeR=(%.1f,%.1f) mouth=(%.1f,%.1f) thetaDeg=%.1f scale=%.2f",
            cropFile.name,
            uprightFrame.width,
            uprightFrame.height,
            geom.eyeLeftX,
            geom.eyeLeftY,
            geom.eyeRightX,
            geom.eyeRightY,
            geom.mouthX,
            geom.mouthY,
            Math.toDegrees(geom.eyeAngleRad.toDouble()),
            geom.scale,
        )
        Log.i(TAG, dumpLine)
        // Also save 1 upright un-mirrored full frame JPEG on the first dump so orientation is 100% verifiable
        if (remaining == 0) {
            val fullFile = File(dir, "${debugDumpPrefix}_${ts}_full_upright.jpg")
            runCatching {
                FileOutputStream(fullFile).use { out ->
                    uprightFrame.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
            }
            onDebugDumpSaved?.invoke(cropFile)
        }
    }

    private fun readBatteryTemp() {
        try {
            val intent: Intent? = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val tenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
            batteryTempC = if (tenths == Int.MIN_VALUE) Float.NaN else tenths / 10f
        } catch (_: Exception) {
            batteryTempC = Float.NaN
        }
    }

    private fun adaptGovernor(ts: Long, latency: Long) {
        if (lastEnvMs == 0L || ts - lastEnvMs >= ENV_EVERY_MS) {
            lastEnvMs = ts
            readBatteryTemp()
        }
        val next = synchronized(governor) { governor.update(ts, latency, thermalStatus, batteryTempC) }
        frameGapMs = next
    }

    private fun recordStats(nowMs: Long, latencyMs: Long, width: Int, height: Int) {
        synchronized(statsLatencies) {
            if (statsStartMs == 0L) statsStartMs = nowMs
            statsLatencies.add(latencyMs)
            val span = nowMs - statsStartMs
            if (span < STATS_EVERY_MS) return
            val sorted = statsLatencies.sorted()
            val fps = (statsLatencies.size * 1000.0 / span).toFloat()
            val median = sorted[sorted.size / 2]
            val p90 = sorted[(sorted.size * 9 / 10).coerceAtMost(sorted.lastIndex)]
            val camSpan = nowMs - cameraStatsStartMs
            val camFps = if (camSpan > 0L) cameraFrames * 1000.0 / camSpan else Double.NaN
            val statsLine = java.lang.String.format(
                java.util.Locale.US,
                "face delegate=%s results_per_s=%.1f latency_median_ms=%d latency_p90_ms=%d frame_gap_ms=%d thermal_status=%d battery_temp_c=%.1f camera_fps=%.1f upright_size=%dx%d num_faces=%d faces=%d/%d",
                delegateName, fps, median, p90, frameGapMs, thermalStatus, batteryTempC, camFps, width, height, DEFAULT_NUM_FACES, lastDetectedFaceCount, lastSelectedFaceIdx,
            )
            Log.i(TAG, statsLine)
            onStats(
                VisionStats(
                    delegate = delegateName,
                    fps = fps,
                    medianLatencyMs = median,
                    p90LatencyMs = p90,
                    analysisWidth = width,
                    analysisHeight = height,
                ),
            )
            statsLatencies.clear()
            statsStartMs = nowMs
            cameraStatsStartMs = nowMs
            cameraFrames = 0L
        }
    }

    fun close() {
        val shouldClose = synchronized(lifecycleLock) {
            if (closed) return
            closed = true
            submitting == 0
        }
        if (shouldClose) closeInBackground()
    }

    private fun closeInBackground() {
        Thread({
            submitted.clear()
            runCatching { thermalListener?.let { power?.removeThermalStatusListener(it) } }
            runCatching { landmarker?.close() }
        }, "LAZARUS_FACE_CLOSE").start()
    }

    companion object {
        const val TAG = "LAZARUS_VISION"
        const val MODEL_ASSET = "models/face_landmarker.task"
        const val DEFAULT_NUM_FACES = 4
        private const val FACE_LOSS_RESET_FRAMES = 3
        private const val STALE_FRAME_MS = 2_000L
        private const val ENV_EVERY_MS = 5_000L
        private const val STATS_EVERY_MS = 5_000L

        // 9 neutral non-creepy overlay spots (Doc 01 / Agent A: kept OFF pupils and lip centers)
        val NEUTRAL_DOT_INDICES = intArrayOf(10, 168, 127, 356, 50, 280, 61, 291, 152)
    }
}
