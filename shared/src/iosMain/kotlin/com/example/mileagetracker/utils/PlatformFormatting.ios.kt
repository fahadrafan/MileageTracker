package com.example.mileagetracker.utils

import platform.Foundation.*

internal actual fun currentTimeMillis(): Long = NSDate().epochMillis

internal actual fun formatLocalDate(millis: Long, pattern: String): String =
    formatter(pattern).stringFromDate(NSDate.dateWithTimeIntervalSince1970(millis / 1000.0))

internal actual fun parseLocalDate(text: String, pattern: String): Long? =
    formatter(pattern).dateFromString(text)?.epochMillis

internal actual fun pickerDateToLocalMillis(utcMillis: Long): Long {
    val day = formatter(ISO_LOCAL_DATE_PATTERN).apply {
        timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
    }.stringFromDate(NSDate.dateWithTimeIntervalSince1970(utcMillis / 1000.0))
    return checkNotNull(parseLocalDate(day, ISO_LOCAL_DATE_PATTERN))
}

internal actual fun formatDecimal(value: Double, digits: Int, forInput: Boolean): String {
    val number = NSNumber(double = value)
    return NSNumberFormatter().apply {
        if (forInput) locale = NSLocale(localeIdentifier = "en_US_POSIX")
        numberStyle = NSNumberFormatterDecimalStyle
        usesGroupingSeparator = false
        minimumFractionDigits = digits.toULong()
        maximumFractionDigits = digits.toULong()
        roundingMode = NSNumberFormatterRoundHalfUp
    }.stringFromNumber(number) ?: value.toString()
}

private fun formatter(pattern: String) = NSDateFormatter().apply {
    if (pattern == ISO_LOCAL_DATE_PATTERN) locale = NSLocale(localeIdentifier = "en_US_POSIX")
    dateFormat = pattern
    lenient = false
    twoDigitStartDate = NSCalendar.currentCalendar.dateByAddingUnit(
        NSCalendarUnitYear, value = -80, toDate = NSDate(), options = 0u
    )
}

private val NSDate.epochMillis: Long get() = (timeIntervalSince1970 * 1000).toLong()
