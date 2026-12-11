package com.lazarus.lm

import org.junit.Assert.assertEquals
import org.junit.Test

class LmStackProbeTest {
    @Test
    fun kotlinxSerializationParsesVocabStub() {
        val raw = """{"id":"water","en":"water","extra":1}"""
        val entry = LmStackProbe.parseSampleEntry(raw)
        assertEquals("water", entry.id)
        assertEquals("water", entry.en)
    }
}
