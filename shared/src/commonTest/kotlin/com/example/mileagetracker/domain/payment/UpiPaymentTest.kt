package com.example.mileagetracker.domain.payment

import com.example.mileagetracker.backup.BackupSettings
import com.example.mileagetracker.backup.backupJson
import com.example.mileagetracker.data.preferences.model.Currency
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class UpiPaymentTest {
    @Test
    fun eligibilityRequiresAddModeEnabledInrAndLauncher() {
        assertTrue(UpiPaymentEligibility.isEligible(Currency.INR, isEditMode = false, hasLauncher = true, featureEnabled = true))
        assertFalse(UpiPaymentEligibility.isEligible(Currency.INR, isEditMode = false, hasLauncher = true, featureEnabled = false))
        assertFalse(UpiPaymentEligibility.isEligible(Currency.USD, isEditMode = false, hasLauncher = true, featureEnabled = true))
        assertFalse(UpiPaymentEligibility.isEligible(null, isEditMode = false, hasLauncher = true, featureEnabled = true))
        assertFalse(UpiPaymentEligibility.isEligible(Currency.INR, isEditMode = true, hasLauncher = true, featureEnabled = true))
        assertFalse(UpiPaymentEligibility.isEligible(Currency.INR, isEditMode = false, hasLauncher = false, featureEnabled = true))
    }

    @Test
    fun launchRequestRejectsBlankOperationIdOrPackageName() {
        assertFailsWith<IllegalArgumentException> { UpiAppLaunchRequest("", "com.example.upi") }
        assertFailsWith<IllegalArgumentException> { UpiAppLaunchRequest("op-1", "") }
    }

    @Test
    fun operationIdsAreUniqueUuidFormattedStrings() {
        val uuidRegex = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
        val first = generateUpiOperationId()
        val second = generateUpiOperationId()
        assertTrue(uuidRegex.matches(first))
        assertTrue(uuidRegex.matches(second))
        assertNotEquals(first, second)
    }

    @Test
    fun olderBackupSettingsWithoutUpiFlagRestoreAsFalse() {
        val json = """
            {
                "themeMode": "SYSTEM",
                "distanceUnit": "KM",
                "fuelUnit": "LITRES",
                "currency": "INR",
                "mileageUnit": "AUTOMATIC"
            }
        """.trimIndent()
        val decoded = backupJson.decodeFromString(BackupSettings.serializer(), json)
        assertEquals(false, decoded.upiAppLaunchEnabled)
    }
}
