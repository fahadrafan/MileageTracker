package com.example.mileagetracker.utils

import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

internal actual fun currentTimeMillis(): Long = System.currentTimeMillis()

internal actual fun formatLocalDate(millis: Long, pattern: String): String =
    if (pattern == ISO_LOCAL_DATE_PATTERN) {
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    } else {
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
    }

internal actual fun parseLocalDate(text: String, pattern: String): Long? =
    runCatching {
        SimpleDateFormat(pattern, Locale.getDefault()).apply { isLenient = false }.parse(text)?.time
    }.getOrNull()

internal actual fun localStartOfDay(epochDay: Long): Long? {
    val day = LocalDate.ofEpochDay(epochDay)
    val start = day.atStartOfDay(ZoneId.systemDefault())
    return start.takeIf { it.toLocalDate() == day }?.toInstant()?.toEpochMilli()
}

internal actual fun formatDecimal(value: Double, digits: Int, forInput: Boolean): String =
    String.format(if (forInput) Locale.ROOT else Locale.getDefault(), "%.${digits}f", value)
