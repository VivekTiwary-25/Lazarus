package com.lazarus.app

import android.content.Context
import android.content.Intent
import android.util.Log
import com.lazarus.contracts.LazarusMode
import com.lazarus.vsr.formatBenchSummary
import com.lazarus.vsr.runAssetBenchmark
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LaunchOptions(
    val initialMode: LazarusMode,
    val dumpCrops: Boolean,
    val skipCalibration: Boolean,
    val runOnnxBench: Boolean,
    val forceCalibration: Boolean = false,
) {
    companion object {
        fun fromIntent(intent: Intent?): LaunchOptions = from(
            getString = { key -> intent?.getStringExtra(key) },
            getBool = { key, default -> intent?.getBooleanExtra(key, default) ?: default },
        )

        fun from(
            getString: (String) -> String?,
            getBool: (String, Boolean) -> Boolean,
        ): LaunchOptions = LaunchOptions(
            initialMode = when (getString("start_mode")?.lowercase()) {
                "emergency" -> LazarusMode.EMERGENCY_MENU
                "recorder" -> LazarusMode.RECORDER_MODE
                else -> LazarusMode.WORD_MODE
            },
            dumpCrops = getBool("dump_crops", false),
            skipCalibration = getBool("skip_calib", false),
            runOnnxBench = getBool("run_onnx_bench", false),
            forceCalibration = getBool("force_calib", false),
        )
    }
}

/** Runs model work on IO and delivers the summary in the caller's coroutine context. */
suspend fun launchStartupBenchmark(
    context: Context,
    assetPath: String = "models/vsr_encoder_int8.onnx",
    onResult: (String) -> Unit,
) {
    val summary = withContext(Dispatchers.IO) {
        try {
            // The runner emits the canonical LAZARUS_BENCH logcat line itself.
            val result = runAssetBenchmark(context, assetPath)
            if (result.available) {
                formatBenchSummary(result)
            } else {
                "ONNX benchmark unavailable for $assetPath; no measurements collected."
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val message = "ONNX benchmark failed for $assetPath: ${failure.javaClass.simpleName}: ${failure.message}"
            Log.e("LAZARUS_BENCH", message, failure)
            message
        }
    }
    onResult(summary)
}
