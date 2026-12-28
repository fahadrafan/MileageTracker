package com.example.mileagetracker.ui.fuel

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.attachment.StagedAttachment
import kotlinx.coroutines.CoroutineScope

@Composable
actual fun rememberAttachmentPicker(
    attachmentStore: AttachmentStore?,
    onAttachmentStaged: (StagedAttachment) -> Unit,
    onError: (String) -> Unit,
    onProcessingStarted: (Int) -> Unit,
    onProcessingFinished: (Int) -> Unit,
    processingScope: CoroutineScope?,
    getPendingCameraFileName: () -> String?,
    onPickerLaunch: (String?) -> Boolean,
    onPickerFinished: () -> Unit,
    onRegisterCameraFileCleaner: (((String) -> Unit)?) -> Unit
): AttachmentPickerController = object : AttachmentPickerController {
    override val isSupported: Boolean = false
    override fun launchCamera() = Unit
    override fun launchGallery(maxRemaining: Int) = Unit
}

@Composable
actual fun AttachmentThumbnail(
    filePath: String,
    contentDescription: String,
    modifier: Modifier
) = Unit

@Composable
actual fun AttachmentPreviewDialog(
    images: List<AttachmentPreview>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onRemove: ((Int) -> Unit)?
) = Unit
