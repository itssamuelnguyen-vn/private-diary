package app.privatediary.domain

import app.privatediary.security.SessionLockedException
import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import app.privatediary.shared.backup.BackupException
import app.privatediary.shared.backup.BackupSecret
import app.privatediary.shared.backup.BackupSink
import app.privatediary.shared.backup.BackupSummary
import app.privatediary.shared.model.BackupAttachmentInfo
import app.privatediary.shared.model.BackupCounts
import app.privatediary.shared.model.BackupEntry
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupSettings
import app.privatediary.shared.model.BackupTag
import app.privatediary.shared.model.BackupTemplate
import java.io.ByteArrayInputStream
import java.io.InputStream

/*
 * Test fixtures of phase 4b-3: an in-memory diary with a transaction that really rolls back, attachment "files" in a
 * map, and a reader that plays a backup into a sink. No libsodium and no SQLCipher on the JVM. Not real secrets.
 */

/** One attachment row as the fake keeps it. */
internal data class FakeAttachmentRow(
    val id: String,
    val entryId: String,
    val fileName: String,
    val fileKey: List<Byte>,
)

/** The diary tables; [snapshot]/[restoreFrom] make the transaction of [FakeRestoreTransactions]. */
internal class FakeRestoreStore : RestoreStore {
    val entries = linkedMapOf<String, BackupEntry>()
    val tags = linkedMapOf<String, String>()
    val links = linkedSetOf<Pair<String, String>>()
    val attachments = linkedMapOf<String, FakeAttachmentRow>()
    val templates = linkedMapOf<String, BackupTemplate>()
    val settings = linkedMapOf<String, String>()

    override fun putDisplaySetting(key: String, value: String) {
        settings[key] = value
    }

    override fun tags() = tags.map { (id, name) -> LocalTag(id, name) }

    override fun insertTag(tag: BackupTag) {
        check(tags.putIfAbsent(tag.id, tag.name) == null) { "duplicate tag" }
    }

    override fun insertTemplateIfMissing(template: BackupTemplate) {
        templates.putIfAbsent(template.id, template)
    }

    override fun entryUpdatedAt(id: String) = entries[id]?.updatedAt

    override fun deleteEntry(id: String): List<String> {
        val files = attachments.values.filter { it.entryId == id }.map { it.fileName }
        entries.remove(id)
        links.removeAll { it.first == id }
        attachments.values.removeAll { it.entryId == id }
        return files
    }

    override fun insertEntry(entry: BackupEntry) {
        check(entries.putIfAbsent(entry.id, entry.copy(tagIds = emptyList(), attachmentIds = emptyList())) == null)
    }

    override fun link(entryId: String, tagId: String) {
        check(entryId in entries && tagId in tags) { "foreign key" }
        links += entryId to tagId
    }

    override fun insertAttachment(info: BackupAttachmentInfo, fileName: String, fileKey: ByteArray) {
        check(info.entryId in entries) { "foreign key" }
        val row = FakeAttachmentRow(info.id, info.entryId, fileName, fileKey.toList())
        check(attachments.putIfAbsent(info.id, row) == null)
    }

    override fun clearDiary(): List<String> {
        val files = attachments.values.map { it.fileName }
        entries.clear()
        links.clear()
        attachments.clear()
        tags.clear()
        templates.clear()
        return files
    }

    override fun removeSetting(key: String) {
        settings.remove(key)
    }

    fun snapshot(): FakeRestoreStore = FakeRestoreStore().also { it.restoreFrom(this) }

    fun restoreFrom(other: FakeRestoreStore) {
        entries.clear(); entries.putAll(other.entries)
        tags.clear(); tags.putAll(other.tags)
        links.clear(); links.addAll(other.links)
        attachments.clear(); attachments.putAll(other.attachments)
        templates.clear(); templates.putAll(other.templates)
        settings.clear(); settings.putAll(other.settings)
    }
}

/**
 * One transaction over [store]: rolled back when the block throws. Locked: refused, like the real database. The
 * settings_secure values live in [store] too, so a marker put before the transaction survives its rollback.
 */
internal class FakeRestoreTransactions(val store: FakeRestoreStore, private val session: SessionManager) :
    RestoreTransactions {
    var commits = 0

    override suspend fun <T> inTransaction(block: (RestoreStore) -> T): T {
        if (session.state.value != SessionState.Unlocked) throw SessionLockedException()
        val before = store.snapshot()
        return try {
            block(store).also { commits++ }
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: rollback only
            store.restoreFrom(before)
            throw t
        }
    }

    override suspend fun diaryIsEmpty() = store.entries.isEmpty() && store.tags.isEmpty() && store.templates.isEmpty()
}

/** settings_secure on top of [FakeRestoreStore.settings], refused while locked. */
internal class StoreSettings(private val store: FakeRestoreStore, private val session: SessionManager) :
    SecureSettingsStore {
    private fun requireUnlocked() {
        if (session.state.value != SessionState.Unlocked) throw SessionLockedException()
    }

    override suspend fun get(key: String): String? = store.settings[key].also { requireUnlocked() }

    override suspend fun put(key: String, value: String) {
        requireUnlocked()
        store.settings[key] = value
    }

    override suspend fun remove(key: String) {
        requireUnlocked()
        store.settings.remove(key)
    }
}

/** Attachment "files": name → the plaintext it holds (the fake does not encrypt). */
internal class FakeAttachmentStore : AttachmentStore {
    val files = linkedMapOf<String, List<Byte>>()
    private var next = 0
    val givenKeys = mutableListOf<ByteArray>()
    val givenPlaintexts = mutableListOf<ByteArray>()

    override fun write(attachmentId: String, plaintext: ByteArray): StoredAttachment {
        givenPlaintexts += plaintext
        val name = "f" + next++
        files[name] = plaintext.toList()
        // TEST FIXTURE ONLY — not a real secret
        return StoredAttachment(name, ByteArray(32) { 7 }.also { givenKeys += it })
    }

    override fun delete(fileName: String): Boolean {
        files.remove(fileName)
        return true
    }
}

/** A backup's content, as the reader hands it to a sink. */
internal class FakeBackup(
    val tags: List<BackupTag> = emptyList(),
    val templates: List<BackupTemplate> = emptyList(),
    val settings: BackupSettings = BackupSettings(),
    val entries: List<BackupEntry> = emptyList(),
    val images: Map<BackupAttachmentInfo, ByteArray> = emptyMap(),
    val schemaVersion: Int = 2,
) {
    val manifest = BackupManifest(
        schemaVersion = schemaVersion,
        appVersion = "test",
        createdAt = 1L,
        counts = BackupCounts(entries.size, tags.size, templates.size, images.size),
        attachments = images.keys.toList(),
    )

    val summary = BackupSummary(entries.size, images.size, tags.size, templates.size, null, null, 1L)

    /** Plays this backup into [sink]; [before] runs before each step with its index (to fail or lock there). */
    fun playInto(sink: BackupSink, input: InputStream? = null, before: (Int) -> Unit = {}) {
        var step = 0
        fun next() {
            input?.read()
            before(step++)
        }
        try {
            next()
            sink.begin(manifest)
            tags.forEach { next(); sink.tag(it) }
            templates.forEach { next(); sink.template(it) }
            next()
            sink.settings(settings)
            entries.forEach { next(); sink.entry(it) }
            // Like BackupReader: the size handed over is the one it checked against the bytes.
            images.forEach { (info, bytes) ->
                next()
                sink.attachment(info.copy(size = bytes.size.toLong()), ByteArrayInputStream(bytes))
            }
            next()
            sink.commit()
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: like BackupReader, abort first
            sink.abort()
            throw t
        }
    }
}

/** Plays [backup]; [failAt] throws at that step of the second pass, [duringRead] runs at each step. */
internal class FakeRestoreReader(var backup: FakeBackup) : RestoreReader {
    var openError: Exception? = null
    // TEST FIXTURE ONLY — not a real secret
    var salt = ByteArray(16) { 1 }
    var duringRead: (Int) -> Unit = {}

    /** Runs in the first pass between two reads of the document; [readsAfterOpenHook] counts the reads after it. */
    var duringOpen: () -> Unit = {}
    var readsAfterOpenHook = 0
    val opened = mutableListOf<FakeOpened>()

    class FakeOpened(override val summary: BackupSummary) : OpenedBackup {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    override fun open(input: InputStream, secret: BackupSecret): OpenedBackup {
        openError?.let { throw it }
        input.read()
        duringOpen()
        input.read()
        readsAfterOpenHook++
        return FakeOpened(backup.summary).also { opened += it }
    }

    override fun read(input: InputStream, opened: OpenedBackup, sink: BackupSink) {
        check(!(opened as FakeOpened).closed) { "key already wiped" }
        backup.playInto(sink, input, duringRead)
    }

    override fun passwordSalt(input: InputStream): ByteArray = salt.copyOf()
}

/** Damaged at step [step]: thrown by [FakeRestoreReader.duringRead]. */
internal fun corruptAt(step: Int): (Int) -> Unit = { if (it == step) throw BackupException.Corrupted("test") }

// TEST FIXTURE ONLY — not real diary data
internal fun entry(
    id: String,
    updatedAt: Long = 10,
    tagIds: List<String> = emptyList(),
    att: List<String> = emptyList(),
) = BackupEntry(
        id = id, entryDate = "2026-12-06", tzOffsetMin = 420, createdAt = 1, updatedAt = updatedAt,
        title = "t", body = "b", origin = "android", tagIds = tagIds, attachmentIds = att,
    )

internal fun image(id: String, entryId: String) = BackupAttachmentInfo(
    id = id, entryId = entryId, kind = "image", mime = "image/jpeg", size = 3, sha256 = "0".repeat(64), createdAt = 1,
)
