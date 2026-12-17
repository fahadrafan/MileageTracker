package com.example.mileagetracker.domain.repository

import com.example.mileagetracker.domain.model.RefuellingGap
import kotlinx.coroutines.flow.Flow

interface RefuellingGapRepository {
    fun observeForVehicle(vehicleId: Long): Flow<List<RefuellingGap>>
    suspend fun getForVehicle(vehicleId: Long): List<RefuellingGap>
    suspend fun getAll(): List<RefuellingGap>
    suspend fun getById(gapId: Long): RefuellingGap?
    suspend fun insertAll(gaps: List<RefuellingGap>)
    suspend fun deleteAll()
}
