package com.example.mileagetracker.ui.components.fields

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FGDropdownField(
    value: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    label: @Composable (() -> Unit)? = null,
    resetScrollOnSelection: Boolean = false,
    content: @Composable ExposedDropdownMenuBoxScope.() -> Unit
) {

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = {
            if (enabled) onExpandedChange(!expanded)
        }
    ) {

        // Start a new selection at the first character, then let the user scroll freely.
        key(if (resetScrollOnSelection) value else null) {
            FGOutlinedTextField(
                value = value,
                onValueChange = {},
                readOnly = true,
                enabled = enabled,
                modifier = modifier
                    .menuAnchor()
                    .fillMaxWidth(),
                singleLine = true,
                label = label,
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(
                        expanded = expanded
                    )
                }
            )
        }

        content()
    }
}
