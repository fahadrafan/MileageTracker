package com.example.mileagetracker.ui.fuel

import androidx.lifecycle.SavedStateHandle
import com.example.mileagetracker.data.repository.AttachmentSaveChanges
import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.attachment.StagedAttachment
import com.example.mileagetracker.domain.fuel.FuelField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Owns private photo references across picker recreation and explicit discard. */
internal class FuelAttachmentDrafts(
    private val _uiState: MutableStateFlow<FuelEntryUiState>,
    private val attachmentStore: AttachmentStore?,
    private val pickerState: SavedStateHandle?
) {
    private val removedAttachmentIds = mutableSetOf<String>()
    private var saveCommitted = false
    private var isCleared = false
    var pendingCameraFileName: String? = null
    private var abandonedCapture: String? = null
    var onDiscardCameraFile: ((String) -> Unit)? = null
        set(value) {
            field = value
            // The picker registers its cleaner only after draft restoration completes.
            if (value != null) {
                abandonedCapture?.let(value)
                abandonedCapture = null
            }
        }

    fun markCommitted() {
        saveCommitted = true
    }

    fun resetRemovals() = removedAttachmentIds.clear()

    fun changes(state: FuelEntryUiState) = AttachmentSaveChanges(
        stagedAdditions = state.attachments.mapNotNull { it.staged },
        removedIds = removedAttachmentIds.toList()
    )

    fun beginPicker(
        vehicleId: Long,
        cameraFileName: String?,
        editingEntryId: Long?,
        editOrder: List<FuelField>
    ): Boolean {
        val state = _uiState.value
        if (state.restoringPickerDraft || pickerState?.contains(FuelPickerDraft.KEY) == true) return false
        if (pickerState != null) {
            val draft = FuelPickerDraft.capture(
                state, vehicleId, editingEntryId, cameraFileName, editOrder, removedAttachmentIds
            )
            val encoded = Json.encodeToString(draft)
            // Keep the saved-state bundle small even if a long note was pasted.
            if (encoded.length > 64 * 1024) {
                onAttachmentError("Please shorten the refuelling gap notes before adding a photo.")
                return false
            }
            pickerState[FuelPickerDraft.KEY] = encoded
        }
        pendingCameraFileName = cameraFileName
        _uiState.update { it.copy(pickerPending = true) }
        return true
    }

    fun finishPicker() {
        pendingCameraFileName = null
        pickerState?.remove<String>(FuelPickerDraft.KEY)
        _uiState.update { it.copy(pickerPending = false) }
    }

    private fun readPickerDraft() = pickerState?.get<String>(FuelPickerDraft.KEY)?.let {
        runCatching { Json.decodeFromString<FuelPickerDraft>(it) }.getOrNull()
    }

    // Only an explicit exit or a rejected draft establishes abandonment. A stopped
    // Activity's onCleared alone cannot tell us whether a picker result is coming.
    fun abandonPickerDraft() {
        val draft = readPickerDraft()
        val capture = pendingCameraFileName ?: draft?.cameraFileName
        finishPicker()
        draft?.staged?.forEach { attachmentStore?.discardStaged(it.fileName) }
        if (capture != null) {
            val cleaner = onDiscardCameraFile
            if (cleaner != null) cleaner(capture) else abandonedCapture = capture
        }
    }

    // Load the original entry first so edit precision, gap identity and stored images
    // come from Room. Register the result launcher only after this overlay is complete.
    suspend fun restorePickerDraft(vehicleId: Long, editingEntryId: Long?, onRestore: (List<FuelField>) -> Unit) {
        if (!_uiState.value.restoringPickerDraft) return
        try {
            val draft = readPickerDraft()
            if (draft == null || draft.vehicleId != vehicleId || draft.entryId != editingEntryId) {
                abandonPickerDraft()
                onAttachmentError("Could not restore this draft. Please check the entry and attach the photo again.")
                return
            }
            val recovered = withContext(Dispatchers.IO) {
                draft.staged.filter {
                    val valid = attachmentStore?.isStagedAttachmentValid(it) == true
                    if (!valid) attachmentStore?.discardStaged(it.fileName)
                    valid
                }
            }
            pendingCameraFileName = draft.cameraFileName
            val storedIds = _uiState.value.attachments.map { it.id }.toSet()
            removedAttachmentIds.addAll(draft.removedIds.intersect(storedIds))
            _uiState.update { draft.applyTo(it, recovered).copy(pickerPending = true) }
            onRestore(draft.editOrder)
        } finally {
            _uiState.update { it.copy(restoringPickerDraft = false) }
        }
    }

    fun onAttachmentProcessingStarted(count: Int) {
        if (count <= 0) return
        _uiState.update {
            it.copy(
                pendingAttachmentCount = it.pendingAttachmentCount + count
            )
        }
    }

    fun onAttachmentProcessingFinished(count: Int = 1) {
        if (count <= 0) return
        _uiState.update {
            it.copy(
                pendingAttachmentCount = (it.pendingAttachmentCount - count).coerceAtLeast(0)
            )
        }
    }

    fun onAttachmentStaged(staged: StagedAttachment) {
        if (isCleared || saveCommitted) {
            attachmentStore?.discardStaged(staged.fileName)
            return
        }
        val current = _uiState.value.attachments
        if (current.size >= AttachmentPolicy.MAX_PER_ENTRY) {
            attachmentStore?.discardStaged(staged.fileName)
            onAttachmentError("You can attach up to ${AttachmentPolicy.MAX_PER_ENTRY} images per fuel entry.")
            return
        }
        val item = staged.toItem()
        _uiState.update {
            it.copy(
                attachments = it.attachments + item
            )
        }
    }

    fun onAttachmentError(message: String) {
        _uiState.update { state ->
            val combined = if (state.attachmentError.isNullOrBlank()) {
                message
            } else if (message in state.attachmentError) {
                state.attachmentError
            } else {
                "${state.attachmentError}\n$message"
            }
            state.copy(attachmentError = combined)
        }
    }

    fun clearAttachmentError() {
        _uiState.update { it.copy(attachmentError = null) }
    }

    fun removeAttachment(item: AttachmentItemUi) {
        val state = _uiState.value
        if (state.isSaving || state.saveSuccessful || state.saveWarning != null || item !in state.attachments) return
        if (item.isStaged) {
            attachmentStore?.discardStaged(item.fileName)
        } else {
            removedAttachmentIds.add(item.id)
        }
        _uiState.update { state ->
            state.copy(
                attachments = state.attachments.filterNot { it.id == item.id },
                attachmentError = null
            )
        }
    }

    fun discardUnsavedAttachments() {
        if (saveCommitted) return
        val stagedFiles = _uiState.value.attachments.filter { it.isStaged }.map { it.fileName }
        stagedFiles.forEach { attachmentStore?.discardStaged(it) }
    }

    fun onCleared() {
        isCleared = true
        // A stopped Activity can be destroyed while the external picker still owns the
        // capture. The restored screen takes over cleanup, or startup expires abandoned files.
        if (pickerState?.contains(FuelPickerDraft.KEY) == true) {
            onDiscardCameraFile = null
            return
        }
        pendingCameraFileName?.let { fileName ->
            pendingCameraFileName = null
            onDiscardCameraFile?.invoke(fileName)
        }
        onDiscardCameraFile = null
        discardUnsavedAttachments()
    }
}
