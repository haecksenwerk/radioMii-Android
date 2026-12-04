package com.radiomii.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class EnumValuesTest {

    @Test
    fun `known name is parsed`() {
        assertEquals(ThemeMode.DARK, enumOrDefault("DARK", ThemeMode.SYSTEM))
    }

    @Test
    fun `unknown or missing name returns the default`() {
        assertEquals(ThemeMode.SYSTEM, enumOrDefault("SEPIA", ThemeMode.SYSTEM))
        assertEquals(ThemeMode.SYSTEM, enumOrDefault(null, ThemeMode.SYSTEM))
    }

    @Test
    fun `unknown news interval falls back to hourly`() {
        assertEquals(NewsInterval.HOURLY, ScheduledNews(interval = "DAILY").intervalEnum)
    }
}
