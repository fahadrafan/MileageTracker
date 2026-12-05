package com.example.mileagetracker

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

class VehicleDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun launcherOpensVehicleFormWithFuelAndVehicleTypeSelectors() {
        compose.onNodeWithContentDescription("Add Vehicle").performClick()

        compose.onNodeWithText("Vehicle Name", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Fuel Type", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Vehicle Type", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
    }
}
