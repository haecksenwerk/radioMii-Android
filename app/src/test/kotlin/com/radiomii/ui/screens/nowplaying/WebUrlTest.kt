package com.radiomii.ui.screens.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Unit tests for the normalization of station homepage links.
class WebUrlTest {

    @Test
    fun `adds a missing scheme`() {
        assertEquals("https://www.sender.de", toWebUrl(" www.sender.de "))
        assertEquals("https://sender.de:8080/x", toWebUrl("sender.de:8080/x"))
        assertEquals("https://sender.de", toWebUrl("//sender.de"))
    }

    @Test
    fun `keeps web links`() {
        assertEquals("http://sender.de", toWebUrl("http://sender.de"))
        assertEquals("HTTPS://sender.de", toWebUrl("HTTPS://sender.de"))
    }

    @Test
    fun `rejects empty and non-web links`() {
        assertNull(toWebUrl("  "))
        assertNull(toWebUrl("file:///sdcard/x"))
        assertNull(toWebUrl("intent://x"))
    }
}
