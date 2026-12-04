package com.radiomii.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.cancellation.CancellationException

class ResultsTest {

    @Test
    fun `returns the value or the failure`() {
        assertEquals(1, runCatchingCancellable { 1 }.getOrNull())
        assertTrue(runCatchingCancellable { error("boom") }.isFailure)
    }

    @Test
    fun `cancellation is rethrown`() {
        assertThrows(CancellationException::class.java) {
            runCatchingCancellable { throw CancellationException("cancelled") }
        }
    }
}
