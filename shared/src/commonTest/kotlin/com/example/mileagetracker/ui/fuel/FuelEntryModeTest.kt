package com.example.mileagetracker.ui.fuel

import com.example.mileagetracker.data.preferences.model.Currency
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FuelEntryModeTest {
    @Test
    fun onlyAddCanOfferUpiWhenEligible() {
        assertTrue(FuelEntryMode.ADD.canOfferUpi(Currency.INR, true, true))
        assertFalse(FuelEntryMode.EDIT.canOfferUpi(Currency.INR, true, true))
        assertFalse(FuelEntryMode.VIEW.canOfferUpi(Currency.INR, true, true))
        assertFalse(FuelEntryMode.ADD.canOfferUpi(Currency.INR, false, true))
        assertFalse(FuelEntryMode.ADD.canOfferUpi(Currency.INR, true, false))
    }

    @Test
    fun onlyReadyAddAndEditAcceptChanges() {
        for (mode in FuelEntryMode.entries) {
            assertFalse(mode.canWrite(FuelEntryLoadState.LOADING))
            assertFalse(mode.canWrite(FuelEntryLoadState.UNAVAILABLE))
        }
        assertFalse(FuelEntryMode.VIEW.canWrite(FuelEntryLoadState.READY))
        assertTrue(FuelEntryMode.ADD.canWrite(FuelEntryLoadState.READY))
        assertTrue(FuelEntryMode.EDIT.canWrite(FuelEntryLoadState.READY))
    }
}
