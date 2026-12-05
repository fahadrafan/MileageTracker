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

class VehicleDeletionTest {
    @Test
    fun failedDeleteKeepsVehicleAndOnlySuccessfulRetrySignalsNavigation() = runBlocking {
        withTestDatabaseFile { file ->
            file.open().useDatabase { database ->
                val id = database.vehicleDao().insert(Vehicle(name = "Test car", type = VehicleType.CAR))
                val room = RoomVehicleRepository(database.vehicleDao())
                val repository = object : VehicleRepository by room {
                    var failDelete = true

                    override suspend fun deleteVehicle(vehicleId: Long) {
                        if (failDelete) error("Simulated delete failure")
                        room.deleteVehicle(vehicleId)
                    }
                }
                val model = DashboardViewModel(repository, RoomFuelRepository(database.fuelEntryDao()))
                val deleted = CompletableDeferred<Unit>()
                try {
                    withContext(Dispatchers.Main) {
                        model.deleteVehicle(id) { deleted.complete(Unit) }
                    }
                    withTimeout(5_000) { model.uiState.first { it.vehicleDeletionFailed } }
                    assertFalse(deleted.isCompleted)
                    assertNotNull(room.getVehicleById(id))

                    withContext(Dispatchers.Main) {
                        repository.failDelete = false
                        model.deleteVehicle(id) { deleted.complete(Unit) }
                    }
                    withTimeout(5_000) { deleted.await() }
                    assertNull(room.getVehicleById(id))
                    assertFalse(model.uiState.value.vehicleDeletionFailed)
                } finally {
                    model.viewModelScope.cancel()
                }
            }
        }
    }
}
