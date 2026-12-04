package com.radiomii.data.remote

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadTextLimitedTest {

    // Never ends, like a radio stream.
    private val endless = object : Source {
        override fun read(sink: Buffer, byteCount: Long): Long {
            sink.write(ByteArray(8192) { 'a'.code.toByte() })
            return 8192
        }
        override fun timeout() = Timeout.NONE
        override fun close() = Unit
    }

    private fun response(contentType: String) = Response.Builder()
        .request(Request.Builder().url("https://example.com").build())
        .protocol(Protocol.HTTP_1_1)
        .code(200)
        .message("OK")
        .body(endless.buffer().asResponseBody(contentType.toMediaType()))
        .build()

    @Test
    fun `endless text is cut off at the limit`() {
        assertEquals(MAX_TEXT_BYTES.toInt(), response("text/html").readTextLimited()?.length)
    }

    @Test
    fun `audio is not read`() {
        assertNull(response("audio/mpeg").readTextLimited())
    }
}
