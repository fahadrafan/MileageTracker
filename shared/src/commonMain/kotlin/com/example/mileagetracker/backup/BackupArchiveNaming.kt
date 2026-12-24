package com.example.mileagetracker.backup

object BackupArchiveNaming {
    const val PREFIX = "fuel_garage_backup_"
    const val EXTENSION = ".zip"

    fun fileName(localTimestamp: String, sequence: Int = 0): String {
        require(localTimestamp.length == 12 && localTimestamp.all { it in '0'..'9' }) {
            "Backup timestamp must use yyyyMMddHHmm."
        }
        require(sequence >= 0) { "Backup sequence must not be negative." }
        val suffix = if (sequence == 0) "" else "_" + sequence.toString().padStart(2, '0')
        return "$PREFIX$localTimestamp$suffix$EXTENSION"
    }
}
