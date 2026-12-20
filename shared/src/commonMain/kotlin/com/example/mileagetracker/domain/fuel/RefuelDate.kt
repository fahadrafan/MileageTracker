package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.REFUEL_DATE_PATTERN
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.utils.localDateToPickerMillis
import com.example.mileagetracker.utils.parseLocalDate
import com.example.mileagetracker.utils.pickerDateToLocalMillis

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

private val slashDate = Regex("[0-9]{2}/[0-9]{2}/(?:[0-9]{2}|[0-9]{4})")

internal fun acceptsDateDraft(text: String): Boolean {
    if (text.length > 10) return false
    if ('/' !in text) return text.length <= 8 && text.all { it in '0'..'9' }
    return text.indices.all { i ->
        if (i == 2 || i == 5) text[i] == '/' else text[i] in '0'..'9'
    }
}

internal fun readRefuelDate(
    input: String,
    optional: Boolean = false,
    nowMillis: Long = currentTimeMillis()
): RefuelDateInput {
    val raw = input.trim()
    val text = if (slashDate.matches(raw)) raw.replace("/", "") else raw
    if (text.isEmpty()) {
        return RefuelDateInput(null, "", if (optional) null else "Please enter a valid date")
    }
    val pattern = when {
        '/' in text -> null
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

internal data class RefuelPickerStart(val selected: Long?, val displayed: Long, val years: IntRange)

/** All arguments represent calendar days at UTC midnight, as required by Material. */
internal fun refuelPickerStart(
    candidate: Long?,
    today: Long,
    firstDay: Long?,
    lastDay: Long?,
    years: IntRange
): RefuelPickerStart {
    val upper = minOf(lastDay ?: today, today)
    val lower = firstDay ?: Long.MIN_VALUE
    val selected = candidate?.takeIf { it in lower..upper && pickerDateToLocalMillis(it) != null }
    // A legacy range can be empty. Never select a day or throw when that happens.
    val displayed = (candidate ?: today).coerceAtLeast(lower).coerceAtMost(upper)
    val earliest = minOf(firstDay ?: displayed, displayed, candidate ?: displayed)
    val year = pickerDateToLocalMillis(earliest)?.let {
        formatLocalDate(it, ISO_LOCAL_DATE_PATTERN).take(4).toIntOrNull()
    }
    return RefuelPickerStart(selected, displayed, minOf(years.first, year ?: years.first)..years.last)
}
