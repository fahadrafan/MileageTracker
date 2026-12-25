package com.example.mileagetracker.data.database

import androidx.room.TypeConverter
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.data.preferences.model.Currency

class TypeConverters {

    @TypeConverter
    fun fromVehicleType(type: VehicleType): String {
        return type.name
    }

    @TypeConverter
    fun toVehicleType(value: String): VehicleType {
        return VehicleType.valueOf(value)
    }

    @TypeConverter
    fun fromFuelType(type: FuelType): String {
        return type.name
    }

    @TypeConverter
    fun toFuelType(value: String): FuelType {
        return FuelType.valueOf(value)
    }

    @TypeConverter
    fun fromCurrency(currency: Currency): String = currency.name

    @TypeConverter
    fun toCurrency(value: String): Currency = Currency.entries.firstOrNull { it.name == value }
        ?: Currency.INR
}
