package app.privatediary.shared.transfer

import app.privatediary.shared.backup.randomPasswordText
import app.privatediary.shared.backup.sha256Hex
import app.privatediary.shared.backup.uuid
import app.privatediary.shared.crypto.BoxKeyPair
import app.privatediary.shared.crypto.KdfParams
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.crypto.SealedBox
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.fromChars
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageCounts
import app.privatediary.shared.model.PackageManifest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.serialization.json.Json

/** Smallest allowed Argon2id parameters (SPEC 6.1): fast, and still through the real limit checks. */
internal val PKG_KDF: KdfParams = KdfParams.of(KdfParams.MIN_OPS, KdfParams.MIN_MEM_BYTES)

internal const val CREATED_AT = 1_800_000_000_000L
internal const val DEVICE_ID = "desktop-test-device"

/** An in-memory outbox ("Ready" drafts of the desktop app). */
internal class MemoryPackage(
    val items: List<OutboxItem>,
    val attachments: Map<PackageAttachmentInfo, ByteArray> = emptyMap(),
    val deviceId: String = DEVICE_ID,
    val createdAt: Long = CREATED_AT,
) : PackageSource {
    override fun manifest() = PackageManifest(
        appVersion = "test",
        createdAt = createdAt,
        deviceId = deviceId,
        counts = PackageCounts(items.size, attachments.size),
        attachments = attachments.keys.toList(),
    )

    override fun items() = items.asSequence()

    override fun openAttachment(id: String): InputStream =
        ByteArrayInputStream(attachments.entries.single { it.key.id == id }.value)
}

internal fun item(
    id: String = uuid(),
    date: String = "2026-12-04",
    tags: List<String> = emptyList(),
    attachments: List<String> = emptyList(),
    title: String = "Từ laptop",
    body: String = "Viết trên **máy tính**",
    mood: Int? = 3,
) = OutboxItem(
    itemId = id, entryDate = date, tzOffsetMin = 420, createdAt = CREATED_AT, updatedAt = CREATED_AT + 1,
    title = title, body = body, mood = mood, isFavorite = true, tags = tags, attachmentIds = attachments,
)

internal fun attachmentInfo(itemId: String, data: ByteArray, id: String = uuid(), mime: String = "image/jpeg") =
    PackageAttachmentInfo(
        id = id, itemId = itemId, kind = "image", mime = mime, size = data.size.toLong(), sha256 = sha256Hex(data),
        width = 10, height = 20, position = 0, createdAt = CREATED_AT,
    )

/** Two items (Vietnamese text is test data), Vietnamese tags, two attachments of [imageBytes] on the first item. */
internal fun samplePackage(imageBytes: Int = 150_000): MemoryPackage {
    val first = uuid()
    val d1 = Sodium.primitives.randomBytes(imageBytes)
    val d2 = Sodium.primitives.randomBytes(imageBytes / 3)
    val a1 = attachmentInfo(first, d1)
    val a2 = attachmentInfo(first, d2, mime = "image/webp")
    return MemoryPackage(
        items = listOf(
            item(first, "2026-11-02", listOf("Gia đình", "Đà Lạt"), listOf(a1.id, a2.id)),
            item(date = "2026-12-04", tags = listOf("Công việc"), mood = null, title = ""),
        ),
        attachments = linkedMapOf(a1 to d1, a2 to d2),
    )
}

/** Records what an import receives. */
internal class RecordingPackageSink : PackageSink {
    var manifest: PackageManifest? = null
    val items = mutableListOf<OutboxItem>()
    val attachments = linkedMapOf<String, ByteArray>()
    var commits = 0
    var aborts = 0

    override fun begin(manifest: PackageManifest) {
        this.manifest = manifest
    }

    override fun item(item: OutboxItem) {
        items += item
    }

    override fun attachment(info: PackageAttachmentInfo, data: InputStream) {
        attachments[info.id] = data.readBytes()
    }

    override fun commit() {
        commits++
    }

    override fun abort() {
        aborts++
    }
}

internal fun passwordWrap(password: String, params: KdfParams = PKG_KDF) =
    PackageWrap.TransferPassword(Password.fromChars(password), params)

internal fun passwordSecret(password: String) = PackageSecret.TransferPassword(Password.fromChars(password))

internal fun newPhone(): BoxKeyPair = SealedBox().generateKeyPair()

internal fun writePackage(source: PackageSource, wrap: PackageWrap): ByteArray =
    ByteArrayOutputStream().also { PackageWriter().write(it, source, wrap) }.toByteArray()

internal fun verifyPackage(file: ByteArray, secret: PackageSecret, reader: PackageReader = PackageReader()) =
    reader.verify(ByteArrayInputStream(file), secret)

/** Verify, then read into a [RecordingPackageSink]. */
internal fun readPackage(file: ByteArray, secret: PackageSecret): Pair<PackageSummary, RecordingPackageSink> {
    val sink = RecordingPackageSink()
    val summary = verifyPackage(file, secret).key.use { PackageReader().read(ByteArrayInputStream(file), it, sink) }
    return summary to sink
}

/** A `.pdpkg` whose encrypted payload is [zip], exactly as given (to test the reader against hostile archives). */
internal fun encryptPackagePayload(zip: ByteArray, wrap: PackageWrap): ByteArray =
    ByteArrayOutputStream().also { out -> PackageWriter().writePayload(out, wrap) { it.write(zip) } }.toByteArray()

internal val testJson = Json { encodeDefaults = true }

internal fun manifestBytes(
    vararg attachments: PackageAttachmentInfo,
    items: Int = 0,
    deviceId: String = DEVICE_ID,
): ByteArray = testJson.encodeToString(
    PackageManifest.serializer(),
    PackageManifest(
        appVersion = "t", createdAt = CREATED_AT, deviceId = deviceId,
        counts = PackageCounts(items, attachments.size), attachments = attachments.toList(),
    ),
).encodeToByteArray()

internal fun itemsBytes(vararg items: OutboxItem): ByteArray =
    items.joinToString("") { testJson.encodeToString(OutboxItem.serializer(), it) + "\n" }.encodeToByteArray()

internal fun newPassword() = randomPasswordText()

/** The header JSON of [file] (between the 10-byte fixed prefix and the stream). */
internal fun headerJsonOf(file: ByteArray): String =
    file.copyOfRange(10, app.privatediary.shared.backup.streamStart(file)).decodeToString()

/** [file] with its header JSON replaced (lengths fixed up; the first chunk's AD no longer matches). */
internal fun withHeaderJson(file: ByteArray, transform: (String) -> String): ByteArray {
    val start = app.privatediary.shared.backup.streamStart(file)
    val json = transform(file.copyOfRange(10, start).decodeToString()).encodeToByteArray()
    val len = json.size
    val prefix = file.copyOfRange(0, 6) +
        byteArrayOf((len ushr 24).toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte())
    return prefix + json + file.copyOfRange(start, file.size)
}
