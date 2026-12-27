package com.example.mileagetracker.di

import android.content.Context
import com.example.mileagetracker.attachment.AndroidAttachmentStore
import com.example.mileagetracker.backup.AndroidBackupArchiveService
import com.example.mileagetracker.backup.AndroidRestoreCoordinator
import com.example.mileagetracker.backup.BackupStaging
import com.example.mileagetracker.backup.RestoreJournal
import com.example.mileagetracker.data.database.openFuelGarageDatabase
import com.example.mileagetracker.data.preferences.readLegacySettings
import com.example.mileagetracker.shared.getPlatformName

fun openAndroidAppContainer(context: Context): AppContainer {
    val applicationContext = context.applicationContext
    BackupStaging.removeOrphans(applicationContext.cacheDir)
    val attachmentStore = AndroidAttachmentStore(applicationContext)
    attachmentStore.cleanupOrphanedStaging()
    val restoreJournal = RestoreJournal(applicationContext.filesDir)
    // Only clean orphaned restore staging dirs when no unfinished restore journal exists.
    if (restoreJournal.read() == null) {
        attachmentStore.cleanupRestoreStagingSessions()
    }
    return AppContainer(
        database = openFuelGarageDatabase(applicationContext),
        backupArchiveService = AndroidBackupArchiveService(
            appVersion = appVersion(applicationContext),
            platform = getPlatformName(),
            attachmentStore = attachmentStore
        ),
        attachmentStore = attachmentStore,
        restoreCoordinatorFactory = { manager ->
            AndroidRestoreCoordinator(manager, attachmentStore, restoreJournal)
        },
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
