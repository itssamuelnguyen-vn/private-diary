package app.privatediary.shared.crypto.keyfile

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * How [GuardedFileStore] renames one file over another (SPEC 6.2: `.tmp` → main, main → `.prev`, `.prev` → main).
 * The rename must be atomic: afterwards [to] holds either its old content or that of [from], never a mix.
 *
 * [ATOMIC] (`Files.move` with `ATOMIC_MOVE`) is the default and what Android uses. On Windows the desktop passes a
 * rename that is also durable across a power loss (`MoveFileExW` with `MOVEFILE_WRITE_THROUGH`, review 5b #4),
 * because Windows cannot fsync a directory.
 */
fun interface FileRename {
    /** Renames [from] to [to], replacing [to] if it exists. Throws `IOException`; then [to] is unchanged. */
    @Throws(IOException::class)
    fun replace(from: File, to: File)

    companion object {
        /** `Files.move(from, to, ATOMIC_MOVE, REPLACE_EXISTING)`. */
        val ATOMIC: FileRename = FileRename { from, to ->
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
