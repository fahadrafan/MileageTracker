package com.example.mileagetracker.data.database

import com.example.mileagetracker.data.dao.FuelEntryDao
import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.data.repository.RefuellingGapMutationService
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.ui.fuel.FuelEntryViewModel
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.utils.parseLocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

class FuelEntryDoubleTapSaveTest {
    @Test
    fun secondSaveTapIsIgnoredWhileFirstSaveIsInFlight() = runBlocking<Unit> {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val realFuelDao = database.fuelEntryDao()
                val insertStarted = CompletableDeferred<Unit>()
                val releaseInsert = CompletableDeferred<Unit>()
                val slowFuelDao = object : FuelEntryDao by realFuelDao {
                    override suspend fun insert(entry: FuelEntry): Long {
                        insertStarted.complete(Unit)
                        releaseInsert.await()
                        return realFuelDao.insert(entry)
                    }
                }
                val slowMutations = RefuellingGapMutationService(
                    database = database,
                    gapDao = database.refuellingGapDao(),
                    fuelDao = slowFuelDao,
                    vehicleDao = database.vehicleDao()
                )
                val model = FuelEntryViewModel(
                    fuelRepository = container.fuelRepository,
                    vehicleRepository = container.vehicleRepository,
                    gapMutationService = slowMutations,
                    refuellingGapRepository = container.refuellingGapRepository
                )
                val vehicleId = database.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR))
                val date = checkNotNull(parseLocalDate(formatLocalDate(1_700_000_000_000L)))

                withContext(Dispatchers.Main) {
                    model.setDateMillis(date)
                    model.updateOdometer("10000")
                    model.updateAmountPaid("500")
                    model.updateFuelPrice("100")
                    model.updateFullTank(true)
                    model.updateHasRefuellingGap(true)
                    model.saveFuel(vehicleId)
                }

                withTimeout(5_000) { insertStarted.await() }

                // Second tap while the first save is still in flight must be ignored.
                withContext(Dispatchers.Main) {
                    model.saveFuel(vehicleId)
                }

                releaseInsert.complete(Unit)
                withTimeout(5_000) { model.uiState.first { it.saveSuccessful } }

                assertEquals(1, realFuelDao.getEntriesForVehicleChronology(vehicleId).size)
                assertEquals(1, database.refuellingGapDao().getForVehicle(vehicleId).size)
            }
        }
    }
}
