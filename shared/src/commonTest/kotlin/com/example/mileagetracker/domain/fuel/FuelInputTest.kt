package com.example.mileagetracker.domain.fuel

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FuelInputTest {
    @Test
    fun invalidEditsAndPastesAreRejectedAsAWhole() {
        for (accepts in listOf(FuelInput::odometer, FuelInput::gapReading, FuelInput::amount,
            FuelInput::price, FuelInput::quantity, ::acceptsDateDraft)) {
            assertTrue(accepts(""))
            assertTrue(accepts("12"))
            for (input in listOf("1*", "+", "12#", "1 2", "1.2.3", "12a", "1\n2", "1/2")) {
                assertFalse(accepts(input), input)
            }
        }
    }

    @Test
    fun decimalFieldsKeepTheirOwnLimits() {
        assertTrue(FuelInput.odometer("123456"))
        assertFalse(FuelInput.odometer("1234567"))
        assertTrue(FuelInput.odometer("1.2"))
        assertFalse(FuelInput.gapReading("1234567.125"))
        for ((accepts, size) in listOf(
            FuelInput::odometer to 6,
            FuelInput::amount to 7, FuelInput::price to 6, FuelInput::quantity to 4, FuelInput::gapReading to 6
        )) {
            val limit = "1".repeat(size)
            assertTrue(accepts("."))
            assertTrue(accepts("$limit."))
            assertTrue(accepts("$limit.1"))
            assertTrue(accepts("$limit.12"))
            assertFalse(accepts("$limit.123"))
            assertFalse(accepts(".123"))
            assertFalse(accepts("100.55555"))
            assertFalse(accepts("${limit}0"))
            assertFalse(accepts("${limit}0.1"))
        }
    }
}
