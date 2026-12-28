package com.example.mileagetracker.ui.fuel

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FuelEntryModeTest {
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
