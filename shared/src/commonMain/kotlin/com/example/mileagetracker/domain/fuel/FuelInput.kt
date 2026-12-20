package com.example.mileagetracker.domain.fuel

/** Editing rules allow incomplete numbers. Save-time validation checks values and ranges. */
internal object FuelInput {
    private val whole = Regex("[0-9]{0,6}")
    private val decimal = Regex("[0-9]*(?:[.][0-9]{0,2})?")

    fun odometer(text: String) = whole.matches(text)
    fun gapReading(text: String) = acceptsDecimal(text, 6)
    fun amount(text: String) = acceptsDecimal(text, 7)
    fun price(text: String) = acceptsDecimal(text, 6)
    fun quantity(text: String) = acceptsDecimal(text, 4)

    private fun acceptsDecimal(text: String, digits: Int) =
        text.substringBefore('.').length <= digits && decimal.matches(text)
}
