package com.example.mileagetracker.data.database

import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.ui.fuel.FuelEntryMode
import com.example.mileagetracker.ui.fuel.FuelEntryViewModel
import com.example.mileagetracker.ui.fuel.FuelEntryWarningKind
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.utils.parseLocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class FuelEntrySaveWarningTest {
    @Test
    fun cancellingInsertPlacementKeepsBothTheDraftAndOriginalGap() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val model = FuelEntryViewModel(
                    container.fuelRepository, container.vehicleRepository, container.refuellingGapMutationService,
                    container.refuellingGapRepository
                )
                val vehicle = database.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR))
                val fuel = database.fuelEntryDao()
                val first = fuel.insert(FuelEntry(
                    vehicleId = vehicle, dateMillis = 1700000000000L, odometerKm = 1000.0,
                    amountPaid = 1000.0, fuelPrice = 100.0, fuelQuantity = 10.0, fullTank = false
                ))
                val gapId = container.refuellingGapMutationService.add(
                    RefuellingGap(vehicleId = vehicle, leftFuelEntryId = first, startOdometerKm = 1600.0)
                )
                withContext(Dispatchers.Main) {
                    model.updateDateText("10/01/2026")
                    model.updateOdometer("1500")
                    model.updateAmountPaid("1000")
                    model.updateFuelPrice("100")
                    model.saveFuel(vehicle)
                }
                withTimeout(5000) { model.uiState.first { it.gapPlacementReview != null } }
                withContext(Dispatchers.Main) { model.cancelGapPlacement() }
                val state = model.uiState.value
                assertEquals(null, state.gapPlacementReview)
                assertEquals("1500", state.odometer)
                assertEquals(parseLocalDate("10/01/2026", "dd/MM/yyyy"), parseLocalDate(state.refillDateText))
                assertEquals(1, fuel.getEntriesForVehicleChronology(vehicle).size)
                assertEquals(first, database.refuellingGapDao().getById(gapId)?.leftFuelEntryId)
            }
        }
    }

    @Test
    fun attachedGapRemovalRequiresConfirmationAfterValidation() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val model = FuelEntryViewModel(
                    container.fuelRepository, container.vehicleRepository, container.refuellingGapMutationService,
                    container.refuellingGapRepository, mode = FuelEntryMode.EDIT
                )
                val vehicle = database.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR))
                val fuel = database.fuelEntryDao()
                val id = fuel.insert(FuelEntry(
                    vehicleId = vehicle, dateMillis = 1700000000000L, odometerKm = 2000.0,
                    amountPaid = 1000.0, fuelPrice = 100.0, fuelQuantity = 10.0, fullTank = false
                ))
                container.refuellingGapMutationService.add(
                    RefuellingGap(vehicleId = vehicle, rightFuelEntryId = id, associatedFuelEntryId = id)
                )
                withContext(Dispatchers.Main) { model.loadEntry(vehicle, id) }
                withTimeout(5000) { model.uiState.first { it.hasRefuellingGap } }
                withContext(Dispatchers.Main) {
                    model.updateHasRefuellingGap(false)
                    model.updateDateText("")
                    model.onDateFocusLost()
                    assertEquals(null, model.uiState.value.dateError)
                    model.saveFuel(vehicle)
                    assertNotNull(model.uiState.value.dateError)
                    assertEquals(null, model.uiState.value.saveWarning)
                    model.updateDateText("20/01/2026")
                    model.updateOdometer("2100")
                    model.saveFuel(vehicle)
                }
                suspend fun warning() = withTimeout(5000) {
                    assertNotNull(model.uiState.first { it.saveWarning != null }.saveWarning)
                }
                assertEquals(FuelEntryWarningKind.REMOVE_GAP, warning().kind)
                withContext(Dispatchers.Main) { model.dismissSoftWarningDialog() }
                assertEquals("2100", model.uiState.value.odometer)
                assertEquals(2000.0, fuel.getEntryById(id)?.odometerKm)
                assertEquals(1, container.refuellingGapRepository.getForVehicle(vehicle).size)
                withContext(Dispatchers.Main) { model.saveFuel(vehicle) }
                val removal = warning()
                withContext(Dispatchers.Main) { model.confirmSoftWarningSave(vehicle, removal) }
                withTimeout(5000) { model.uiState.first { it.saveSuccessful } }
                assertEquals(2100.0, fuel.getEntryById(id)?.odometerKm)
                assertTrue(container.refuellingGapRepository.getForVehicle(vehicle).isEmpty())
            }
        }
    }

    @Test
    fun gapConflictPreservesTheDraftAndAllowsRetryAtTheBoundary() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val model = FuelEntryViewModel(
                    container.fuelRepository, container.vehicleRepository, container.refuellingGapMutationService,
                    container.refuellingGapRepository, mode = FuelEntryMode.EDIT
                )
                val vehicleId = database.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR))
                val fuel = database.fuelEntryDao()
                val id = fuel.insert(FuelEntry(
                    vehicleId = vehicleId, dateMillis = 1700000000000L, odometerKm = 2000.0,
                    amountPaid = 1000.0, fuelPrice = 100.0, fuelQuantity = 10.0, fullTank = false
                ))
                withContext(Dispatchers.Main) { model.loadEntry(vehicleId, id) }
                withTimeout(5000) { model.uiState.first { it.odometer.toDoubleOrNull() == 2000.0 } }
                // History changed after the editor opened. The transaction must see the new gap.
                container.refuellingGapMutationService.add(
                    RefuellingGap(vehicleId = vehicleId, rightFuelEntryId = id, endOdometerKm = 1950.0)
                )
                withContext(Dispatchers.Main) {
                    model.updateOdometer("1900")
                    model.saveFuel(vehicleId)
                }
                val blocked = withTimeout(5000) { model.uiState.first { it.chronologyError != null || it.saveSuccessful } }
                val message = assertNotNull(blocked.chronologyError)
                assertTrue(message.contains("1950") && message.contains("Fuel History"))
                assertEquals("1900", blocked.odometer)
                assertEquals(2000.0, fuel.getEntryById(id)?.odometerKm)
                withContext(Dispatchers.Main) {
                    model.clearChronologyError()
                    model.updateOdometer("1950")
                    model.saveFuel(vehicleId)
                }
                withTimeout(5000) { model.uiState.first { it.saveSuccessful } }
                assertEquals(1950.0, fuel.getEntryById(id)?.odometerKm)
            }
        }
    }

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
                withTimeout(5_000) { model.uiState.first { it.lastOdometer.toDoubleOrNull() == 10000.0 } }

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

    @Test
    fun pendingFirstFillIsRejectedWhenVehicleCurrencyChangesBeforeSave() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val model = FuelEntryViewModel(
                    container.fuelRepository, container.vehicleRepository, container.refuellingGapMutationService
                )
                val vehicleId = database.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR))
                withContext(Dispatchers.Main) { model.loadVehicleDefaults(vehicleId) }
                withTimeout(5_000) { model.uiState.first { it.currency == com.example.mileagetracker.data.preferences.model.Currency.INR } }

                // Vehicle currency changes on an empty vehicle while the first fill draft is open.
                val current = checkNotNull(container.vehicleRepository.getVehicleById(vehicleId))
                container.vehicleRepository.updateVehicle(
                    current.copy(currency = com.example.mileagetracker.data.preferences.model.Currency.AED)
                )

                withContext(Dispatchers.Main) {
                    model.updateDateText("10/01/2026")
                    model.updateOdometer("1000")
                    model.updateAmountPaid("500")
                    model.updateFuelPrice("100")
                    model.saveFuel(vehicleId)
                }
                val blocked = withTimeout(5_000) { model.uiState.first { it.chronologyError != null || it.saveSuccessful } }
                assertTrue(blocked.chronologyError?.contains("AED") == true)
                assertEquals(com.example.mileagetracker.data.preferences.model.Currency.AED, blocked.currency)
                assertTrue(database.fuelEntryDao().getEntriesForVehicleChronology(vehicleId).isEmpty())
            }
        }
    }

    @Test
    fun retrospectiveInsertionTriggersSoftWarningInsteadOfHardBlock() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val model = FuelEntryViewModel(
                    container.fuelRepository, container.vehicleRepository, container.refuellingGapMutationService,
                    container.refuellingGapRepository
                )
                val vehicleId = database.vehicleDao().insert(Vehicle(name = "Car", type = VehicleType.CAR))
                val fuel = database.fuelEntryDao()
                fuel.insert(FuelEntry(
                    vehicleId = vehicleId, dateMillis = 1700000000000L, odometerKm = 1000.0,
                    amountPaid = 500.0, fuelPrice = 100.0, fuelQuantity = 5.0, fullTank = true
                ))
                fuel.insert(FuelEntry(
                    vehicleId = vehicleId, dateMillis = 1700864000000L, odometerKm = 2000.0,
                    amountPaid = 500.0, fuelPrice = 100.0, fuelQuantity = 5.0, fullTank = true
                ))
                withContext(Dispatchers.Main) { model.loadVehicleDefaults(vehicleId) }
                withTimeout(5_000) { model.uiState.first { it.lastOdometer.isNotBlank() } }
                withContext(Dispatchers.Main) {
                    model.updateDateText(formatLocalDate(1700432000000L))
                    model.updateOdometer("1500")
                    model.onOdometerFocusLost()
                    assertEquals(null, model.uiState.value.odometerError)
                    model.updateAmountPaid("500")
                    model.updateFuelPrice("100")
                    model.saveFuel(vehicleId)
                }
                val warning = withTimeout(5_000) {
                    assertNotNull(model.uiState.first { it.saveWarning != null }.saveWarning)
                }
                assertEquals(FuelEntryWarningKind.RETROSPECTIVE_INSERT, warning.kind)
                withContext(Dispatchers.Main) { model.confirmSoftWarningSave(vehicleId, warning) }
                withTimeout(5_000) { model.uiState.first { it.saveSuccessful } }
                assertEquals(
                    listOf(1000.0, 1500.0, 2000.0),
                    fuel.getEntriesForVehicleChronology(vehicleId).map { it.odometerKm }
                )
            }
        }
    }
}
