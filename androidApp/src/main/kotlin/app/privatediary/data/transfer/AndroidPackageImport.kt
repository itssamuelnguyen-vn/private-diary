package app.privatediary.data.transfer

import android.os.StatFs
import app.privatediary.domain.FreeSpace
import app.privatediary.domain.OpenedPackage
import app.privatediary.domain.PackageImportReader
import app.privatediary.shared.crypto.Password
import app.privatediary.shared.transfer.PackageReader
import app.privatediary.shared.transfer.PackageSecret
import app.privatediary.shared.transfer.PackageSink
import app.privatediary.shared.transfer.VerifiedPackage
import app.privatediary.shared.transfer.WrapMethod
import java.io.File
import java.io.InputStream

/** [PackageImportReader] with the `shared` reader (SPEC 5.4: two passes over the same file, bound by hashes). */
class AndroidPackageImportReader : PackageImportReader {
    private class Verified(val verified: VerifiedPackage) : OpenedPackage(verified.summary, verified.preview) {
        override fun close() = verified.close()

        override fun toString() = "OpenedPackage(***)"
    }

    override fun wrapMethod(input: InputStream): WrapMethod = PackageReader().wrapMethod(input)

    override fun open(input: InputStream, password: Password): OpenedPackage =
        Verified(PackageReader().verify(input, PackageSecret.TransferPassword(password)))

    override fun read(input: InputStream, opened: OpenedPackage, sink: PackageSink) {
        PackageReader().read(input, (opened as Verified).verified.key, sink)
    }
}

/** Free space of the partition holding [dir] (the app's data: database and attachment files share it). */
class StatFsFreeSpace(private val dir: File) : FreeSpace {
    override fun availableBytes(): Long = StatFs(dir.path).availableBytes
}
