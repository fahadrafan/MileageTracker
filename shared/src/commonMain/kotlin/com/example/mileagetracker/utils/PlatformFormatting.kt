package com.example.mileagetracker.utils

internal const val ISO_LOCAL_DATE_PATTERN = "yyyy-MM-dd"
internal const val REFUEL_DATE_PATTERN = "dd-MMM-yy"
internal const val MILLIS_PER_DAY = 86_400_000L

internal expect fun currentTimeMillis(): Long
internal expect fun formatLocalDate(millis: Long, pattern: String = REFUEL_DATE_PATTERN): String
internal expect fun parseLocalDate(text: String, pattern: String = REFUEL_DATE_PATTERN): Long?
internal fun pickerUtcEpochDay(utcMillis: Long): Long = utcMillis.floorDiv(MILLIS_PER_DAY)

internal fun pickerDateToLocalMillis(utcMillis: Long): Long? = localStartOfDay(pickerUtcEpochDay(utcMillis))

// Material represents a calendar day at UTC midnight, regardless of the device zone.
internal expect fun localDateToPickerMillis(localMillis: Long): Long
internal expect fun localStartOfDay(epochDay: Long): Long?
internal expect fun formatDecimal(value: Double, digits: Int, forInput: Boolean = false): String
