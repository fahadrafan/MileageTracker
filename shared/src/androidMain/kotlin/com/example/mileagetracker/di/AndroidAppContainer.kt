package com.example.mileagetracker.di

import android.content.Context
import com.example.mileagetracker.backup.AndroidBackupArchiveService
import com.example.mileagetracker.backup.BackupStaging
import com.example.mileagetracker.data.database.openFuelGarageDatabase
import com.example.mileagetracker.data.preferences.readLegacySettings
import com.example.mileagetracker.shared.getPlatformName

fun openAndroidAppContainer(context: Context): AppContainer {
    val applicationContext = context.applicationContext
    BackupStaging.removeOrphans(applicationContext.cacheDir)
    return AppContainer(
        database = openFuelGarageDatabase(applicationContext),
        backupArchiveService = AndroidBackupArchiveService(
            appVersion = appVersion(applicationContext),
            platform = getPlatformName()
        ),
        loadInitialSettings = { readLegacySettings(applicationContext) }
    )
}

@Suppress("DEPRECATION")
private fun appVersion(context: Context): String {
    val versionName = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull()
    return versionName?.takeIf { it.isNotBlank() } ?: "unknown"
}
