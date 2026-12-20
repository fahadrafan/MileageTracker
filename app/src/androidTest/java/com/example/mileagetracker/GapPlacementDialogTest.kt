package com.example.mileagetracker

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.domain.model.FuelEntry
import com.example.mileagetracker.domain.model.GapPlacement
import com.example.mileagetracker.domain.model.GapPlacementReview
import com.example.mileagetracker.domain.model.GapPlacementSelection
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.ui.components.dialogs.GapPlacementDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GapPlacementDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val gap = RefuellingGap(id = 7, vehicleId = 1)
    private val entry = FuelEntry(
        vehicleId = 1, dateMillis = 0, odometerKm = 5000.0, amountPaid = 1000.0,
        fuelPrice = 100.0, fuelQuantity = 10.0, fullTank = true
    )
    private val firstFill = GapPlacementReview(listOf(gap), listOf(entry))
    private var confirmed: GapPlacementSelection? = null
    private var cancelled = false

    private fun show(review: GapPlacementReview = firstFill) {
        compose.setContent {
            GapPlacementDialog(
                review = review,
                distanceUnit = DistanceUnit.KM,
                onCancel = { cancelled = true },
                onConfirm = { confirmed = it }
            )
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun newFillCanBePlacedBeforeTheConflictingGapOnlyAfterAnExplicitChoice() {
        val first = entry.copy(id = 1, odometerKm = 1000.0)
        val pending = entry.copy(odometerKm = 1500.0)
        val after = gap.copy(leftFuelEntryId = first.id, startOdometerKm = 1600.0)
        val review = GapPlacementReview(listOf(after), listOf(first, pending))
        show(review)
        compose.waitUntilExactlyOneExists(hasText("Keep gap here"), timeoutMillis = 5000)
        compose.onNodeWithText("Keep gap here").assertIsNotEnabled()
        compose.onNodeWithText("Missing fuel records").performClick()
        compose.onNodeWithText(" – ", substring = true).performClick()
        compose.onNodeWithText("Keep gap here").assertIsNotEnabled()
        compose.onNodeWithText(" – ", substring = true).performClick()
        compose.onNodeWithText("After ", substring = true).performClick()
        compose.onNodeWithText("Keep gap here").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(GapPlacementSelection(review, mapOf(gap.id to GapPlacement(0, null))), confirmed)
        }
    }

    @Test
    fun firstFillRequiresAnExplicitChoiceAndSupportsBefore() {
        show()
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.onNodeWithText("Before this fuel entry").performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.runOnIdle {
            assertEquals(GapPlacementSelection(firstFill, mapOf(gap.id to GapPlacement(null, 0L))), confirmed)
        }
    }

    @Test
    fun changingChoiceToAfterUsesTheNewEntryAsLeftAnchor() {
        show()
        compose.onNodeWithText("Before this fuel entry").performClick()
        compose.onNodeWithText("After this fuel entry").performClick()
        compose.onNodeWithText("Confirm").performClick()
        compose.runOnIdle {
            assertEquals(GapPlacementSelection(firstFill, mapOf(gap.id to GapPlacement(0L, null))), confirmed)
        }
    }

    @Test
    fun placementMustFitTheRecordedOdometer() {
        show(firstFill.copy(gaps = listOf(gap.copy(startOdometerKm = 4900.0))))
        compose.onNodeWithText("After this fuel entry").performClick()
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.onNodeWithText("Before this fuel entry").performClick()
        compose.onNodeWithText("Confirm").assertIsEnabled()
    }

    @Test
    fun cancellationDoesNotConfirmAPendingChoice() {
        show()
        compose.onNodeWithText("After this fuel entry").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertTrue(cancelled)
            assertNull(confirmed)
        }
    }

    @Test
    fun multipleStandaloneGapsRetainDetailedReview() {
        show(firstFill.copy(gaps = listOf(gap, gap.copy(id = 8))))
        compose.onNodeWithText("Where are fuel records missing?").assertIsDisplayed()
        compose.onNodeWithText("Keep gaps here").assertIsNotEnabled()
    }

    @Test
    fun singleRemainingSavedEntryRetainsDetailedReview() {
        show(firstFill.copy(entries = listOf(entry.copy(id = 2))))
        compose.onNodeWithText("Where are fuel records missing?").assertIsDisplayed()
        compose.onNodeWithText("Keep gap here").assertIsNotEnabled()
    }
}
