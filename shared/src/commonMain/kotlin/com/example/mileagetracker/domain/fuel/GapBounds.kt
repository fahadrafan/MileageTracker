package com.example.mileagetracker.domain.fuel

import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.utils.formatDistance
import com.example.mileagetracker.utils.UnitConverter
import com.example.mileagetracker.utils.formatDecimal
import com.example.mileagetracker.utils.localDateToPickerMillis
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.abs

/** Resolve one-sided markers against today's odometer order without rewriting their placement. */
internal class GapNeighbours(entries: List<FuelEntry>) {
    private val previous = entries.mapIndexed { i, entry -> entry.id to entries.getOrNull(i - 1) }.toMap()
    private val next = entries.mapIndexed { i, entry -> entry.id to entries.getOrNull(i + 1) }.toMap()

    fun resolve(gap: RefuellingGap): RefuellingGap = when {
        gap.leftFuelEntryId == null -> gap.copy(leftFuelEntryId = previous[gap.rightFuelEntryId]?.id)
        gap.rightFuelEntryId == null -> gap.copy(rightFuelEntryId = next[gap.leftFuelEntryId]?.id)
        else -> gap
    }

    /** Only review details newly excluded by a change to the implicit side of a gap. */
    fun newlyExcludes(gap: RefuellingGap, before: GapNeighbours): Boolean {
        val lower = gap.leftFuelEntryId == null
        if (!lower && gap.rightFuelEntryId != null) return false
        fun neighbour(order: GapNeighbours) = if (lower) order.previous[gap.rightFuelEntryId]
            else order.next[gap.leftFuelEntryId]

        val current = neighbour(this) ?: return false
        val old = neighbour(before)
        if (current == old) return false

        fun <T : Comparable<T>> crossed(value: T, limit: T, prior: T?): Boolean =
            if (lower) value < limit && (prior == null || value >= prior)
            else value > limit && (prior == null || value <= prior)

        if (gap.dateMillis != null && crossed(
                localDateToPickerMillis(gap.dateMillis),
                localDateToPickerMillis(current.dateMillis),
                old?.dateMillis?.let(::localDateToPickerMillis)
            )
        ) return true
        return listOfNotNull(gap.startOdometerKm, gap.endOdometerKm).any {
            crossed(it, current.odometerKm, old?.odometerKm)
        }
    }
}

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
        fun parseReading(text: String, previousValue: Double?): Double? {
            if (previousValue != null) {
                val expectedText = formatDecimal(
                    UnitConverter.odometerToDisplay(previousValue, unit),
                    2,
                    forInput = true
                )
                if (text == expectedText) return previousValue
            }
            val displayed = text.toDoubleOrNull() ?: return null
            return UnitConverter.odometerToInternal(displayed, unit)
        }
        val start = parseReading(startText, previous?.startOdometerKm)
        val end = parseReading(endText, previous?.endOdometerKm)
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

/** An in-place edit may tighten either side of one or more existing gaps. */
internal sealed class GapAnchorConflict(val minimum: Boolean) :
    IllegalStateException("This fuel entry conflicts with a recorded refuelling gap.") {
    class Date(val millis: Long, minimum: Boolean) : GapAnchorConflict(minimum)
    class Odometer(val reading: Double, minimum: Boolean) : GapAnchorConflict(minimum)

    fun guidance(unit: DistanceUnit): String {
        val action = when (this) {
            is Date -> "Choose a date on or ${if (minimum) "after" else "before"} ${formatRefuelDateInput(millis)}"
            is Odometer -> {
                // Fuel entries accept up to two decimal places; round the bound outward so the suggested limit is valid.
                val displayedReading = UnitConverter.odometerToDisplay(reading, unit)
                val scaled = displayedReading * 100.0
                val rounded = (if (minimum) ceil(scaled) else floor(scaled)) / 100.0
                val suffix = if (unit == DistanceUnit.MILES) "mi" else "km"
                "Enter an odometer reading of ${formatDecimal(rounded, 2)} $suffix or ${if (minimum) "more" else "less"}"
            }
        }
        return "$message $action, or edit the gap in Fuel History."
    }
}

/** Only values newly crossed by this edit count. Preserve unrelated legacy inconsistencies. */
internal fun checkGapAnchorEdit(original: FuelEntry, edited: FuelEntry, gaps: List<RefuellingGap>) {
    if (gaps.isEmpty()) return
    fun affected(gap: RefuellingGap, minimum: Boolean) = if (minimum) {
        gap.rightFuelEntryId == original.id || gap.associatedFuelEntryId == original.id
    } else {
        gap.leftFuelEntryId == original.id
    }

    if (original.dateMillis != edited.dateMillis) {
        val oldDay = localDateToPickerMillis(original.dateMillis)
        val newDay = localDateToPickerMillis(edited.dateMillis)
        val minimum = newDay < oldDay
        val dates = gaps.filter { affected(it, minimum) }.mapNotNull { it.dateMillis }.filter {
            val day = localDateToPickerMillis(it)
            if (minimum) newDay < day && day <= oldDay else oldDay <= day && day < newDay
        }
        val limit = if (minimum) dates.maxOrNull() else dates.minOrNull()
        if (limit != null) throw GapAnchorConflict.Date(limit, minimum)
    }
    val old = original.odometerKm
    val new = edited.odometerKm
    if (old != new) {
        val minimum = new < old
        val readings = gaps.filter { affected(it, minimum) }
            .flatMap { listOfNotNull(it.startOdometerKm, it.endOdometerKm) }
            .filter { if (minimum) new < it && it <= old else old <= it && it < new }
        val limit = if (minimum) readings.maxOrNull() else readings.minOrNull()
        if (limit != null) throw GapAnchorConflict.Odometer(limit, minimum)
    }
}
