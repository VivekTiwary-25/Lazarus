package com.lazarus.vsr

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.lazarus.contracts.VsrEngineMode

/**
 * Compile & linkage probe for ONNX Runtime Android and Room (KSP).
 */
object VsrStackProbe {
    const val DEFAULT_VSR_MODEL_ASSET = "models/vsr_encoder_int8.onnx"

    fun createOnnxSessionOptions(intraOpThreads: Int = 2): OrtSession.SessionOptions {
        return OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(intraOpThreads)
        }
    }

    fun getOnnxEnvironment(): OrtEnvironment = OrtEnvironment.getEnvironment()

    fun defaultEngineMode(): VsrEngineMode = VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY
}
