package com.example.mileagetracker.shared.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.mileagetracker.data.preferences.AppSettings
import com.example.mileagetracker.data.preferences.model.ThemeMode
import com.example.mileagetracker.di.AppContainer
import com.example.mileagetracker.navigation.AppNavigation
import com.example.mileagetracker.ui.theme.FuelGarageTheme

@Composable
fun FuelGarageApp(
    container: AppContainer,
    onThemeChanged: (ThemeMode, Boolean) -> Unit = { _, _ -> }
) {
    val settingsState = container.preferencesRepository.settings.collectAsStateWithLifecycle(null)
    val loadedSettings = settingsState.value
    val effectiveSettings = loadedSettings ?: AppSettings()
    val themeMode = effectiveSettings.themeMode
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    LaunchedEffect(themeMode, darkTheme) { onThemeChanged(themeMode, darkTheme) }
    FuelGarageTheme(darkTheme = darkTheme) {
        if (loadedSettings != null) {
            val settings = rememberUpdatedState(loadedSettings)
            AppNavigation(container, settings)
        }
    }
}
