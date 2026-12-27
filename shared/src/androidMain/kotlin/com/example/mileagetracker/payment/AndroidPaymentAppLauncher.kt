package com.example.mileagetracker.payment

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.example.mileagetracker.domain.payment.PaymentAppLauncher
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.domain.payment.UpiAppCatalog
import com.example.mileagetracker.domain.payment.UpiAppLaunchRequest
import com.example.mileagetracker.domain.payment.UpiLaunchResult

/**
 * Discovers installed apps that declare support for the `upi://pay` scheme, prioritizes a
 * curated list of popular UPI apps, and opens the chosen app's home screen via its standard
 * launch intent (avoiding invalid `upi://pay` intents without a payee VPA).
 */
class AndroidPaymentAppLauncher(
    private val context: Context
) : PaymentAppLauncher {

    override fun getAvailableApps(): List<UpiApp> {
        val packageManager = context.packageManager
        val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay")).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        val upiPackages = queryUpiHandlers(packageManager, probeIntent)
            .mapNotNull { it.activityInfo?.packageName }
            .toCollection(LinkedHashSet())

        val primaryApps = mutableListOf<UpiApp>()
        val otherApps = mutableListOf<UpiApp>()
        val primaryOrder = UpiAppCatalog.primaryPackages.withIndex().associate { it.value to it.index }

        for (packageName in upiPackages) {
            if (packageManager.getLaunchIntentForPackage(packageName) == null) continue
            val label = runCatching {
                val appInfo = packageManager.getApplicationInfo(packageName, 0)
                packageManager.getApplicationLabel(appInfo).toString()
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: packageName
            val isPrimary = packageName in primaryOrder
            val app = UpiApp(packageName = packageName, label = label, isPrimary = isPrimary)
            if (isPrimary) {
                primaryApps += app
            } else {
                otherApps += app
            }
        }

        primaryApps.sortBy { primaryOrder.getValue(it.packageName) }
        otherApps.sortBy { it.label.lowercase() }
        return primaryApps + otherApps
    }

    override fun launchApp(request: UpiAppLaunchRequest): UpiLaunchResult {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(request.packageName)
            ?: return UpiLaunchResult.NoCompatibleApp
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (context !is Activity) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(launchIntent)
            UpiLaunchResult.Launched
        } catch (_: ActivityNotFoundException) {
            UpiLaunchResult.NoCompatibleApp
        } catch (error: SecurityException) {
            UpiLaunchResult.Failed(error.message)
        } catch (error: Exception) {
            UpiLaunchResult.Failed(error.message)
        }
    }

    private fun queryUpiHandlers(packageManager: PackageManager, intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(0L)
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, 0)
        }
}
