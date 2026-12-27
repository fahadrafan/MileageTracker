package com.example.mileagetracker

import androidx.compose.ui.test.assertIsDisplayed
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

    private fun createViewModel(currency: Currency?): FuelEntryViewModel =
        FuelEntryViewModel(
            fuelRepository = container.fuelRepository,
            vehicleRepository = container.vehicleRepository,
            gapMutationService = container.refuellingGapMutationService,
            refuellingGapRepository = container.refuellingGapRepository,
            upiHandoffDao = container.upiHandoffDao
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
                isEditMode = false,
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
                isEditMode = false,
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
                isEditMode = false,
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
                isEditMode = false,
                paymentAppLauncher = fakeLauncher,
                onBack = {}
            )
        }

        compose.onNodeWithText("Save").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save & UPI ↗").assertDoesNotExist()
    }

    @Test
    fun inrEditModeHidesUpiAction() {
        val model = createViewModel(Currency.INR)
        compose.setContent {
            FuelEntryScreen(
                viewModel = model,
                settings = AppSettings(upiAppLaunchEnabled = true),
                vehicleId = 1L,
                isEditMode = true,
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
                isEditMode = false,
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
