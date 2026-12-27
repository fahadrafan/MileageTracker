package com.example.mileagetracker

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.ui.components.section.AdditionalInputsSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AdditionalInputsSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private val scroll = ScrollState(0)

    private fun showForm(above: Dp, initiallyOpen: Boolean = false) {
        compose.setContent {
            val actions = remember { BringIntoViewRequester() }
            var expanded by remember { mutableStateOf(initiallyOpen) }
            Column(Modifier.height(240.dp).verticalScroll(scroll)) {
                Spacer(Modifier.height(above))
                AdditionalInputsSection(
                    expanded = expanded,
                    onToggle = { expanded = !expanded },
                    onExpanded = { actions.bringIntoView() },
                    hasPopulatedData = false
                ) {
                    Spacer(Modifier.height(32.dp))
                    Text("Refuelling Gap")
                }
                Text("Cancel", Modifier.height(48.dp).bringIntoViewRequester(actions))
                Spacer(Modifier.height(120.dp))
            }
        }
    }

    @Test
    fun tapRevealsActionsWithoutScrollingPastTheHeader() {
        showForm(180.dp)
        val header = compose.onNodeWithContentDescription("Additional inputs")
        header.performClick()
        compose.onNodeWithText("Refuelling Gap").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        header.assertIsDisplayed()
        compose.runOnIdle { assertTrue(scroll.value in 1 until scroll.maxValue) }
    }

    @Test
    fun noScrollWhenExpandedContentAlreadyFits() {
        showForm(12.dp)
        compose.onNodeWithContentDescription("Additional inputs").performClick()
        compose.onNodeWithText("Refuelling Gap").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, scroll.value) }
    }

    @Test
    fun restoringAnOpenSectionPreservesScrollPosition() {
        showForm(180.dp, initiallyOpen = true)
        compose.runOnIdle { assertEquals(0, scroll.value) }
    }
}
