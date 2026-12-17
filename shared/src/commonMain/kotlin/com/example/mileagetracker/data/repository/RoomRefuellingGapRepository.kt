package com.example.mileagetracker.data.repository

import com.example.mileagetracker.data.dao.RefuellingGapDao
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.repository.RefuellingGapRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomRefuellingGapRepository(
    private val dao: RefuellingGapDao
) : RefuellingGapRepository {
    override fun observeForVehicle(vehicleId: Long): Flow<List<RefuellingGap>> =
        dao.observeForVehicle(vehicleId).map { rows -> rows.map { it.toDomain() } }

    override suspend fun getForVehicle(vehicleId: Long): List<RefuellingGap> =
        dao.getForVehicle(vehicleId).map { it.toDomain() }

    override suspend fun getAll(): List<RefuellingGap> = dao.getAll().map { it.toDomain() }

    override suspend fun getById(gapId: Long): RefuellingGap? = dao.getById(gapId)?.toDomain()

    override suspend fun insertAll(gaps: List<RefuellingGap>) {
        if (gaps.isNotEmpty()) {
            dao.insertAll(gaps.map { it.toEntity() })
        }
    }

    override suspend fun deleteAll() {
        dao.deleteAll()
    }

}
