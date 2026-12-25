package com.example.mileagetracker.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.example.mileagetracker.data.preferences.model.DistanceUnit
import com.example.mileagetracker.data.preferences.model.FuelUnit
import com.example.mileagetracker.data.preferences.model.MileageUnit
import com.example.mileagetracker.utils.formatMileage
import com.example.mileagetracker.ui.theme.FGTypography
import com.example.mileagetracker.ui.theme.tokens.FGSpacing
import com.example.mileagetracker.ui.theme.tokens.FGCardDefaults
import com.example.mileagetracker.ui.components.cards.FGCard

@Composable
fun VehicleCard(
    name: String,
    registrationNumber: String,
    fuelType: String,
    type: String,
    mileage: Double?,
    distanceUnit: DistanceUnit,
    fuelUnit: FuelUnit,
    mileageUnit: MileageUnit,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var showMenu by remember {
        mutableStateOf(false)
    }
    FGCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(FGCardDefaults.ContentPadding)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (type == "CAR") "🚗" else "🏍",
                        style = FGTypography.SectionTitle
                    )
                    Spacer(modifier = Modifier.width(FGSpacing.SM))
                    Text(
                        text = name,
                        style = FGTypography.CardTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Vehicle Menu"
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = {
                            showMenu = false
                        }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onEdit()
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Delete") },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onDelete()
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(FGSpacing.SM))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    if (registrationNumber.isNotBlank()) {
                        Text(
                            text = registrationNumber,
                            style = FGTypography.Caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "$fuelType • ${
                            type.lowercase()
                                .replaceFirstChar { it.uppercase() }
                        }",
                        style = FGTypography.Caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(FGSpacing.SM))

                Column(
                    horizontalAlignment = Alignment.End
                ) {
                    if (mileage != null) {
                        Text(
                            text = formatMileage(mileage, distanceUnit, fuelUnit, mileageUnit),
                            style = FGTypography.ScreenTitle,
                            maxLines = 1
                        )

                        Text(
                            text = "Last Verified",
                            style = FGTypography.Label,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "No data",
                            style = FGTypography.CardTitle
                        )

                        Text(
                            text = "No fuel entries yet",
                            style = FGTypography.Label,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
