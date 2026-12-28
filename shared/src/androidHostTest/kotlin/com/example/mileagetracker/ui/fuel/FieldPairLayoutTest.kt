package com.example.mileagetracker.ui.fuel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FieldPairLayoutTest {
    @Test
    fun dateCanUseSpareOdometerSpaceOnCompactPhones() {
        // 360 dp screen, 16 dp margins and an 8 dp gap.
        assertEquals(170, fieldPairSplit(320, 170, 145, flexible = true))
        assertEquals(180, fieldPairSplit(360, 170, 145, flexible = true))
        assertNull(fieldPairSplit(320, 190, 155, flexible = true))
    }

    @Test
    fun amountAndPriceStayEqualOrStack() {
        assertEquals(160, fieldPairSplit(320, 140, 155, flexible = false))
        assertNull(fieldPairSplit(320, 140, 170, flexible = false))
    }
}
