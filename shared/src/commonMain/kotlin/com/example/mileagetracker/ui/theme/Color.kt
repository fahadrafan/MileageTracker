package com.example.mileagetracker.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/* -------------------------------------------------------
   Fuel Garage Brand Colors
------------------------------------------------------- */

/* Light Theme */
val FGPrimaryLight = Color(0xFF2563EB)
val FGSecondaryLight = Color(0xFF4F8EF7)

val FGBackgroundLight = Color(0xFFF7F8FA)
val FGSurfaceLight = Color(0xFFFFFFFF)

val FGSuccess = Color(0xFF2E7D32)
val FGErrorLight = Color(0xFFD32F2F)

val FGDividerLight = Color(0xFFE5E7EB)

val FGOnPrimaryLight = Color(0xFFFFFFFF)
val FGOnSecondaryLight = Color(0xFFFFFFFF)

val FGOnBackgroundLight = Color(0xFF111827)
val FGOnSurfaceLight = Color(0xFF111827)

val FGTextSecondaryLight = Color(0xFF6B7280)

/* Dark Theme */

val FGPrimaryDark = Color(0xFF2563EB)
val FGSecondaryDark = Color(0xFF4F8EF7)

val FGBackgroundDark = Color(0xFF1A1A1A)
val FGSurfaceDark = Color(0xFF2A2A2A)

val FGErrorDark = Color(0xFFEF5350)

val FGDividerDark = Color(0xFF3A3A3A)

val FGOnPrimaryDark = Color(0xFFFFFFFF)
val FGOnSecondaryDark = Color(0xFFFFFFFF)

val FGOnBackgroundDark = Color(0xFFF5F5F5)
val FGOnSurfaceDark = Color(0xFFF5F5F5)

val FGTextSecondaryDark = Color(0xFFCFCFCF)

internal class FGSuccessColors(val accent: Color, val container: Color) {
    val border = accent.copy(alpha = 0.45f)
}

private val successLight = FGSuccessColors(FGSuccess, Color(0xFFF0FDF4))
private val successDark = FGSuccessColors(Color(0xFF66BB6A), Color(0xFF192B1D))

internal val ColorScheme.successColors: FGSuccessColors
    get() = if (surface.luminance() < 0.5f) successDark else successLight
