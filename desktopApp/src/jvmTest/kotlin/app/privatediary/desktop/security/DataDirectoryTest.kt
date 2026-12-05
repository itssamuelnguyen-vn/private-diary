package app.privatediary.desktop.security

import app.privatediary.desktop.FakeClock
import app.privatediary.desktop.TEST_KDF
import app.privatediary.desktop.outbox.OutboxOptions
import app.privatediary.desktop.randomPasswordText
import app.privatediary.desktop.sodium
import app.privatediary.desktop.tempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** SPEC 5.5, 9.2: data in %LOCALAPPDATA%\PrivateDiary\, a warning when it sits inside OneDrive, one instance. */
@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class DataDirectoryTest {
    private val temp: Path = tempDir()

    @AfterTest
    fun cleanUp() {
        temp.deleteRecursively()
    }

    private fun locate(vararg env: Pair<String, String>) = DataDirectory.locate(mapOf(*env), development = false)

    @Test
    fun `the data directory is PrivateDiary under LOCALAPPDATA`() {
        val dir = locate("LOCALAPPDATA" to """C:\Users\An\AppData\Local""")
        assertEquals(Path.of("""C:\Users\An\AppData\Local\PrivateDiary"""), dir.root)
        assertFalse(dir.needsConfirmation)
        assertNull(dir.oneDriveRoot)
    }

    @Test
    fun `the packaged app keeps PrivateDiary and a development run gets PrivateDiary-dev beside it`() {
        val local = Path.of(System.getProperty("java.io.tmpdir")).resolve("pd-dirs").toAbsolutePath()
        val env = mapOf("LOCALAPPDATA" to local.toString())
        assertEquals(local.resolve("PrivateDiary"), DataDirectory.locate(env, development = false).root)
        assertEquals(local.resolve("PrivateDiary-dev"), DataDirectory.locate(env, development = true).root)
    }

    @Test
    fun `a development data directory inside OneDrive needs confirmation too`() {
        val oneDrive = Path.of(System.getProperty("java.io.tmpdir")).resolve("pd-onedrive").toAbsolutePath()
        val env = mapOf("LOCALAPPDATA" to oneDrive.resolve("Local").toString(), "OneDrive" to oneDrive.toString())
        assertTrue(DataDirectory.locate(env, development = true).needsConfirmation)
    }

    @Test
    fun `a OneDrive folder elsewhere needs no confirmation`() {
        val dir = locate(
            "LOCALAPPDATA" to """C:\Users\An\AppData\Local""",
            "OneDrive" to """C:\Users\An\OneDrive""",
            "OneDriveConsumer" to """C:\Users\An\OneDrive""",
        )
        assertFalse(dir.needsConfirmation)
    }

    @Test
    fun `a data directory inside OneDrive needs confirmation`() {
        val cases = listOf(
            "OneDrive" to """C:\Users\An\OneDrive""",
            "OneDriveConsumer" to """C:\Users\An\OneDrive""",
            "OneDriveCommercial" to """C:\Users\An\OneDrive - Contoso""",
        )
        for ((variable, root) in cases) {
            val dir = locate("LOCALAPPDATA" to """$root\AppData\Local""", variable to root)
            assertTrue(dir.needsConfirmation, variable)
            assertEquals(Path.of(root).toString(), dir.oneDriveRoot, variable)
        }
    }

    @Test
    fun `the OneDrive check ignores case and trailing separators`() {
        val dir = locate(
            "LOCALAPPDATA" to """c:\users\an\onedrive - contoso\appdata\local""",
            "OneDriveCommercial" to """C:\Users\An\OneDrive - Contoso\""",
        )
        assertTrue(dir.needsConfirmation)
    }

    @Test
    fun `the data directory equal to the OneDrive root needs confirmation`() {
        val dir = locate(
            "LOCALAPPDATA" to """C:\Users\An\OneDrive""",
            "OneDrive" to """C:\Users\An\OneDrive\PrivateDiary""",
        )
        assertTrue(dir.needsConfirmation)
    }

    @Test
    fun `a sibling folder whose name starts like OneDrive is not inside it`() {
        val dir = locate(
            "LOCALAPPDATA" to """C:\Users\An\OneDriveBackup\AppData\Local""",
            "OneDrive" to """C:\Users\An\OneDrive""",
        )
        assertFalse(dir.needsConfirmation)
    }

    @Test
    fun `blank OneDrive variables are ignored`() {
        val dir = locate("LOCALAPPDATA" to """C:\Users\An\AppData\Local""", "OneDrive" to "  ")
        assertFalse(dir.needsConfirmation)
    }

    @Test
    fun `a missing blank or relative LOCALAPPDATA is refused`() {
        assertFailsWith<DataDirectoryException.NoLocalAppData> { locate() }
        assertFailsWith<DataDirectoryException.NoLocalAppData> { locate("LOCALAPPDATA" to " ") }
        assertFailsWith<DataDirectoryException.NoLocalAppData> { locate("LOCALAPPDATA" to """AppData\Local""") }
    }

    @Test
    fun `the instance lock creates the directory and refuses a second holder`() {
        val dir = locate("LOCALAPPDATA" to temp.toString())
        dir.acquireInstanceLock().use {
            assertTrue(dir.root.isDirectory())
            assertFailsWith<DataDirectoryException.AlreadyRunning> { dir.acquireInstanceLock() }
        }
        dir.acquireInstanceLock().close()
    }

    @Test
    fun `the instance lock is released when the holding process dies`() {
        val dir = locate("LOCALAPPDATA" to temp.toString())
        val java = ProcessHandle.current().info().command().orElseThrow()
        val child = ProcessBuilder(
            java, "-cp", System.getProperty("java.class.path"),
            InstanceLockHolder::class.java.name, temp.toString(),
        ).redirectErrorStream(true).start()
        try {
            val line = child.inputStream.bufferedReader().readLine()
            assertEquals(InstanceLockHolder.READY, line)
            assertFailsWith<DataDirectoryException.AlreadyRunning> { dir.acquireInstanceLock() }
        } finally {
            child.destroyForcibly()
            child.waitFor(CHILD_EXIT_SECONDS, TimeUnit.SECONDS)
        }
        assertTrue(Files.exists(dir.root.resolve(DataDirectory.INSTANCE_LOCK_FILE)))
        dir.acquireInstanceLock().close()
    }

    @Test
    fun `a vault works only while its instance lock is held`() {
        val dir = locate("LOCALAPPDATA" to temp.toString())
        val lock = dir.acquireInstanceLock()
        val session = DesktopSession(cleanupExecutor = Executor { it.run() })
        val vault = DesktopVault(lock, session, FakeClock(), TEST_KDF, OutboxOptions(sodium = sodium))
        assertEquals(dir.root, lock.root)
        assertTrue(lock.isHeld)
        lock.close()
        assertFalse(lock.isHeld)
        assertFailsWith<DataDirectoryException.NotLocked> { vault.startupState() }
        assertFailsWith<DataDirectoryException.NotLocked> { vault.setup(randomPasswordText(), "Laptop") }
        assertFalse(dir.root.resolve("desktop_keyfile.json").exists())
        assertFalse(dir.root.resolve("outbox").exists())
    }

    private companion object {
        const val CHILD_EXIT_SECONDS = 30L
    }
}

/** Child process of the test above: takes the instance lock, says so, and waits to be killed. */
object InstanceLockHolder {
    const val READY = "locked"
    private const val WAIT_MS = 60_000L

    @JvmStatic
    fun main(args: Array<String>) {
        val lock = DataDirectory.locate(mapOf("LOCALAPPDATA" to args[0])).acquireInstanceLock()
        println(READY)
        System.out.flush()
        Thread.sleep(WAIT_MS)
        lock.close()
    }
}
