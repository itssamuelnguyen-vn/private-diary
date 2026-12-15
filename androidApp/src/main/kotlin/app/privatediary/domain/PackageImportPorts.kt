package app.privatediary.domain

import app.privatediary.shared.crypto.Password
import app.privatediary.shared.transfer.PackageItemPreview
import app.privatediary.shared.transfer.PackageSink
import app.privatediary.shared.transfer.PackageSummary
import app.privatediary.shared.transfer.WrapMethod
import java.io.InputStream

/**
 * The `.pdpkg` reader of `shared` (SPEC 5.4) as the phase 5d import needs it. Blocking. Throws `PackageException`
 * for a package that cannot be opened, `CryptoException.KdfFailed` when Argon2id has not enough memory, and
 * `IOException` for a read error of [InputStream] itself.
 */
interface PackageImportReader {
    /** The header only: whether a transfer password opens the package (or the paired phone's key, phase 6). */
    fun wrapMethod(input: InputStream): WrapMethod

    /** Pass 1 with the transfer [password] (the caller keeps and closes it): everything checked, nothing written. */
    fun open(input: InputStream, password: Password): OpenedPackage

    /** Pass 2 over the same file into [sink]; must read exactly what [open] saw. Does not close [opened]. */
    fun read(input: InputStream, opened: OpenedPackage, sink: PackageSink)
}

/**
 * A package checked in full by pass 1: what the confirmation list shows. Security: an implementation holds the
 * package key and the hashes of pass 1; [close] wipes them. The titles of [preview] are diary content (RAM only).
 */
open class OpenedPackage(val summary: PackageSummary, val preview: List<PackageItemPreview>) : AutoCloseable {
    override fun close() = Unit

    override fun toString() = "OpenedPackage(items=${summary.items})"
}

/** Free space where the import writes (the app's data folder: database and attachment files). */
fun interface FreeSpace {
    fun availableBytes(): Long
}
