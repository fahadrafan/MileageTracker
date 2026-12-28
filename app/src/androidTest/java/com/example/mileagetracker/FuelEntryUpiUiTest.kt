package com.example.mileagetracker

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToNode
import com.example.mileagetracker.data.entity.FuelEntry
import com.example.mileagetracker.shared.ui.FuelGarageApp
import com.example.mileagetracker.utils.formatCurrency
import com.example.mileagetracker.ui.fuel.FuelEntryMode
import com.example.mileagetracker.ui.fuel.FuelEntryLoadState
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.mileagetracker.data.database.FuelGarageDatabase
import com.example.mileagetracker.data.entity.Vehicle
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.model.Currency
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.domain.model.VehicleType
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiAppLaunchRequest
import com.example.mileagetracker.domain.payment.UpiLaunchResult
import com.example.mileagetracker.ui.fuel.FuelEntryScreen
import com.example.mileagetracker.ui.fuel.FuelEntryViewModel
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class FuelEntryUpiUiTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var database: FuelGarageDatabase
    private lateinit var container: AppContainer
    private var launchCount = 0

    private val fakeLauncher = object : PaymentAppLauncher {
        override fun getAvailableApps(): List<UpiApp> = listOf(
            UpiApp("com.google.android.apps.nbu.paisa.user", "GPay"),
            UpiApp("com.phonepe.app", "PhonePe")
        )
        override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult {
            launchCount += 1
            return UpiLaunchResult.Launched
        }
    }

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, FuelGarageDatabase::class.java).build()
        container = AppContainer(database)
        launchCount = 0
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun createViewModel(currency: Currency?, mode: FuelEntryMode = FuelEntryMode.ADD): FuelEntryViewModel =
        FuelEntryViewModel(
            fuelRepository = container.fuelRepository,
            vehicleRepository = container.vehicleRepository,
            gapMutationService = container.refuellingGapMutationService,
            refuellingGapRepository = container.refuellingGapRepository,
            upiHandoffDao = container.upiHandoffDao,
            mode = mode
        ).apply {
            if (currency != null) setCurrency(currency)
        }

    @Test
    fun inrAddModeShowsCompactUpiRowAndCancelAndConfirmation() {
        runBlocking {
            database.vehicleDao().insert(
                Vehicle(id = 1L, name = "Car", type = VehicleType.CAR, currency = Currency.INR)
            )
        }
        val model = createViewModel(Currency.INR)
        compose.runOnIdle {
            model.updateOdometer("1000")
            model.updateAmountPaid("500")
            model.updateFuelPrice("100")
        }
        compose.setContent {
            FuelEntryScreen(
                viewModel = model,
                settings = AppSettings(upiAppLaunchEnabled = true),
                vehicleId = 1L,
                paymentAppLauncher = fakeLauncher,
                onBack = {}
            )
        }

        compose.onNodeWithText("Additional inputs").performScrollTo().performClick()
        compose.onNodeWithText("Save & UPI ↗").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()

        compose.onNodeWithText("Save & UPI ↗").performClick()
        compose.waitUntil(timeoutMillis = 5_000) {
            try {
                compose.onNodeWithText("Save and Open UPI App?").assertIsDisplayed()
                true
            } catch (_: AssertionError) {
                false
            }
        }
        compose.onNodeWithText(
            "cannot prefill the amount, open its scanner directly, or confirm payment",
            substring = true
        ).assertIsDisplayed()
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle {
            assertEquals(0, launchCount)
        }
    }

    @Test
    fun disabledSettingHidesUpiActionEvenForInr() {
        val model = createViewModel(Currency.INR)
        compose.setContent {
            FuelEntryScreen(
                viewModel = model,
                settings = AppSettings(upiAppLaunchEnabled = false),
                vehicleId = 1L,
                paymentAppLauncher = fakeLauncher,
                onBack = {}
            )
        }

        compose.onNodeWithText("Additional inputs").performScrollTo().performClick()
        compose.onNodeWithText("Save").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Save & UPI ↗").assertDoesNotExist()
    }

    @Test
    fun nonInrAddModeHidesUpiAction() {
        val model = createViewModel(Currency.USD)
        compose.setContent {
            FuelEntryScreen(
                viewModel = model,
                settings = AppSettings(upiAppLaunchEnabled = true),
                vehicleId = 1L,
                paymentAppLauncher = fakeLauncher,
                onBack = {}
            )
        }

        compose.onNodeWithText("Save").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save & UPI ↗").assertDoesNotExist()
    }

    @Test
    fun loadingCurrencyHidesUpiAction() {
        val model = createViewModel(null)
        compose.setContent {
            FuelEntryScreen(
                viewModel = model,
                settings = AppSettings(upiAppLaunchEnabled = true),
                vehicleId = 1L,
                paymentAppLauncher = fakeLauncher,
                onBack = {}
            )
        }

        compose.onNodeWithText("Save").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save & UPI ↗").assertDoesNotExist()
    }

    private fun seedEntry() = runBlocking {
        database.vehicleDao().insert(
            Vehicle(id = 1L, name = "Test Car", type = VehicleType.CAR, currency = Currency.INR)
        )
        database.fuelEntryDao().insert(
            FuelEntry(
                vehicleId = 1L, dateMillis = 1700000000000L, odometerKm = 1000.0,
                amountPaid = 500.0, fuelPrice = 100.0, fuelQuantity = 5.0, fullTank = false
            )
        )
    }

    private fun awaitText(text: String) {
        compose.waitUntil(5000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun recentFillAndHistoryOpenReadOnlyDetailsAndRefreshAfterUpdate() {
        seedEntry()
        compose.setContent { FuelGarageApp(container) }
        awaitText("Test Car")
        compose.onNodeWithText("Test Car").performClick()
        awaitText("Current Mileage")
        val entry = SemanticsMatcher("View fuel entry") {
            it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == "View fuel entry"
        }
        compose.waitUntil(5000) {
            compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().size == 1 &&
                compose.onAllNodes(hasText("Test Car")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(entry)
        compose.onNode(entry).performClick()
        awaitText("Fuel Entry Details")
        compose.onNodeWithText(formatCurrency(500.0, Currency.INR)).assertExists()
        compose.onNodeWithText("${formatCurrency(100.0, Currency.INR)}/L").assertExists()
        compose.onNodeWithText(String.format(Locale.getDefault(), "%.2f L", 5.0)).assertExists()
        compose.onNodeWithText(String.format(Locale.getDefault(), "%.2f km", 1000.0)).assertExists()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Select Date").assertDoesNotExist()
        listOf("Save", "Update", "Additional inputs", "Camera", "Gallery", "Save & UPI ↗").forEach {
            compose.onNodeWithText(it).assertDoesNotExist()
        }
        compose.onNodeWithText("Edit").performClick()
        awaitText("Edit Fuel Entry")
        compose.onNodeWithText("Full Tank").performScrollTo().performClick()
        compose.onNodeWithText("Update").performScrollTo().performClick()
        awaitText("Yes")
        compose.onNodeWithContentDescription("Back").performClick()
        awaitText("View All")
        compose.onNodeWithText("View All").performScrollTo().performClick()
        awaitText("Entry #1")
        compose.onNode(entry).performClick()
        awaitText("Fuel Entry Details")
        compose.onNodeWithText("Edit").performClick()
        awaitText("Edit Fuel Entry")
        compose.onNodeWithText("Full Tank").performScrollTo().performClick()
        compose.onNodeWithText("Discard").performScrollTo().performClick()
        awaitText("Yes")
    }

    @Test
    fun unavailableEntryOnlyOffersBack() {
        val model = createViewModel(null, FuelEntryMode.VIEW)
        var backCount = 0
        compose.setContent {
            FuelEntryScreen(
                viewModel = model,
                settings = AppSettings(),
                vehicleId = 1L,
                onBack = { backCount++ }
            )
        }
        compose.runOnIdle { model.loadEntry(1L, 99L) }
        awaitText("This fuel entry is unavailable.")
        compose.onNodeWithText("Edit").assertDoesNotExist()
        compose.onNodeWithText("Update").assertDoesNotExist()
        compose.onNodeWithText("Back").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, backCount) }
    }

    @Test
    fun inrEditModeHidesUpiAction() {
        val id = seedEntry()
        val model = createViewModel(Currency.INR, FuelEntryMode.EDIT)
        compose.runOnIdle { model.loadEntry(1L, id) }
        compose.waitUntil(5000) { model.uiState.value.loadState == FuelEntryLoadState.READY }
        compose.setContent {
            FuelEntryScreen(
                viewModel = model,
                settings = AppSettings(upiAppLaunchEnabled = true),
                vehicleId = 1L,
                paymentAppLauncher = fakeLauncher,
                onBack = {}
            )
        }

        compose.onNodeWithText("Additional inputs").performScrollTo().performClick()
        compose.onNodeWithText("Discard").assertIsDisplayed()
        compose.onNodeWithText("Update").assertIsDisplayed()
        compose.onNodeWithText("Save & UPI ↗").assertDoesNotExist()
    }

    @Test
    fun appPickerShowsCuratedAppsFirstAndExpandsOtherApps() {
        val model = createViewModel(Currency.INR)
        compose.runOnIdle {
            model.updateOdometer("1000")
            model.updateAmountPaid("500")
            model.updateFuelPrice("100")
        }
        val launcher = object : PaymentAppLauncher {
            override fun getAvailableApps(): List<UpiApp> = listOf(
                UpiApp("com.google.android.apps.nbu.paisa.user", "GPay", isPrimary = true),
                UpiApp("com.phonepe.app", "PhonePe", isPrimary = true),
                UpiApp("com.flipkart.android", "Flipkart", isPrimary = false)
            )
            override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult = UpiLaunchResult.Launched
        }
        compose.setContent {
            FuelEntryScreen(
                viewModel = model,
                settings = AppSettings(upiAppLaunchEnabled = true),
                vehicleId = 1L,
                paymentAppLauncher = launcher,
                onBack = {}
            )
        }
        compose.runOnIdle {
            runBlocking {
                database.vehicleDao().insert(
                    Vehicle(id = 1L, name = "Car", type = VehicleType.CAR, currency = Currency.INR)
                )
            }
            model.requestSaveAndPayUsingUpi(1L, hasLauncher = true)
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            try {
                compose.onNodeWithText("Save and Open UPI App?").assertIsDisplayed()
                true
            } catch (_: AssertionError) {
                false
            }
        }
        compose.runOnIdle {
            model.confirmSaveAndPayUsingUpi(1L, launcher)
        }

        compose.waitUntil(timeoutMillis = 5_000) {
            try {
                compose.onNodeWithText("Choose UPI App").assertIsDisplayed()
                true
            } catch (_: AssertionError) {
                false
            }
        }
        compose.onNodeWithText("GPay").assertIsDisplayed()
        compose.onNodeWithText("PhonePe").assertIsDisplayed()
        compose.onNodeWithText("Flipkart").assertDoesNotExist()
        compose.onNodeWithText("More UPI apps").performClick()
        compose.onNodeWithText("Flipkart").assertIsDisplayed()
    }
}
