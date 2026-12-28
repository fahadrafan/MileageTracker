package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import com.example.mileagetracker.domain.attachment.StagedAttachment
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.utils.UnitConverter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FuelEntryHelpersTest {
    private val form = FuelEntryUiState(
        refillDateText = "01/01/2024",
        odometer = "100.00",
        amountPaid = "30",
        fuelPrice = "6.00",
        fuelQuantity = "5.00"
    )

    private fun validator(state: FuelEntryUiState) = FuelEntryValidator(
        state, DistanceUnit.MILES, FuelUnit.IMPERIAL_GALLONS, MileageUnit.MPG_UK, Currency.GBP
    )

    @Test
    fun onlyChangedEditFieldsConvertFromDisplayUnits() {
        val saved = FuelEntry(
            id = 4, vehicleId = 1, dateMillis = 0, odometerKm = 160.934567,
            amountPaid = 30.0, fuelPrice = 1.31987, fuelQuantity = 22.73049, fullTank = true
        )
        val original = OriginalFuelValues(saved, form.odometer, form.fuelPrice, form.fuelQuantity)
        val unchanged = assertNotNull(validator(form).validate(original).inputs)
        assertEquals(saved.odometerKm, unchanged.odometer)
        assertEquals(saved.fuelPrice, unchanged.fuelPrice)
        assertEquals(saved.fuelQuantity, unchanged.fuelQuantity)

        val changed = assertNotNull(validator(form.copy(fuelQuantity = "6")).validate(original).inputs)
        assertEquals(unchanged.copy(fuelQuantity = UnitConverter.quantityToInternal(6.0, FuelUnit.IMPERIAL_GALLONS)), changed)
    }

    @Test
    fun invalidInputsReturnFieldErrorsTogetherWithoutProducingASave() {
        val result = validator(form.copy(
            refillDateText = "31/02/2024", odometer = "-1", amountPaid = "0", fuelPrice = "", fuelQuantity = "0"
        )).validate(null)
        assertNull(result.inputs)
        assertNotNull(result.state.dateError)
        assertNotNull(result.state.odometerError)
        assertNotNull(result.state.amountPaidError)
        assertNotNull(result.state.fuelPriceError)
        assertNotNull(result.state.fuelQuantityError)
    }

    @Test
    fun stagedImageRemovalNeverQueuesDeletionOfASavedPhoto() {
        val saved = AttachmentItemUi("saved", "saved.jpg", 100, isStaged = false)
        val state = MutableStateFlow(form.copy(attachments = listOf(saved)))
        val drafts = FuelAttachmentDrafts(state, null, null)
        val image = StagedAttachment("new", "new.jpg", "image/jpeg", 50, 100, "a".repeat(64), 0)
        drafts.onAttachmentStaged(image)
        drafts.removeAttachment(state.value.attachments.last())
        assertTrue(drafts.changes(state.value).removedIds.isEmpty())
        drafts.onAttachmentStaged(image)
        drafts.removeAttachment(saved)
        val changes = drafts.changes(state.value)
        assertEquals(listOf("saved"), changes.removedIds)
        assertEquals(listOf(image), changes.stagedAdditions)
        drafts.markCommitted()
        drafts.onAttachmentStaged(image.copy(id = "late", fileName = "late.jpg"))
        assertEquals(changes, drafts.changes(state.value))
    }

    @Test
    fun upiRequiresConfirmationAndKeepsTheSameOperationAcrossSaveRetries() = runBlocking {
        val state = MutableStateFlow(form)
        val active = MutableStateFlow(emptySet<String>())
        val upi = FuelUpiHandoff(state, this, null, active)
        upi.request()
        upi.showConfirmation(null)
        assertTrue(state.value.showUpiConfirmation)
        assertNull(upi.beginOperation())
        assertTrue(active.value.isEmpty())
        upi.confirm()
        assertFalse(state.value.showUpiConfirmation)
        val id = assertNotNull(upi.beginOperation())
        assertEquals(setOf(id), active.value)
        upi.finishOperation(id)
        assertTrue(active.value.isEmpty())
        assertEquals(id, upi.beginOperation())
        upi.markSaved(1L)
        upi.finishOperation(id)
        upi.resetIntent()
        assertNull(upi.beginOperation())
        assertTrue(upi.blocksSave)
    }
}
