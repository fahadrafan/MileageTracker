package com.example.mileagetracker

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextRange
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.domain.model.RefuellingGap
import com.example.mileagetracker.domain.model.RefuellingGapReason
import com.example.mileagetracker.ui.components.dialogs.HistoryGapDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class HistoryGapDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun existingGapDateIsPreselectedAndConfirmationKeepsTheLocalDay() {
        val localDate = java.time.LocalDate.of(2024, 2, 29)
            .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        var saved: Long? = null
        compose.setContent {
            HistoryGapDialog(
                existingGap = RefuellingGap(id = 1, vehicleId = 1, dateMillis = localDate),
                entriesAscending = emptyList(),
                distanceUnit = DistanceUnit.KM,
                onDismiss = {},
                onSave = { _, date, _, _, _, _ -> saved = date }
            )
        }
        compose.onNodeWithContentDescription("Select Date").performClick()
        compose.onNodeWithText("OK").assertIsEnabled().performClick()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals(localDate, saved) }
    }

    @Test
    fun invalidCompactDateDoesNotSaveAndClearingItRestoresOptionalDate() {
        var saved = false
        compose.setContent {
            HistoryGapDialog(
                existingGap = null,
                entriesAscending = emptyList(),
                distanceUnit = DistanceUnit.KM,
                onDismiss = {},
                onSave = { _, date, _, _, _, _ ->
                    assertEquals(null, date)
                    saved = true
                }
            )
        }
        compose.onNodeWithText("Date (optional, dd-MMM-yy)").performTextReplacement("31022024")
        compose.onNodeWithText("Add Gap").performClick()
        compose.onNodeWithText("Invalid date").assertIsDisplayed()
        compose.runOnIdle { assertFalse(saved) }
        compose.onNodeWithText("31022024").performTextReplacement("")
        compose.onNodeWithText("Add Gap").performClick()
        compose.runOnIdle { assertEquals(true, saved) }
    }

    @Test
    fun longReasonStartsAtFirstCharacterAndSurvivesHorizontalSwipe() {
        var savedReason: RefuellingGapReason? = null
        compose.setContent {
            HistoryGapDialog(
                existingGap = null,
                entriesAscending = emptyList(),
                distanceUnit = DistanceUnit.KM,
                onDismiss = {},
                onSave = { _, _, _, _, reason, _ -> savedReason = reason }
            )
        }

        val label = "Vehicle used by someone else"
        compose.onNodeWithText("No reason selected").performClick()
        compose.onNodeWithText(label).performClick()
        compose.onNodeWithText(label)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange.Zero))
            .performTouchInput { swipeLeft() }

        compose.onNodeWithText("No reason selected").assertDoesNotExist()
        compose.onNodeWithText("Add Gap").performClick()
        compose.runOnIdle {
            assertEquals(RefuellingGapReason.VEHICLE_USED_BY_SOMEONE_ELSE, savedReason)
        }
    }
}
