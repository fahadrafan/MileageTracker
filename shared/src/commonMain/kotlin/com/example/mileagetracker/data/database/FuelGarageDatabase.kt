package com.example.mileagetracker.data.database

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import com.example.mileagetracker.data.dao.FuelEntryAttachmentDao
import com.example.mileagetracker.data.dao.FuelEntryDao
import com.example.mileagetracker.data.dao.PendingFileDeletionDao
import com.example.mileagetracker.data.dao.RefuellingGapDao
import com.example.mileagetracker.data.dao.UpiHandoffDao
import com.example.mileagetracker.data.dao.VehicleDao
import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.data.entity.FuelEntryAttachment
import com.example.mileagetracker.data.entity.PendingFileDeletion
import com.example.mileagetracker.data.entity.RefuellingGap
import com.example.mileagetracker.data.entity.UpiHandoffOperation
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.data.preferences.SettingsDao
import com.example.mileagetracker.data.preferences.StoredSettings

@ConstructedBy(FuelGarageDatabaseConstructor::class)
@Database(
    entities = [
        Vehicle::class,
        FuelEntry::class,
        FuelEntryAttachment::class,
        PendingFileDeletion::class,
        RefuellingGap::class,
        UpiHandoffOperation::class,
        StoredSettings::class
    ],
    version = 8,
    exportSchema = true
)
@TypeConverters(
    com.example.mileagetracker.data.database.TypeConverters::class
)
abstract class FuelGarageDatabase : RoomDatabase() {
    abstract fun vehicleDao(): VehicleDao
    abstract fun fuelEntryDao(): FuelEntryDao
    abstract fun fuelEntryAttachmentDao(): FuelEntryAttachmentDao
    abstract fun pendingFileDeletionDao(): PendingFileDeletionDao
    abstract fun refuellingGapDao(): RefuellingGapDao
    abstract fun upiHandoffDao(): UpiHandoffDao
    internal abstract fun settingsDao(): SettingsDao
}

@Suppress("KotlinNoActualForExpect")
expect object FuelGarageDatabaseConstructor : RoomDatabaseConstructor<FuelGarageDatabase> {
    override fun initialize(): FuelGarageDatabase
}
