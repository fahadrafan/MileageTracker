package com.example.mileagetracker.ui.fuel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mileagetracker.domain.payment.UpiApp
import com.example.mileagetracker.ui.theme.tokens.FGSpacing

@Composable
internal fun UpiAppPickerDialog(
    apps: List<UpiApp>,
    onSelectApp: (UpiApp) -> Unit,
    onSkip: () -> Unit
) {
    val primaryApps = remember(apps) { apps.filter { it.isPrimary } }
    val otherApps = remember(apps) { apps.filterNot { it.isPrimary } }
    val visiblePrimary = if (primaryApps.isNotEmpty()) primaryApps else otherApps
    val expandableOther = if (primaryApps.isNotEmpty()) otherApps else emptyList()
    var showMore by remember(apps) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onSkip,
        title = { Text("Choose UPI App") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Your fuel entry is saved. Select an app to open its home screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = FGSpacing.SM)
                )
                visiblePrimary.forEach { app ->
                    UpiAppRow(app = app, onClick = { onSelectApp(app) })
                }
                if (expandableOther.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = FGSpacing.XS))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showMore = !showMore }
                            .padding(vertical = FGSpacing.SM),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (showMore) "Hide other apps" else "More UPI apps",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showMore) {
                                Icons.Filled.KeyboardArrowUp
                            } else {
                                Icons.Filled.KeyboardArrowDown
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (showMore) {
                        expandableOther.forEach { app ->
                            UpiAppRow(app = app, onClick = { onSelectApp(app) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onSkip) {
                Text("Skip")
            }
        }
    )
}

@Composable
private fun UpiAppRow(
    app: UpiApp,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = FGSpacing.SM),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PaymentAppIcon(
            packageName = app.packageName,
            modifier = Modifier.size(36.dp)
        )
        Spacer(modifier = Modifier.width(FGSpacing.MD))
        Text(
            text = app.label,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}
