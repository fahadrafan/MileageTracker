package com.example.mileagetracker.ui.components.fields

import com.example.mileagetracker.ui.components.buttons.FGCancelButton
import androidx.compose.foundation.layout.Row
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
import com.example.mileagetracker.domain.fuel.acceptsDateDraft
import com.example.mileagetracker.utils.formatLocalDate
import com.example.mileagetracker.domain.fuel.readRefuelDate
import com.example.mileagetracker.domain.fuel.refuelPickerStart
import com.example.mileagetracker.utils.currentTimeMillis
import com.example.mileagetracker.utils.localDateToPickerMillis
import com.example.mileagetracker.utils.pickerDateToLocalMillis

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
    lastDay: Long? = null,
    compact: Boolean = false
) {
    var open by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val draft = remember(value, focused) {
        if (focused && '-' in value) {
            readRefuelDate(value).millis?.let { formatLocalDate(it, "dd/MM/yyyy") } ?: value
        } else value
    }
    FGOutlinedTextField(
        value = draft,
        onValueChange = onValueChange,
        acceptsInput = ::acceptsDateDraft,
        label = { Text(label) },
        placeholder = { if (focused) Text(if (compact) "DD/MM/YYYY" else "DDMMYY or DD/MM/YYYY") },
        isError = error != null,
        errorMessage = error,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        trailingIcon = {
            Row {
                if (focused && (draft.length == 2 || draft.length == 5) && acceptsDateDraft("$draft/")) {
                    IconButton(onClick = { onValueChange("$draft/") }) { Text("/") }
                }
                IconButton(onClick = { open = true }) {
                    Icon(Icons.Default.DateRange, contentDescription = "Select Date")
                }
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
    val initial = remember(value, selectable) {
        val candidate = readRefuelDate(value).millis?.let(::localDateToPickerMillis)
        refuelPickerStart(candidate, today, firstDay, lastDay, DatePickerDefaults.YearRange)
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.selected,
        initialDisplayedMonthMillis = initial.displayed,
        yearRange = initial.years,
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
            FGCancelButton(onClick = { open = false })
        }
    ) {
        DatePicker(state = state)
    }
}
