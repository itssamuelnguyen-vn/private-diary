package app.privatediary.desktop.ui.theme

import app.privatediary.desktop.security.AtomicFiles
import app.privatediary.desktop.security.FileOps
import java.io.IOException
import java.nio.file.Path
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * `ui_settings.json` in the data directory (SPEC 5.5, docs/design/desktop-ui.md section 1): the theme choice, a
 * non-sensitive setting kept in plain text because the lock screen needs it before any key exists. The file holds
 * exactly two fields, `version` and `theme`, and nothing else. It is read strictly: exactly those two keys,
 * `version` the JSON integer 1 (not "1", not 1.0), `theme` one of the strings `system`, `light`, `dark`. A missing,
 * damaged, oversized or otherwise different file reads as [ThemeMode.SYSTEM] (review phase-5c-ui #2). Writes are
 * atomic ([AtomicFiles], durable rename on Windows through [ops]).
 * [file] is null when there is no data directory: nothing is read or written then.
 */
class ThemePreferenceStore(private val file: Path?, private val ops: FileOps = FileOps.SYSTEM) {
    /** The stored mode, [ThemeMode.SYSTEM] whenever it cannot be read. Never throws. */
    fun read(): ThemeMode {
        val bytes = try {
            file?.let { AtomicFiles.readBounded(it, MAX_BYTES) }
        } catch (expected: IOException) {
            null
        } ?: return ThemeMode.SYSTEM
        val root = try {
            Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject
        } catch (expected: SerializationException) {
            null
        }
        return root?.let(::strictMode) ?: ThemeMode.SYSTEM
    }

    /** The mode in [root] if the file is exactly `{"version":1,"theme":"system|light|dark"}`, else null. */
    private fun strictMode(root: JsonObject): ThemeMode? {
        if (root.keys != setOf(VERSION_FIELD, THEME_FIELD)) return null
        val version = root.getValue(VERSION_FIELD) as? JsonPrimitive
        val theme = root.getValue(THEME_FIELD) as? JsonPrimitive
        val versionOk = version != null && !version.isString && version.content == VERSION.toString()
        val key = theme?.takeIf { it.isString }?.content
        return ThemeMode.entries.firstOrNull { it.key == key }?.takeIf { versionOk }
    }

    /** Stores [mode]. Throws `IOException`; the old file is then untouched. */
    fun write(mode: ThemeMode) {
        val target = file ?: return
        val json: JsonObject = buildJsonObject {
            put(VERSION_FIELD, JsonPrimitive(VERSION))
            put(THEME_FIELD, JsonPrimitive(mode.key))
        }
        AtomicFiles.write(target, json.toString().encodeToByteArray(), ops)
    }

    companion object {
        const val FILE_NAME: String = "ui_settings.json"
        const val VERSION: Int = 1
        const val VERSION_FIELD: String = "version"
        const val THEME_FIELD: String = "theme"
        private const val MAX_BYTES = 4 * 1024
    }
}
