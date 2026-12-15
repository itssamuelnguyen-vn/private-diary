package app.privatediary.desktop.outbox

import app.privatediary.desktop.security.DesktopPasswordPolicy
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.crypto.wipe
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageCounts
import app.privatediary.shared.model.PackageManifest
import app.privatediary.shared.transfer.PackageSource
import app.privatediary.shared.transfer.PackageWrap
import app.privatediary.shared.transfer.PackageWriter
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * "Export .pdpkg" of SPEC 5.4, the transfer-password kind (not paired yet): every Ready draft goes into one package
 * written by the 5a [PackageWriter]. Sending to a paired phone (`crypto_box_seal`) is phase 6.
 *
 * The package is encrypted as it is written, into `<target>.part`, fsynced, then renamed to [target]; an existing
 * file is never overwritten and on any error the part file is deleted. Image plaintext lives only in RAM and is
 * wiped once the writer has read it.
 *
 * The laptop gets no ACK for a file, so after the user moved the package to the phone, "mark as sent" runs in two
 * steps: [prepareMarkSent] says what would be destroyed, [confirmMarkSent] destroys it (crypto-shredding).
 */
class OutboxExporter(
    private val sodium: SodiumPrimitives = Sodium.primitives,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val appVersion: String = APP_VERSION,
    /** Argon2id parameters of the transfer password; the app always uses [DEFAULT_PARAMS] (tests pass lighter ones). */
    val transferParams: KdfParams = DEFAULT_PARAMS,
) {
    private val writer = PackageWriter(sodium)

    /**
     * Writes the Ready drafts of [store] to [target], wrapped with [transferPassword] (NFC, Argon2id with [params]
     * and a new salt; SPEC 5.4, 6.1); it follows the main password rule ([DesktopPasswordPolicy]: at least 10
     * characters after NFC and a zxcvbn score of at least 3, the device name counting as a weak word). Throws
     * [OutboxException.TransferPasswordTooShort], TransferPasswordTooWeak, NothingReady, TargetExists, Corrupted (a
     * damaged draft), Closed, a `PackageException` from the writer, or `IOException`.
     */
    fun exportWithPassword(
        store: OutboxStore,
        target: Path,
        transferPassword: CharSequence,
        params: KdfParams = transferParams,
    ): ExportReceipt {
        val drafts = store.readyDrafts()
        val identity = store.identity
        val source = DraftSource(store, drafts, manifest(drafts, identity.deviceId))
        Password.fromChars(transferPassword).use { password ->
            val refused = when (DesktopPasswordPolicy.verdict(password, transferPassword, listOf(identity.name))) {
                DesktopPasswordPolicy.Verdict.TOO_SHORT -> OutboxException.TransferPasswordTooShort()
                DesktopPasswordPolicy.Verdict.TOO_WEAK -> OutboxException.TransferPasswordTooWeak()
                DesktopPasswordPolicy.Verdict.OK -> when {
                    drafts.isEmpty() -> OutboxException.NothingReady()
                    Files.exists(target) -> OutboxException.TargetExists()
                    else -> null
                }
            }
            if (refused != null) throw refused
            writeAtomically(target) { out -> writer.write(out, source, PackageWrap.TransferPassword(password, params)) }
        }
        val items = drafts.map { it.itemId to it.revision }
        return ExportReceipt(target, items, identity.deviceId, PackageStamp.of(target))
    }

    /** Sorts the drafts of [receipt] by what "mark as sent" would do now. Changes nothing. */
    fun prepareMarkSent(store: OutboxStore, receipt: ExportReceipt): MarkSentConfirmation {
        val destroy = mutableListOf<String>()
        val changed = mutableListOf<String>()
        val gone = mutableListOf<String>()
        for ((itemId, revision) in receipt.items) {
            when (store.version(itemId)) {
                null -> gone += itemId
                DraftState.READY to revision -> destroy += itemId
                else -> changed += itemId
            }
        }
        val stillOurs = receipt.stamp?.takeIf { it.matches(receipt.target) }
        return MarkSentConfirmation(
            destroy.sorted(), changed.sorted(), gone.sorted(), receipt.target.takeIf { stillOurs != null },
            receipt.items.toMap(), receipt.deviceId, stillOurs,
        )
    }

    /**
     * After the user confirmed: destroys every draft of [confirmation] still Ready at its exported revision (checked
     * again now, so text written since the question survives). With [deletePackage] it then deletes
     * [MarkSentConfirmation.packageFile] too, only if that file is still the unchanged package of this export (checked
     * again now). Returns how many drafts were destroyed. Throws [OutboxException.ConfirmationMismatch] if
     * [confirmation] was used already or belongs to another outbox, `IOException` if the package cannot be deleted.
     */
    fun confirmMarkSent(store: OutboxStore, confirmation: MarkSentConfirmation, deletePackage: Boolean = false): Int {
        if (confirmation.deviceId != store.identity.deviceId) throw OutboxException.ConfirmationMismatch()
        val steps = claimMarkSent(confirmation, deletePackage)
        val destroyed = steps.filterIsInstance<PendingDestroy.Draft>().count { step ->
            store.discardIfUnchanged(step.itemId, checkNotNull(step.readyAt))
        }
        steps.filterIsInstance<PendingDestroy.Package>().forEach { it.carryOut(store) }
        return destroyed
    }

    /**
     * After the user confirmed, for an app that does it later (SPEC 5.3 "Huỷ và khoá app"): uses [confirmation] up
     * and returns what is to be done, without touching the outbox: each draft to destroy if still Ready at its exported
     * revision, then, with [deletePackage], the package if still unchanged. Throws
     * [OutboxException.ConfirmationMismatch] if [confirmation] was used already.
     */
    fun claimMarkSent(confirmation: MarkSentConfirmation, deletePackage: Boolean): List<PendingDestroy> {
        synchronized(confirmation) {
            if (confirmation.used) throw OutboxException.ConfirmationMismatch()
            confirmation.used = true
        }
        val drafts = confirmation.toDestroy.map { PendingDestroy.Draft(it, confirmation.revisions.getValue(it)) }
        val file = confirmation.packageFile
        val stamp = confirmation.stamp
        if (!deletePackage || file == null || stamp == null) return drafts
        return drafts + PendingDestroy.Package(file, stamp)
    }

    private fun manifest(drafts: List<Draft>, deviceId: String) = PackageManifest(
        appVersion = appVersion,
        createdAt = nowMillis(),
        deviceId = deviceId,
        counts = PackageCounts(drafts.size, drafts.sumOf { it.attachments.size }),
        attachments = drafts.flatMap { d ->
            d.attachments.map {
                PackageAttachmentInfo(
                    id = it.id, itemId = d.itemId, kind = IMAGE_KIND, mime = it.mime, size = it.size,
                    sha256 = it.sha256, width = it.width, height = it.height, position = it.position,
                    createdAt = it.createdAt,
                )
            }
        },
    )

    /**
     * Writes into a new `<target>.part` (never an existing file: [OutboxException.TargetExists]), fsyncs it and renames
     * it to [target] (never over an existing file). On any error the part file this call created is deleted.
     */
    private fun writeAtomically(target: Path, write: (OutputStream) -> Unit) {
        val part = target.resolveSibling(target.fileName.toString() + PART_SUFFIX)
        val channel = try {
            FileChannel.open(part, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        } catch (expected: FileAlreadyExistsException) {
            // Someone else's file (or a part file left by an interrupted export): never touched.
            throw OutboxException.TargetExists()
        }
        var done = false
        try {
            channel.use {
                val out = BufferedOutputStream(Channels.newOutputStream(it))
                write(out)
                out.flush()
                it.force(true)
            }
            try {
                Files.move(part, target)
            } catch (expected: FileAlreadyExistsException) {
                // Created by someone else since the check above; its path stays out of the error.
                throw OutboxException.TargetExists()
            }
            done = true
        } finally {
            if (!done) Files.deleteIfExists(part)
        }
    }

    companion object {
        /** SPEC 6.1 desktop parameters, within the 256 MiB the phone accepts for a package (SPEC 5.4). */
        val DEFAULT_PARAMS: KdfParams = KdfParams.DESKTOP

        /** Written to `manifest.json` (`app_version`). */
        const val APP_VERSION: String = "1.0"

        private const val IMAGE_KIND = "image"
        private const val PART_SUFFIX = ".part"
    }
}

/** The Ready drafts as a [PackageSource]; images are decrypted one at a time, when the writer asks for them. */
private class DraftSource(
    private val store: OutboxStore,
    private val drafts: List<Draft>,
    private val manifest: PackageManifest,
) : PackageSource {
    private val itemOf = manifest.attachments.associate { it.id to it.itemId }

    override fun manifest(): PackageManifest = manifest

    override fun items(): Sequence<OutboxItem> = drafts.asSequence().map { d ->
        val c = d.content
        OutboxItem(
            itemId = d.itemId, entryDate = c.entryDate, tzOffsetMin = c.tzOffsetMin, createdAt = d.createdAt,
            updatedAt = d.updatedAt, title = c.title, body = c.body, mood = c.mood, isFavorite = c.isFavorite,
            tags = c.tags, attachmentIds = d.attachments.sortedBy { it.position }.map { it.id },
        )
    }

    override fun openAttachment(id: String): InputStream =
        WipingInputStream(store.readAttachment(itemOf.getValue(id), id))
}

/** Reads [bytes] and wipes them when closed. */
private class WipingInputStream(private val bytes: ByteArray) : InputStream() {
    private val data = ByteArrayInputStream(bytes)

    override fun read(): Int = data.read()

    override fun read(b: ByteArray, off: Int, len: Int): Int = data.read(b, off, len)

    override fun close() = bytes.wipe()
}
