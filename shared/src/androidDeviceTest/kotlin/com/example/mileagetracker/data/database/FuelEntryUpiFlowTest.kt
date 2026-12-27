package com.example.mileagetracker.data.database

import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiAppLaunchRequest
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import com.example.mileagetracker.domain.payment.UpiLaunchResult
import com.example.mileagetracker.ui.fuel.FuelEntryViewModel
import com.example.mileagetracker.ui.fuel.FuelEntryWarningKind
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.utils.parseLocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class FuelEntryUpiFlowTest {
    private val gpay = UpiApp("com.google.android.apps.nbu.paisa.user", "GPay")
    private val phonePe = UpiApp("com.phonepe.app", "PhonePe")

    @Test
    fun singleInstalledAppPersistsEntryBeforeLaunchingAndRecordsAttemptedStatus() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val vehicleId = database.vehicleDao().insert(
                    Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR)
                )
                val date = checkNotNull(parseLocalDate(formatLocalDate(1_700_000_000_000L)))
                val launchedRequests = mutableListOf<UpiAppLaunchRequest>()
                var persistedCountDuringLaunch = -1
                val launcher = object : PaymentAppLauncher {
                    override fun getAvailableApps(): List<UpiApp> = listOf(gpay)
                    override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult {
                        persistedCountDuringLaunch = runBlocking {
                            database.fuelEntryDao().getEntriesForVehicleChronology(vehicleId).size
                        }
                        launchedRequests += request
                        return UpiLaunchResult.Launched
                    }
                }
                val model = FuelEntryViewModel(
                    fuelRepository = container.fuelRepository,
                    vehicleRepository = container.vehicleRepository,
                    gapMutationService = container.refuellingGapMutationService,
                    refuellingGapRepository = container.refuellingGapRepository,
                    upiHandoffDao = container.upiHandoffDao,
                    activeUpiOperationIds = container.activeUpiOperationIds
                ).apply { upiAppLaunchEnabled = true }

                withContext(Dispatchers.Main) { model.loadVehicleDefaults(vehicleId) }
                withTimeout(5_000) { model.uiState.first { it.currency == Currency.INR } }

                withContext(Dispatchers.Main) {
                    model.setDateMillis(date)
                    model.updateOdometer("1000")
                    model.updateAmountPaid("500")
                    model.updateFuelPrice("100")
                    model.requestSaveAndPayUsingUpi(vehicleId, hasLauncher = true)
                }
                withTimeout(5_000) { model.uiState.first { it.showUpiConfirmation } }
                withContext(Dispatchers.Main) {
                    model.confirmSaveAndPayUsingUpi(vehicleId, launcher)
                    // Duplicate confirm must be ignored.
                    model.confirmSaveAndPayUsingUpi(vehicleId, launcher)
                }

                val outcomeState = withTimeout(5_000) {
                    model.uiState.first { it.upiHandoffOutcome != null }
                }
                assertEquals(1, persistedCountDuringLaunch)
                assertEquals(1, launchedRequests.size)
                assertEquals(gpay.packageName, launchedRequests.first().packageName)
                assertFalse(outcomeState.saveSuccessful)
                val outcome = assertNotNull(outcomeState.upiHandoffOutcome)
                assertEquals(UpiHandoffStatus.LAUNCH_ATTEMPTED, outcome.status)
                assertEquals(launchedRequests.first().operationId, outcome.operationId)
                assertEquals(
                    UpiHandoffStatus.LAUNCH_ATTEMPTED.name,
                    container.upiHandoffDao.getById(outcome.operationId)?.status
                )

                withContext(Dispatchers.Main) { model.acknowledgeUpiOutcome() }
                withTimeout(5_000) { model.uiState.first { it.saveSuccessful } }
                withTimeout(5_000) {
                    assertEquals(
                        UpiHandoffStatus.ACKNOWLEDGED.name,
                        container.upiHandoffDao.getById(outcome.operationId)?.status
                    )
                }
                assertEquals(1, database.fuelEntryDao().getEntriesForVehicleChronology(vehicleId).size)
            }
        }
    }

    @Test
    fun multipleAppsShowPickerAndKeepEntryWhenSkippedOrSelected() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val vehicleId = database.vehicleDao().insert(
                    Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR)
                )
                val date = checkNotNull(parseLocalDate(formatLocalDate(1_700_000_000_000L)))
                val launched = mutableListOf<UpiAppLaunchRequest>()
                val launcher = object : PaymentAppLauncher {
                    override fun getAvailableApps(): List<UpiApp> = listOf(gpay, phonePe)
                    override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult {
                        launched += request
                        return UpiLaunchResult.Launched
                    }
                }
                val model = FuelEntryViewModel(
                    fuelRepository = container.fuelRepository,
                    vehicleRepository = container.vehicleRepository,
                    gapMutationService = container.refuellingGapMutationService,
                    refuellingGapRepository = container.refuellingGapRepository,
                    upiHandoffDao = container.upiHandoffDao,
                    activeUpiOperationIds = container.activeUpiOperationIds
                ).apply { upiAppLaunchEnabled = true }

                withContext(Dispatchers.Main) { model.loadVehicleDefaults(vehicleId) }
                withTimeout(5_000) { model.uiState.first { it.currency == Currency.INR } }
                withContext(Dispatchers.Main) {
                    model.setDateMillis(date)
                    model.updateOdometer("1000")
                    model.updateAmountPaid("500")
                    model.updateFuelPrice("100")
                    model.requestSaveAndPayUsingUpi(vehicleId, hasLauncher = true)
                }
                withTimeout(5_000) { model.uiState.first { it.showUpiConfirmation } }
                withContext(Dispatchers.Main) {
                    model.confirmSaveAndPayUsingUpi(vehicleId, launcher)
                }

                val pickerState = withTimeout(5_000) {
                    model.uiState.first { it.upiAppPicker != null }
                }
                val picker = assertNotNull(pickerState.upiAppPicker)
                assertEquals(listOf(gpay, phonePe), picker.apps)
                assertTrue(picker.operationId in container.activeUpiOperationIds.value)
                assertEquals(1, database.fuelEntryDao().getEntriesForVehicleChronology(vehicleId).size)
                assertTrue(launched.isEmpty())

                withContext(Dispatchers.Main) { model.selectUpiApp(phonePe, launcher) }
                val outcomeState = withTimeout(5_000) {
                    model.uiState.first { it.upiHandoffOutcome != null }
                }
                assertEquals(phonePe.packageName, launched.single().packageName)
                assertEquals(UpiHandoffStatus.LAUNCH_ATTEMPTED, outcomeState.upiHandoffOutcome?.status)
                assertTrue(picker.operationId !in container.activeUpiOperationIds.value)
            }
        }
    }

    @Test
    fun skippingPickerKeepsEntryAcknowledgesOperationAndDoesNotLaunch() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val vehicleId = database.vehicleDao().insert(
                    Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR)
                )
                val date = checkNotNull(parseLocalDate(formatLocalDate(1_700_000_000_000L)))
                var launchCount = 0
                val launcher = object : PaymentAppLauncher {
                    override fun getAvailableApps(): List<UpiApp> = listOf(gpay, phonePe)
                    override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult {
                        launchCount += 1
                        return UpiLaunchResult.Launched
                    }
                }
                val model = FuelEntryViewModel(
                    fuelRepository = container.fuelRepository,
                    vehicleRepository = container.vehicleRepository,
                    gapMutationService = container.refuellingGapMutationService,
                    refuellingGapRepository = container.refuellingGapRepository,
                    upiHandoffDao = container.upiHandoffDao,
                    activeUpiOperationIds = container.activeUpiOperationIds
                ).apply { upiAppLaunchEnabled = true }

                withContext(Dispatchers.Main) { model.loadVehicleDefaults(vehicleId) }
                withTimeout(5_000) { model.uiState.first { it.currency == Currency.INR } }
                withContext(Dispatchers.Main) {
                    model.setDateMillis(date)
                    model.updateOdometer("1000")
                    model.updateAmountPaid("500")
                    model.updateFuelPrice("100")
                    model.requestSaveAndPayUsingUpi(vehicleId, hasLauncher = true)
                }
                withTimeout(5_000) { model.uiState.first { it.showUpiConfirmation } }
                withContext(Dispatchers.Main) {
                    model.confirmSaveAndPayUsingUpi(vehicleId, launcher)
                }

                val picker = assertNotNull(
                    withTimeout(5_000) { model.uiState.first { it.upiAppPicker != null } }.upiAppPicker
                )
                withContext(Dispatchers.Main) { model.skipUpiAppPicker() }
                withTimeout(5_000) { model.uiState.first { it.saveSuccessful } }
                // Status must already be persisted before saveSuccessful triggers navigation/clear.
                assertEquals(
                    UpiHandoffStatus.ACKNOWLEDGED.name,
                    container.upiHandoffDao.getById(picker.operationId)?.status
                )
                assertEquals(0, launchCount)
                assertTrue(picker.operationId !in container.activeUpiOperationIds.value)
                assertEquals(1, database.fuelEntryDao().getEntriesForVehicleChronology(vehicleId).size)
                // Subsequent reconcile must not re-show the skipped operation.
                container.upiRecoveryController.reconcile()
                assertNull(container.upiRecoveryController.uiState.value.pendingOperation)
            }
        }
    }

    @Test
    fun throwingDiscoveryOrLaunchTurnsIntoLaunchFailedWithoutCrashing() = runBlocking {
        val throwingDiscovery = object : PaymentAppLauncher {
            override fun getAvailableApps(): List<UpiApp> = throw IllegalStateException("pm unavailable")
            override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult = UpiLaunchResult.Launched
        }
        val throwingLaunch = object : PaymentAppLauncher {
            override fun getAvailableApps(): List<UpiApp> = listOf(gpay)
            override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult =
                throw SecurityException("blocked")
        }
        for (launcher in listOf(throwingDiscovery, throwingLaunch)) {
            withTestDatabaseFile { file ->
                file.open().useDatabase { database ->
                    val container = AppContainer(database)
                    val vehicleId = database.vehicleDao().insert(
                        Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR)
                    )
                    val date = checkNotNull(parseLocalDate(formatLocalDate(1_700_000_000_000L)))
                    val model = FuelEntryViewModel(
                        fuelRepository = container.fuelRepository,
                        vehicleRepository = container.vehicleRepository,
                        gapMutationService = container.refuellingGapMutationService,
                        refuellingGapRepository = container.refuellingGapRepository,
                        upiHandoffDao = container.upiHandoffDao,
                        activeUpiOperationIds = container.activeUpiOperationIds
                    ).apply { upiAppLaunchEnabled = true }

                    withContext(Dispatchers.Main) { model.loadVehicleDefaults(vehicleId) }
                    withTimeout(5_000) { model.uiState.first { it.currency == Currency.INR } }
                    withContext(Dispatchers.Main) {
                        model.setDateMillis(date)
                        model.updateOdometer("1000")
                        model.updateAmountPaid("500")
                        model.updateFuelPrice("100")
                        model.requestSaveAndPayUsingUpi(vehicleId, hasLauncher = true)
                    }
                    withTimeout(5_000) { model.uiState.first { it.showUpiConfirmation } }
                    withContext(Dispatchers.Main) {
                        model.confirmSaveAndPayUsingUpi(vehicleId, launcher)
                    }
                    val outcome = assertNotNull(
                        withTimeout(5_000) { model.uiState.first { it.upiHandoffOutcome != null } }.upiHandoffOutcome
                    )
                    assertEquals(UpiHandoffStatus.LAUNCH_FAILED, outcome.status)
                    assertEquals(
                        UpiHandoffStatus.LAUNCH_FAILED.name,
                        container.upiHandoffDao.getById(outcome.operationId)?.status
                    )
                    assertEquals(1, database.fuelEntryDao().getEntriesForVehicleChronology(vehicleId).size)
                }
            }
        }
    }

    @Test
    fun noAppsAndLaunchFailuresKeepTheSavedEntryIntact() = runBlocking {
        val cases = listOf(
            emptyList<UpiApp>() to UpiLaunchResult.NoCompatibleApp,
            listOf(gpay) to UpiLaunchResult.Failed("boom")
        )
        for ((apps, result) in cases) {
            withTestDatabaseFile { file ->
                file.open().useDatabase { database ->
                    val container = AppContainer(database)
                    val vehicleId = database.vehicleDao().insert(
                        Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR)
                    )
                    val date = checkNotNull(parseLocalDate(formatLocalDate(1_700_000_000_000L)))
                    val launcher = object : PaymentAppLauncher {
                        override fun getAvailableApps(): List<UpiApp> = apps
                        override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult = result
                    }
                    val model = FuelEntryViewModel(
                        fuelRepository = container.fuelRepository,
                        vehicleRepository = container.vehicleRepository,
                        gapMutationService = container.refuellingGapMutationService,
                        refuellingGapRepository = container.refuellingGapRepository,
                        upiHandoffDao = container.upiHandoffDao,
                        activeUpiOperationIds = container.activeUpiOperationIds
                    ).apply { upiAppLaunchEnabled = true }

                    withContext(Dispatchers.Main) { model.loadVehicleDefaults(vehicleId) }
                    withTimeout(5_000) { model.uiState.first { it.currency == Currency.INR } }
                    withContext(Dispatchers.Main) {
                        model.setDateMillis(date)
                        model.updateOdometer("1000")
                        model.updateAmountPaid("500")
                        model.updateFuelPrice("100")
                        model.requestSaveAndPayUsingUpi(vehicleId, hasLauncher = true)
                    }
                    withTimeout(5_000) { model.uiState.first { it.showUpiConfirmation } }
                    withContext(Dispatchers.Main) {
                        model.confirmSaveAndPayUsingUpi(vehicleId, launcher)
                    }

                    val outcomeState = withTimeout(5_000) {
                        model.uiState.first { it.upiHandoffOutcome != null }
                    }
                    val outcome = assertNotNull(outcomeState.upiHandoffOutcome)
                    assertEquals(UpiHandoffStatus.LAUNCH_FAILED, outcome.status)
                    assertTrue(outcome.message.contains("saved", ignoreCase = true))
                    assertEquals(1, database.fuelEntryDao().getEntriesForVehicleChronology(vehicleId).size)
                }
            }
        }
    }

    @Test
    fun invalidInputAndNonInrBlockUpiConfirmationAndCancellingWarningResetsUpiMode() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                val usdVehicleId = database.vehicleDao().insert(
                    Vehicle(name = "USD Car", type = VehicleType.CAR, currency = Currency.USD)
                )
                val inrVehicleId = database.vehicleDao().insert(
                    Vehicle(name = "INR Car", type = VehicleType.CAR, currency = Currency.INR)
                )
                var launchCount = 0
                val launcher = object : PaymentAppLauncher {
                    override fun getAvailableApps(): List<UpiApp> = listOf(gpay)
                    override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult {
                        launchCount += 1
                        return UpiLaunchResult.Launched
                    }
                }
                val date = checkNotNull(parseLocalDate(formatLocalDate(1_700_000_000_000L)))

                // Non-INR vehicle cannot open UPI confirmation.
                val usdModel = FuelEntryViewModel(
                    container.fuelRepository,
                    container.vehicleRepository,
                    container.refuellingGapMutationService,
                    container.refuellingGapRepository,
                    container.upiHandoffDao
                ).apply { upiAppLaunchEnabled = true }
                withContext(Dispatchers.Main) { usdModel.loadVehicleDefaults(usdVehicleId) }
                withTimeout(5_000) { usdModel.uiState.first { it.currency == Currency.USD } }
                withContext(Dispatchers.Main) {
                    usdModel.setDateMillis(date)
                    usdModel.updateOdometer("1000")
                    usdModel.updateAmountPaid("50")
                    usdModel.updateFuelPrice("5")
                    usdModel.requestSaveAndPayUsingUpi(usdVehicleId, hasLauncher = true)
                    assertFalse(usdModel.uiState.value.showUpiConfirmation)
                }

                // Invalid INR input shows validation error and blocks confirmation.
                val inrModel = FuelEntryViewModel(
                    container.fuelRepository,
                    container.vehicleRepository,
                    container.refuellingGapMutationService,
                    container.refuellingGapRepository,
                    container.upiHandoffDao
                ).apply { upiAppLaunchEnabled = true }
                withContext(Dispatchers.Main) { inrModel.loadVehicleDefaults(inrVehicleId) }
                withTimeout(5_000) { inrModel.uiState.first { it.currency == Currency.INR } }
                withContext(Dispatchers.Main) {
                    inrModel.setDateMillis(date)
                    inrModel.requestSaveAndPayUsingUpi(inrVehicleId, hasLauncher = true)
                    assertFalse(inrModel.uiState.value.showUpiConfirmation)
                    assertNotNull(inrModel.uiState.value.odometerError)
                    assertEquals(0, launchCount)

                    // Trigger unusual value warning BEFORE UPI confirmation, then dismiss.
                    inrModel.updateOdometer("1000")
                    inrModel.updateAmountPaid("10")
                    inrModel.updateFuelPrice("100")
                    inrModel.requestSaveAndPayUsingUpi(inrVehicleId, hasLauncher = true)
                    assertFalse(inrModel.uiState.value.showUpiConfirmation)
                    val unusual = assertNotNull(inrModel.uiState.value.saveWarning)
                    assertEquals(FuelEntryWarningKind.UNUSUAL_VALUES, unusual.kind)
                    assertEquals(0, database.fuelEntryDao().getEntriesForVehicleChronology(inrVehicleId).size)
                    inrModel.dismissSoftWarningDialog()
                    assertNull(inrModel.uiState.value.saveWarning)

                    // Confirming unusual warning shows UPI disclaimer next, without writing yet.
                    inrModel.requestSaveAndPayUsingUpi(inrVehicleId, hasLauncher = true)
                    assertFalse(inrModel.uiState.value.showUpiConfirmation)
                    val unusualAgain = assertNotNull(inrModel.uiState.value.saveWarning)
                    inrModel.confirmSoftWarningSave(inrVehicleId, unusualAgain, launcher)
                }
                withTimeout(5_000) { inrModel.uiState.first { it.showUpiConfirmation } }
                assertEquals(0, database.fuelEntryDao().getEntriesForVehicleChronology(inrVehicleId).size)
                assertEquals(0, launchCount)

                // Dismissing the disclaimer leaves the entry unsaved and resets UPI mode.
                withContext(Dispatchers.Main) {
                    inrModel.dismissUpiConfirmation()
                    // Regular Save must also reject zero amount paid.
                    inrModel.updateAmountPaid("0")
                    inrModel.saveFuel(inrVehicleId)
                    assertNotNull(inrModel.uiState.value.amountPaidError)
                    assertNotNull(inrModel.uiState.value.fuelQuantityError)
                    assertEquals(0, database.fuelEntryDao().getEntriesForVehicleChronology(inrVehicleId).size)

                    inrModel.updateAmountPaid("500")
                    assertNull(inrModel.uiState.value.amountPaidError)
                    assertNull(inrModel.uiState.value.fuelQuantityError)
                    inrModel.saveFuel(inrVehicleId)
                }
                withTimeout(5_000) { inrModel.uiState.first { it.saveSuccessful } }
                assertEquals(0, launchCount)
                assertEquals(1, database.fuelEntryDao().getEntriesForVehicleChronology(inrVehicleId).size)
            }
        }
    }
}
