package app.privatediary.desktop.security

import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Path

/**
 * The real file steps, except that the move onto `attempts.json` fails [heldMoves] times with what [error] makes, as
 * when an antivirus, the search indexer or OneDrive has the file open (Windows refuses to replace it). The same
 * exception [app.privatediary.desktop.security.windows.WindowsFileOps] throws then (review 7e-D M1; checked with a
 * really held file in `WindowsFileOpsTest`).
 */
internal class HeldCounterFile(
    @Volatile var heldMoves: Int = 0,
    private val error: () -> IOException = { AccessDeniedException("attempts.json") },
) : FileOps by FileOps.SYSTEM {
    override fun moveReplacing(from: Path, to: Path) {
        if (heldMoves > 0 && to.fileName.toString() == FailedAttempts.FILE_NAME) {
            heldMoves--
            throw error()
        }
        FileOps.SYSTEM.moveReplacing(from, to)
    }
}
