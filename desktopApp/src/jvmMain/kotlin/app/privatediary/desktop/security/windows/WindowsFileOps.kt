package app.privatediary.desktop.security.windows

import app.privatediary.desktop.security.FileOps
import app.privatediary.shared.crypto.keyfile.FileRename
import com.sun.jna.Native
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinDef.DWORD
import java.io.IOException
import java.nio.file.Path

/**
 * File steps for Windows (review 5b #4): a rename is `MoveFileExW(MOVEFILE_REPLACE_EXISTING |
 * MOVEFILE_WRITE_THROUGH)`, which returns only once the move is on disk, because Windows cannot fsync a directory.
 * Used for the outbox, the attempt counter ([FileOps]) and desktop_keyfile.json ([FileRename]). The other steps are
 * those of [FileOps.SYSTEM]. Error messages hold the Win32 code only, never a path.
 */
object WindowsFileOps : FileOps by FileOps.SYSTEM {
    override fun moveReplacing(from: Path, to: Path) {
        val flags = DWORD((Win32.MOVEFILE_REPLACE_EXISTING or Win32.MOVEFILE_WRITE_THROUGH).toLong())
        if (!Kernel32.INSTANCE.MoveFileEx(from.toString(), to.toString(), flags)) {
            throw IOException("MoveFileEx failed: " + Native.getLastError())
        }
    }

    /** The same durable rename for [app.privatediary.shared.crypto.keyfile.GuardedFileStore]. */
    val rename: FileRename = FileRename { from, to -> moveReplacing(from.toPath(), to.toPath()) }
}
