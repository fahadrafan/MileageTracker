package com.example.mileagetracker.domain.fuel

fun isFutureRefuelDate(dateMillis: Long, nowMillis: Long): Boolean = dateMillis > nowMillis
