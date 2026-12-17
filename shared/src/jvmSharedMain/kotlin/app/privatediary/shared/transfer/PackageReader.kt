package app.privatediary.shared.transfer

import app.privatediary.shared.container.ArchiveOrder
import app.privatediary.shared.container.ArchiveSource
import app.privatediary.shared.container.AttachmentInput
import app.privatediary.shared.container.ContainerCodec
import app.privatediary.shared.container.ContainerFormat
import app.privatediary.shared.container.ContainerPrefix
import app.privatediary.shared.container.DecryptingInputStream
import app.privatediary.shared.container.JsonDepth
import app.privatediary.shared.container.LineReader
import app.privatediary.shared.container.TotalBudget
import app.privatediary.shared.container.ensureThat
import app.privatediary.shared.container.hex
import app.privatediary.shared.container.readBounded
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.wipe
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageManifest
import app.privatediary.shared.model.TooManyElementsException
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Reads a `.pdpkg` (SPEC 5.4) in two passes, without temporary files, like a `.pdbak` (SPEC 7.2):
 * - [wrapMethod]: the header only, so the phone knows whether to ask for the transfer password.
 * - [verify]: unwraps PK, decrypts everything, requires TAG_FINAL and no trailing byte, checks every item, every
 *   attachment against the manifest (size, SHA-256) and every archive rule; calls no sink.
 * - [read]: the same checks again on the same file, handing the data to a [PackageSink]; `commit` only at the very
 *   end, `abort` on any error.
 * Every limit of [limits] is applied to the bytes really read (zip bomb guard).
 */
class PackageReader(
    private val sodium: SodiumPrimitives = Sodium.primitives,
    val limits: PackageLimits = PackageLimits.DEFAULT,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Reads only the prefix and header of [input] and returns how the package is opened (ask for the transfer
     * password, or use the phone's key). Throws [PackageException] (NotAPackage, NewerVersion, HeaderTooLarge,
     * MalformedHeader, UnsafeKdfParams) for a file that could never be opened.
     */
    fun wrapMethod(input: InputStream): WrapMethod = PackageHeaderCodec.decode(readPrefix(input).headerJson).method

    /**
     * First pass over the whole of [input]: unwraps PK with [secret] and checks everything; calls no sink. Throws
     * [PackageException] (WrongSecretKind, WrongPassword, NotForThisDevice, Corrupted, BadArchive, TooLarge,
     * ManifestMismatch, AttachmentMismatch, InvalidItem, TooManyTags, and the header errors of [wrapMethod]); a damaged
     * ZIP inside the stream is BadArchive. Only a read error of [input] itself escapes as `IOException`, and Argon2id
     * failing to get its memory as `CryptoException.KdfFailed` (phase 5d: the phone reports it). Security: the
     * returned [VerifiedPackage.key] holds PK; close it after [read]. [VerifiedPackage.preview] is the confirmation
     * list (SPEC 5.4), returned only when everything passed; show it, and call [read] only after the user confirmed.
     */
    fun verify(input: InputStream, secret: PackageSecret): VerifiedPackage {
        val prefix = readPrefix(input)
        val parsed = PackageHeaderCodec.decode(prefix.headerJson)
        val pk = unwrapPk(parsed, secret, sodium)
        try {
            val state = readArchive(input, pk, prefix.ad, sink = null, expected = null)
            return VerifiedPackage(state.summary(), state.preview, PackageKey(pk, prefix.ad, state.fingerprint()))
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: cleanup only
            pk.wipe()
            throw t
        }
    }

    /**
     * Second pass over the SAME file: the same checks, handing the data to [sink]; `commit` only at the very end,
     * `abort` (then rethrow) on any error. Throws [PackageException.ChangedBetweenPasses] if the prefix differs from
     * the verified one or if the manifest or any item line differs from what [verify] read (the list the user
     * confirmed), and every error of [verify]. Does not close [key].
     */
    fun read(input: InputStream, key: PackageKey, sink: PackageSink): PackageSummary {
        try {
            val prefix = readPrefix(input)
            ensureThat(prefix.ad.contentEquals(key.prefix)) { PackageException.ChangedBetweenPasses() }
            PackageHeaderCodec.decode(prefix.headerJson)
            val summary = readArchive(input, key.pk, prefix.ad, sink, expected = key.seen).summary()
            sink.commit()
            return summary
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: the sink drops what it got
            sink.abort()
            throw t
        }
    }

    private fun readPrefix(input: InputStream): ContainerPrefix =
        ContainerCodec.readPrefix(input, ContainerFormat.PDPKG, limits.maxHeaderBytes, PackageErrors)

    /** Reads the whole archive; with [expected] (pass 2), the manifest and every item line must hash as in pass 1. */
    private fun readArchive(
        input: InputStream,
        pk: ByteArray,
        ad: ByteArray,
        sink: PackageSink?,
        expected: PassFingerprint?,
    ): ArchiveState {
        val source = ArchiveSource(input)
        val plain = DecryptingInputStream(source, pk, ad, sodium, PackageErrors)
        // Closing the ZIP ends its Inflater (native plaintext window) and closes `plain` (wipes the last chunk).
        val zip = ZipInputStream(plain)
        try {
            val state = ArchiveState(sink, expected)
            source.zipErrorsAsBadArchive(PackageErrors) {
                while (true) {
                    val entry = zip.nextEntry ?: break
                    state.onFile(entry.name, zip)
                }
            }
            state.finish()
            // The rest (the ZIP central directory) must also authenticate, up to TAG_FINAL and the end of the file.
            drain(plain, state.budget)
            return state
        } finally {
            zip.close()
        }
    }

    private fun drain(input: InputStream, budget: TotalBudget) {
        val buffer = ByteArray(DRAIN_BLOCK)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            budget.take(n)
        }
    }

    /** What has been read so far; checks order, names, duplicates, items and counts. */
    private inner class ArchiveState(private val sink: PackageSink?, private val expected: PassFingerprint?) {
        val budget = TotalBudget(limits.maxTotalBytes, PackageErrors)
        private val seen = HashSet<String>()
        private val order = ArchiveOrder(PackageArchiveNames.REQUIRED, PackageErrors)
        private var manifest: PackageManifest? = null
        private var check: PackageContentCheck? = null
        private val attachmentsSeen = HashSet<String>()
        private var items = 0
        private var itemBytes = 0L
        private var firstDate: String? = null
        private var lastDate: String? = null
        private var manifestHash = ByteArray(0)
        private val itemHashes = ArrayList<ByteArray>()
        val preview = ArrayList<PackageItemPreview>()

        fun onFile(name: String, data: InputStream) {
            // Redundant defence: every attachment must be in the manifest (at most maxAttachments) and names are
            // unique, so this cannot fire today. Kept so a later change to those rules cannot lift the file count.
            val maxFiles = limits.maxAttachments + PackageArchiveNames.REQUIRED.size
            ensureThat(seen.size < maxFiles) { PackageException.TooLarge("files") }
            val attachmentId = PackageArchiveNames.classify(name)
            ensureThat(seen.add(name)) { PackageException.BadArchive("Duplicate file in the archive") }
            val content = check
            ensureThat(content != null || name == PackageArchiveNames.MANIFEST) {
                PackageException.BadArchive("Manifest not first")
            }
            order.check(name, isAttachment = attachmentId != null)
            when {
                content == null -> onManifest(data)
                attachmentId != null -> onAttachment(content, attachmentId, data)
                else -> onItems(content, data)
            }
        }

        private fun onManifest(data: InputStream) {
            val bytes = readBounded(data, limits.maxManifestBytes, "manifest", PackageErrors, budget)
            manifestHash = Sha256(sodium).hash(bytes)
            if (expected != null) {
                ensureThat(manifestHash.contentEquals(expected.manifest)) { PackageException.ChangedBetweenPasses() }
            }
            val m = decodeAndWipe(bytes, PackageManifest.serializer(), "manifest")
            PackageRules.checkManifest(m, limits)
            manifest = m
            check = PackageContentCheck(m, limits)
            sink?.begin(m)
        }

        private fun onItems(content: PackageContentCheck, data: InputStream) {
            val lines = LineReader(
                data, limits.maxItemLineBytes, limits.maxItemsBytes, budget, PackageErrors, "items", "item",
            )
            try {
                for (line in generateSequence { lines.next() }.filter { it.isNotEmpty() }) {
                    ensureThat(items < limits.maxItems) { PackageException.TooLarge("item count") }
                    checkSameAsPassOne(Sha256(sodium).hash(line))
                    itemBytes += line.size
                    val item = content.item(decodeAndWipe(line, OutboxItem.serializer(), "items"))
                    if (expected == null) preview += previewOf(item)
                    items++
                    if (firstDate.let { it == null || item.entryDate < it }) firstDate = item.entryDate
                    if (lastDate.let { it == null || item.entryDate > it }) lastDate = item.entryDate
                    sink?.item(item)
                }
            } finally {
                lines.wipe()
            }
        }

        /** Held whole (one-shot SHA-256), but only up to 32 MiB, counted while reading. */
        private fun onAttachment(content: PackageContentCheck, id: String, data: InputStream) {
            val info = content.expected[id] ?: throw PackageException.ManifestMismatch("Attachment not in the manifest")
            val bytes = readBounded(data, limits.maxAttachmentBytes.toLong(), "attachment", PackageErrors, budget)
            try {
                ensureThat(bytes.size.toLong() == info.size && hex(Sha256(sodium).hash(bytes)) == info.sha256) {
                    PackageException.AttachmentMismatch(id)
                }
                attachmentsSeen += id
                if (sink != null) {
                    val data = AttachmentInput(bytes)
                    try {
                        sink.attachment(info, data)
                    } finally {
                        data.expire()
                    }
                }
            } finally {
                bytes.wipe()
            }
        }

        fun finish() {
            val m = manifest ?: throw PackageException.BadArchive("No manifest")
            val content = check ?: throw PackageException.BadArchive("No manifest")
            ensureThat(seen.containsAll(PackageArchiveNames.REQUIRED)) {
                PackageException.BadArchive("Missing file in the archive")
            }
            ensureThat(items == m.counts.items) { PackageException.ManifestMismatch("Item count") }
            if (expected != null) {
                ensureThat(items == expected.items.size) { PackageException.ChangedBetweenPasses() }
            }
            content.finish()
            ensureThat(attachmentsSeen == content.expected.keys) {
                PackageException.ManifestMismatch("Missing attachment")
            }
        }

        /** Pass 1 keeps the hash of every item line; pass 2 compares each line with it. */
        private fun checkSameAsPassOne(hash: ByteArray) {
            if (expected == null) {
                itemHashes += hash
            } else {
                val seen = expected.items.getOrNull(items)
                ensureThat(seen != null && hash.contentEquals(seen)) { PackageException.ChangedBetweenPasses() }
            }
        }

        private fun previewOf(item: OutboxItem): PackageItemPreview {
            val title = item.title
            val cut = if (title.codePointCount(0, title.length) <= PackageItemPreview.MAX_TITLE_CHARS) {
                title
            } else {
                title.substring(0, title.offsetByCodePoints(0, PackageItemPreview.MAX_TITLE_CHARS))
            }
            return PackageItemPreview(item.itemId, item.entryDate, cut, item.tags.size, item.attachmentIds.size)
        }

        fun fingerprint() = PassFingerprint(manifestHash, itemHashes)

        fun summary(): PackageSummary {
            val m = checkNotNull(manifest)
            return PackageSummary(
                items, attachmentsSeen.size, firstDate, lastDate, m.createdAt, m.deviceId,
                attachmentBytes = m.attachments.sumOf { it.size },
                itemBytes = itemBytes,
            )
        }

        /** Decodes [bytes] (plaintext of the archive) and wipes them, whatever happens. */
        private fun <T> decodeAndWipe(bytes: ByteArray, serializer: KSerializer<T>, what: String): T = try {
            JsonDepth.check(bytes, PackageErrors)
            json.decodeFromString(serializer, bytes.decodeToString(throwOnInvalidSequence = true))
        } catch (expected: TooManyElementsException) {
            throw PackageRules.tooMany(expected.what)
        } catch (e: SerializationException) {
            throw PackageException.BadArchive("Malformed $what", e)
        } catch (e: IllegalArgumentException) {
            throw PackageException.BadArchive("Malformed $what", e)
        } catch (e: CharacterCodingException) {
            throw PackageException.BadArchive("Malformed $what", e)
        } finally {
            bytes.wipe()
        }
    }

    private companion object {
        const val DRAIN_BLOCK = 64 * 1024
    }
}
