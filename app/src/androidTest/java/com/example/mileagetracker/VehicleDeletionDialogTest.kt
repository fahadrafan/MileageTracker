package com.example.mileagetracker

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.mileagetracker.ui.vehicle.VehicleDeletionDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VehicleDeletionDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun deleteWaitsForCountAndShowsTheSelectedVehiclesImages() {
        val count = mutableStateOf<Int?>(null)
        var confirmations = 0
        compose.setContent {
            VehicleDeletionDialog("QA Car", count.value, onConfirm = { confirmations++ }, onDismiss = {})
        }

        compose.onNodeWithText("Delete Vehicle?").assertIsDisplayed()
        compose.onNodeWithText("Vehicle: QA Car").assertIsDisplayed()
        compose.onNodeWithText("• Fuel history").assertIsDisplayed()
        compose.onNodeWithText("• Mileage statistics").assertIsDisplayed()
        compose.onNodeWithText("Checking for attached images…").assertIsDisplayed()
        compose.onNodeWithText("Delete").assertIsNotEnabled()

        compose.runOnIdle { count.value = 2 }
        compose.onNodeWithText("Checking for attached images…").assertDoesNotExist()
        compose.onNodeWithText("Deleting this vehicle will also permanently delete 2 attached images from Fuel Garage.")
            .assertIsDisplayed()
        compose.onNodeWithText("Delete").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, confirmations) }
    }

    @Test
    fun vehicleWithoutImagesCanBeCancelledWithoutDeleting() {
        var dismissals = 0
        compose.setContent {
            VehicleDeletionDialog("QA Spare", 0, onConfirm = { error("Unexpected delete") }, onDismiss = { dismissals++ })
        }

        compose.onNodeWithText("Vehicle: QA Spare").assertIsDisplayed()
        compose.onNodeWithText("attached image", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Delete").assertIsEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(1, dismissals) }
    }
}
