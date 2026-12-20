package com.example.mileagetracker

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextRange
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.domain.model.FuelEntry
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
    fun rejectedTypingAndPasteKeepCursorInTheMiddleOfTheReading() {
        compose.setContent {
            HistoryGapDialog(
                existingGap = null,
                entriesAscending = emptyList(),
                distanceUnit = DistanceUnit.KM,
                onDismiss = {},
                onSave = { _, _, _, _, _, _ -> }
            )
        }
        val field = compose.onNodeWithText("Start odometer (optional)")
        field.performClick().performTextReplacement("12")
        field.performTextInputSelection(TextRange(1))
        for (invalid in listOf("*", "34+5")) {
            field.performTextInput(invalid)
            field.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(1)))
        }
        field.performTextInput(".")
        compose.onNodeWithText("1.2").assertIsDisplayed()
        for (label in listOf("Start odometer (optional)", "End odometer (optional)")) {
            val reading = compose.onNodeWithText(label)
            reading.performClick().performTextReplacement("999999.99")
            reading.performTextInput("1")
            reading.performTextReplacement("200000000000000000000000")
            reading.assert(hasText("999999.99"))
            reading.performTextReplacement("")
        }
    }

    @Test
    fun newGapBetweenHistoricalFillsOpensInTheirMonthWithNoSelection() {
        val start = java.time.LocalDate.of(2024, 2, 10)
            .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val left = FuelEntry(1, 1, start, 1000.0, 500.0, 100.0, 5.0, false)
        val right = left.copy(id = 2, dateMillis = start + 86400000L, odometerKm = 1200.0)
        compose.setContent {
            HistoryGapDialog(
                existingGap = null,
                entriesAscending = listOf(left, right),
                distanceUnit = DistanceUnit.KM,
                onDismiss = {},
                onSave = { _, _, _, _, _, _ -> }
            )
        }
        compose.onNodeWithText("After ", substring = true).performClick()
        compose.onNodeWithText(" – ", substring = true).performClick()
        compose.onNodeWithContentDescription("Select Date").performClick()
        compose.onNodeWithText("OK").assertIsNotEnabled()
        // Material exposes the full date in the day button's merged semantics.
        compose.onNode(hasText("10", substring = true) and hasText("2024", substring = true))
            .assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithText("OK").assertIsEnabled()
    }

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
        compose.onNodeWithText("Date (optional)").performClick()
        compose.onNodeWithText("DDMMYY or DD/MM/YYYY").assertIsDisplayed()
        compose.onNodeWithText("Date (optional)").performTextReplacement("31/02/2024")
        compose.onNodeWithText("Start odometer (optional)").performClick()
        compose.onNodeWithText("Invalid date").assertDoesNotExist()
        compose.onNodeWithText("Add Gap").performClick()
        compose.onNodeWithText("Invalid date").assertIsDisplayed()
        compose.runOnIdle { assertFalse(saved) }
        compose.onNodeWithText("31/02/2024").performTextReplacement("")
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
