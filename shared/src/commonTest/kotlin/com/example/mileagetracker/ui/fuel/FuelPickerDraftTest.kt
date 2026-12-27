package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.domain.attachment.StagedAttachment
import com.example.mileagetracker.domain.fuel.FuelCalculator
import com.example.mileagetracker.domain.fuel.FuelField
import com.example.mileagetracker.domain.model.RefuellingGapReason
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FuelPickerDraftTest {
    private val photo = StagedAttachment("new", "new.jpg", "image/jpeg", 321, 456, "hash", 1)
    private val form = FuelEntryUiState(
        refillDateText = "26/12/2026", odometer = "1234.50", amountPaid = "1000",
        fuelPrice = "100.00", fuelQuantity = "10", fullTank = true,
        isAdditionalInputsExpanded = true, hasRefuellingGap = true,
        gapReason = RefuellingGapReason.SERVICING, gapNotes = "Receipt #1"
    )

    private fun roundTrip(draft: FuelPickerDraft) =
        Json.decodeFromString<FuelPickerDraft>(Json.encodeToString(draft))

    @Test
    fun firstCameraCaptureRestoresExactTextAndFilenameBeforeReceivingThePhoto() {
        val pending = FuelPickerDraft.capture(form, 1, null, "receipt_first.jpg", emptyList(), emptySet())
        val restored = roundTrip(pending)
        assertEquals("receipt_first.jpg", restored.cameraFileName)
        assertEquals(form, restored.applyTo(FuelEntryUiState(), emptyList()))
    }

    @Test
    fun editKeepsDraftRemovalAndStagedPhotoWithoutReplayingASave() {
        val kept = AttachmentItemUi("a", "a.jpg", 100, isStaged = false)
        val removed = AttachmentItemUi("b", "b.jpg", 100, isStaged = false)
        val loaded = FuelEntryUiState(attachments = listOf(kept, removed), lastOdometer = "900")
        val before = form.copy(attachments = listOf(kept, photo.toItem()), isSaving = true, showUpiConfirmation = true)
        val snapshot = roundTrip(FuelPickerDraft.capture(before, 1, 42, null, emptyList(), setOf("b")))
        assertNull(snapshot.cameraFileName)
        val restored = snapshot.applyTo(loaded, snapshot.staged)
        assertEquals(listOf(kept, photo.toItem()), restored.attachments)
        assertEquals("900", restored.lastOdometer)
        assertFalse(restored.isSaving)
        assertFalse(restored.showUpiConfirmation)
        assertNull(restored.attachmentError)
    }

    @Test
    fun missingFileLeavesTheFormUsableWithAnExplicitWarning() {
        val draft = form.copy(attachments = listOf(photo.toItem()))
        val saved = roundTrip(FuelPickerDraft.capture(draft, 1, null, null, emptyList(), emptySet()))
        val restored = saved.applyTo(FuelEntryUiState(), emptyList())
        assertEquals(form.odometer, restored.odometer)
        assertTrue(restored.attachments.isEmpty())
        assertTrue(restored.attachmentError.orEmpty().contains("attach it again"))
    }

    @Test
    fun calculatorRetainsTheLastEditedPairAfterPickerReturn() {
        val original = FuelCalculator()
        original.onEdit(FuelField.PRICE, "", "100", "")
        original.onEdit(FuelField.QUANTITY, "", "100", "10")
        val saved = roundTrip(FuelPickerDraft.capture(form, 1, null, null, original.editOrder(), emptySet()))
        val calculator = FuelCalculator().apply { restoreEditOrder(saved.editOrder) }
        val calculation = calculator.onEdit(FuelField.QUANTITY, "1000", "100", "12")
        assertEquals(FuelField.AMOUNT, calculation?.field)
        assertEquals(1200.0, calculation?.value)
    }
}
