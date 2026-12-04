package com.example.mileagetracker.shared.ui

import androidx.compose.ui.window.ComposeUIViewController
import com.example.mileagetracker.di.iosAppContainer
import platform.UIKit.UIViewController

fun MainViewController(onThemeModeChanged: (String) -> Unit): UIViewController =
    ComposeUIViewController {
        FuelGarageApp(iosAppContainer) { mode, _ -> onThemeModeChanged(mode.name) }
    }
