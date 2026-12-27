package com.example.mileagetracker.backup

open class BackupError(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

class EmptyBackupDataError : BackupError(
    "There is no vehicle data to export. Please add at least one vehicle first."
)

class InvalidBackupFileError(
    cause: Throwable? = null
) : BackupError(
    "This file is not a valid Fuel Garage backup file. Please choose a valid backup file to import.",
    cause
)

class StandaloneJsonWithAttachmentsError : BackupError(
    "This JSON file references receipt images, which cannot be restored from a standalone JSON file. Please import the complete ZIP backup instead."
)

class UnsupportedBackupVersionError(
    version: Int
) : BackupError(
    "This backup version ($version) is not supported by this app."
)

class EmptyRestoreDataError : BackupError(
    "This backup does not contain any vehicles. Please choose a backup with at least one vehicle."
)

class RestoreFailedError(
    cause: Throwable? = null
) : BackupError(
    "Restore failed. Your existing data was not changed.",
    cause
)

class InvalidBackupArchiveError(
    detail: String,
    cause: Throwable? = null
) : BackupError(
    "This ZIP is not a valid Fuel Garage backup: $detail",
    cause
)

class BackupFileTooLargeError : BackupError(
    "This backup file is larger than the supported import size limit. Please choose a smaller backup file."
)

class UnsupportedBackupArchiveVersionError(
    version: Int
) : BackupError(
    "This backup ZIP uses package format $version, which this version of Fuel Garage cannot restore."
)

class UnsupportedBackupArchiveContentError(
    detail: String
) : BackupError(
    "This backup ZIP cannot be restored by this version of Fuel Garage: $detail"
)

class BackupArchiveTooLargeError(
    detail: String
) : BackupError(
    "This backup cannot be created: $detail"
)

class BackupArchiveTooLargeWithImagesError(
    detail: String
) : BackupError(
    "This backup exceeds the supported size limit with images included: $detail"
)

class BackupArchiveUnavailableError : BackupError(
    "ZIP backup is not available on this version of Fuel Garage."
)
