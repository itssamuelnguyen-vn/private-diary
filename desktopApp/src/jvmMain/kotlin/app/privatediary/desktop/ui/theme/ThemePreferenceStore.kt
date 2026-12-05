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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * `ui_settings.json` in the data directory (SPEC 5.5, docs/design/desktop-ui.md section 1): the theme choice, a
 * non-sensitive setting kept in plain text because the lock screen needs it before any key exists. The file holds
 * exactly two fields, `version` and `theme`, and nothing else. A missing, damaged or unknown file, version or value
 * reads as [ThemeMode.SYSTEM]. Writes are atomic ([AtomicFiles], durable rename on Windows through [ops]).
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
        return try {
            val root = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
            val version = root[VERSION_FIELD]?.jsonPrimitive?.intOrNull
            val theme = (root[THEME_FIELD] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (version == VERSION) ThemeMode.fromKey(theme) else ThemeMode.SYSTEM
        } catch (expected: SerializationException) {
            ThemeMode.SYSTEM
        } catch (expected: IllegalArgumentException) {
            ThemeMode.SYSTEM
        }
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
