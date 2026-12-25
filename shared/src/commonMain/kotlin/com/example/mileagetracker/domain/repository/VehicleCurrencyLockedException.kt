package com.example.mileagetracker.domain.repository

class VehicleCurrencyLockedException(
    val currencyCode: String
) : IllegalStateException(
    "A vehicle with fuel records cannot change currency from $currencyCode."
)
