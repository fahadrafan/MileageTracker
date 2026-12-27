package com.example.mileagetracker.attachment

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import com.example.mileagetracker.domain.attachment.InsufficientStorageException
import com.example.mileagetracker.domain.attachment.UnsupportedAttachmentFormatException
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidAttachmentStoreTest {
    private lateinit var tempDir: File

    @BeforeTest
    fun setUp() {
        tempDir = Files.createTempDirectory("fg_attachment_store_test").toFile()
    }

    @AfterTest
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun createBitmapBytes(
        width: Int,
        height: Int,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        alpha: Boolean = false
    ): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(if (alpha) Color.argb(128, 200, 100, 50) else Color.rgb(120, 160, 200))
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(format, 95, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    @Test
    fun downscalesLargeJpegAndStripsExifGps() {
        val store = AndroidAttachmentStore(tempDir)
        val rawBytes = createBitmapBytes(3200, 1600, Bitmap.CompressFormat.JPEG)
        val rawFile = File(tempDir, "with_exif.jpg").apply { writeBytes(rawBytes) }
        val exif = ExifInterface(rawFile.absolutePath)
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE, "19/1,4/1,336/10")
        exif.setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "72/1,52/1,397/10")
        exif.setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
        exif.saveAttributes()

        val staged = store.stageFromBytes(rawFile.readBytes(), AttachmentPolicy.MEDIA_TYPE_JPEG)
        assertEquals(AttachmentPolicy.MEDIA_TYPE_JPEG, staged.mediaType)
        assertTrue(staged.fileName.endsWith(".jpg"))
        assertEquals(64, staged.sha256.length)
        assertFalse(store.exists(staged.fileName))

        val stagedFile = File(store.stagedPath(staged.fileName))
        val decoded = BitmapFactory.decodeFile(stagedFile.absolutePath)
        // Rotated 90° from 3200x1600 -> portrait with longest edge <= 2048.
        assertEquals(2048, decoded.height)
        assertEquals(1024, decoded.width)
        decoded.recycle()

        val storedExif = ExifInterface(stagedFile.absolutePath)
        assertEquals(null, storedExif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        assertEquals(null, storedExif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE))

        store.promoteStaged(staged.fileName)
        assertTrue(store.exists(staged.fileName))
        assertTrue(store.deleteStored(staged.fileName))
        assertFalse(store.exists(staged.fileName))
    }

    @Test
    fun preservesPngWhenImageHasTransparency() {
        val store = AndroidAttachmentStore(tempDir)
        val pngBytes = createBitmapBytes(600, 400, Bitmap.CompressFormat.PNG, alpha = true)
        val staged = store.stageFromBytes(pngBytes, AttachmentPolicy.MEDIA_TYPE_PNG)
        assertEquals(AttachmentPolicy.MEDIA_TYPE_PNG, staged.mediaType)
        assertTrue(staged.fileName.endsWith(".png"))
    }

    @Test
    fun rejectsCorruptBytesAndLowStorage() {
        val store = AndroidAttachmentStore(tempDir)
        assertFailsWith<UnsupportedAttachmentFormatException> {
            store.stageFromBytes(byteArrayOf(1, 2, 3, 4))
        }

        val lowSpaceStore = AndroidAttachmentStore(tempDir, availableBytesProvider = { 1024L })
        val valid = createBitmapBytes(200, 200)
        assertFailsWith<InsufficientStorageException> {
            lowSpaceStore.stageFromBytes(valid)
        }
    }
}
