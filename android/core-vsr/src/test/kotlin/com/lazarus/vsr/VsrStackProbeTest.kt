package com.lazarus.vsr

import com.lazarus.contracts.VsrEngineMode
import com.lazarus.vsr.db.LazarusDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class VsrStackProbeTest {
    @Test
    fun onnxAndRoomGeneratedClassesArePresentOnClasspath() {
        assertEquals(VsrEngineMode.RULES_SAFE_ARTICULATORY_ONLY, VsrStackProbe.defaultEngineMode())
        // Use initialize = false on host JVM because onnxruntime-android ships Android-only JNI .so files
        assertNotNull(Class.forName("ai.onnxruntime.OrtEnvironment", false, javaClass.classLoader))
        // Verify KSP generated Room's LazarusDatabase_Impl class
        assertNotNull(Class.forName("${LazarusDatabase::class.java.name}_Impl", false, javaClass.classLoader))
    }
}
