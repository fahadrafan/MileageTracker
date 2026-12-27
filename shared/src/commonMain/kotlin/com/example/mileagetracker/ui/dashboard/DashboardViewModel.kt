package com.example.mileagetracker.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mileagetracker.domain.model.FuelType
import com.example.mileagetracker.domain.model.Vehicle
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.domain.repository.FuelRepository
import com.example.mileagetracker.domain.repository.RefuellingGapRepository
import com.example.mileagetracker.domain.repository.VehicleRepository
import com.example.mileagetracker.domain.repository.VehicleCurrencyLockedException
import com.example.mileagetracker.utils.MileageCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DashboardViewModel(
    private val vehicleRepository: VehicleRepository,
    private val fuelRepository: FuelRepository,
    private val refuellingGapRepository: RefuellingGapRepository? = null
) : ViewModel() {
    private val _uiState = MutableStateFlow(DashboardUiState())
    private var statisticsJob: Job? = null
    private var vehicleMileageJob: Job? = null
    private var vehicleDeletionJob: Job? = null
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    init {
        vehicleRepository.getVehicles().onEach { vehicles ->
            val currentSelection = _uiState.value.selectedVehicle
            val selectedVehicle = vehicles.find {
                it.id == currentSelection?.id
            } ?: vehicles.firstOrNull()

            _uiState.value =
                _uiState.value.copy(vehicles = vehicles, selectedVehicle = selectedVehicle)

            observeVehicleMileages(vehicles)

            selectedVehicle?.let { observeStatistics(it.id) }
        }
            .launchIn(viewModelScope)
    }

    fun addVehicle(
        name: String,
        registrationNumber: String,
        fuelType: FuelType,
        type: VehicleType,
        currency: Currency
    ) {
        viewModelScope.launch {
            val formattedName = formatVehicleName(name)
            val trimmedRegistration = registrationNumber.trim()
            val error =
                validateVehicle(
                    vehicleId = null,
                    name = formattedName,
                    registrationNumber = trimmedRegistration
                )
            if (error != null) {
                _uiState.value =
                    _uiState.value.copy(
                        vehicleValidationError = error
                    )
                return@launch
            }
            val vehicle = Vehicle(
                name = formattedName,
                registrationNumber = trimmedRegistration,
                fuelType = fuelType,
                type = type,
                currency = currency
            )

            val vehicleId = vehicleRepository.addVehicle(vehicle)

            selectVehicle(vehicle.copy(id = vehicleId))
            _uiState.value =
                _uiState.value.copy(
                    vehicleSaveSuccessful = true
                )
        }
    }

    fun observeAttachmentCounts(vehicleId: Long) = fuelRepository.observeAttachmentCounts(vehicleId)

    fun deleteVehicle(vehicleId: Long) {
        if (vehicleDeletionJob?.isActive == true) return
        _uiState.update { it.copy(vehicleDeletionFailed = false, vehicleDeletionSuccessful = false) }
        vehicleDeletionJob = viewModelScope.launch {
            try {
                vehicleRepository.deleteVehicle(vehicleId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _uiState.update { it.copy(vehicleDeletionFailed = true) }
                return@launch
            }
            ensureActive()
            _uiState.update { it.copy(vehicleDeletionSuccessful = true) }
        }
    }

    fun clearVehicleDeletionSuccess() {
        _uiState.update { it.copy(vehicleDeletionSuccessful = false) }
    }

    fun clearVehicleDeletionError() {
        _uiState.update { it.copy(vehicleDeletionFailed = false) }
    }

    fun updateVehicle(
        vehicleId: Long,
        name: String,
        registrationNumber: String,
        fuelType: FuelType,
        type: VehicleType,
        currency: Currency
    ) {
        viewModelScope.launch {
            val formattedName = formatVehicleName(name)
            val trimmedRegistration = registrationNumber.trim()
            val error =
                validateVehicle(
                    vehicleId = vehicleId,
                    name = formattedName,
                    registrationNumber = trimmedRegistration
                )
            if (error != null) {
                _uiState.value =
                    _uiState.value.copy(
                        vehicleValidationError = error
                    )
                return@launch
            }
            val current = vehicleRepository.getVehicleById(vehicleId)
                ?: return@launch
            val currencyChanged = current.currency != currency
            val vehicle = current.copy(
                name = formattedName,
                registrationNumber = trimmedRegistration,
                fuelType = fuelType,
                type = type,
                currency = currency,
                lastAmountPaid = if (currencyChanged) 0.0 else current.lastAmountPaid,
                lastFuelPrice = if (currencyChanged) 0.0 else current.lastFuelPrice
            )
            try {
                vehicleRepository.updateVehicle(vehicle)
            } catch (error: VehicleCurrencyLockedException) {
                _uiState.value = _uiState.value.copy(
                    vehicleValidationError =
                        "This vehicle has fuel records in ${error.currencyCode}. Its currency cannot be changed."
                )
                return@launch
            }
            _uiState.value =
                _uiState.value.copy(
                    vehicleSaveSuccessful = true
                )
        }
    }

    fun selectVehicle(vehicle: Vehicle) {
        _uiState.value = _uiState.value.copy(selectedVehicle = vehicle)
        observeStatistics(vehicle.id)
    }

    fun selectVehicleById(vehicleId: Long) {
        viewModelScope.launch {
            vehicleRepository.getVehicleById(vehicleId)?.let {
                selectVehicle(it)
            }
        }
    }

    private fun observeStatistics(vehicleId: Long) {
        statisticsJob?.cancel()
        statisticsJob = viewModelScope.launch {
            combine(
                fuelRepository.getFuelEntriesForVehicle(vehicleId),
                refuellingGapRepository?.observeForVehicle(vehicleId) ?: flowOf(emptyList())
            ) { entries, gaps -> entries to gaps }
                .collectLatest { (entries, gaps) ->
                    val stats = MileageCalculator.calculateStatistics(entries, gaps)

                    _uiState.value = _uiState.value.copy(
                        statistics = stats,
                        recentEntries = entries
                            .sortedByDescending { it.dateMillis }
                            .take(3),
                    )
                }
        }
    }

    private fun observeVehicleMileages(vehicles: List<Vehicle>) {
        vehicleMileageJob?.cancel()
        if (vehicles.isEmpty()) {
            _uiState.update {
                it.copy(vehicleMileageMap = emptyMap(), vehiclesWithFuelEntries = emptySet())
            }
            return
        }

        val mileageFlows = vehicles.map { vehicle ->
            combine(
                fuelRepository.getFuelEntriesForVehicle(vehicle.id),
                refuellingGapRepository?.observeForVehicle(vehicle.id) ?: flowOf(emptyList())
            ) { entries, gaps ->
                val mileage = if (entries.isEmpty()) null
                else MileageCalculator.calculateStatistics(entries, gaps).lastVerifiedMileage
                vehicle.id to (mileage to entries.isNotEmpty())
            }
        }
        vehicleMileageJob = viewModelScope.launch {
            combine(*mileageFlows.toTypedArray()) { results -> results.toList() }
                .collect { results ->
                _uiState.update {
                    it.copy(
                        vehicleMileageMap = results.mapNotNull { (vehicleId, result) ->
                            result.first?.let { mileage -> vehicleId to mileage }
                        }.toMap(),
                        vehiclesWithFuelEntries = results.filter { it.second.second }
                            .map { it.first }.toSet()
                    )
                }
            }
        }
    }

    fun clearVehicleValidationError() {
        _uiState.value =
            _uiState.value.copy(
                vehicleValidationError = null
            )
    }

    fun clearVehicleSaveSuccessful() {
        _uiState.value =
            _uiState.value.copy(
                vehicleSaveSuccessful = false
            )
    }

    private fun formatVehicleName(name: String): String {
        return name
            .trim()
            .split("\\s+".toRegex())
            .joinToString(" ") {
                it.lowercase()
                    .replaceFirstChar { c ->
                        c.uppercase()
                    }
            }
    }

    private suspend fun validateVehicle(
        vehicleId: Long?,
        name: String,
        registrationNumber: String
    ): String? {

        if (name.isBlank()) {
            return "Vehicle name cannot be empty."
        }

        val existingName =
            vehicleRepository.getVehicleByName(name)

        if (
            existingName != null &&
            existingName.id != vehicleId
        ) {
            return "Vehicle name already exists.\n\nPlease choose a different name."
        }

        if (registrationNumber.isNotBlank()) {

            val existingRegistration =
                vehicleRepository.getVehicleByRegistration(
                    registrationNumber
                )

            if (
                existingRegistration != null &&
                existingRegistration.id != vehicleId
            ) {
                return "Registration number already exists.\n\nPlease enter a different registration number."
            }
        }

        return null
    }
}
