package app.privatediary.desktop.security.windows

import com.sun.jna.Function
import com.sun.jna.Native
import com.sun.jna.Pointer

/**
 * A COM interface pointer called through its vtable (the native file dialog, [WindowsFileDialog]). [call] takes the
 * method's index in the vtable, counted from 0 for `IUnknown::QueryInterface`; the callers cite the header each index
 * comes from. [close] releases the reference (`IUnknown::Release`): use it in `use { }` so every interface is
 * released whatever happens. Only for the COM thread that created the object.
 */
internal class ComObject(private val pointer: Pointer) : AutoCloseable {
    /** Calls vtable method [index] with `this` first, then [args]; returns its HRESULT. */
    fun call(index: Int, vararg args: Any?): Int {
        val vtable = pointer.getPointer(0)
        val address = vtable.getPointer(index.toLong() * Native.POINTER_SIZE)
        val method = Function.getFunction(address, Function.ALT_CONVENTION)
        return method.invokeInt(arrayOf<Any?>(pointer, *args))
    }

    override fun close() {
        call(IUNKNOWN_RELEASE)
    }

    override fun toString(): String = "ComObject"

    companion object {
        /** Unknwn.h, IUnknown: 0 QueryInterface, 1 AddRef, 2 Release. */
        const val IUNKNOWN_RELEASE: Int = 2

        fun succeeded(hresult: Int): Boolean = hresult >= 0

        /** Throws [FileDialogException] (the HRESULT only) unless [hresult] succeeded. */
        fun requireOk(hresult: Int) {
            if (!succeeded(hresult)) throw FileDialogException(hresult)
        }
    }
}
