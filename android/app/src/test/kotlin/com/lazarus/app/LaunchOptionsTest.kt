package com.lazarus.app

import com.lazarus.contracts.LazarusMode
import org.junit.Assert.assertEquals
import org.junit.Test

class LaunchOptionsTest {
    @Test
    fun missingExtrasUseWordModeAndDisableDebugOptions() {
        assertEquals(
            LaunchOptions(LazarusMode.WORD_MODE, false, false, false),
            parse(),
        )
    }

    @Test
    fun supportedModesAreCaseInsensitive() {
        val modes = mapOf(
            "word" to LazarusMode.WORD_MODE,
            "emergency" to LazarusMode.EMERGENCY_MENU,
            "recorder" to LazarusMode.RECORDER_MODE,
        )
        for ((value, expected) in modes) {
            for (input in listOf(value, value.uppercase(), value.replaceFirstChar { it.uppercaseChar() })) {
                assertEquals(input, expected, parse(mode = input).initialMode)
            }
        }
    }

    @Test
    fun emptyAndUnsupportedModesFallBackToWordMode() {
        for (input in listOf("", "unknown", "advanced", "emergency_menu", " word ")) {
            assertEquals(input, LazarusMode.WORD_MODE, parse(mode = input).initialMode)
        }
    }

    @Test
    fun booleanFlagsAreIndependentOfEachOtherAndStartMode() {
        for ((mode, expectedMode) in mapOf(
            "word" to LazarusMode.WORD_MODE,
            "emergency" to LazarusMode.EMERGENCY_MENU,
            "recorder" to LazarusMode.RECORDER_MODE,
        )) {
            for (mask in 0..7) {
                val dumpCrops = mask and 1 != 0
                val skipCalibration = mask and 2 != 0
                val runOnnxBench = mask and 4 != 0
                assertEquals(
                    "$mode flags=$mask",
                    LaunchOptions(expectedMode, dumpCrops, skipCalibration, runOnnxBench),
                    parse(mode, mapOf(
                        "dump_crops" to dumpCrops,
                        "skip_calib" to skipCalibration,
                        "run_onnx_bench" to runOnnxBench,
                    )),
                )
            }
        }
    }

    @Test
    fun omittedFlagsStayDisabledWhenOneFlagIsEnabled() {
        assertEquals(
            LaunchOptions(LazarusMode.WORD_MODE, true, false, false),
            parse(flags = mapOf("dump_crops" to true)),
        )
        assertEquals(
            LaunchOptions(LazarusMode.WORD_MODE, false, true, false),
            parse(flags = mapOf("skip_calib" to true)),
        )
        assertEquals(
            LaunchOptions(LazarusMode.WORD_MODE, false, false, true),
            parse(flags = mapOf("run_onnx_bench" to true)),
        )
        assertEquals(
            LaunchOptions(LazarusMode.WORD_MODE, false, false, false, forceCalibration = true),
            parse(flags = mapOf("force_calib" to true)),
        )
    }

    private fun parse(mode: String? = null, flags: Map<String, Boolean> = emptyMap()): LaunchOptions =
        LaunchOptions.from(
            getString = { key -> if (key == "start_mode") mode else null },
            getBool = { key, default -> flags[key] ?: default },
        )
}
