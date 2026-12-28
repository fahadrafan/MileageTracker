package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.utils.formatCurrency
import com.example.mileagetracker.utils.formatDecimal
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

class SavedReadingTest {
    @Test
    fun viewUsesCurrencyLocaleWhileEditorsKeepDotDecimals() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val quantity = formatDecimal(4.29, 2, forInput = true)
            assertEquals("4.29", quantity)
            assertEquals("€500,00", formatCurrency(500.0, Currency.EUR))
            assertEquals("3057,00 km", formatSavedReading("3057.00", "km"))
            assertEquals("4,29 L", formatSavedReading(quantity, "L"))
            assertEquals("1,25 Imp gal", formatSavedReading("1.25", "Imp gal"))
            Locale.setDefault(Locale.US)
            assertEquals("3057.00 mi", formatSavedReading("3057.00", "mi"))
        } finally {
            Locale.setDefault(original)
        }
    }
}
