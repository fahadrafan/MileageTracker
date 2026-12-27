package com.example.mileagetracker.domain.payment

import com.example.mileagetracker.data.preferences.model.Currency
import kotlin.random.Random

enum class UpiHandoffStatus {
    SAVED_PENDING_LAUNCH,
    LAUNCH_ATTEMPTED,
    LAUNCH_FAILED,
    ACKNOWLEDGED
}

data class UpiApp(
    val packageName: String,
    val label: String,
    val isPrimary: Boolean = true
)

object UpiAppCatalog {
    val primaryPackages: List<String> = listOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",                        // PhonePe
        "com.dreamplug.androidapp",               // CRED
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp",                     // BHIM
        "in.amazon.mShop.android.shopping",       // Amazon
        "com.whatsapp"                            // WhatsApp
    )
}

data class UpiAppLaunchRequest(
    val operationId: String,
    val packageName: String
) {
    init {
        require(operationId.isNotBlank()) { "UPI operation ID must not be blank." }
        require(packageName.isNotBlank()) { "UPI package name must not be blank." }
    }
}

sealed interface UpiLaunchResult {
    data object Launched : UpiLaunchResult
    data object NoCompatibleApp : UpiLaunchResult
    data class Failed(val reason: String? = null) : UpiLaunchResult
}

interface PaymentAppLauncher {
    fun getAvailableApps(): List<UpiApp>
    fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult
}

object UpiPaymentEligibility {
    fun isEligible(
        currency: Currency?,
        isEditMode: Boolean,
        hasLauncher: Boolean,
        featureEnabled: Boolean = true
    ): Boolean = !isEditMode && featureEnabled && currency == Currency.INR && hasLauncher
}

fun generateUpiOperationId(): String {
    val bytes = Random.Default.nextBytes(16)
    bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()
    val hex = "0123456789abcdef"
    return buildString(36) {
        bytes.forEachIndexed { index, byte ->
            if (index == 4 || index == 6 || index == 8 || index == 10) append('-')
            val value = byte.toInt() and 0xFF
            append(hex[value ushr 4])
            append(hex[value and 0x0F])
        }
    }
}
