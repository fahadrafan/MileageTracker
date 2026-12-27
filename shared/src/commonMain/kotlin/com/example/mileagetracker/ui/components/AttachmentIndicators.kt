package com.example.mileagetracker.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private fun imageLabel(count: Int) = if (count == 1) "1 attached image" else "$count attached images"

@Composable
internal fun AttachmentIndicator(count: Int) {
    if (count > 0) {
        Icon(
            imageVector = Icons.Filled.AttachFile,
            contentDescription = imageLabel(count),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
internal fun AttachmentDeletionWarning(count: Int?, subject: String) {
    if (count == null) {
        Text("Checking for attached images…", modifier = Modifier.padding(top = 8.dp))
    } else if (count > 0) {
        Text(
            text = "Deleting this $subject will also permanently delete ${imageLabel(count)} from Fuel Garage.",
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}
