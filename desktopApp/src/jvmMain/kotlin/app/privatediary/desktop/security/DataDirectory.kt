package app.privatediary.desktop.security

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.Locale

/** Why the data directory cannot be used. Messages hold no path and no data. */
sealed class DataDirectoryException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** `%LOCALAPPDATA%` is missing, blank or not an absolute path. */
    class NoLocalAppData : DataDirectoryException("LOCALAPPDATA is not set")

    /** Another running copy of the app holds the instance lock. */
    class AlreadyRunning(cause: Throwable? = null) : DataDirectoryException("The app is already running", cause)

    /** The [InstanceLock] given to the vault was released: the data directory may no longer be touched. */
    class NotLocked : DataDirectoryException("The instance lock is not held")
}

/**
 * The desktop data directory `%LOCALAPPDATA%\PrivateDiary\` (SPEC 5.5, 9.2), never Roaming, Documents or Desktop. A
 * development run ([DevCapture.isDevelopmentRun]) uses `%LOCALAPPDATA%\PrivateDiary-dev\` instead, so it never opens or
 * changes the installed app's diary.
 *
 * When it lies inside a OneDrive folder (Known Folder Move or a redirected profile), [oneDriveRoot] names that folder
 * and [needsConfirmation] is true: the app must show the warning and go no further until the user confirms. The
 * answer is not stored; the check runs on every start (rare case).
 */
class DataDirectory private constructor(val root: Path, val oneDriveRoot: String?) {
    val needsConfirmation: Boolean get() = oneDriveRoot != null

    /**
     * Creates [root] if needed and takes an exclusive lock on [INSTANCE_LOCK_FILE] with `FileChannel.tryLock`, so two
     * running copies never write the outbox index at once. The operating system releases the lock when the process
     * ends, even on a crash. Close the result on exit; [DesktopVault] needs it. Throws
     * [DataDirectoryException.AlreadyRunning] or `IOException`.
     */
    fun acquireInstanceLock(): InstanceLock {
        Files.createDirectories(root)
        val file = root.resolve(INSTANCE_LOCK_FILE)
        val channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        var lock: FileLock? = null
        try {
            lock = try {
                channel.tryLock()
            } catch (e: OverlappingFileLockException) {
                throw DataDirectoryException.AlreadyRunning(e)
            } ?: throw DataDirectoryException.AlreadyRunning()
        } finally {
            if (lock == null) channel.close()
        }
        return InstanceLock(root, lock, channel)
    }

    companion object {
        const val APP_DIR_NAME: String = "PrivateDiary"

        /** The data directory of a development run (`gradlew run`), beside the real one. */
        const val DEV_APP_DIR_NAME: String = "PrivateDiary-dev"
        const val INSTANCE_LOCK_FILE: String = "instance.lock"

        /** Environment variables Windows sets to the OneDrive folders of the user. */
        val ONE_DRIVE_VARIABLES: List<String> = listOf("OneDrive", "OneDriveConsumer", "OneDriveCommercial")

        /**
         * Finds the data directory from [env]: [APP_DIR_NAME], or [DEV_APP_DIR_NAME] for a [development] run. Throws
         * [DataDirectoryException.NoLocalAppData].
         */
        fun locate(
            env: Map<String, String> = System.getenv(),
            development: Boolean = DevCapture.developmentRun,
        ): DataDirectory {
            val base = env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() }?.let(::pathOrNull)
                ?.takeIf { it.isAbsolute } ?: throw DataDirectoryException.NoLocalAppData()
            val root = base.resolve(if (development) DEV_APP_DIR_NAME else APP_DIR_NAME).normalize()
            val oneDrive = ONE_DRIVE_VARIABLES.asSequence()
                .mapNotNull { env[it]?.takeIf(String::isNotBlank)?.let(::pathOrNull) }
                .filter { it.isAbsolute }
                .firstOrNull { isInside(root, it) }
            return DataDirectory(root, oneDrive?.normalize()?.toString())
        }

        /** [child] is [parent] or below it, ignoring case (Windows) and following links where both exist. */
        private fun isInside(child: Path, parent: Path): Boolean =
            isInside(key(child), key(parent)) || isInside(realKey(child), realKey(parent))

        private fun isInside(child: String?, parent: String?): Boolean {
            if (child == null || parent == null) return false
            return child == parent || child.startsWith(parent + SEPARATOR)
        }

        private fun key(path: Path): String =
            path.toAbsolutePath().normalize().toString().replace('/', SEPARATOR).trimEnd(SEPARATOR)
                .lowercase(Locale.ROOT)

        private fun realKey(path: Path): String? = try {
            if (Files.exists(path)) key(path.toRealPath()) else null
        } catch (ignored: IOException) {
            null
        }

        private fun pathOrNull(text: String): Path? = try {
            Path.of(text.trim())
        } catch (ignored: InvalidPathException) {
            null
        }

        private const val SEPARATOR = '\\'
    }
}
