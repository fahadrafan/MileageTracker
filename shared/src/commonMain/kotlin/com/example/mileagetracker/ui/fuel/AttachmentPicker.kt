package com.example.mileagetracker.ui.fuel

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.attachment.StagedAttachment
import kotlinx.coroutines.CoroutineScope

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
    onError: (String) -> Unit,
    onProcessingStarted: (Int) -> Unit = {},
    onProcessingFinished: (Int) -> Unit = {},
    processingScope: CoroutineScope? = null,
    getPendingCameraFileName: () -> String? = { null },
    onPickerLaunch: (String?) -> Boolean,
    onPickerFinished: () -> Unit,
    onRegisterCameraFileCleaner: (((String) -> Unit)?) -> Unit = {}
): AttachmentPickerController

@Composable
expect fun AttachmentThumbnail(
    filePath: String,
    contentDescription: String,
    modifier: Modifier = Modifier
)

data class AttachmentPreview(val filePath: String, val subtitle: String)

@Composable
expect fun AttachmentPreviewDialog(
    images: List<AttachmentPreview>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onRemove: ((Int) -> Unit)?
)
