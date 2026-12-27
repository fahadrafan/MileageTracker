package com.example.mileagetracker.data.repository

import androidx.room.deferredTransaction
import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import com.example.mileagetracker.data.dao.FuelEntryAttachmentDao
import com.example.mileagetracker.data.dao.FuelEntryDao
import com.example.mileagetracker.data.dao.PendingFileDeletionDao
import com.example.mileagetracker.data.dao.RefuellingGapDao
import com.example.mileagetracker.data.dao.UpiHandoffDao
import com.example.mileagetracker.data.dao.VehicleDao
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.data.entity.PendingFileDeletion
import com.example.mileagetracker.data.entity.UpiHandoffOperation
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.domain.attachment.AttachmentLimitExceededException
import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.attachment.StagedAttachment
import com.example.mileagetracker.domain.payment.UpiHandoffStatus
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.domain.fuel.ChronologyValidationResult
import com.example.mileagetracker.domain.fuel.ChronologyValidator
import com.example.mileagetracker.domain.fuel.GapBounds
import com.example.mileagetracker.domain.fuel.GapNeighbours
import com.example.mileagetracker.domain.fuel.ValidationType
import com.example.mileagetracker.domain.fuel.checkGapAnchorEdit
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.GapPlacement
import com.example.mileagetracker.domain.model.GapPlacementReview
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.domain.model.RefuellingGap

enum class FuelEntryGapDeletionChoice {
    KEEP_GAPS,
    DELETE_GAPS,
    CANCEL
}

sealed interface FuelEntryDeletionResult {
    data object Deleted : FuelEntryDeletionResult
    data object Cancelled : FuelEntryDeletionResult
    data class NeedsGapDecision(val affectedGaps: List<RefuellingGap>) : FuelEntryDeletionResult
    data class NeedsGapPlacement(val review: GapPlacementReview) : FuelEntryDeletionResult
}

class GapPlacementRequired(val review: GapPlacementReview) : IllegalStateException("Choose where to keep the refuelling gaps.")

class FuelChronologyReviewRequired(val result: ChronologyValidationResult) :
    IllegalStateException("Review the fuel entry chronology.")

/** Validates placement and wraps gap mutations in a single Room write transaction. */
class VehicleCurrencyChangedException(
    val expectedCurrency: Currency,
    val actualCurrency: Currency
) : IllegalStateException(
    "This vehicle's currency changed from ${expectedCurrency.name} to ${actualCurrency.name}."
)

data class UpiSaveFuelResult(
    val entryId: Long,
    val status: UpiHandoffStatus,
    val isDuplicate: Boolean
)

data class AttachmentSaveChanges(
    val stagedAdditions: List<StagedAttachment> = emptyList(),
    val removedIds: List<String> = emptyList()
)

class RefuellingGapMutationService(
    private val database: FuelGarageDatabase,
    private val gapDao: RefuellingGapDao,
    private val fuelDao: FuelEntryDao,
    private val vehicleDao: VehicleDao,
    private val upiHandoffDao: UpiHandoffDao? = null,
    private val attachmentDao: FuelEntryAttachmentDao? = null,
    private val pendingDeletionDao: PendingFileDeletionDao? = null,
    private val attachmentStore: AttachmentStore? = null
) {
    /**
     * Atomically saves a fuel entry together with a local UPI handoff operation record.
     * Reusing the same [operationId] never inserts a second fuel entry.
     */
    suspend fun saveFuelEntryForUpi(
        operationId: String,
        entry: FuelEntry,
        gapBeforeEntry: RefuellingGap? = null,
        selection: GapPlacementSelection? = null,
        allowRetrospectiveInsert: Boolean = false,
        removeAssociatedGap: Boolean = false,
        expectedCurrency: Currency? = null,
        attachmentChanges: AttachmentSaveChanges = AttachmentSaveChanges()
    ): UpiSaveFuelResult {
        val newlyPromoted = mutableListOf<String>()
        val result: UpiSaveFuelResult = try {
            database.useWriterConnection<UpiSaveFuelResult> { writer ->
                writer.immediateTransaction {
                    val dao = checkNotNull(upiHandoffDao) { "UPI handoff storage is not configured." }
                    require(operationId.isNotBlank()) { "UPI operation ID must not be blank." }
                    val existing = dao.getById(operationId)
                    if (existing != null) {
                        require(existing.vehicleId == entry.vehicleId) {
                            "UPI operation belongs to a different vehicle."
                        }
                        val status = UpiHandoffStatus.entries.firstOrNull { it.name == existing.status }
                            ?: UpiHandoffStatus.SAVED_PENDING_LAUNCH
                        return@immediateTransaction UpiSaveFuelResult(
                            entryId = existing.fuelEntryId,
                            status = status,
                            isDuplicate = true
                        )
                    }
                    val entryId = saveFuelEntryInTransaction(
                        entry = entry,
                        gapBeforeEntry = gapBeforeEntry,
                        selection = selection,
                        allowRetrospectiveInsert = allowRetrospectiveInsert,
                        removeAssociatedGap = removeAssociatedGap,
                        expectedCurrency = expectedCurrency,
                        attachmentChanges = attachmentChanges,
                        newlyPromotedOut = newlyPromoted
                    )
                    dao.insert(
                        UpiHandoffOperation(
                            operationId = operationId,
                            vehicleId = entry.vehicleId,
                            fuelEntryId = entryId,
                            status = UpiHandoffStatus.SAVED_PENDING_LAUNCH.name,
                            createdAtMillis = currentTimeMillis()
                        )
                    )
                    UpiSaveFuelResult(
                        entryId = entryId,
                        status = UpiHandoffStatus.SAVED_PENDING_LAUNCH,
                        isDuplicate = false
                    )
                }
            }
        } catch (error: Throwable) {
            if (newlyPromoted.isNotEmpty()) rollbackPromotionToStaging(newlyPromoted)
            throw error
        }
        flushPendingFileDeletions()
        return result
    }

    /** Saves a fuel entry and any gap attached immediately before it as one write. */
    suspend fun saveFuelEntry(
        entry: FuelEntry,
        gapBeforeEntry: RefuellingGap? = null,
        selection: GapPlacementSelection? = null,
        allowRetrospectiveInsert: Boolean = false,
        removeAssociatedGap: Boolean = false,
        expectedCurrency: Currency? = null,
        attachmentChanges: AttachmentSaveChanges = AttachmentSaveChanges()
    ): Long {
        val newlyPromoted = mutableListOf<String>()
        val entryId: Long = try {
            database.useWriterConnection<Long> { writer ->
                writer.immediateTransaction {
                    saveFuelEntryInTransaction(
                        entry = entry,
                        gapBeforeEntry = gapBeforeEntry,
                        selection = selection,
                        allowRetrospectiveInsert = allowRetrospectiveInsert,
                        removeAssociatedGap = removeAssociatedGap,
                        expectedCurrency = expectedCurrency,
                        attachmentChanges = attachmentChanges,
                        newlyPromotedOut = newlyPromoted
                    )
                }
            }
        } catch (error: Throwable) {
            if (newlyPromoted.isNotEmpty()) rollbackPromotionToStaging(newlyPromoted)
            throw error
        }
        flushPendingFileDeletions()
        return entryId
    }

    /**
     * Validates currency, chronology, and gap placement without writing to the database.
     */
    suspend fun validateFuelEntry(
        entry: FuelEntry,
        gapBeforeEntry: RefuellingGap? = null,
        selection: GapPlacementSelection? = null,
        allowRetrospectiveInsert: Boolean = false,
        removeAssociatedGap: Boolean = false,
        expectedCurrency: Currency? = null
    ) {
        database.useReaderConnection { reader ->
            reader.deferredTransaction {
                validateFuelEntryInTransaction(
                    entry = entry,
                    gapBeforeEntry = gapBeforeEntry,
                    selection = selection,
                    allowRetrospectiveInsert = allowRetrospectiveInsert,
                    removeAssociatedGap = removeAssociatedGap,
                    expectedCurrency = expectedCurrency
                )
            }
        }
    }

    private data class ValidatedFuelWrite(
        val existingAssociated: List<RefuellingGap>,
        val gapsToPlace: List<RefuellingGap>
    )

    private suspend fun validateFuelEntryInTransaction(
        entry: FuelEntry,
        gapBeforeEntry: RefuellingGap?,
        selection: GapPlacementSelection?,
        allowRetrospectiveInsert: Boolean,
        removeAssociatedGap: Boolean,
        expectedCurrency: Currency?
    ): ValidatedFuelWrite {
        if (expectedCurrency != null) {
            val vehicle = vehicleDao.getVehicleById(entry.vehicleId)
                ?: error("Vehicle not found: ${entry.vehicleId}")
            if (vehicle.currency != expectedCurrency) {
                throw VehicleCurrencyChangedException(expectedCurrency, vehicle.currency)
            }
        }
        val currentEntries = fuelDao.getEntriesForVehicleChronology(entry.vehicleId).map { it.toDomain() }
        val currentGaps = gapDao.getForVehicle(entry.vehicleId).map { it.toDomain() }
        val existingIndex = currentEntries.indexOfFirst { it.id == entry.id }
        if (entry.id != 0L) {
            require(existingIndex >= 0) { "Fuel entry not found on this vehicle." }
        }
        val chronology = ChronologyValidator.validate(
            entries = currentEntries,
            dateMillis = entry.dateMillis,
            odometerKm = entry.odometerKm,
            editingEntryId = entry.id.takeIf { it != 0L }
        )
        if (chronology.type == ValidationType.HARD_BLOCK ||
            chronology.type == ValidationType.SOFT_WARNING && !allowRetrospectiveInsert
        ) {
            throw FuelChronologyReviewRequired(chronology)
        }
        val existingAssociated = currentGaps.filter { it.associatedFuelEntryId == entry.id }
        val activeGaps = if (removeAssociatedGap) {
            val removedIds = existingAssociated.map { it.id }.toSet()
            currentGaps.filterNot { it.id in removedIds }
        } else {
            currentGaps
        }
        val proposedEntries = (currentEntries.filterNot { it.id == entry.id } + entry)
            .sortedWith(compareBy<FuelEntry> { it.odometerKm }.thenBy { it.id })
        val proposedIndex = proposedEntries.indexOfFirst { it.id == entry.id }
        val gapsToPlace = when {
            activeGaps.isEmpty() -> emptyList()
            currentEntries.isEmpty() -> activeGaps
            existingIndex == proposedIndex -> {
                val neighbours = GapNeighbours(currentEntries)
                checkGapAnchorEdit(currentEntries[existingIndex], entry, activeGaps.map(neighbours::resolve))
                emptyList()
            }
            else -> {
                val before = GapNeighbours(currentEntries)
                val proposed = GapNeighbours(proposedEntries)
                activeGaps.filter { gap ->
                    (existingIndex >= 0 && gap.references(entry.id)) ||
                        proposed.newlyExcludes(gap, before)
                }
            }
        }
        val review = GapPlacementReview(gapsToPlace, proposedEntries)
        if (gapsToPlace.isNotEmpty() && !review.accepts(selection)) throw GapPlacementRequired(review)

        if (gapBeforeEntry != null && gapBeforeEntry.id != 0L) {
            require(existingAssociated.any { it.id == gapBeforeEntry.id }) {
                "Only a gap already attached to this fuel entry can be updated here."
            }
        }
        return ValidatedFuelWrite(existingAssociated = existingAssociated, gapsToPlace = gapsToPlace)
    }

    private suspend fun saveFuelEntryInTransaction(
        entry: FuelEntry,
        gapBeforeEntry: RefuellingGap?,
        selection: GapPlacementSelection?,
        allowRetrospectiveInsert: Boolean,
        removeAssociatedGap: Boolean,
        expectedCurrency: Currency?,
        attachmentChanges: AttachmentSaveChanges = AttachmentSaveChanges(),
        newlyPromotedOut: MutableList<String> = mutableListOf()
    ): Long {
        val validated = validateFuelEntryInTransaction(
            entry = entry,
            gapBeforeEntry = gapBeforeEntry,
            selection = selection,
            allowRetrospectiveInsert = allowRetrospectiveInsert,
            removeAssociatedGap = removeAssociatedGap,
            expectedCurrency = expectedCurrency
        )
        validateAttachmentLimitInTransaction(entry.id, attachmentChanges)
        val existingAssociated = validated.existingAssociated
        val gapsToPlace = validated.gapsToPlace
        val entryId = if (entry.id == 0L) {
            fuelDao.insert(entry.toEntity())
        } else {
            fuelDao.updateEntry(entry.toEntity())
            entry.id
        }
        applyAttachmentChangesInTransaction(entryId, attachmentChanges, newlyPromotedOut)
        if (removeAssociatedGap) {
            existingAssociated.forEach { gapDao.delete(it.id) }
        }

        for (gap in gapsToPlace) {
            val placement = checkNotNull(selection).placementsByGapId.getValue(gap.id)
            val source = gapBeforeEntry?.takeIf { it.id == gap.id }?.withSavedDetails(gap) ?: gap
            require(source.vehicleId == entry.vehicleId) { "A gap cannot change vehicles." }
            val placed = source.at(
                GapPlacement(
                    placement.leftEntryId?.let { if (it == 0L) entryId else it },
                    placement.rightEntryId?.let { if (it == 0L) entryId else it }
                ),
                association = gap.associatedFuelEntryId
            )
            validate(placed, gap)
            gapDao.update(placed.toEntity())
        }
        gapBeforeEntry?.takeUnless { draft -> gapsToPlace.any { it.id == draft.id } }?.let { gap ->
            require(gap.vehicleId == entry.vehicleId) { "Gap and fuel entry must belong to the same vehicle." }
            val original = existingAssociated.firstOrNull { it.id == gap.id }
            val leftEntryId = if (original != null) original.leftFuelEntryId else {
                val savedEntries = fuelDao.getEntriesForVehicleChronology(entry.vehicleId)
                savedEntries.getOrNull(savedEntries.indexOfFirst { it.id == entryId } - 1)?.id
            }
            val placed = gap.withSavedDetails(original).at(GapPlacement(leftEntryId, entryId), association = entryId)
            validate(placed, original)
            if (placed.id == 0L) gapDao.insert(placed.toEntity())
            else gapDao.update(placed.toEntity())
        }

        return entryId
    }

    suspend fun add(gap: RefuellingGap): Long = database.useWriterConnection { writer ->
        writer.immediateTransaction {
            validate(gap)
            gapDao.insert(gap.toEntity())
        }
    }

    suspend fun update(gap: RefuellingGap) = database.useWriterConnection { writer ->
        writer.immediateTransaction {
            val existing = requireNotNull(gapDao.getById(gap.id)) { "Refuelling gap not found." }
            require(existing.vehicleId == gap.vehicleId) { "A refuelling gap cannot change vehicles." }
            validate(gap, existing.toDomain())
            gapDao.update(gap.toEntity())
        }
    }

    suspend fun delete(gapId: Long) = database.useWriterConnection { writer ->
        writer.immediateTransaction {
            gapDao.delete(gapId)
        }
    }

    /**
     * Preview and delete are separate calls so the UI can show every affected marker
     * before the owner chooses to keep them, remove them, or cancel.
     */
    suspend fun deleteFuelEntry(
        entryId: Long,
        choice: FuelEntryGapDeletionChoice? = null,
        confirmedGaps: List<RefuellingGap>? = null,
        selection: GapPlacementSelection? = null
    ): FuelEntryDeletionResult = database.useWriterConnection { writer ->
        writer.immediateTransaction {
            if (choice == FuelEntryGapDeletionChoice.CANCEL) {
                return@immediateTransaction FuelEntryDeletionResult.Cancelled
            }
            val entry = fuelDao.getEntryById(entryId)
                ?: return@immediateTransaction FuelEntryDeletionResult.Deleted
            val gaps = gapDao.getForVehicle(entry.vehicleId)
                .map { it.toDomain() }
                .filter { it.references(entryId) }

            if (gaps.isNotEmpty() && (choice == null || gaps != confirmedGaps)) {
                return@immediateTransaction FuelEntryDeletionResult.NeedsGapDecision(gaps)
            }

            if (choice == FuelEntryGapDeletionChoice.DELETE_GAPS) {
                gaps.forEach { gapDao.delete(it.id) }
            } else if (choice == FuelEntryGapDeletionChoice.KEEP_GAPS && gaps.isNotEmpty()) {
                val entries = fuelDao.getEntriesForVehicleChronology(entry.vehicleId).map { it.toDomain() }
                val placements = GapPlacementReview(emptyList(), entries).placements
                val ambiguous = gaps.filter { GapPlacement(it.leftFuelEntryId, it.rightFuelEntryId) !in placements }
                val remaining = entries.filterNot { it.id == entryId }
                val review = GapPlacementReview(ambiguous, remaining)
                if (ambiguous.isNotEmpty() && !review.accepts(selection)) {
                    return@immediateTransaction FuelEntryDeletionResult.NeedsGapPlacement(review)
                }
                val index = entries.indexOfFirst { it.id == entryId }
                val previousId = entries.getOrNull(index - 1)?.id
                val nextId = entries.getOrNull(index + 1)?.id
                for (gap in gaps) {
                    val placement = if (gap in ambiguous) checkNotNull(selection).placementsByGapId.getValue(gap.id)
                    else GapPlacement(
                        if (gap.leftFuelEntryId == entryId) previousId else gap.leftFuelEntryId,
                        if (gap.rightFuelEntryId == entryId) nextId else gap.rightFuelEntryId
                    )
                    gapDao.update(gap.at(placement).toEntity())
                }
            }

            val attFiles = attachmentDao?.getFileNamesForEntry(entryId).orEmpty()
            if (attFiles.isNotEmpty() && pendingDeletionDao != null) {
                val now = currentTimeMillis()
                pendingDeletionDao.insertAll(attFiles.map { PendingFileDeletion(it, now) })
            }
            fuelDao.deleteEntry(entryId)
            FuelEntryDeletionResult.Deleted
        }
    }.also { result ->
        if (result == FuelEntryDeletionResult.Deleted) {
            flushPendingFileDeletions()
        }
    }

    private suspend fun validateAttachmentLimitInTransaction(
        entryId: Long,
        changes: AttachmentSaveChanges
    ) {
        if (changes.stagedAdditions.isEmpty()) return
        val dao = attachmentDao
        if (dao == null) {
            if (changes.stagedAdditions.size > AttachmentPolicy.MAX_PER_ENTRY) {
                throw AttachmentLimitExceededException()
            }
            return
        }
        val existing = if (entryId == 0L) emptyList() else dao.getForEntry(entryId)
        val removedSet = changes.removedIds.toSet()
        val keptCount = existing.count { it.id !in removedSet }
        if (keptCount + changes.stagedAdditions.size > AttachmentPolicy.MAX_PER_ENTRY) {
            throw AttachmentLimitExceededException()
        }
    }

    private suspend fun applyAttachmentChangesInTransaction(
        entryId: Long,
        changes: AttachmentSaveChanges,
        newlyPromotedOut: MutableList<String>
    ) {
        if (changes.stagedAdditions.isEmpty() && changes.removedIds.isEmpty()) return
        val dao = attachmentDao ?: return
        val existing = dao.getForEntry(entryId)
        val removedSet = changes.removedIds.toSet()
        val kept = existing.filterNot { it.id in removedSet }
        val removed = existing.filter { it.id in removedSet }
        if (kept.size + changes.stagedAdditions.size > AttachmentPolicy.MAX_PER_ENTRY) {
            throw AttachmentLimitExceededException()
        }
        if (removed.isNotEmpty()) {
            val now = currentTimeMillis()
            pendingDeletionDao?.insertAll(removed.map { PendingFileDeletion(it.fileName, now) })
            dao.deleteByIds(removed.map { it.id })
        }
        if (changes.stagedAdditions.isNotEmpty()) {
            promoteIntoOut(changes, newlyPromotedOut)
            val startOrder = (kept.maxOfOrNull { it.sortOrder } ?: -1) + 1
            val entities = changes.stagedAdditions.mapIndexed { index, staged ->
                staged.toDomain(fuelEntryId = entryId, sortOrder = startOrder + index).toEntity()
            }
            dao.insertAll(entities)
        }
    }

    private fun promoteIntoOut(
        changes: AttachmentSaveChanges,
        newlyPromotedOut: MutableList<String>
    ) {
        val store = attachmentStore ?: return
        if (changes.stagedAdditions.isEmpty()) return
        if (changes.stagedAdditions.size > AttachmentPolicy.MAX_PER_ENTRY) {
            throw AttachmentLimitExceededException()
        }
        for (staged in changes.stagedAdditions) {
            val moved = store.promoteStaged(staged.fileName)
            if (moved) {
                newlyPromotedOut.add(staged.fileName)
            }
        }
    }

    private fun rollbackPromotionToStaging(newlyPromoted: List<String>) {
        val store = attachmentStore ?: return
        newlyPromoted.forEach { store.restoreToStaged(it) }
    }

    suspend fun flushPendingFileDeletions() {
        val store = attachmentStore ?: return
        val dao = pendingDeletionDao ?: return
        val pending = dao.getAll()
        if (pending.isEmpty()) return
        val deleted = pending.filter { store.deleteStored(it.fileName) }.map { it.fileName }
        if (deleted.isNotEmpty()) {
            dao.deleteAll(deleted)
        }
    }

    private fun GapPlacementReview.accepts(selection: GapPlacementSelection?): Boolean =
        selection?.review == this &&
            selection.placementsByGapId.keys == gaps.map { it.id }.toSet() &&
            selection.placementsByGapId.values.all { it in placements } &&
            gaps.all { gap ->
                val placement = selection.placementsByGapId.getValue(gap.id)
                GapBounds(
                    entries.firstOrNull { it.id == placement.leftEntryId },
                    entries.firstOrNull { it.id == placement.rightEntryId }
                ).validate(gap.dateMillis, gap.startOdometerKm, gap.endOdometerKm).first == null
            }

    private fun RefuellingGap.references(entryId: Long): Boolean =
        leftFuelEntryId == entryId || rightFuelEntryId == entryId || associatedFuelEntryId == entryId

    private fun RefuellingGap.at(placement: GapPlacement, association: Long? = associatedFuelEntryId): RefuellingGap = copy(
        leftFuelEntryId = placement.leftEntryId,
        rightFuelEntryId = placement.rightEntryId,
        associatedFuelEntryId = association?.takeIf { it == placement.rightEntryId }
    )

    // Only History edits these details. Fuel edits supply the reason and notes.
    private fun RefuellingGap.withSavedDetails(saved: RefuellingGap?): RefuellingGap =
        if (saved == null) this else copy(
            dateMillis = saved.dateMillis,
            startOdometerKm = saved.startOdometerKm,
            endOdometerKm = saved.endOdometerKm
        )

    private suspend fun validate(gap: RefuellingGap, previous: RefuellingGap? = null) {
        val placementChanged = previous == null || previous.leftFuelEntryId != gap.leftFuelEntryId ||
            previous.rightFuelEntryId != gap.rightFuelEntryId
        require(gap.id >= 0) { "Gap ID must be nonnegative." }
        require(vehicleDao.getVehicleById(gap.vehicleId) != null) { "Vehicle not found." }
        require(
            gap.associatedFuelEntryId == null || gap.associatedFuelEntryId == gap.rightFuelEntryId
        ) { "An associated gap must be placed immediately before its fuel entry." }

        val entries = fuelDao.getEntriesForVehicleChronology(gap.vehicleId)
        val effective = GapNeighbours(entries.map { it.toDomain() }).resolve(gap)
        val bounds = GapBounds(
            entries.firstOrNull { it.id == effective.leftFuelEntryId }?.toDomain(),
            entries.firstOrNull { it.id == effective.rightFuelEntryId }?.toDomain()
        )
        val errors = bounds.validate(
            gap.dateMillis, gap.startOdometerKm, gap.endOdometerKm,
            previous = previous?.takeUnless { placementChanged }
        )
        require(errors.first == null) { errors.first.orEmpty() }
        if (entries.isEmpty()) {
            require(gap.leftFuelEntryId == null && gap.rightFuelEntryId == null) {
                "A gap on an empty history cannot reference fuel entries."
            }
            return
        }

        val indexById = entries.mapIndexed { index, entry -> entry.id to index }.toMap()
        val leftIndex = gap.leftFuelEntryId?.let { indexById[it] }
        val rightIndex = gap.rightFuelEntryId?.let { indexById[it] }
        require(gap.leftFuelEntryId == null || leftIndex != null) { "Left placement anchor is missing or belongs to another vehicle." }
        require(gap.rightFuelEntryId == null || rightIndex != null) { "Right placement anchor is missing or belongs to another vehicle." }
        require(gap.leftFuelEntryId != null || gap.rightFuelEntryId != null) {
            "Choose a placement in the existing history."
        }

        if (leftIndex != null && rightIndex != null) {
            require(leftIndex < rightIndex) { "Gap anchors are out of chronological order." }
            if (placementChanged) {
                require(rightIndex == leftIndex + 1) { "Choose an adjacent placement boundary." }
            }
        } else if (placementChanged && leftIndex == null) {
            require(rightIndex == 0) { "A before-history gap must anchor to the first entry." }
        } else if (placementChanged && rightIndex == null) {
            require(leftIndex == entries.lastIndex) { "An after-history gap must anchor to the latest entry." }
        }
    }
}
