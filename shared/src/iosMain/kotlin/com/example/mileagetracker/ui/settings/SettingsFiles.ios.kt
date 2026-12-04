package com.example.mileagetracker.ui.settings

import androidx.compose.runtime.Composable

// Files and share-sheet integration are tracked in Phase 6.
@Composable
internal actual fun rememberSettingsFiles(
    onImportSelected: (String?) -> Unit,
    onExportSelected: (ExportDestination?) -> Unit
): SettingsFiles? = null
