package com.example.mileagetracker.di

import android.content.Context
import com.example.mileagetracker.attachment.AndroidAttachmentStore
import com.example.mileagetracker.backup.AndroidBackupArchiveService
import com.example.mileagetracker.backup.AndroidRestoreCoordinator
import com.example.mileagetracker.backup.BackupStaging
import com.example.mileagetracker.backup.RestoreJournal
import com.example.mileagetracker.backup.RestoreJournalReadResult
import com.example.mileagetracker.data.database.openFuelGarageDatabase
import com.example.mileagetracker.data.preferences.readLegacySettings
import com.example.mileagetracker.shared.getPlatformName
import java.io.File

fun openAndroidAppContainer(context: Context): AppContainer {
    val applicationContext = context.applicationContext
    BackupStaging.removeOrphans(applicationContext.cacheDir)
    val exportDir = File(applicationContext.cacheDir, "backup_exports").apply {
        deleteRecursively()
        mkdirs()
    }
    val attachmentStore = AndroidAttachmentStore(applicationContext)
    attachmentStore.cleanupOrphanedStaging()
    val captureCutoff = System.currentTimeMillis() - AndroidAttachmentStore.PICKER_RETENTION_MILLIS
    File(applicationContext.cacheDir, "camera_captures").listFiles()?.forEach { capture ->
        if (capture.isFile && capture.lastModified() < captureCutoff) capture.delete()
    }
    val restoreJournal = RestoreJournal(applicationContext.filesDir)
    // Only clean orphaned restore staging and expired quarantine files when no journal exists.
    if (restoreJournal.readResult() is RestoreJournalReadResult.Absent) {
        attachmentStore.cleanupRestoreStagingSessions()
        attachmentStore.cleanupExpiredQuarantine()
    }
    val database = openFuelGarageDatabase(applicationContext)
    return AppContainer(
        database = database,
        backupArchiveService = AndroidBackupArchiveService(
            appVersion = appVersion(applicationContext),
            platform = getPlatformName(),
            attachmentStore = attachmentStore,
            exportDir = exportDir
        ),
        attachmentStore = attachmentStore,
        restoreCoordinatorFactory = { manager ->
            AndroidRestoreCoordinator(
                backupAndRestoreManager = manager,
                attachmentStore = attachmentStore,
                restoreJournal = restoreJournal,
                pendingDeletionNamesProvider = {
                    database.pendingFileDeletionDao().getAll().map { it.fileName }.toSet()
                }
            )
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
