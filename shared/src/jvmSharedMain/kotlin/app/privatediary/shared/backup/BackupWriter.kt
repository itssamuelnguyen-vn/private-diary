package app.privatediary.shared.backup

import app.privatediary.shared.container.ContainerCodec
import app.privatediary.shared.container.ContainerFormat
import app.privatediary.shared.container.EncryptingOutputStream
import app.privatediary.shared.container.hex
import app.privatediary.shared.container.putStoredFile
import app.privatediary.shared.container.readBounded
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.wipe
import app.privatediary.shared.model.BackupManifest
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Writes a `.pdbak` (SPEC 7.1, 7.2) to [OutputStream] as it goes: the ZIP is built inside the encrypted stream, in
 * 64 KiB chunks; no plaintext reaches the disk at any step. Entries are taken one by one from the source, each
 * attachment is read once (at most 32 MiB) and checked against the manifest (size, SHA-256) before it is written, not
 * compressed again.
 */
class BackupWriter(
    private val sodium: SodiumPrimitives = Sodium.primitives,
    val limits: BackupLimits = BackupLimits.DEFAULT,
) {
    private val json = Json { encodeDefaults = true }

    /**
     * What can refuse a backup before anything is written (SPEC 7.1): the limits of the manifest and the tags and
     * templates. Run before the target file is opened, so a diary over the limits never touches it.
     */
    fun check(source: BackupSource) {
        val manifest = source.manifest()
        BackupRules.checkManifest(manifest, limits)
        val content = BackupContentCheck(manifest)
        source.tags().forEach(content::tag)
        source.templates().forEach(content::template)
    }

    fun write(out: OutputStream, source: BackupSource, keys: BackupWrapKeys, createdAt: Long) {
        val manifest = source.manifest()
        BackupRules.checkManifest(manifest, limits)
        writePayload(out, keys, createdAt) { payload ->
            // `use` ends the Deflater (native plaintext window) even on failure; closing does not end the stream.
            ZipOutputStream(payload).use { zip -> writeArchive(zip, manifest, source) }
        }
    }

    private fun writeArchive(zip: ZipOutputStream, manifest: BackupManifest, source: BackupSource) {
        val check = BackupContentCheck(manifest)
        val tags = source.tags().onEach(check::tag)
        val templates = source.templates().onEach(check::template)
        val settings = source.settings().also(BackupSettingKeys::requireAllowed)
        ensure(tags.size == manifest.counts.tags && templates.size == manifest.counts.templates) {
            BackupException.ManifestMismatch("Counts")
        }
        zip.file(ArchiveNames.MANIFEST, json.encodeToString(BackupManifest.serializer(), manifest).bytes())
        zip.file(ArchiveNames.TAGS, json.encodeToString(ListSerializer(TagSer), tags).bytes())
        zip.file(ArchiveNames.TEMPLATES, json.encodeToString(ListSerializer(TemplateSer), templates).bytes())
        zip.file(ArchiveNames.SETTINGS, json.encodeToString(SettingsSer, settings).bytes())
        zip.putNextEntry(ZipEntry(ArchiveNames.ENTRIES))
        var entries = 0
        for (entry in source.entries()) {
            check.entry(entry)
            zip.write(json.encodeToString(EntrySer, entry).encodeToByteArray())
            zip.write('\n'.code)
            entries++
        }
        zip.closeEntry()
        if (entries != manifest.counts.entries) throw BackupException.ManifestMismatch("Entry count")
        check.finish()
        for (info in manifest.attachments) {
            val data = source.openAttachment(info.id).use {
                readBounded(it, limits.maxAttachmentBytes.toLong(), "attachment", BackupErrors)
            }
            try {
                if (data.size.toLong() != info.size || hex(Sha256(sodium).hash(data)) != info.sha256) {
                    throw BackupException.AttachmentMismatch(info.id)
                }
                zip.putStoredFile(ArchiveNames.attachment(info.id), data)
            } finally {
                data.wipe()
            }
        }
        zip.finish()
    }

    /**
     * The envelope of SPEC 7.2 around whatever [payload] writes: a new random BK, wrapped by KEK_pass and KEK_rec,
     * the prefix as AD of the first chunk, then the encrypted chunks. Reused by tests (hostile archives).
     */
    internal fun writePayload(
        out: OutputStream,
        keys: BackupWrapKeys,
        createdAt: Long,
        payload: (OutputStream) -> Unit,
    ) {
        val bk = sodium.randomBytes(BackupHeaderCodec.BK_BYTES)
        try {
            val header = BackupHeaderCodec.encode(buildHeader(keys, bk, createdAt, sodium))
            check(header.size <= limits.maxHeaderBytes) { "header too large" }
            val ad = ContainerCodec.writePrefix(out, ContainerFormat.PDBAK, header)
            val encrypted = EncryptingOutputStream(out, bk, ad, sodium)
            try {
                payload(encrypted)
                encrypted.finish()
            } finally {
                encrypted.abandon() // after finish: no-op; on failure: wipes the stream state and buffered plaintext
            }
            out.flush()
        } finally {
            bk.wipe()
        }
    }

    private fun ZipOutputStream.file(name: String, data: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(data)
        closeEntry()
    }
}

private fun String.bytes() = encodeToByteArray()

internal val TagSer = app.privatediary.shared.model.BackupTag.serializer()
internal val TemplateSer = app.privatediary.shared.model.BackupTemplate.serializer()
internal val SettingsSer = app.privatediary.shared.model.BackupSettings.serializer()
internal val EntrySer = app.privatediary.shared.model.BackupEntry.serializer()
