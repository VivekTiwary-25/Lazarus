package com.lazarus.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test

class VisionStackProbeTest {
    @Test
    fun emptyTelemetryAndSdkClassesAreLinked() {
        val telemetry = VisionStackProbe.emptyTelemetry(1234L)
        assertEquals(1234L, telemetry.timestampMs)
        assertFalse(telemetry.faceDetected)
        assertEquals(4, telemetry.faceBoxNorm.size)
        assertEquals(18, telemetry.nineNeutralDotsNorm.size)
        // Verify MediaPipe and CameraX classes are present on classpath (initialize = false for host JVM)
        assertNotNull(
            Class.forName(
                "com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker",
                false,
                javaClass.classLoader
            )
        )
        assertNotNull(
            Class.forName("androidx.camera.core.ImageAnalysis", false, javaClass.classLoader)
        )
    }
}
