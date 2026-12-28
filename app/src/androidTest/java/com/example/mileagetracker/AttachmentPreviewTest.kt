package com.example.mileagetracker

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mileagetracker.ui.fuel.AttachmentPreview
import com.example.mileagetracker.ui.fuel.AttachmentPreviewDialog
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AttachmentPreviewTest {
    @get:Rule val compose = createComposeRule()
    private val files = mutableListOf<File>()

    private fun open(remove: ((Int) -> Unit)?) {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val images = List(3) { index ->
            val file = File.createTempFile("preview", ".png", cache)
            files.add(file)
            val bitmap = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            AttachmentPreview(file.path, "Size $index")
        }
        compose.setContent {
            AttachmentPreviewDialog(images, initialIndex = 1, onDismiss = {}, onRemove = remove)
        }
        compose.onNodeWithText("Attachment 2 of 3").assertIsDisplayed()
    }

    private fun photo(number: Int): SemanticsNodeInteraction {
        val label = "Attachment $number"
        compose.waitUntil(5000) {
            compose.onAllNodes(hasContentDescription(label)).fetchSemanticsNodes().isNotEmpty()
        }
        return compose.onNodeWithContentDescription(label).assertIsDisplayed()
    }

    @Test
    fun previewHandlesInvalidStartShrinkingListAndEmptyList() {
        val first = AttachmentPreview("missing-first", "First receipt")
        val last = AttachmentPreview("missing-last", "Last receipt")
        val images = mutableStateOf(listOf(first, last))
        var removed = -1
        compose.setContent {
            AttachmentPreviewDialog(images.value, initialIndex = 9, onDismiss = {}, onRemove = { removed = it })
        }
        compose.onNodeWithText("Last receipt").assertIsDisplayed()
        compose.runOnIdle { images.value = listOf(first) }
        compose.onNodeWithText("First receipt").assertIsDisplayed()
        compose.onNodeWithText("Remove").performClick()
        compose.runOnIdle {
            assertEquals(0, removed)
            images.value = emptyList()
        }
        compose.onNodeWithContentDescription("Close preview").assertDoesNotExist()
    }

    @Test
    fun viewSwipesBothWaysWithoutRemoval() {
        open(null)
        photo(2).performTouchInput { swipeLeft() }
        compose.onNodeWithText("Attachment 3 of 3").assertIsDisplayed()
        photo(3).performTouchInput { swipeRight() }
        compose.onNodeWithText("Size 1").assertIsDisplayed()
        compose.onNodeWithText("Remove").assertDoesNotExist()
    }

    @Test
    fun doubleTapSwitchesBetweenPanningAndPaging() {
        open(null)
        photo(2).performTouchInput { doubleClick() }
        photo(2).performTouchInput { swipeLeft() }
        compose.onNodeWithText("Attachment 2 of 3").assertIsDisplayed()
        photo(2).performTouchInput { doubleClick() }
        photo(2).performTouchInput { swipeLeft() }
        compose.onNodeWithText("Attachment 3 of 3").assertIsDisplayed()
    }

    @Test
    fun removeUsesVisiblePhotoAfterSwipe() {
        var removed = -1
        open { removed = it }
        photo(2).performTouchInput { swipeRight() }
        compose.onNodeWithText("Attachment 1 of 3").assertIsDisplayed()
        compose.onNodeWithText("Remove").performClick()
        compose.runOnIdle { assertEquals(0, removed) }
    }

    @After fun cleanup() {
        files.forEach { it.delete() }
    }
}
