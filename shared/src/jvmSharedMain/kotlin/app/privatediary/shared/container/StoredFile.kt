package app.privatediary.shared.container

import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Adds [data] as it is (ZIP method STORED): for photos, which are compressed already. Compressing them again took more
 * than half the time of a backup and saved 1 % (docs/design/backup-speed.md). Any ZIP reader takes such a file, so the
 * formats that hold it do not change.
 */
fun ZipOutputStream.putStoredFile(name: String, data: ByteArray) {
    val entry = ZipEntry(name)
    entry.method = ZipEntry.STORED
    entry.size = data.size.toLong()
    entry.compressedSize = entry.size
    entry.crc = CRC32().apply { update(data) }.value
    putNextEntry(entry)
    write(data)
    closeEntry()
}
