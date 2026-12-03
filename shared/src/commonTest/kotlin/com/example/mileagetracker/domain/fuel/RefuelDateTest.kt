package com.example.mileagetracker.domain.fuel

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RefuelDateTest {

    @Test
    fun onlyTimestampsAfterTheCurrentTimeAreInTheFuture() {
        val nowMillis = 1_800_000_000_000L

        assertFalse(isFutureRefuelDate(nowMillis - 1, nowMillis))
        assertFalse(isFutureRefuelDate(nowMillis, nowMillis))
        assertTrue(isFutureRefuelDate(nowMillis + 1, nowMillis))
    }
}
