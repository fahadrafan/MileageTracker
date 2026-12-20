package com.example.mileagetracker

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.mileagetracker.ui.dashboard.FullTankBadge
import org.junit.Rule
import org.junit.Test

class FullTankBadgeTest {
    @get:Rule
    val compose = createComposeRule()

    private fun showBadge() {
        compose.setContent {
            var expanded by remember { mutableStateOf(false) }
            // Exercise the default timeout independently of the device's accessibility settings.
            CompositionLocalProvider(LocalAccessibilityManager provides null) {
                FullTankBadge(
                    entryDate = "19-Dec-26",
                    expanded = expanded,
                    reopenNonce = 0,
                    onToggle = { expanded = !expanded },
                    onDismiss = { expanded = false }
                )
            }
        }
    }

    @Test
    fun badgeStaysVisibleAndBothBadgeAndBubbleCanDismiss() {
        showBadge()
        val badge = compose.onNodeWithText("F")
        val bubble = compose.onNodeWithText("Full Tank fill")
        bubble.assertDoesNotExist()
        badge.assertIsDisplayed().performClick()
        bubble.assertIsDisplayed()
        badge.assertIsDisplayed().performClick()
        bubble.assertDoesNotExist()
        badge.performClick()
        bubble.assertIsDisplayed().performClick()
        bubble.assertDoesNotExist()
        badge.assertIsDisplayed()
    }

    @Test
    fun bubbleOutlastsOldFiveSecondTimerAndClosesAfterTenSeconds() {
        showBadge()
        compose.onNodeWithText("F").performClick()
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(6_000)
        compose.onNodeWithText("Full Tank fill").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(4_500)
        compose.onNodeWithText("Full Tank fill").assertDoesNotExist()
        compose.onNodeWithText("F").assertIsDisplayed()
    }
}
