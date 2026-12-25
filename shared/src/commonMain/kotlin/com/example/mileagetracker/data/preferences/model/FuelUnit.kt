package com.example.mileagetracker.data.preferences.model

enum class FuelUnit {
    LITRES,
    /** Legacy value retained so v1/v2 settings can still be decoded. */
    @Deprecated("Use US_GALLONS for new settings")
    GALLONS,
    US_GALLONS,
    IMPERIAL_GALLONS
}
