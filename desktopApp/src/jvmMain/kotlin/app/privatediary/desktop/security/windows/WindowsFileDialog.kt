package app.privatediary.desktop.security.windows

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.ptr.PointerByReference
import java.lang.ref.Reference
import java.nio.file.Path
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** The native dialog failed after it was created; [hresult] is all it says (no path, no file name). */
class FileDialogException(val hresult: Int) : Exception("IFileDialog failed: 0x%08X".format(hresult))

/**
 * The Windows 11 file dialogs (docs/design/desktop-ui.md section 8, SPEC 5.5): the Common Item Dialog
 * (`IFileOpenDialog`, `IFileSaveDialog`) through COM and JNA, on a dedicated single-threaded apartment ("COM
 * thread"), modal to [owner] (the app window). It is not an AWT window, so the app's AWT listener never sees it and
 * JAWT is never asked for its handle ("Can't get drawing surface lock" cannot happen); the app window keeps painting
 * while it is open. Options: file system only, the current directory is never changed, nothing goes to the Recent
 * items; the save dialog asks before replacing a file. Like the old dialog it is not excluded from capture: it shows
 * file names only.
 */
object WindowsFileDialog {
    /** What a dialog gave back. */
    sealed interface Outcome {
        class Picked(val paths: List<Path>) : Outcome {
            override fun toString(): String = "Picked(${paths.size})"
        }

        data object Cancelled : Outcome

        /** The dialog could not be created or set up ([hresult]): the caller falls back to AWT's dialog. */
        class Unavailable(val hresult: Int) : Outcome
    }

    /** Thread id of the COM thread once it started (tests find the dialog's window with it). */
    @Volatile
    internal var comThreadId: Int = 0
        private set

    private val comThread = Executors.newSingleThreadExecutor { task ->
        Thread({
            val init = Ole32.INSTANCE.CoInitializeEx(null, COINIT_APARTMENTTHREADED or COINIT_DISABLE_OLE1DDE)
            comThreadId = Kernel32.INSTANCE.GetCurrentThreadId()
            try {
                task.run()
            } finally {
                if (ComObject.succeeded(init.toInt())) Ole32.INSTANCE.CoUninitialize()
            }
        }, "win32-file-dialog").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    /**
     * Lets the user pick image files ([patterns], e.g. `*.jpg;*.png`, shown as [filterName]). Suspends while the
     * dialog is open; if the caller is cancelled meanwhile (the app locked), the result is dropped. Throws
     * [FileDialogException] if the dialog fails after it was created.
     */
    suspend fun pickFiles(owner: HWND?, title: String, filterName: String, patterns: String): Outcome =
        withContext(comThread) { open(owner, title, Filter(filterName, patterns)) }

    /** Asks where to save a file named [defaultName] by default, with [extension] added when missing. */
    suspend fun chooseSaveTarget(
        owner: HWND?,
        title: String,
        defaultName: String,
        filterName: String,
        extension: String,
    ): Outcome = withContext(comThread) {
        save(owner, title, defaultName, Filter(filterName, "*.$extension"), extension)
    }

    private fun open(owner: HWND?, title: String, filter: Filter): Outcome {
        val args = NativeArgs()
        try {
            val created = args.pointerOut()
            val hr = create(CLSID_FILE_OPEN_DIALOG, IID_IFILE_OPEN_DIALOG, created)
            if (!ComObject.succeeded(hr)) return Outcome.Unavailable(hr)
            return ComObject(created.getPointer(0)).use { dialog ->
                val setup = setUp(dialog, args, title, filter, OPEN_OPTIONS)
                if (!ComObject.succeeded(setup)) return@use Outcome.Unavailable(setup)
                val shown = dialog.call(IMODALWINDOW_SHOW, owner)
                if (shown == HRESULT_CANCELLED) return@use Outcome.Cancelled
                ComObject.requireOk(shown)
                val results = args.pointerOut()
                ComObject.requireOk(dialog.call(IFILEOPENDIALOG_GET_RESULTS, results))
                ComObject(results.getPointer(0)).use { items -> Outcome.Picked(paths(items, args)) }
            }
        } finally {
            // The dialog is released by now; what it was given stays valid until here, then is freed at once.
            Reference.reachabilityFence(args)
            args.free()
        }
    }

    private fun save(
        owner: HWND?,
        title: String,
        defaultName: String,
        filter: Filter,
        extension: String,
    ): Outcome {
        val args = NativeArgs()
        try {
            val created = args.pointerOut()
            val hr = create(CLSID_FILE_SAVE_DIALOG, IID_IFILE_SAVE_DIALOG, created)
            if (!ComObject.succeeded(hr)) return Outcome.Unavailable(hr)
            return ComObject(created.getPointer(0)).use { dialog ->
                var setup = setUp(dialog, args, title, filter, SAVE_OPTIONS)
                if (ComObject.succeeded(setup)) setup = dialog.call(IFILEDIALOG_SET_FILE_NAME, args.wide(defaultName))
                if (ComObject.succeeded(setup)) {
                    setup = dialog.call(IFILEDIALOG_SET_DEFAULT_EXTENSION, args.wide(extension))
                }
                if (!ComObject.succeeded(setup)) return@use Outcome.Unavailable(setup)
                val shown = dialog.call(IMODALWINDOW_SHOW, owner)
                if (shown == HRESULT_CANCELLED) return@use Outcome.Cancelled
                ComObject.requireOk(shown)
                val result = args.pointerOut()
                ComObject.requireOk(dialog.call(IFILEDIALOG_GET_RESULT, result))
                ComObject(result.getPointer(0)).use { item -> Outcome.Picked(listOf(path(item, args))) }
            }
        } finally {
            Reference.reachabilityFence(args)
            args.free()
        }
    }

    /** CoCreateInstance, the interface pointer written into [out] (memory of the caller's [NativeArgs]). */
    private fun create(clsid: String, iid: String, out: Memory): Int = Ole32.INSTANCE.CoCreateInstance(
        Guid.GUID.fromString(clsid),
        null,
        CLSCTX_INPROC_SERVER,
        Guid.GUID.fromString(iid),
        // Backed by [out], so Windows writes into memory this object frees itself.
        PointerByReference().apply { pointer = out },
    ).toInt()

    /** Title, file types and options (added to the dialog's own). Returns the first failing HRESULT, or S_OK. */
    private fun setUp(dialog: ComObject, args: NativeArgs, title: String, filter: Filter, options: Int): Int {
        val current = args.intOut()
        val steps = sequence {
            yield(dialog.call(IFILEDIALOG_GET_OPTIONS, current))
            // Windows turns the "Replace?" question on for every save dialog: off here, as the app refuses to write
            // over an existing file and says so (7d-D K12: the user said Yes, then the app refused).
            val wanted = (current.getInt(0) or options) and FOS_OVERWRITEPROMPT.inv()
            yield(dialog.call(IFILEDIALOG_SET_OPTIONS, wanted))
            yield(dialog.call(IFILEDIALOG_SET_FILE_TYPES, 1, args.filterSpec(filter.name, filter.patterns)))
            yield(dialog.call(IFILEDIALOG_SET_TITLE, args.wide(title)))
        }
        return steps.firstOrNull { !ComObject.succeeded(it) } ?: S_OK
    }

    /** The current options of [dialog] (tests check the flags this object sets). */
    internal fun optionsOf(dialog: ComObject): Int {
        val args = NativeArgs()
        try {
            val out = args.intOut()
            ComObject.requireOk(dialog.call(IFILEDIALOG_GET_OPTIONS, out))
            return out.getInt(0)
        } finally {
            Reference.reachabilityFence(args)
            args.free()
        }
    }

    private fun paths(items: ComObject, args: NativeArgs): List<Path> {
        val count = args.intOut()
        ComObject.requireOk(items.call(ISHELLITEMARRAY_GET_COUNT, count))
        return (0 until count.getInt(0)).map { i ->
            val item = args.pointerOut()
            ComObject.requireOk(items.call(ISHELLITEMARRAY_GET_ITEM_AT, i, item))
            ComObject(item.getPointer(0)).use { path(it, args) }
        }
    }

    /** The file-system path of a shell item; the string Windows allocates is freed with CoTaskMemFree. */
    private fun path(item: ComObject, args: NativeArgs): Path {
        val name = args.pointerOut()
        ComObject.requireOk(item.call(ISHELLITEM_GET_DISPLAY_NAME, SIGDN_FILESYSPATH, name))
        val text: Pointer = name.getPointer(0)
        try {
            return Path.of(text.getWideString(0))
        } finally {
            Ole32.INSTANCE.CoTaskMemFree(text)
        }
    }

    /** Creates the dialog of [save] or open kind, set up as [pickFiles] / [chooseSaveTarget] would, never shown. */
    internal suspend fun <T> withConfiguredDialog(save: Boolean, block: (ComObject) -> T): T = withContext(comThread) {
        val args = NativeArgs()
        try {
            val created = args.pointerOut()
            val hr = if (save) {
                create(CLSID_FILE_SAVE_DIALOG, IID_IFILE_SAVE_DIALOG, created)
            } else {
                create(CLSID_FILE_OPEN_DIALOG, IID_IFILE_OPEN_DIALOG, created)
            }
            ComObject.requireOk(hr)
            ComObject(created.getPointer(0)).use { dialog ->
                val options = if (save) SAVE_OPTIONS else OPEN_OPTIONS
                ComObject.requireOk(setUp(dialog, args, "test", Filter("test", "*.test"), options))
                if (save) ComObject.requireOk(dialog.call(IFILEDIALOG_SET_FILE_NAME, args.wide("name.test")))
                block(dialog)
            }
        } finally {
            Reference.reachabilityFence(args)
            args.free()
        }
    }

    /** The file name now in a save dialog (IFileDialog::GetFileName; freed with CoTaskMemFree). */
    internal fun fileNameOf(dialog: ComObject): String {
        val args = NativeArgs()
        try {
            val name = args.pointerOut()
            ComObject.requireOk(dialog.call(IFILEDIALOG_GET_FILE_NAME, name))
            val text: Pointer = name.getPointer(0)
            try {
                return text.getWideString(0)
            } finally {
                Ole32.INSTANCE.CoTaskMemFree(text)
            }
        } finally {
            Reference.reachabilityFence(args)
            args.free()
        }
    }

    /** One entry of the file-type list: a display name and a `;`-separated pattern list. */
    private class Filter(val name: String, val patterns: String)

    /**
     * The native memory one dialog call hands to Windows (review phase-5c-ui #4): wide strings, the file-type table and
     * the out-parameters. JNA would free a temporary buffer as soon as the garbage collector saw it unreachable, which
     * can be while the dialog still reads it. Here every block is allocated by this object, stays reachable while the
     * dialog lives (the caller fences it after releasing the dialog) and is freed explicitly by [free], never by GC.
     */
    internal class NativeArgs {
        private val blocks = mutableListOf<Memory>()

        private fun allocate(size: Long): Memory = Memory(size).also { blocks += it }

        /** [text] as a NUL-terminated UTF-16 string (LPCWSTR). */
        fun wide(text: String): Memory =
            allocate((text.length + 1L) * WCHAR_BYTES).also { it.setWideString(0, text) }

        /** A one-entry COMDLG_FILTERSPEC array (ShTypes.h): `{ LPCWSTR pszName; LPCWSTR pszSpec; }`. */
        fun filterSpec(name: String, patterns: String): Memory {
            val table = allocate(2L * Native.POINTER_SIZE)
            table.setPointer(0, wide(name))
            table.setPointer(Native.POINTER_SIZE.toLong(), wide(patterns))
            return table
        }

        /** Room for one pointer written by a call (an interface or a CoTaskMem string), zeroed. */
        fun pointerOut(): Memory = allocate(Native.POINTER_SIZE.toLong()).also { it.clear() }

        /** Room for one 32-bit value written by a call, zeroed. */
        fun intOut(): Memory = allocate(Int.SIZE_BYTES.toLong()).also { it.clear() }

        /** Frees every block now. */
        fun free() {
            blocks.forEach(Memory::close)
            blocks.clear()
        }

        private companion object {
            const val WCHAR_BYTES = 2L
        }
    }

    // CLSIDs and IIDs: ShObjIdl_core.h.
    private const val CLSID_FILE_OPEN_DIALOG = "{DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7}"
    private const val CLSID_FILE_SAVE_DIALOG = "{C0B4E2F3-BA21-4773-8DBA-335EC946EB8B}"
    private const val IID_IFILE_OPEN_DIALOG = "{D57C7288-D4AD-4768-BE02-9D969532D960}"
    private const val IID_IFILE_SAVE_DIALOG = "{84BCCD23-5FDE-4CDB-AEA4-AF64B83D78AB}"

    // Vtable indices, ShObjIdl_core.h. IUnknown takes 0–2 (Unknwn.h).
    /** IModalWindow::Show (first method after IUnknown). */
    private const val IMODALWINDOW_SHOW = 3

    /** IFileDialog : IModalWindow — SetFileTypes 4, SetFileTypeIndex 5, GetFileTypeIndex 6, Advise 7, Unadvise 8. */
    private const val IFILEDIALOG_SET_FILE_TYPES = 4

    /** IFileDialog::SetOptions 9, GetOptions 10 (after Unadvise 8). */
    private const val IFILEDIALOG_SET_OPTIONS = 9
    private const val IFILEDIALOG_GET_OPTIONS = 10

    /** SetDefaultFolder 11, SetFolder 12, GetFolder 13, GetCurrentSelection 14, SetFileName 15, GetFileName 16. */
    private const val IFILEDIALOG_SET_FILE_NAME = 15
    private const val IFILEDIALOG_GET_FILE_NAME = 16

    /** SetTitle 17, SetOkButtonLabel 18, SetFileNameLabel 19, GetResult 20, AddPlace 21, SetDefaultExtension 22. */
    private const val IFILEDIALOG_SET_TITLE = 17
    private const val IFILEDIALOG_GET_RESULT = 20
    private const val IFILEDIALOG_SET_DEFAULT_EXTENSION = 22

    /** IFileOpenDialog : IFileDialog (Close 23, SetClientGuid 24, ClearClientData 25, SetFilter 26) — GetResults 27. */
    private const val IFILEOPENDIALOG_GET_RESULTS = 27

    /** IShellItem : IUnknown — BindToHandler 3, GetParent 4, GetDisplayName 5. */
    private const val ISHELLITEM_GET_DISPLAY_NAME = 5

    /**
     * IShellItemArray : IUnknown — BindToHandler 3, GetPropertyStore 4, GetPropertyDescriptionList 5, GetAttributes 6,
     * GetCount 7, GetItemAt 8.
     */
    private const val ISHELLITEMARRAY_GET_COUNT = 7
    private const val ISHELLITEMARRAY_GET_ITEM_AT = 8

    // Flags, ShObjIdl_core.h (FILEOPENDIALOGOPTIONS) and ShObjIdl_core.h (SIGDN).
    internal const val FOS_OVERWRITEPROMPT: Int = 0x2
    private const val FOS_NOCHANGEDIR = 0x8
    private const val FOS_FORCEFILESYSTEM = 0x40
    private const val FOS_ALLOWMULTISELECT = 0x200
    private const val FOS_PATHMUSTEXIST = 0x800
    private const val FOS_FILEMUSTEXIST = 0x1000
    private const val FOS_DONTADDTORECENT = 0x2000000
    private const val SIGDN_FILESYSPATH = 0x80058000.toInt()

    /** Set on every dialog (the owner's decision, 2026-12-05). */
    internal const val COMMON_OPTIONS: Int = FOS_FORCEFILESYSTEM or FOS_NOCHANGEDIR or FOS_DONTADDTORECENT
    internal const val OPEN_OPTIONS: Int =
        COMMON_OPTIONS or FOS_ALLOWMULTISELECT or FOS_FILEMUSTEXIST or FOS_PATHMUSTEXIST
    internal const val SAVE_OPTIONS: Int = COMMON_OPTIONS or FOS_PATHMUSTEXIST

    // Objbase.h / WinError.h.
    private const val COINIT_APARTMENTTHREADED = 0x2
    private const val COINIT_DISABLE_OLE1DDE = 0x4
    private const val CLSCTX_INPROC_SERVER = 0x1
    private const val S_OK = 0

    /** HRESULT_FROM_WIN32(ERROR_CANCELLED): the user closed the dialog. */
    internal const val HRESULT_CANCELLED: Int = 0x800704C7.toInt()
}
