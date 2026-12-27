package com.example.mileagetracker.data.database

import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.repository.toDomain
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiAppLaunchRequest
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import com.example.mileagetracker.domain.payment.UpiLaunchResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking

class UpiRecoveryControllerTest {
    private val gpay = UpiApp("com.google.android.apps.nbu.paisa.user", "GPay")
    private val phonePe = UpiApp("com.phonepe.app", "PhonePe")

    private suspend fun seedPending(container: AppContainer, database: FuelGarageDatabase, opId: String): Long {
        val vehicleId = database.vehicleDao().insert(
            Vehicle(name = "Car", type = VehicleType.CAR, currency = Currency.INR)
        )
        container.refuellingGapMutationService.saveFuelEntryForUpi(
            operationId = opId,
            entry = FuelEntry(
                vehicleId = vehicleId,
                dateMillis = 1_700_000_000_000L,
                odometerKm = 1000.0,
                amountPaid = 500.0,
                fuelPrice = 100.0,
                fuelQuantity = 5.0,
                fullTank = true
            ).toDomain(),
            expectedCurrency = Currency.INR
        )
        return vehicleId
    }

    @Test
    fun reconcileOpenSingleAppDoesNotRePromptDuringLaunchAndMarksAttempted() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                seedPending(container, database, "op-rec-1")
                val controller = container.upiRecoveryController
                var sawActiveDuringLaunch = false
                var reconcileDuringLaunchFoundPending = false

                val launcher = object : PaymentAppLauncher {
                    override fun getAvailableApps(): List<UpiApp> = listOf(gpay)
                    override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult {
                        sawActiveDuringLaunch = request.operationId in container.activeUpiOperationIds.value
                        reconcileDuringLaunchFoundPending = runBlocking {
                            controller.reconcile()
                            controller.uiState.value.pendingOperation != null
                        }
                        return UpiLaunchResult.Launched
                    }
                }

                controller.reconcile()
                val pending = assertNotNull(controller.uiState.value.pendingOperation)
                assertEquals("op-rec-1", pending.operationId)

                controller.openPending(pending, launcher)
                assertTrue(sawActiveDuringLaunch)
                assertEquals(false, reconcileDuringLaunchFoundPending)
                assertEquals(
                    UpiHandoffStatus.LAUNCH_ATTEMPTED.name,
                    container.upiHandoffDao.getById("op-rec-1")?.status
                )
                assertNotNull(controller.uiState.value.message)
                assertTrue("op-rec-1" !in container.activeUpiOperationIds.value)

                controller.dismissMessage()
                controller.reconcile()
                assertNull(controller.uiState.value.pendingOperation)
            }
        }
    }

    @Test
    fun pickerSkipAndDismissAcknowledgeAndPreventDuplicatePrompts() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                seedPending(container, database, "op-rec-skip")
                val controller = container.upiRecoveryController
                val launcher = object : PaymentAppLauncher {
                    override fun getAvailableApps(): List<UpiApp> = listOf(gpay, phonePe)
                    override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult = UpiLaunchResult.Launched
                }

                controller.reconcile()
                val pending = assertNotNull(controller.uiState.value.pendingOperation)
                controller.openPending(pending, launcher)
                val picker = assertNotNull(controller.uiState.value.appPicker)
                assertEquals(listOf(gpay, phonePe), picker.second)
                assertTrue("op-rec-skip" in container.activeUpiOperationIds.value)

                // Resume while picker is open must not overwrite/re-show pending prompt.
                controller.reconcile()
                assertNull(controller.uiState.value.pendingOperation)
                assertNotNull(controller.uiState.value.appPicker)

                controller.skipPicker(pending)
                assertEquals(
                    UpiHandoffStatus.ACKNOWLEDGED.name,
                    container.upiHandoffDao.getById("op-rec-skip")?.status
                )
                assertNull(controller.uiState.value.appPicker)
                assertTrue("op-rec-skip" !in container.activeUpiOperationIds.value)

                controller.reconcile()
                assertNull(controller.uiState.value.pendingOperation)
            }
        }
    }

    @Test
    fun recoveryHandlesExceptionsDuringDiscoveryAndLaunchWithoutCrashing() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                seedPending(container, database, "op-rec-err")
                val controller = container.upiRecoveryController
                val throwingLauncher = object : PaymentAppLauncher {
                    override fun getAvailableApps(): List<UpiApp> = throw RuntimeException("boom")
                    override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult = UpiLaunchResult.Launched
                }

                controller.reconcile()
                val pending = assertNotNull(controller.uiState.value.pendingOperation)
                async { controller.openPending(pending, throwingLauncher) }.await()

                assertEquals(
                    UpiHandoffStatus.LAUNCH_FAILED.name,
                    container.upiHandoffDao.getById("op-rec-err")?.status
                )
                assertNotNull(controller.uiState.value.message)
                assertTrue("op-rec-err" !in container.activeUpiOperationIds.value)
            }
        }
    }

    @Test
    fun dismissPendingMarksAcknowledged() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val container = AppContainer(database)
                seedPending(container, database, "op-rec-dismiss")
                val controller = container.upiRecoveryController

                controller.reconcile()
                val pending = assertNotNull(controller.uiState.value.pendingOperation)
                controller.dismissPending(pending)

                assertEquals(
                    UpiHandoffStatus.ACKNOWLEDGED.name,
                    container.upiHandoffDao.getById("op-rec-dismiss")?.status
                )
                assertNull(controller.uiState.value.pendingOperation)
                controller.reconcile()
                assertNull(controller.uiState.value.pendingOperation)
            }
        }
    }
}
