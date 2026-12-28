package com.example.mileagetracker.ui.components.fields

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SwitchThumbColor = Color.White
private const val UncheckedTrackAlpha = 0.38f

@Composable
fun FGSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    val colorScheme = MaterialTheme.colorScheme

    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = SwitchThumbColor,
            checkedTrackColor = colorScheme.primary,

            uncheckedThumbColor = SwitchThumbColor,
            uncheckedTrackColor = colorScheme.onSurface.copy(alpha = UncheckedTrackAlpha),

            disabledCheckedThumbColor = SwitchThumbColor.copy(alpha = 0.75f),
            disabledCheckedTrackColor = colorScheme.primary.copy(alpha = 0.45f),

            disabledUncheckedThumbColor = SwitchThumbColor.copy(alpha = 0.75f),
            disabledUncheckedTrackColor = colorScheme.onSurface.copy(alpha = 0.16f)
        )
    )
}
