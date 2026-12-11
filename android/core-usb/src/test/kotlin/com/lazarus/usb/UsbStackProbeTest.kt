package com.lazarus.usb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class UsbStackProbeTest {
    @Test
    fun buildsValidLocalhostWebSocketRequest() {
        val client = UsbStackProbe.createClient()
        val request = UsbStackProbe.buildWsRequest()
        assertNotNull(client)
        assertEquals("http://127.0.0.1:8765/vsr", request.url.toString())
    }
}
