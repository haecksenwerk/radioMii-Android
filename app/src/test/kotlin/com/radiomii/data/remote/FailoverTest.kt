package com.radiomii.data.remote

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class FailoverTest {

    private val names = listOf("a.api.radio-browser.info", "b.api.radio-browser.info")
    private var now = 1_000_000L
    private var lookUps = 0

    private fun discovery(found: List<String> = names) =
        ServerDiscovery(lookUp = { lookUps++; found }, clock = { now })

    private val tried = mutableListOf<String>()

    // Answers instead of the network; status returns null to simulate a connection failure.
    private fun request(discovery: ServerDiscovery, status: (attempt: Int) -> Int?): Int {
        val client = OkHttpClient.Builder()
            .addInterceptor(FailoverInterceptor(discovery))
            .addInterceptor { chain ->
                tried += chain.request().url.host
                val code = status(tried.size) ?: throw IOException("unreachable")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message("")
                    .body("".toResponseBody())
                    .build()
            }
            .build()
        return client.newCall(Request.Builder().url("https://placeholder.invalid/json").build())
            .execute().use { it.code }
    }

    @Test
    fun `next server is tried after a connection failure and then preferred`() {
        val discovery = discovery()
        val first = discovery.servers().first()

        assertEquals(200, request(discovery) { if (it == 1) null else 200 })

        assertEquals(first, tried[0])
        assertEquals(tried[1], discovery.servers().first())
        assertEquals(first, discovery.servers().last())
    }

    @Test
    fun `server errors fail over`() {
        assertEquals(200, request(discovery()) { if (it == 1) 503 else 200 })
        assertEquals(2, tried.distinct().size)
    }

    @Test
    fun `client errors are returned without another attempt`() {
        assertEquals(404, request(discovery()) { 404 })
        assertEquals(1, tried.size)
    }

    @Test
    fun `gives up after three servers`() {
        assertThrows(IOException::class.java) { request(discovery()) { null } }
        assertEquals(3, tried.distinct().size)
    }

    @Test
    fun `both fallbacks are used if the lookup finds nothing, and that is not cached`() {
        val discovery = discovery(found = emptyList())

        assertEquals(2, discovery.servers().size)
        discovery.servers()

        assertEquals(2, lookUps)
    }

    @Test
    fun `list is looked up again after an hour`() {
        val discovery = discovery()
        discovery.servers()
        discovery.servers()
        assertEquals(1, lookUps)

        now += 3_600_001L
        discovery.servers()

        assertEquals(2, lookUps)
    }
}
