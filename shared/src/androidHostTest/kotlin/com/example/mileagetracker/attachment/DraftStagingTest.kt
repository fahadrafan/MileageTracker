package com.example.mileagetracker.attachment

import com.example.mileagetracker.domain.attachment.StagedAttachment
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DraftStagingTest {
    @Test
    fun startupPreservesRecentDraftPhotosButCleansPartialAndExpiredFiles() {
        val temp = Files.createTempDirectory("picker-restart").toFile()
        try {
            val now = System.currentTimeMillis()
            val store = AndroidAttachmentStore(temp, clock = { now })
            val bytes = byteArrayOf(1, 2, 3)
            val draft = StagedAttachment(
                "draft", "draft.jpg", "image/jpeg", 3, 3, AndroidAttachmentStore.sha256Hex(bytes), now
            )
            val photo = File(store.stagingDir, draft.fileName).apply { writeBytes(bytes) }
            val raw = File(store.stagingDir, "raw_photo.tmp").apply { writeBytes(bytes) }
            val part = File(store.stagingDir, ".photo.jpg.part").apply { writeBytes(bytes) }
            val old = File(store.stagingDir, "orphan.png").apply {
                writeBytes(bytes)
                assertTrue(setLastModified(now - 2 * 86_400_000L))
            }
            val restarted = AndroidAttachmentStore(temp, clock = { now })
            restarted.cleanupOrphanedStaging()
            assertTrue(restarted.isStagedAttachmentValid(draft))
            assertFalse(raw.exists())
            assertFalse(part.exists())
            assertFalse(old.exists())
            photo.writeBytes(byteArrayOf(3, 2, 1))
            assertFalse(restarted.isStagedAttachmentValid(draft))
            restarted.discardStaged(draft.fileName)
            assertFalse(photo.exists())
        } finally {
            temp.deleteRecursively()
        }
    }
}
