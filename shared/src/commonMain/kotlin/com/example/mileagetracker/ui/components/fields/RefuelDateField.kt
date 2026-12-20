package com.example.mileagetracker.ui.components.fields

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.KeyboardType
import com.example.mileagetracker.utils.ISO_LOCAL_DATE_PATTERN
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.utils.localDateToPickerMillis
import com.example.mileagetracker.utils.pickerDateToLocalMillis
import com.example.mileagetracker.domain.fuel.readRefuelDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefuelDateField(
    label: String,
    value: String,
    error: String?,
    onValueChange: (String) -> Unit,
    onFocusLost: () -> Unit,
    onPicked: (Long) -> Unit,
    firstDay: Long? = null,
    lastDay: Long? = null
) {
    var open by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    FGOutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        errorMessage = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        trailingIcon = {
            IconButton(onClick = { open = true }) {
                Icon(Icons.Default.DateRange, contentDescription = "Select Date")
            }
        },
        modifier = Modifier.fillMaxWidth().onFocusChanged {
            if (focused && !it.isFocused && !open) onFocusLost()
            focused = it.isFocused
        }
    )

    if (!open) return
    val today = remember { localDateToPickerMillis(currentTimeMillis()) }
    val selectable = remember(firstDay, lastDay, today) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis <= today && (firstDay == null || utcTimeMillis >= firstDay) &&
                    (lastDay == null || utcTimeMillis <= lastDay) && pickerDateToLocalMillis(utcTimeMillis) != null
        }
    }
    val initialDate = remember(value) { readRefuelDate(value).millis }
    val selected = initialDate?.let(::localDateToPickerMillis)?.takeIf(selectable::isSelectableDate)
    val years = DatePickerDefaults.YearRange
    val initialYear = remember(initialDate) {
        initialDate?.let { formatLocalDate(it, ISO_LOCAL_DATE_PATTERN).take(4).toIntOrNull() }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = selected,
        initialDisplayedMonthMillis = selected ?: today,
        yearRange = minOf(years.first, initialYear ?: years.first)..years.last,
        selectableDates = selectable
    )
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis?.let(selectable::isSelectableDate) == true,
                onClick = {
                    state.selectedDateMillis?.let(::pickerDateToLocalMillis)?.let(onPicked)
                    open = false
                }
            ) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = { open = false }) { Text("Cancel") }
        }
    ) {
        DatePicker(state = state)
    }
}
