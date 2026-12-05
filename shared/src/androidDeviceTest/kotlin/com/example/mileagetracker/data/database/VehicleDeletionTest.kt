package com.example.mileagetracker.data.database

import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.data.repository.RoomFuelRepository
import com.example.mileagetracker.data.repository.RoomVehicleRepository
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.domain.repository.VehicleRepository
import com.example.mileagetracker.ui.dashboard.DashboardViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VehicleDeletionTest {
    @Test
    fun failedDeleteKeepsVehicleAndSuccessfulRetryRetainsResult() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val id = database.vehicleDao().insert(Vehicle(name = "Test car", type = VehicleType.CAR))
                val room = RoomVehicleRepository(database.vehicleDao())
                val deleted = CompletableDeferred<Unit>()
                val repository = object : VehicleRepository by room {
                    var failDelete = true

                    override suspend fun deleteVehicle(vehicleId: Long) {
                        if (failDelete) error("Simulated delete failure")
                        room.deleteVehicle(vehicleId)
                        deleted.complete(Unit)
                    }
                }
                val model = DashboardViewModel(repository, RoomFuelRepository(database.fuelEntryDao()))
                try {
                    withContext(Dispatchers.Main) {
                        model.deleteVehicle(id)
                    }
                    withTimeout(5_000) { model.uiState.first { it.vehicleDeletionFailed } }
                    assertFalse(model.uiState.value.vehicleDeletionSuccessful)
                    assertNotNull(room.getVehicleById(id))

                    withContext(Dispatchers.Main) {
                        repository.failDelete = false
                        model.deleteVehicle(id)
                    }
                    withTimeout(5_000) { deleted.await() }
                    assertNull(room.getVehicleById(id))
                    withContext(Dispatchers.Main) {
                        assertTrue(model.uiState.value.vehicleDeletionSuccessful)
                        assertFalse(model.uiState.value.vehicleDeletionFailed)
                        model.clearVehicleDeletionSuccess()
                        assertFalse(model.uiState.value.vehicleDeletionSuccessful)
                    }
                } finally {
                    model.viewModelScope.cancel()
                }
            }
        }
    }
}
