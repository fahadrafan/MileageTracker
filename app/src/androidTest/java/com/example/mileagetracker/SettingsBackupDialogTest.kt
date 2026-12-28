package com.example.mileagetracker

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mileagetracker.backup.AndroidBackupArchiveService
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.ui.settings.SettingsScreen
import com.example.mileagetracker.ui.settings.SettingsViewModel
import org.junit.After
import org.junit.Rule
import org.junit.Test

class SettingsBackupDialogTest {
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, FuelGarageDatabase::class.java).build()

    @After
    fun closeDatabase() = database.close()

    @Test
    fun excludingImagesRequiresConfirmationAndResetsForTheNextExport() {
        val container = AppContainer(database)
        val model = SettingsViewModel(
            container.preferencesRepository,
            container.backupAndRestoreManager,
            AndroidBackupArchiveService("test", "Android")
        )
        compose.setContent { SettingsScreen(model) {} }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Export Backup"))
        compose.onNodeWithText("Export Backup").performClick()
        compose.onNodeWithText("Export Backup ZIP").performClick()
        compose.onNodeWithText("Include images").performClick()
        compose.onNodeWithText("Exclude images").performClick()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Export Backup ZIP").performClick()
        compose.onNodeWithText("Include images").performClick()
        compose.onNodeWithText("Exclude images from this backup?").assertIsDisplayed()
        compose.onNodeWithText("Keep images").performClick()
        compose.onNodeWithText("Export Backup ZIP?").assertIsDisplayed()
    }
}
