package com.example.mileagetracker.domain.fuel

enum class FuelField {
    AMOUNT,
    PRICE,
    QUANTITY
}

data class FuelCalculation(
    val field: FuelField,
    val value: Double
)

/** Tracks user edits for one fuel entry form. Calculated values never count as edits. */
class FuelCalculator {

    private var previousField: FuelField? = null
    private var currentField: FuelField? = null

    internal fun editOrder(): List<FuelField> = listOfNotNull(previousField, currentField)

    internal fun restoreEditOrder(fields: List<FuelField>) {
        currentField = fields.lastOrNull()
        previousField = fields.getOrNull(fields.lastIndex - 1)
    }

    fun onEdit(
        field: FuelField,
        amount: String,
        price: String,
        quantity: String
    ): FuelCalculation? {
        val inputs = mapOf(
            FuelField.AMOUNT to amount,
            FuelField.PRICE to price,
            FuelField.QUANTITY to quantity
        )
        if (currentField != field) {
            previousField = currentField
            currentField = field
        }
        if (previousField == null) {
            previousField = FuelField.entries.firstOrNull { it != field && inputs.getValue(it).isNotBlank() }
        }

        val amountValue = amount.toDoubleOrNull()
        val priceValue = price.toDoubleOrNull()
        val quantityValue = quantity.toDoubleOrNull()
        return when (setOf(previousField, field)) {
            setOf(FuelField.AMOUNT, FuelField.PRICE) ->
                calculateQuantity(amountValue, priceValue)?.let { FuelCalculation(FuelField.QUANTITY, it) }
            setOf(FuelField.AMOUNT, FuelField.QUANTITY) ->
                divide(amountValue, quantityValue)?.let { FuelCalculation(FuelField.PRICE, it) }
            setOf(FuelField.PRICE, FuelField.QUANTITY) ->
                if (priceValue == null || priceValue <= 0 || quantityValue == null || quantityValue <= 0) null
                else FuelCalculation(FuelField.AMOUNT, priceValue * quantityValue)
            else -> null
        }
    }

    fun calculateQuantity(amount: Double?, price: Double?): Double? = divide(amount, price)

    private fun divide(numerator: Double?, denominator: Double?): Double? {
        if (numerator == null || denominator == null || denominator <= 0) return null
        return numerator / denominator
    }
}
