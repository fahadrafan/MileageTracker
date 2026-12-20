package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.utils.REFUEL_DATE_PATTERN
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.utils.localDateToPickerMillis
import com.example.mileagetracker.utils.parseLocalDate

fun isFutureRefuelDate(dateMillis: Long, nowMillis: Long): Boolean = dateMillis > nowMillis

internal data class RefuelDateInput(val millis: Long?, val text: String, val error: String? = null)

private const val LONG_DATE_PATTERN = "dd-MMM-yyyy"

// Keep the full year when a two-digit year would parse into a different century.
internal fun formatRefuelDateInput(millis: Long): String {
    val short = formatLocalDate(millis)
    val parsed = parseLocalDate(short)
    return if (parsed != null && localDateToPickerMillis(parsed) == localDateToPickerMillis(millis)) {
        short
    } else formatLocalDate(millis, LONG_DATE_PATTERN)
}

internal fun readRefuelDate(
    input: String,
    optional: Boolean = false,
    nowMillis: Long = currentTimeMillis()
): RefuelDateInput {
    val text = input.trim()
    if (text.isEmpty()) {
        return RefuelDateInput(null, "", if (optional) null else "Please enter a valid date")
    }
    val pattern = when {
        text.all(Char::isDigit) -> when (text.length) {
            6 -> "ddMMyy"
            8 -> "ddMMyyyy"
            else -> null
        }
        else -> when (text.substringAfterLast('-').length) {
            2 -> REFUEL_DATE_PATTERN
            4 -> LONG_DATE_PATTERN
            else -> null
        }
    }
    val date = pattern?.let { parseLocalDate(text, it) }
        ?: return RefuelDateInput(null, input, "Invalid date")
    if (isFutureRefuelDate(date, nowMillis)) {
        return RefuelDateInput(null, input, "Future dates are not allowed")
    }
    return RefuelDateInput(date, formatRefuelDateInput(date))
}
