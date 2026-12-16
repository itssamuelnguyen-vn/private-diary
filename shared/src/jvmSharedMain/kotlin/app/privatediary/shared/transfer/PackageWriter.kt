package app.privatediary.shared.transfer

import app.privatediary.shared.container.ContainerCodec
import app.privatediary.shared.container.ContainerFormat
import app.privatediary.shared.container.EncryptingOutputStream
import app.privatediary.shared.container.ensureThat
import app.privatediary.shared.container.hex
import app.privatediary.shared.container.readBounded
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.wipe
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageManifest
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.Json

/**
 * Writes a `.pdpkg` (SPEC 5.4) to [OutputStream] as it goes, in the `.pdbak` envelope (SPEC 7.2) with magic "PDPK":
 * a new random package key PK, wrapped by the transfer password or sealed to the paired phone, and a ZIP built inside
 * the encrypted stream (64 KiB chunks); no plaintext reaches the disk. Items and attachments are checked with the
 * reader's rules before they are written.
 */
class PackageWriter(
    private val sodium: SodiumPrimitives = Sodium.primitives,
    val limits: PackageLimits = PackageLimits.DEFAULT,
) {
    private val json = Json { encodeDefaults = true }

    /**
     * Writes the whole package for [source] to [out] (not closed), wrapping a new PK as [wrap] says. Throws
     * [PackageException] (UnsafeKdfParams, InvalidItem, TooManyTags, ManifestMismatch, AttachmentMismatch, TooLarge)
     * before or while writing, and `CryptoException.InvalidInput` for a public key libsodium refuses; on any error the
     * bytes already written are not a valid package and must be discarded. PK and attachment plaintext are wiped after
     * use.
     */
    fun write(out: OutputStream, source: PackageSource, wrap: PackageWrap) {
        val manifest = source.manifest()
        PackageRules.checkManifest(manifest, limits)
        val check = PackageContentCheck(manifest, limits)
        writePayload(out, wrap) { payload ->
            // `use` ends the Deflater (native plaintext window) even on failure; closing does not end the stream.
            ZipOutputStream(payload).use { zip -> writeArchive(zip, manifest, source, check) }
        }
    }

    /**
     * Checks one item with the reader's own rules (SPEC 5.4: lower-case UUID id, real date, mood, time zone offset,
     * timestamps, tag names and how many) and returns it with its tags normalized as the phone keeps them. The desktop
     * outbox runs this when a draft is saved, so a draft that could never be packaged is refused at once rather than at
     * export.
     * Checks that span items or attachments (duplicate ids, manifest) still run in [write]. Throws
     * [PackageException.InvalidItem] or [PackageException.TooManyTags].
     */
    fun checkItem(item: OutboxItem): OutboxItem = PackageRules.normalizeItem(item, limits)

    private fun writeArchive(
        zip: ZipOutputStream,
        manifest: PackageManifest,
        source: PackageSource,
        check: PackageContentCheck,
    ) {
        zip.putNextEntry(ZipEntry(PackageArchiveNames.MANIFEST))
        zip.write(json.encodeToString(PackageManifest.serializer(), manifest).encodeToByteArray())
        zip.closeEntry()
        zip.putNextEntry(ZipEntry(PackageArchiveNames.ITEMS))
        var items = 0
        for (item in source.items()) {
            check.item(item)
            zip.write(json.encodeToString(OutboxItem.serializer(), item).encodeToByteArray())
            zip.write('\n'.code)
            items++
        }
        zip.closeEntry()
        ensureThat(items == manifest.counts.items) { PackageException.ManifestMismatch("Item count") }
        check.finish()
        for (info in manifest.attachments) {
            val data = source.openAttachment(info.id).use {
                readBounded(it, limits.maxAttachmentBytes.toLong(), "attachment", PackageErrors)
            }
            try {
                ensureThat(data.size.toLong() == info.size && hex(Sha256(sodium).hash(data)) == info.sha256) {
                    PackageException.AttachmentMismatch(info.id)
                }
                zip.putNextEntry(ZipEntry(PackageArchiveNames.attachment(info.id)))
                zip.write(data)
                zip.closeEntry()
            } finally {
                data.wipe()
            }
        }
        zip.finish()
    }

    /**
     * The envelope around whatever [payload] writes: a new random PK wrapped as [wrap] says, the prefix as AD of the
     * first chunk, then the encrypted chunks. Reused by tests (hostile archives).
     */
    internal fun writePayload(out: OutputStream, wrap: PackageWrap, payload: (OutputStream) -> Unit) {
        val pk = sodium.randomBytes(PackageHeaderCodec.PK_BYTES)
        try {
            val header = PackageHeaderCodec.encode(PackageHeaderCodec.build(wrap, pk, sodium))
            check(header.size <= limits.maxHeaderBytes) { "header too large" }
            val ad = ContainerCodec.writePrefix(out, ContainerFormat.PDPKG, header)
            val encrypted = EncryptingOutputStream(out, pk, ad, sodium)
            try {
                payload(encrypted)
                encrypted.finish()
            } finally {
                encrypted.abandon() // after finish: no-op; on failure: wipes the stream state and buffered plaintext
            }
            out.flush()
        } finally {
            pk.wipe()
        }
    }
}
