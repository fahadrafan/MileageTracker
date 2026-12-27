package com.example.mileagetracker.ui.fuel

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.attachment.StagedAttachment

data class AttachmentItemUi(
    val id: String,
    val fileName: String,
    val byteLength: Long,
    val originalByteLength: Long? = null,
    val isStaged: Boolean,
    val staged: StagedAttachment? = null
)

interface AttachmentPickerController {
    val isSupported: Boolean
    fun launchCamera()
    fun launchGallery(maxRemaining: Int)
}

@Composable
expect fun rememberAttachmentPicker(
    attachmentStore: AttachmentStore?,
    onAttachmentStaged: (StagedAttachment) -> Unit,
    onError: (String) -> Unit
): AttachmentPickerController

@Composable
expect fun AttachmentThumbnail(
    filePath: String,
    contentDescription: String,
    modifier: Modifier = Modifier
)

@Composable
expect fun AttachmentPreviewDialog(
    filePath: String,
    title: String,
    subtitle: String?,
    onDismiss: () -> Unit,
    onRemove: () -> Unit
)
