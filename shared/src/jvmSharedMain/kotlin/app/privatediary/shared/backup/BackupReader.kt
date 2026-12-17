package app.privatediary.shared.backup

import app.privatediary.shared.container.ArchiveOrder
import app.privatediary.shared.container.ArchiveSource
import app.privatediary.shared.container.AttachmentInput
import app.privatediary.shared.container.ContainerCodec
import app.privatediary.shared.container.ContainerFormat
import app.privatediary.shared.container.DecryptingInputStream
import app.privatediary.shared.container.JsonDepth
import app.privatediary.shared.container.LineReader
import app.privatediary.shared.container.TotalBudget
import app.privatediary.shared.container.hex
import app.privatediary.shared.container.readBounded
import app.privatediary.shared.crypto.Sha256
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.wipe
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BoundedList
import app.privatediary.shared.model.TooManyElementsException
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * BK of a verified backup and the prefix it was verified with, for [BackupReader.read] (no second Argon2id).
 * Security: holds key material; [close] wipes BK, and the caller must close it (`use { }`).
 */
class BackupKey internal constructor(internal val bk: ByteArray, internal val prefix: ByteArray) : AutoCloseable {
    override fun close() = bk.wipe()

    override fun toString() = "BackupKey(***)"
}

/**
 * Result of the first pass: what the backup holds, and the key for the second pass. Security: [close] (or closing
 * [key]) wipes BK; close it once the restore is done or abandoned.
 */
class Verified(val summary: BackupSummary, val key: BackupKey) : AutoCloseable {
    override fun close() = key.close()

    override fun toString() = "Verified(summary=$summary, key=***)"
}

/**
 * Reads a `.pdbak` in two passes, without temporary files (SPEC 7.4, 7.5):
 * - [verify]: derives BK, decrypts everything, requires TAG_FINAL and no trailing byte, checks every attachment
 *   against the manifest (size, SHA-256) and every SPEC 7.1 rule; calls no sink.
 * - [read]: the same checks again on the same file, handing the data to a [BackupSink]; `commit` only at the very
 *   end, `abort` on any error.
 * Every limit of [limits] is applied to the bytes really read (zip bomb guard).
 */
class BackupReader(
    private val sodium: SodiumPrimitives = Sodium.primitives,
    val limits: BackupLimits = BackupLimits.DEFAULT,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * First pass over the whole of [input] (SPEC 7.4): derives BK from [secret] and checks everything; calls no sink.
     * Throws [BackupException]: NotABackup, NewerVersion, HeaderTooLarge, MalformedHeader, UnsafeKdfParams (before
     * any key derivation), WrongPassword, WrongRecoveryKey, Corrupted, BadArchive, TooLarge, ManifestMismatch,
     * AttachmentMismatch, InvalidContent (BackupRules). Only a read error of [input] itself escapes as
     * `IOException`. [secret] stays the caller's (not wiped). Security: the result holds BK; close it after [read].
     */
    fun verify(input: InputStream, secret: BackupSecret): Verified {
        val prefix = ContainerCodec.readPrefix(input, ContainerFormat.PDBAK, limits.maxHeaderBytes, BackupErrors)
        val parsed = BackupHeaderCodec.decode(prefix.headerJson)
        val bk = unwrapBk(parsed, secret, sodium)
        try {
            val summary = readArchive(input, bk, prefix.ad, parsed.header.createdAt, sink = null)
            return Verified(summary, BackupKey(bk, prefix.ad))
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: cleanup only
            bk.wipe()
            throw t
        }
    }

    /**
     * The Argon2id salt of the password wrap, read from the header only (nothing is decrypted): the app counts tries of
     * its own password against the attempt limit when a file carries its keyfile's salt (review 4b-2 #6, SPEC 7.4).
     * Throws [BackupException] (NotABackup, NewerVersion, HeaderTooLarge, MalformedHeader, UnsafeKdfParams).
     */
    fun passwordSaltOf(input: InputStream): ByteArray {
        val prefix = ContainerCodec.readPrefix(input, ContainerFormat.PDBAK, limits.maxHeaderBytes, BackupErrors)
        return BackupHeaderCodec.decode(prefix.headerJson).salt.copyOf()
    }

    /**
     * Second pass over the SAME file (SPEC 7.5): the same checks, handing the data to [sink]; `commit` only at the
     * very end, `abort` (then rethrow) on any error. Throws [BackupException.ChangedBetweenPasses] if the prefix
     * differs from the verified one, and every error of [verify]. Does not close [key].
     */
    fun read(input: InputStream, key: BackupKey, sink: BackupSink): BackupSummary {
        try {
            val prefix = ContainerCodec.readPrefix(input, ContainerFormat.PDBAK, limits.maxHeaderBytes, BackupErrors)
            ensure(prefix.ad.contentEquals(key.prefix)) { BackupException.ChangedBetweenPasses() }
            val parsed = BackupHeaderCodec.decode(prefix.headerJson)
            val summary = readArchive(input, key.bk, prefix.ad, parsed.header.createdAt, sink)
            sink.commit()
            return summary
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: the sink drops what it got
            sink.abort()
            throw t
        }
    }

    private fun readArchive(
        input: InputStream,
        bk: ByteArray,
        ad: ByteArray,
        createdAt: Long,
        sink: BackupSink?,
    ): BackupSummary {
        val source = ArchiveSource(input)
        val plain = DecryptingInputStream(source, bk, ad, sodium, BackupErrors)
        // Closing the ZIP ends its Inflater (native plaintext window) and closes `plain` (wipes the last chunk).
        val zip = ZipInputStream(plain)
        try {
            val state = ArchiveState(sink)
            source.zipErrorsAsBadArchive(BackupErrors) {
                while (true) {
                    val entry = zip.nextEntry ?: break
                    state.onFile(entry.name, zip)
                }
            }
            state.finish()
            // The rest (the ZIP central directory) must also authenticate, up to TAG_FINAL and the end of the file.
            drain(plain, state.budget)
            return state.summary(createdAt)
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

    /** What has been read so far; checks order, names, duplicates and counts. */
    private inner class ArchiveState(private val sink: BackupSink?) {
        val budget = TotalBudget(limits.maxTotalBytes, BackupErrors)
        private val seen = HashSet<String>()
        private val order = ArchiveOrder(ArchiveNames.REQUIRED, BackupErrors)
        private var manifest: BackupManifest? = null
        private var content: BackupContentCheck? = null
        private var expected: Map<String, BackupAttachmentInfo> = emptyMap()
        private val attachmentsSeen = HashSet<String>()
        private var entries = 0
        private var tags = 0
        private var templates = 0
        private var ignoredSettings = 0
        private var firstDate: String? = null
        private var lastDate: String? = null

        fun onFile(name: String, data: InputStream) {
            // Redundant defence: every attachment must be in the manifest (at most maxAttachments) and names are
            // unique, so this cannot fire today. Kept so a later change to those rules cannot lift the file count.
            val maxFiles = limits.maxAttachments + ArchiveNames.REQUIRED.size
            ensure(seen.size < maxFiles) { BackupException.TooLarge("files") }
            val attachmentId = ArchiveNames.classify(name)
            ensure(seen.add(name)) { BackupException.BadArchive("Duplicate file in the archive") }
            ensure(manifest != null || name == ArchiveNames.MANIFEST) {
                BackupException.BadArchive("Manifest not first")
            }
            order.check(name, isAttachment = attachmentId != null)
            when {
                attachmentId != null -> onAttachment(attachmentId, data)
                name == ArchiveNames.MANIFEST -> onManifest(data)
                name == ArchiveNames.TAGS -> decodeList(data, TagSer, limits.maxTags, "tags").forEach {
                    checkNotNull(content).tag(it)
                    tags++
                    sink?.tag(it)
                }
                name == ArchiveNames.TEMPLATES -> {
                    val list = decodeList(data, TemplateSer, limits.maxTemplates, "templates")
                    list.forEach {
                        checkNotNull(content).template(it)
                        templates++
                        sink?.template(it)
                    }
                }
                name == ArchiveNames.SETTINGS -> {
                    val all = decodeAndWipe(settingsBytes(data), SettingsSer, "settings")
                    val kept = BackupSettingKeys.keepAllowed(all)
                    ignoredSettings = all.values.size - kept.values.size
                    sink?.settings(kept)
                }
                else -> onEntries(data)
            }
        }

        private fun onManifest(data: InputStream) {
            val bytes = readBounded(data, limits.maxManifestBytes, "manifest", BackupErrors, budget)
            val m = decodeAndWipe(bytes, BackupManifest.serializer(), "manifest")
            BackupRules.checkManifest(m, limits)
            val check = BackupContentCheck(m)
            manifest = m
            content = check
            expected = check.expected
            sink?.begin(m)
        }

        private fun onEntries(data: InputStream) {
            val lines = LineReader(
                data, limits.maxEntryLineBytes, limits.maxEntriesBytes, budget, BackupErrors, "entries", "entry",
            )
            try {
                for (line in generateSequence { lines.next() }.filter { it.isNotEmpty() }) {
                    ensure(entries < limits.maxEntries) { BackupException.TooLarge("entry count") }
                    val entry = decodeAndWipe(line, EntrySer, "entries")
                    checkNotNull(content).entry(entry)
                    entries++
                    if (firstDate == null || entry.entryDate < firstDate!!) firstDate = entry.entryDate
                    if (lastDate == null || entry.entryDate > lastDate!!) lastDate = entry.entryDate
                    sink?.entry(entry)
                }
            } finally {
                lines.wipe()
            }
        }

        /** Held whole (one-shot SHA-256), but only up to 32 MiB, counted while reading. */
        private fun onAttachment(id: String, data: InputStream) {
            val info = expected[id] ?: throw BackupException.ManifestMismatch("Attachment not in the manifest")
            val bytes = readBounded(data, limits.maxAttachmentBytes.toLong(), "attachment", BackupErrors, budget)
            try {
                ensure(bytes.size.toLong() == info.size && hex(Sha256(sodium).hash(bytes)) == info.sha256) {
                    BackupException.AttachmentMismatch(id)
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
            val m = manifest ?: throw BackupException.BadArchive("No manifest")
            ensure(seen.containsAll(ArchiveNames.REQUIRED)) {
                BackupException.BadArchive("Missing file in the archive")
            }
            checkNotNull(content).finish()
            ensure(attachmentsSeen == expected.keys) { BackupException.ManifestMismatch("Missing attachment") }
            ensure(entries == m.counts.entries && tags == m.counts.tags && templates == m.counts.templates) {
                BackupException.ManifestMismatch("Counts")
            }
        }

        fun summary(createdAt: Long) = BackupSummary(
            entries, attachmentsSeen.size, tags, templates, firstDate, lastDate, createdAt, ignoredSettings,
        )

        private fun settingsBytes(data: InputStream) =
            readBounded(data, limits.maxSettingsBytes, "settings", BackupErrors, budget)

        private fun small(data: InputStream, what: String) =
            readBounded(data, limits.maxSmallFileBytes, what, BackupErrors, budget)

        private fun <T> decodeList(data: InputStream, serializer: KSerializer<T>, max: Int, what: String): List<T> =
            decodeAndWipe(small(data, what), BoundedList(serializer, max, what), what)

        /** Decodes [bytes] (plaintext of the archive) and wipes them, whatever happens. */
        private fun <T> decodeAndWipe(bytes: ByteArray, serializer: KSerializer<T>, what: String): T = try {
            JsonDepth.check(bytes, BackupErrors)
            json.decodeFromString(serializer, bytes.decodeToString(throwOnInvalidSequence = true))
        } catch (expected: TooManyElementsException) {
            throw BackupException.TooLarge(expected.what)
        } catch (e: SerializationException) {
            throw BackupException.BadArchive("Malformed $what", e)
        } catch (e: IllegalArgumentException) {
            throw BackupException.BadArchive("Malformed $what", e)
        } catch (e: CharacterCodingException) {
            throw BackupException.BadArchive("Malformed $what", e)
        } finally {
            bytes.wipe()
        }
    }

    private companion object {
        const val DRAIN_BLOCK = 64 * 1024
    }
}
