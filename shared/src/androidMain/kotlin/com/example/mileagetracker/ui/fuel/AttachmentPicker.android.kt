package com.example.mileagetracker.ui.fuel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.example.mileagetracker.attachment.AndroidAttachmentStore
import com.example.mileagetracker.domain.attachment.AttachmentStore
import com.example.mileagetracker.domain.attachment.StagedAttachment
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
actual fun rememberAttachmentPicker(
    attachmentStore: AttachmentStore?,
    onAttachmentStaged: (StagedAttachment) -> Unit,
    onError: (String) -> Unit
): AttachmentPickerController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val androidStore = attachmentStore as? AndroidAttachmentStore
    val currentOnStaged by rememberUpdatedState(onAttachmentStaged)
    val currentOnError by rememberUpdatedState(onError)

    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            pendingCameraFile?.delete()
        }
    }

    fun stageUris(uris: List<Uri>) {
        if (androidStore == null || uris.isEmpty()) return
        scope.launch {
            for (uri in uris) {
                try {
                    val staged = withContext(Dispatchers.IO) {
                        androidStore.stageFromUri(context, uri)
                    }
                    currentOnStaged(staged)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    currentOnError(error.message ?: "Could not add this image.")
                }
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val captureFile = pendingCameraFile
        pendingCameraFile = null
        if (captureFile == null) return@rememberLauncherForActivityResult
        if (!success) {
            captureFile.delete()
            return@rememberLauncherForActivityResult
        }
        if (androidStore == null) {
            captureFile.delete()
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val staged = withContext(Dispatchers.IO) {
                    try {
                        androidStore.stageFromBytes(captureFile.readBytes(), "image/jpeg")
                    } finally {
                        captureFile.delete()
                    }
                }
                currentOnStaged(staged)
            } catch (cancel: CancellationException) {
                captureFile.delete()
                throw cancel
            } catch (error: Exception) {
                captureFile.delete()
                currentOnError(error.message ?: "Could not process the captured photo.")
            }
        }
    }

    val singleGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) stageUris(listOf(uri))
    }

    val multiGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        if (uris.isNotEmpty()) stageUris(uris)
    }

    return remember(androidStore, context) {
        object : AttachmentPickerController {
            override val isSupported: Boolean = androidStore != null

            override fun launchCamera() {
                if (androidStore == null) return
                try {
                    val capturesDir = File(context.cacheDir, "camera_captures").apply { mkdirs() }
                    val file = File(capturesDir, "receipt_${UUID.randomUUID()}.jpg")
                    pendingCameraFile?.delete()
                    pendingCameraFile = file
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    cameraLauncher.launch(uri)
                } catch (error: Exception) {
                    pendingCameraFile?.delete()
                    pendingCameraFile = null
                    currentOnError("Camera is unavailable on this device.")
                }
            }

            override fun launchGallery(maxRemaining: Int) {
                if (androidStore == null || maxRemaining <= 0) return
                try {
                    val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    if (maxRemaining == 1) {
                        singleGalleryLauncher.launch(request)
                    } else {
                        multiGalleryLauncher.launch(request)
                    }
                } catch (error: Exception) {
                    currentOnError("Photo picker is unavailable on this device.")
                }
            }
        }
    }
}

@Composable
actual fun AttachmentThumbnail(
    filePath: String,
    contentDescription: String,
    modifier: Modifier
) {
    val bitmap by rememberDecodedBitmap(filePath, targetMaxEdge = 320)
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Filled.BrokenImage,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
actual fun AttachmentPreviewDialog(
    filePath: String,
    title: String,
    subtitle: String?,
    onDismiss: () -> Unit,
    onRemove: () -> Unit
) {
    val bitmap by rememberDecodedBitmap(filePath, targetMaxEdge = 2048)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close preview",
                                tint = Color.White
                            )
                        }
                        Column(modifier = Modifier.padding(start = 4.dp)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                            }
                        }
                    }
                    TextButton(onClick = onRemove) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            tint = Color(0xFFFF8A80)
                        )
                        Spacer(modifier = Modifier.height(0.dp))
                        Text(
                            text = "Remove",
                            color = Color(0xFFFF8A80),
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val loaded = bitmap
                    if (loaded != null) {
                        Image(
                            bitmap = loaded,
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = "Unable to load image preview.",
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberDecodedBitmap(filePath: String, targetMaxEdge: Int) =
    produceState<ImageBitmap?>(initialValue = null, key1 = filePath, key2 = targetMaxEdge) {
        value = withContext(Dispatchers.IO) {
            decodeSampledBitmap(filePath, targetMaxEdge)?.asImageBitmap()
        }
    }

private fun decodeSampledBitmap(path: String, targetMaxEdge: Int): Bitmap? {
    val file = File(path)
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    val longest = max(bounds.outWidth, bounds.outHeight)
    while (longest / (sample * 2) >= targetMaxEdge) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        path,
        BitmapFactory.Options().apply { inSampleSize = sample }
    )
}
