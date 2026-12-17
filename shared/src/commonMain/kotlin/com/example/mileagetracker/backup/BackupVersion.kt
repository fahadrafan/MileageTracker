package com.example.mileagetracker.backup

object BackupVersion {
    const val LEGACY_V1 = 1
    const val CURRENT = 2

    fun isSupported(version: Int): Boolean {
        return version == LEGACY_V1 || version == CURRENT
    }
}
