package com.lazarus.app.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import java.util.concurrent.Executors

/**
 * Live front-camera CameraX view adapted directly from CPR-Coach's proven PoseCameraView.kt.
 * Delivers 640x480 RGBA_8888 ImageProxy frames to [onImage], which takes ownership and must close them.
 */
@Composable
@OptIn(ExperimentalCamera2Interop::class)
fun FrontCameraView(
    onImage: (ImageProxy) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val currentOnImage = rememberUpdatedState(onImage)

    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "LAZARUS_CAM_ANALYSIS").apply { isDaemon = true }
        }
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var disposed = false
        var provider: ProcessCameraProvider? = null
        var cameraInfo: CameraInfo? = null
        var analysis: ImageAnalysis? = null
        var cameraObserver: Observer<CameraState>? = null
        var useCases: Array<UseCase> = emptyArray()
        var bindingGeneration = 0

        fun releaseUseCases() {
            bindingGeneration++
            cameraObserver?.let { cameraInfo?.cameraState?.removeObserver(it) }
            cameraObserver = null
            cameraInfo = null
            analysis?.clearAnalyzer()
            analysis = null
            val old = useCases
            useCases = emptyArray()
            if (old.isNotEmpty()) {
                runCatching { provider?.unbind(*old) }
                    .onFailure { Log.w(TAG, "Failed unbinding camera use cases", it) }
            }
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Camera permission not granted")
        } else {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (disposed) return@addListener
                try {
                    val resolved = future.get()
                    provider = resolved
                    val selector = CameraSelector.DEFAULT_FRONT_CAMERA

                    val preferredFps = runCatching {
                        val ranges = Camera2CameraInfo.from(resolved.getCameraInfo(selector))
                            .getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                        val usable = ranges.orEmpty().filter { it.upper in 24..30 }
                        usable.filter { it.lower >= 24 }.minByOrNull { it.lower }
                            ?: usable.maxByOrNull { it.lower }
                    }.getOrNull()

                    val previewSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                        )
                        .build()

                    val analysisSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                        )
                        .build()

                    fun bindCamera(targetFps: Range<Int>?) {
                        if (disposed) return
                        try {
                            releaseUseCases()
                            val generation = bindingGeneration
                            val previewBuilder = Preview.Builder().setResolutionSelector(previewSelector)
                            val analysisBuilder = ImageAnalysis.Builder()
                                .setResolutionSelector(analysisSelector)
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)

                            if (targetFps != null) {
                                previewBuilder.setTargetFrameRate(targetFps)
                                Camera2Interop.Extender(analysisBuilder).setCaptureRequestOption(
                                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                    targetFps,
                                )
                                Log.i(TAG, "Binding front camera at FPS range $targetFps")
                            }

                            val preview = previewBuilder.build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val imageAnalysis = analysisBuilder.build()
                            previewView.display?.let { imageAnalysis.targetRotation = it.rotation }
                            analysis = imageAnalysis
                            useCases = arrayOf(preview, imageAnalysis)

                            imageAnalysis.setAnalyzer(executor) { image -> currentOnImage.value(image) }

                            val camera = resolved.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
                            cameraInfo = camera.cameraInfo
                            var fallbackQueued = false
                            val observer = Observer<CameraState> { state ->
                                if (disposed || generation != bindingGeneration) return@Observer
                                state.error?.let { err ->
                                    Log.e(TAG, "Front camera error code=${err.code}", err.cause)
                                    if (targetFps != null && !fallbackQueued) {
                                        fallbackQueued = true
                                        mainExecutor.execute {
                                            if (!disposed && generation == bindingGeneration) bindCamera(null)
                                        }
                                    }
                                }
                            }
                            cameraObserver = observer
                            camera.cameraInfo.cameraState.observe(lifecycleOwner, observer)
                        } catch (e: Exception) {
                            if (targetFps != null && !disposed) {
                                Log.w(TAG, "Target FPS bind failed; retrying defaults", e)
                                bindCamera(null)
                            } else {
                                Log.e(TAG, "Front camera bind failed", e)
                                releaseUseCases()
                            }
                        }
                    }

                    bindCamera(preferredFps)
                } catch (e: Exception) {
                    Log.e(TAG, "Could not resolve ProcessCameraProvider", e)
                    releaseUseCases()
                }
            }, mainExecutor)
        }

        val displays = context.getSystemService(DisplayManager::class.java)
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val display = previewView.display ?: return
                if (display.displayId != displayId) return
                runCatching { analysis?.targetRotation = display.rotation }
            }
        }
        displays?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))

        onDispose {
            disposed = true
            displays?.unregisterDisplayListener(displayListener)
            runCatching { releaseUseCases() }
            executor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

private const val TAG = "LAZARUS_CAM"
