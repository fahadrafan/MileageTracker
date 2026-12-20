package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.utils.formatDistance
import com.example.mileagetracker.utils.localDateToPickerMillis

internal data class GapErrors(
    val date: String? = null,
    val start: String? = null,
    val end: String? = null
) {
    val first: String? get() = date ?: start ?: end
}

internal data class GapDetailsInput(
    val date: RefuelDateInput,
    val start: Double?,
    val end: Double?,
    val errors: GapErrors
)

/** The selected anchors constrain optional details. Details never choose or change the anchors. */
internal class GapBounds(private val left: FuelEntry?, private val right: FuelEntry?) {
    val firstDay = left?.dateMillis?.let(::localDateToPickerMillis)
    val lastDay = right?.dateMillis?.let(::localDateToPickerMillis)

    fun readInput(
        dateText: String,
        startText: String,
        endText: String,
        previous: RefuellingGap?,
        unit: DistanceUnit
    ): GapDetailsInput {
        // Preserve the exact timestamp of an unchanged imported date.
        val original = previous?.dateMillis
        val date = if (original != null && dateText == formatRefuelDateInput(original)) {
            RefuelDateInput(original, dateText)
        } else readRefuelDate(dateText, optional = true)
        val start = startText.toDoubleOrNull()
        val end = endText.toDoubleOrNull()
        val checked = validate(date.millis, start, end, previous, unit)
        val errors = checked.copy(
            date = date.error ?: checked.date,
            start = if (startText.isNotBlank() && start == null) "Invalid reading" else checked.start,
            end = if (endText.isNotBlank() && end == null) "Invalid reading" else checked.end
        )
        return GapDetailsInput(date, start, end, errors)
    }

    // Pass the previous gap only when retaining its placement. A note edit must not
    // force corrections to unrelated data accepted by an earlier version.
    fun validate(
        date: Long?,
        start: Double?,
        end: Double?,
        previous: RefuellingGap? = null,
        unit: DistanceUnit = DistanceUnit.KM,
        now: Long = currentTimeMillis()
    ): GapErrors {
        val dateError = if (date != null && date != previous?.dateMillis) {
            val day = localDateToPickerMillis(date)
            when {
                day > localDateToPickerMillis(now) -> "Future dates are not allowed"
                firstDay != null && day < firstDay || lastDay != null && day > lastDay ->
                    dateRangeMessage()
                else -> null
            }
        } else null

        fun readingError(value: Double?, old: Double?): String? = when {
            value == null -> null
            !value.isFinite() || value < 0 -> "Enter a valid nonnegative odometer reading."
            value == old -> null
            left != null && value < left.odometerKm || right != null && value > right.odometerKm ->
                odometerRangeMessage(unit)
            else -> null
        }
        val orderError = if (start != null && end != null && start > end) {
            "Start odometer cannot exceed end odometer."
        } else null
        return GapErrors(
            dateError,
            readingError(start, previous?.startOdometerKm),
            readingError(end, previous?.endOdometerKm) ?: orderError
        )
    }

    private fun dateRangeMessage(): String {
        val low = left?.dateMillis?.let(::formatRefuelDateInput)
        val high = right?.dateMillis?.let(::formatRefuelDateInput)
        return when {
            low == null -> "Enter a date on or before $high."
            high == null -> "Enter a date on or after $low."
            low == high -> "Enter $low or leave the date blank."
            else -> "Enter a date between $low and $high."
        }
    }

    private fun odometerRangeMessage(unit: DistanceUnit): String {
        val low = left?.let { formatDistance(it.odometerKm, unit) }
        val high = right?.let { formatDistance(it.odometerKm, unit) }
        return when {
            low == null -> "Enter an odometer reading of $high or less."
            high == null -> "Enter an odometer reading of $low or more."
            else -> "Enter an odometer reading between $low and $high."
        }
    }
}
