package com.example.mileagetracker.data.database

import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.domain.repository.VehicleRepository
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
                val saveInFlight = CompletableDeferred<Unit>()
                val releaseSave = CompletableDeferred<Unit>()
                val slowVehicleRepository = object : VehicleRepository by container.vehicleRepository {
                    override suspend fun updateFuelDefaults(
                        vehicleId: Long,
                        amountPaid: Double,
                        fuelPrice: Double
                    ) {
                        saveInFlight.complete(Unit)
                        releaseSave.await()
                        container.vehicleRepository.updateFuelDefaults(
                            vehicleId,
                            amountPaid,
                            fuelPrice
                        )
                    }
                }
                val model = FuelEntryViewModel(
                    fuelRepository = container.fuelRepository,
                    vehicleRepository = slowVehicleRepository,
                    gapMutationService = container.refuellingGapMutationService,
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

                withTimeout(5_000) { saveInFlight.await() }

                // Second tap while the first save is still in flight must be ignored.
                withContext(Dispatchers.Main) {
                    model.saveFuel(vehicleId)
                }

                releaseSave.complete(Unit)
                withTimeout(5_000) { model.uiState.first { it.saveSuccessful } }

                assertEquals(1, realFuelDao.getEntriesForVehicleChronology(vehicleId).size)
                assertEquals(1, database.refuellingGapDao().getForVehicle(vehicleId).size)
            }
        }
    }
}
