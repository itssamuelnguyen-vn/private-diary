package app.privatediary.domain

import app.privatediary.shared.crypto.Password
import app.privatediary.shared.model.OutboxItem
import app.privatediary.shared.model.PackageAttachmentInfo
import app.privatediary.shared.model.PackageCounts
import app.privatediary.shared.model.PackageManifest
import app.privatediary.shared.transfer.PackageException
import app.privatediary.shared.transfer.PackageItemPreview
import app.privatediary.shared.transfer.PackageSink
import app.privatediary.shared.transfer.PackageSummary
import app.privatediary.shared.transfer.WrapMethod
import java.io.InputStream

// TEST FIXTURE ONLY — not real diary data
internal fun pkgItem(
    id: String,
    title: String = "t-$id",
    tags: List<String> = emptyList(),
    att: List<String> = emptyList(),
) = OutboxItem(
        itemId = id, entryDate = "2026-12-15", tzOffsetMin = 420, createdAt = 5, updatedAt = 6,
        title = title, body = "một hai ba", mood = 4, isFavorite = true, tags = tags, attachmentIds = att,
    )

internal fun pkgImage(id: String, itemId: String, size: Long = 3) = PackageAttachmentInfo(
    id = id, itemId = itemId, kind = "image", mime = "image/jpeg", size = size, sha256 = "0".repeat(64), createdAt = 1,
)

/** A package as the reader would hand it to a sink. */
internal class FakePackage(
    val items: List<OutboxItem> = emptyList(),
    val images: Map<PackageAttachmentInfo, ByteArray> = emptyMap(),
    itemBytes: Long = 1_000,
) {
    val manifest = PackageManifest(
        appVersion = "test", createdAt = 1, deviceId = "desktop-test",
        counts = PackageCounts(items.size, images.size), attachments = images.keys.toList(),
    )
    val summary = PackageSummary(
        items.size, images.size, "2026-12-15", "2026-12-15", 1, "desktop-test",
        attachmentBytes = images.keys.sumOf { it.size }, itemBytes = itemBytes,
    )
    val preview = items.map {
        PackageItemPreview(it.itemId, it.entryDate, it.title, it.tags.size, it.attachmentIds.size)
    }

    /** Steps: 0 begin, then one per item, then one per image. [before] runs before each step. */
    fun playInto(sink: PackageSink, input: InputStream?, before: (Int) -> Unit) {
        var step = 0
        fun next() {
            before(step++)
            input?.read() // a guarded input throws here once the app locked
        }
        try {
            next()
            sink.begin(manifest)
            items.forEach { next(); sink.item(it) }
            images.forEach { (info, bytes) -> next(); sink.attachment(info, bytes.inputStream()) }
            sink.commit()
        } catch (@Suppress("TooGenericExceptionCaught") t: Throwable) { // rethrown: like the real reader
            sink.abort()
            throw t
        }
    }
}

internal class FakePackageReader(var pkg: FakePackage) : PackageImportReader {
    var method = WrapMethod.PASSWORD
    var openError: Exception? = null
    var duringOpen: () -> Unit = {}
    var duringRead: (Int) -> Unit = {}
    var opens = 0
    val opened = mutableListOf<FakeOpened>()

    inner class FakeOpened : OpenedPackage(pkg.summary, pkg.preview) {
        var closed = false

        override fun close() {
            closed = true
        }
    }

    override fun wrapMethod(input: InputStream): WrapMethod = method

    override fun open(input: InputStream, password: Password): OpenedPackage {
        opens++
        duringOpen()
        input.read()
        openError?.let { throw it }
        return FakeOpened().also { opened += it }
    }

    override fun read(input: InputStream, opened: OpenedPackage, sink: PackageSink) {
        check(!(opened as FakeOpened).closed) { "read with a closed key" }
        pkg.playInto(sink, input, duringRead)
    }
}

internal fun changedAt(step: Int): (Int) -> Unit = { if (it == step) throw PackageException.ChangedBetweenPasses() }
