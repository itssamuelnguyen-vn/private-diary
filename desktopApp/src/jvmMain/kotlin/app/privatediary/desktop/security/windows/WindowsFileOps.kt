package app.privatediary.desktop.security.windows

import app.privatediary.desktop.security.FileOps
import app.privatediary.shared.crypto.keyfile.FileRename
import com.sun.jna.Native
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinDef.DWORD
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.NoSuchFileException
import java.nio.file.Path

/**
 * File steps for Windows (review 5b #4): a rename is `MoveFileExW(MOVEFILE_REPLACE_EXISTING |
 * MOVEFILE_WRITE_THROUGH)`, which returns only once the move is on disk, because Windows cannot fsync a directory.
 * Used for the outbox, the attempt counter ([FileOps]) and desktop_keyfile.json ([FileRename]). The other steps are
 * those of [FileOps.SYSTEM]. Error messages hold the Win32 code only, never a path.
 *
 * A failed move throws the exception Java's own file calls would (review 7e-D M1): a file another program holds
 * (access denied, sharing or lock violation, a mapped section open) is an `AccessDeniedException`, so the callers
 * that wait for it to be released (the attempt counter, SPEC 6.5) do wait; a missing file is a `NoSuchFileException`.
 */
object WindowsFileOps : FileOps by FileOps.SYSTEM {
    override fun moveReplacing(from: Path, to: Path) {
        val flags = DWORD((Win32.MOVEFILE_REPLACE_EXISTING or Win32.MOVEFILE_WRITE_THROUGH).toLong())
        if (!Kernel32.INSTANCE.MoveFileEx(from.toString(), to.toString(), flags)) {
            throw moveError(Native.getLastError())
        }
    }

    /** The exception for the Win32 error [code] of a failed MoveFileEx; the message holds the code only. */
    internal fun moveError(code: Int): IOException {
        val reason = "MoveFileEx failed: $code"
        return when (code) {
            ERROR_FILE_NOT_FOUND, ERROR_PATH_NOT_FOUND -> NoSuchFileException(null, null, reason)
            ERROR_ACCESS_DENIED, ERROR_SHARING_VIOLATION, ERROR_LOCK_VIOLATION, ERROR_USER_MAPPED_FILE ->
                AccessDeniedException(null, null, reason)
            else -> IOException(reason)
        }
    }

    private const val ERROR_FILE_NOT_FOUND = 2
    private const val ERROR_PATH_NOT_FOUND = 3
    private const val ERROR_ACCESS_DENIED = 5
    private const val ERROR_SHARING_VIOLATION = 32
    private const val ERROR_LOCK_VIOLATION = 33
    private const val ERROR_USER_MAPPED_FILE = 1224

    /** The same durable rename for [app.privatediary.shared.crypto.keyfile.GuardedFileStore]. */
    val rename: FileRename = FileRename { from, to -> moveReplacing(from.toPath(), to.toPath()) }
}
