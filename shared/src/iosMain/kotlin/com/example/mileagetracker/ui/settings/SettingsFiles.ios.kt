package com.example.mileagetracker.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.uikit.LocalUIViewController
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileCoordinator
import platform.Foundation.NSFileManager
import platform.darwin.NSObject
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.create
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.stringWithContentsOfURL
import platform.Foundation.writeToURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.UniformTypeIdentifiers.UTTypeJSON
import platform.UniformTypeIdentifiers.UTTypePlainText
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal actual fun rememberSettingsFiles(): SettingsFiles {
    val controller = LocalUIViewController.current
    return remember(controller) { IosSettingsFiles(controller) }
}

@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
private class IosSettingsFiles(private val presenter: UIViewController) : SettingsFiles {
    // UIKit keeps its delegate weakly.
    private var pickerDelegate: DocumentPickerDelegate? = null

    override suspend fun pickImport(): ImportDocument? {
        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = listOf(UTTypeJSON, UTTypePlainText),
            asCopy = false
        )
        val url = pick(picker) ?: return null
        return ImportDocument(
            read = {
                withContext(Dispatchers.IO) {
                    val hasAccess = url.startAccessingSecurityScopedResource()
                    try {
                        var contents: String? = null
                        NSFileCoordinator().coordinateReadingItemAtURL(url, 0u, null) { readableUrl ->
                            if (readableUrl != null) {
                                contents = NSString.stringWithContentsOfURL(
                                    readableUrl, NSUTF8StringEncoding, null
                                )
                            }
                        }
                        contents?.let { BackupInput.Legacy(it) }
                    } finally {
                        if (hasAccess) url.stopAccessingSecurityScopedResource()
                    }
                }
            }
        )
    }

    override suspend fun export(name: String, mimeType: String, content: String): ExportDocument? {
        val manager = NSFileManager.defaultManager
        val directory = NSURL.fileURLWithPath(NSTemporaryDirectory() + NSUUID().UUIDString, isDirectory = true)
        val file = checkNotNull(directory.URLByAppendingPathComponent(name))
        var saved = false
        try {
            withContext(Dispatchers.IO) {
                check(manager.createDirectoryAtURL(directory, false, null, null) &&
                    NSString.create(string = content).writeToURL(file, true, NSUTF8StringEncoding, null)) {
                    "The export file could not be written."
                }
            }
            // Save a copy to Files and keep the temporary original for the optional share sheet.
            val picker = UIDocumentPickerViewController(forExportingURLs = listOf(file), asCopy = true)
            if (pick(picker) == null) return null
            val document = shareableDocument(file) { manager.removeItemAtURL(directory, null) }
            saved = true
            return document
        } finally {
            if (!saved) manager.removeItemAtURL(directory, null)
        }
    }

    private suspend fun pick(picker: UIDocumentPickerViewController): NSURL? {
        check(pickerDelegate == null) { "A file picker is already open." }
        var finished = false
        try {
            return suspendCancellableCoroutine { continuation ->
                val delegate = DocumentPickerDelegate { url ->
                    if (!finished) {
                        finished = true
                        continuation.resume(url)
                    }
                }
                pickerDelegate = delegate
                picker.delegate = delegate
                present(picker)
            }
        } finally {
            picker.delegate = null
            pickerDelegate = null
            if (!finished && picker.presentingViewController != null) {
                picker.dismissViewControllerAnimated(true, completion = null)
            }
        }
    }

    private fun shareableDocument(file: NSURL, cleanup: () -> Unit): ExportDocument {
        var sharing = false
        return ExportDocument(
            share = {
                val sheet = UIActivityViewController(listOf(file), applicationActivities = null)
                sheet.popoverPresentationController?.let { popover ->
                    popover.sourceView = presenter.view
                    popover.sourceRect = presenter.view.bounds
                    popover.permittedArrowDirections = 0u
                }
                sheet.completionWithItemsHandler = { _, _, _, _ -> cleanup() }
                present(sheet)
                sharing = true
            },
            discard = { if (!sharing) cleanup() }
        )
    }

    private fun present(controller: UIViewController) {
        check(presenter.view.window != null && presenter.presentedViewController == null) {
            "The file window could not be opened. Please try again."
        }
        presenter.presentViewController(controller, animated = true, completion = null)
    }
}

private class DocumentPickerDelegate(
    private val complete: (NSURL?) -> Unit
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        complete(didPickDocumentsAtURLs.firstOrNull() as? NSURL)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        complete(null)
    }
}
