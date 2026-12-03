package com.example.mileagetracker.domain.fuel

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FuelCalculatorTest {

    @Test
    fun switchingInputsCalculatesTheThirdFieldFromTheLastTwoEdits() {
        val calculator = FuelCalculator()

        assertNull(calculator.onEdit(FuelField.AMOUNT, "600", "", ""))
        assertEquals(
            FuelCalculation(FuelField.QUANTITY, 12.0),
            calculator.onEdit(FuelField.PRICE, "600", "50", "")
        )
        assertEquals(
            FuelCalculation(FuelField.AMOUNT, 500.0),
            calculator.onEdit(FuelField.QUANTITY, "600", "50", "10")
        )
        assertEquals(
            FuelCalculation(FuelField.PRICE, 70.0),
            calculator.onEdit(FuelField.AMOUNT, "700", "50", "10")
        )
        assertEquals(
            FuelCalculation(FuelField.PRICE, 80.0),
            calculator.onEdit(FuelField.AMOUNT, "800", "70", "10")
        )
    }

    @Test
    fun firstEditUsesTheSameFallbackPriorityWithPrefilledValues() {
        assertEquals(
            FuelCalculation(FuelField.QUANTITY, 15.0),
            FuelCalculator().onEdit(FuelField.AMOUNT, "750", "50", "10")
        )
        assertEquals(
            FuelCalculation(FuelField.QUANTITY, 15.0),
            FuelCalculator().onEdit(FuelField.PRICE, "750", "50", "10")
        )
        assertEquals(
            FuelCalculation(FuelField.PRICE, 75.0),
            FuelCalculator().onEdit(FuelField.QUANTITY, "750", "50", "10")
        )
        assertEquals(
            FuelCalculation(FuelField.PRICE, 75.0),
            FuelCalculator().onEdit(FuelField.AMOUNT, "750", "", "10")
        )
    }

    @Test
    fun nonPositivePriceOrQuantityDoesNotCalculateAmount() {
        assertNull(FuelCalculator().onEdit(FuelField.PRICE, "0", "0", "10"))
        assertNull(FuelCalculator().onEdit(FuelField.PRICE, "-50", "-5", "10"))
        assertNull(FuelCalculator().onEdit(FuelField.QUANTITY, "0", "50", "0"))
        assertNull(FuelCalculator().onEdit(FuelField.QUANTITY, "-500", "50", "-10"))
    }

    @Test
    fun unfinishedInputAndNonPositiveDivisorsDoNotReplaceTheThirdField() {
        val calculator = FuelCalculator()

        assertNull(calculator.onEdit(FuelField.AMOUNT, ".", "50", "10"))
        assertEquals(
            FuelCalculation(FuelField.QUANTITY, 15.0),
            calculator.onEdit(FuelField.AMOUNT, "750", "50", "10")
        )
        assertNull(calculator.onEdit(FuelField.PRICE, "750", "0", "15"))
        assertNull(FuelCalculator().onEdit(FuelField.QUANTITY, "750", "50", "0"))
        assertNull(calculator.calculateQuantity(750.0, -50.0))
        assertNull(calculator.calculateQuantity(null, 50.0))
        assertEquals(15.0, calculator.calculateQuantity(750.0, 50.0))
    }
}
