package com.example.mileagetracker.ui.fuel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val captureName = Regex("receipt_[a-fA-F0-9-]{36}[.]jpg")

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
): AttachmentPickerController {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val composeScope = rememberCoroutineScope()
    val workScope = processingScope ?: composeScope
    val androidStore = attachmentStore as? AndroidAttachmentStore
    val currentOnStaged by rememberUpdatedState(onAttachmentStaged)
    val currentOnError by rememberUpdatedState(onError)
    val currentOnProcessingStarted by rememberUpdatedState(onProcessingStarted)
    val currentOnProcessingFinished by rememberUpdatedState(onProcessingFinished)
    val currentGetPendingCameraFileName by rememberUpdatedState(getPendingCameraFileName)
    val currentOnPickerLaunch by rememberUpdatedState(onPickerLaunch)
    val currentOnPickerFinished by rememberUpdatedState(onPickerFinished)

    // Register a Context-free cleaner on the ViewModel so real screen exit cleans up
    // unclaimed camera captures without deleting them during rotation/recreation.
    DisposableEffect(appContext, onRegisterCameraFileCleaner) {
        val capturesDir = File(appContext.cacheDir, "camera_captures")
        onRegisterCameraFileCleaner { fileName ->
            if (captureName.matches(fileName)) {
                File(capturesDir, fileName).delete()
            }
        }
        onDispose { }
    }

    fun stageUris(uris: List<Uri>) {
        if (androidStore == null || uris.isEmpty()) return
        currentOnProcessingStarted(uris.size)
        workScope.launch {
            var remaining = uris.size
            try {
                for (uri in uris) {
                    var produced: StagedAttachment? = null
                    try {
                        val staged = withContext(Dispatchers.IO) {
                            androidStore.stageFromUri(appContext, uri)
                        }
                        produced = staged
                        currentOnStaged(staged)
                        produced = null
                    } catch (cancel: CancellationException) {
                        produced?.let { androidStore.discardStaged(it.fileName) }
                        throw cancel
                    } catch (error: Exception) {
                        produced?.let { androidStore.discardStaged(it.fileName) }
                        currentOnError(error.message ?: "Could not add this image.")
                    } finally {
                        remaining--
                        currentOnProcessingFinished(1)
                    }
                }
            } finally {
                if (remaining > 0) {
                    currentOnProcessingFinished(remaining)
                }
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val fileName = currentGetPendingCameraFileName()
        currentOnPickerFinished()
        if (fileName == null || !captureName.matches(fileName)) {
            if (success) currentOnError("Captured photo could not be recovered. Please try again.")
            return@rememberLauncherForActivityResult
        }
        val captureFile = File(File(appContext.cacheDir, "camera_captures"), fileName)
        if (!success) {
            captureFile.delete()
            return@rememberLauncherForActivityResult
        }
        if (androidStore == null || !captureFile.isFile) {
            captureFile.delete()
            if (androidStore != null) {
                currentOnError("Captured photo could not be found. Please try again.")
            }
            return@rememberLauncherForActivityResult
        }
        currentOnProcessingStarted(1)
        workScope.launch {
            var produced: StagedAttachment? = null
            try {
                val staged = withContext(Dispatchers.IO) {
                    try {
                        androidStore.stageCapturedPhoto(captureFile)
                    } finally {
                        captureFile.delete()
                    }
                }
                produced = staged
                currentOnStaged(staged)
                produced = null
            } catch (cancel: CancellationException) {
                captureFile.delete()
                produced?.let { androidStore.discardStaged(it.fileName) }
                throw cancel
            } catch (error: Exception) {
                captureFile.delete()
                produced?.let { androidStore.discardStaged(it.fileName) }
                currentOnError(error.message ?: "Could not process the captured photo.")
            } finally {
                currentOnProcessingFinished(1)
            }
        }
    }

    val singleGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        currentOnPickerFinished()
        if (uri != null) stageUris(listOf(uri))
    }

    val multiGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 5)
    ) { uris ->
        currentOnPickerFinished()
        if (uris.isNotEmpty()) stageUris(uris)
    }

    return remember(androidStore, appContext) {
        object : AttachmentPickerController {
            override val isSupported: Boolean = androidStore != null

            override fun launchCamera() {
                if (androidStore == null) return
                try {
                    val capturesDir = File(appContext.cacheDir, "camera_captures").apply { mkdirs() }
                    val fileName = "receipt_${UUID.randomUUID()}.jpg"
                    val file = File(capturesDir, fileName)
                    if (!currentOnPickerLaunch(fileName)) return
                    val uri = FileProvider.getUriForFile(
                        appContext,
                        "${appContext.packageName}.fileprovider",
                        file
                    )
                    cameraLauncher.launch(uri)
                } catch (error: Exception) {
                    currentGetPendingCameraFileName()?.takeIf(captureName::matches)?.let { old ->
                        File(File(appContext.cacheDir, "camera_captures"), old).delete()
                    }
                    currentOnPickerFinished()
                    currentOnError("Camera is unavailable on this device.")
                }
            }

            override fun launchGallery(maxRemaining: Int) {
                if (androidStore == null || maxRemaining <= 0) return
                try {
                    if (!currentOnPickerLaunch(null)) return
                    val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    if (maxRemaining == 1) {
                        singleGalleryLauncher.launch(request)
                    } else {
                        multiGalleryLauncher.launch(request)
                    }
                } catch (error: Exception) {
                    currentOnPickerFinished()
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
        val loaded = bitmap?.image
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
    images: List<AttachmentPreview>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onRemove: ((Int) -> Unit)?
) {
    if (images.isEmpty()) return
    val pager = rememberPagerState(initialPage = initialIndex.coerceIn(images.indices)) { images.size }
    // The pager may still report the old page until the next layout after a list shrink.
    val current = pager.currentPage.coerceIn(images.indices)
    val title = if (images.size == 1) "Attachment" else "Attachment ${current + 1} of ${images.size}"
    val subtitle = images[current].subtitle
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
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.78f)
                                )
                            }
                        }
                    }
                    if (onRemove != null) TextButton(
                        enabled = !pager.isScrollInProgress && current == pager.currentPage,
                        onClick = {
                            if (!pager.isScrollInProgress && current == pager.currentPage) onRemove(current)
                        }
                    ) {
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

                HorizontalPager(
                    state = pager,
                    key = { images[it].filePath },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) { page ->
                    val path = images.getOrNull(page)?.filePath ?: return@HorizontalPager
                    val decoded by rememberDecodedBitmap(path, targetMaxEdge = 2048)
                    Box(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val bitmap = decoded?.image
                        if (bitmap != null) {
                            ZoomableReceipt(bitmap, "Attachment ${page + 1}")
                        } else if (decoded != null) {
                            Text("Unable to load image preview.", color = Color.White.copy(alpha = 0.8f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableReceipt(bitmap: ImageBitmap, title: String) {
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var transform by remember(bitmap, viewport) { mutableStateOf(ReceiptTransform()) }
    val imageSize = IntSize(bitmap.width, bitmap.height)
    Image(
        bitmap = bitmap,
        contentDescription = title,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewport = it }
            .pointerInput(bitmap, viewport) {
                detectTapGestures(onDoubleTap = { position ->
                    transform = transform.doubleTap(viewport, imageSize, position)
                })
            }
            .pointerInput(bitmap, viewport) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Leave taps unconsumed until a pinch or a zoomed drag takes over.
                    var manipulating = false
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) break
                        val dragging = transform.scale > 1f &&
                            (event.changes.first().position - down.position).getDistance() > viewConfiguration.touchSlop
                        if (dragging || event.changes.count { it.pressed } > 1) manipulating = true
                        if (manipulating) {
                            val center = event.calculateCentroid(useCurrent = false)
                            if (center != androidx.compose.ui.geometry.Offset.Unspecified) {
                                transform = transform.applyGesture(
                                    viewport, imageSize, center, event.calculatePan(), event.calculateZoom()
                                )
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = transform.scale
                scaleY = transform.scale
                translationX = transform.offset.x
                translationY = transform.offset.y
            }
    )
}

private data class DecodedBitmap(val image: ImageBitmap?)

@Composable
private fun rememberDecodedBitmap(filePath: String, targetMaxEdge: Int) =
    produceState<DecodedBitmap?>(initialValue = null, key1 = filePath, key2 = targetMaxEdge) {
        value = withContext(Dispatchers.IO) {
            DecodedBitmap(decodeSampledBitmap(filePath, targetMaxEdge)?.asImageBitmap())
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
