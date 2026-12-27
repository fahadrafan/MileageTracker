package com.example.mileagetracker.backup

import com.example.mileagetracker.domain.attachment.AttachmentPolicy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry

// ZipInputStream handles decompression and CRCs but does not read the central directory.
// Check only the single-disk, non-ZIP64 subset used by Fuel Garage before reading any data.
internal class BackupZipDirectory(
    private val length: Long,
    private val read: (Long, Int) -> ByteArray
) {
    data class Entry(
        val name: String, val offset: Long, val flags: Int, val method: Int,
        val crc: Long, val compressed: Long, val size: Long
    )

    fun entries(limits: BackupArchiveLimits): List<Entry> {
        val tailSize = minOf(length, 22L + 65535).toInt()
        val tail = block(length - tailSize, tailSize)
        val end = (tailSize - 22 downTo 0).firstOrNull {
            tail.getInt(it) == 0x06054b50 && it + 22 + tail.u16(it + 20) == tailSize
        } ?: invalid()
        val count = tail.u16(end + 10)
        if (tail.getInt(end + 4) != 0 || tail.u16(end + 8) != count ||
            count !in 1..limits.maxEntries || count == 65535
        ) invalid()
        val directory = tail.u32(end + 16)
        val stop = length - tailSize + end
        if (directory + tail.u32(end + 12) != stop) invalid()

        var cursor = directory
        val seen = mutableSetOf<String>()
        var totalAttachmentBytes = 0L
        val entries = List(count) {
            val header = block(cursor, 46)
            if (header.getInt(0) != 0x02014b50 || header.u16(34) != 0) invalid()
            val nameLength = header.u16(28)
            val name = block(cursor + 46, nameLength).array().decodeToString()
            val isAttachment = name.startsWith("attachments/")
            if (isAttachment) {
                val fileName = name.removePrefix("attachments/")
                if (!AttachmentPolicy.isSafeFileName(fileName)) invalid()
            } else if (name != BACKUP_ARCHIVE_PAYLOAD_NAME && name != BACKUP_ARCHIVE_MANIFEST_NAME) {
                invalid()
            }
            if (!seen.add(name)) invalid()
            val attributes = header.getInt(38)
            val kind = (attributes ushr 16) and 0xf000
            // Only regular files (or no Unix type). Reject DOS directories, volumes and reparse points.
            if ((kind != 0 && kind != 0x8000) || (attributes and 0x418) != 0) invalid()
            val flags = header.u16(8)
            val method = header.u16(10)
            // Only UTF-8 names, deflate options and the data descriptor flag are supported.
            if (method != ZipEntry.STORED && method != ZipEntry.DEFLATED) invalid()
            val allowedFlags = if (method == ZipEntry.STORED) 0x0800 else 0x080e
            if ((flags and allowedFlags.inv()) != 0) invalid()
            val extra = header.u16(30)
            checkExtra(cursor + 46 + nameLength, extra)
            cursor += 46 + nameLength + extra + header.u16(32)
            if (cursor > stop) invalid()
            val size = header.u32(24)
            val limit = when {
                name == BACKUP_ARCHIVE_PAYLOAD_NAME -> limits.maxPayloadBytes
                name == BACKUP_ARCHIVE_MANIFEST_NAME -> limits.maxManifestBytes
                else -> limits.maxAttachmentBytes
            }
            if (size > limit || size > Int.MAX_VALUE) invalid()
            if (isAttachment) {
                totalAttachmentBytes += size
                if (totalAttachmentBytes > limits.maxTotalAttachmentsBytes) {
                    throw InvalidBackupArchiveError("the ZIP attachments exceed the supported size limit.")
                }
            }
            Entry(name, header.u32(42), flags, method, header.u32(16), header.u32(20), size)
        }.sortedBy { it.offset }
        if (cursor != stop ||
            BACKUP_ARCHIVE_PAYLOAD_NAME !in seen ||
            BACKUP_ARCHIVE_MANIFEST_NAME !in seen ||
            entries.first().offset != 0L
        ) invalid()
        entries.forEachIndexed { index, entry ->
            checkLocal(entry, entries.getOrNull(index + 1)?.offset ?: directory)
        }
        return entries
    }

    private fun checkLocal(entry: Entry, next: Long) {
        val header = block(entry.offset, 30)
        if (header.getInt(0) != 0x04034b50 || header.u16(6) != entry.flags || header.u16(8) != entry.method) invalid()
        val nameLength = header.u16(26)
        val name = block(entry.offset + 30, nameLength).array()
        if (!name.contentEquals(entry.name.encodeToByteArray())) invalid()
        val extra = header.u16(28)
        checkExtra(entry.offset + 30 + nameLength, extra)
        val dataEnd = entry.offset + 30 + nameLength + extra + entry.compressed
        if ((entry.flags and 8) == 0) {
            if (dataEnd != next || header.u32(14) != entry.crc ||
                header.u32(18) != entry.compressed || header.u32(22) != entry.size
            ) invalid()
        } else {
            // Streamed entries put the CRC and sizes after the compressed data.
            if (header.u32(14) !in listOf(0L, entry.crc) ||
                header.u32(18) !in listOf(0L, entry.compressed) ||
                header.u32(22) !in listOf(0L, entry.size)
            ) invalid()
            if (next - dataEnd !in listOf(12L, 16L)) invalid()
            if (next - dataEnd == 16L && block(dataEnd, 4).getInt(0) != 0x08074b50) invalid()
            val descriptor = block(next - 12, 12)
            if (descriptor.u32(0) != entry.crc || descriptor.u32(4) != entry.compressed ||
                descriptor.u32(8) != entry.size
            ) invalid()
        }
    }

    private fun checkExtra(offset: Long, length: Int) {
        if (length == 0) return
        val extra = block(offset, length)
        var pos = 0
        while (pos < length) {
            if (length - pos < 4 || extra.u16(pos) == 1) invalid() // ZIP64
            pos += 4 + extra.u16(pos + 2)
        }
        if (pos != length) invalid()
    }

    private fun block(offset: Long, size: Int): ByteBuffer {
        if (offset < 0 || offset + size > length) invalid()
        return ByteBuffer.wrap(read(offset, size)).order(ByteOrder.LITTLE_ENDIAN)
    }

    private fun ByteBuffer.u16(at: Int) = getShort(at).toInt() and 0xffff
    private fun ByteBuffer.u32(at: Int) = getInt(at).toLong() and 0xffffffffL
    private fun invalid(): Nothing = throw InvalidBackupArchiveError("the ZIP structure is incomplete or unsupported.")
}
