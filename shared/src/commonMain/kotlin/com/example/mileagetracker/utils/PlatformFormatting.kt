package com.example.mileagetracker.utils

internal const val ISO_LOCAL_DATE_PATTERN = "yyyy-MM-dd"
internal const val REFUEL_DATE_PATTERN = "dd-MMM-yy"

internal expect fun currentTimeMillis(): Long
internal expect fun formatLocalDate(millis: Long, pattern: String = REFUEL_DATE_PATTERN): String
internal expect fun parseLocalDate(text: String, pattern: String = REFUEL_DATE_PATTERN): Long?
internal expect fun pickerDateToLocalMillis(utcMillis: Long): Long
internal expect fun formatDecimal(value: Double, digits: Int, forInput: Boolean = false): String
