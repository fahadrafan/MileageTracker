package com.example.mileagetracker.data.database

import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.ui.fuel.FuelEntryViewModel
import com.example.mileagetracker.ui.fuel.FuelEntryWarningKind
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.utils.parseLocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class FuelEntrySaveWarningTest {
    @Test
    fun acceptingUnusualValuesStillRequiresConfirmationForARetrospectiveSave() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val model = FuelEntryViewModel(
                    container.fuelRepository, container.vehicleRepository, container.refuellingGapMutationService
                )
                val vehicleId = database.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR))
                val date = checkNotNull(parseLocalDate(formatLocalDate(1_700_000_000_000L)))
                val fuel = database.fuelEntryDao()
                val firstEntry = FuelEntry(
                    vehicleId = vehicleId, dateMillis = date, odometerKm = 10_000.0,
                    amountPaid = 1_000.0, fuelPrice = 100.0, fuelQuantity = 10.0, fullTank = true
                )
                fuel.insert(firstEntry)
                withContext(Dispatchers.Main) { model.loadVehicleDefaults(vehicleId) }
                withTimeout(5_000) { model.uiState.first { it.lastOdometer == "10000" } }

                withContext(Dispatchers.Main) {
                    model.setDateMillis(date)
                    model.updateOdometer("10200")
                    model.updateAmountPaid("5000")
                    model.updateFuelPrice("500")
                    model.saveFuel(vehicleId)
                }
                val unusual = assertNotNull(model.uiState.value.saveWarning)
                assertEquals(FuelEntryWarningKind.UNUSUAL_VALUES, unusual.kind)

                // A newer entry arrived after the form loaded its last odometer reading.
                fuel.insert(firstEntry.copy(odometerKm = 10_400.0))
                withContext(Dispatchers.Main) { model.confirmSoftWarningSave(vehicleId, unusual) }
                val reviewed = withTimeout(5_000) {
                    model.uiState.first { it.saveWarning != null || it.saveSuccessful }
                }
                val earlier = assertNotNull(reviewed.saveWarning)
                assertEquals(FuelEntryWarningKind.RETROSPECTIVE_INSERT, earlier.kind)
                assertEquals(listOf(10_000.0, 10_400.0), fuel.getEntriesForVehicleChronology(vehicleId).map { it.odometerKm })

                withContext(Dispatchers.Main) { model.confirmSoftWarningSave(vehicleId, unusual) }
                assertEquals(earlier, model.uiState.value.saveWarning)
                withContext(Dispatchers.Main) { model.confirmSoftWarningSave(vehicleId, earlier) }
                withTimeout(5_000) { model.uiState.first { it.saveSuccessful } }
                assertEquals(
                    listOf(10_000.0, 10_200.0, 10_400.0),
                    fuel.getEntriesForVehicleChronology(vehicleId).map { it.odometerKm }
                )
            }
        }
    }
}
