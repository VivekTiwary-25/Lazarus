package com.lazarus.usb

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Compile & linkage probe for OkHttp WebSocket over `adb reverse tcp:8765 tcp:8765`.
 */
object UsbStackProbe {
    const val DEFAULT_WS_URL = "ws://127.0.0.1:8765/vsr"

    fun createClient(): OkHttpClient = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    fun buildWsRequest(url: String = DEFAULT_WS_URL): Request = Request.Builder()
        .url(url)
        .build()
}
