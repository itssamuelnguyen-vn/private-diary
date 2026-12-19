package app.privatediary.desktop.ui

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
 * `ui_language.json` in the data directory (SPEC 5.5, docs/design/android-ui.md, Ngôn ngữ D1): the app language, a
 * non-sensitive setting read before unlock (the lock screen is drawn in it). Kept apart from `ui_settings.json`,
 * whose two-field strict format stays as reviewed. The file is exactly `{"version":1,"language":"vi|en"}`, read
 * strictly; anything else (missing, damaged, oversized, unknown language) reads as Vietnamese, the default (SPEC 1.4).
 * Writes are atomic. [file] is null when there is no data directory: nothing is read or written then.
 */
class LanguagePreferenceStore(private val file: Path?, private val ops: FileOps = FileOps.SYSTEM) {
    /** The stored language tag, [DEFAULT] whenever it cannot be read. Never throws. */
    fun read(): String {
        val bytes = try {
            file?.let { AtomicFiles.readBounded(it, MAX_BYTES) }
        } catch (expected: IOException) {
            null
        } ?: return DEFAULT
        val root = try {
            Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject
        } catch (expected: SerializationException) {
            null
        }
        return root?.let(::strictLanguage) ?: DEFAULT
    }

    private fun strictLanguage(root: JsonObject): String? {
        if (root.keys != setOf(VERSION_FIELD, LANGUAGE_FIELD)) return null
        val version = root.getValue(VERSION_FIELD) as? JsonPrimitive
        val language = root.getValue(LANGUAGE_FIELD) as? JsonPrimitive
        val versionOk = version != null && !version.isString && version.content == VERSION.toString()
        return language?.takeIf { it.isString }?.content?.takeIf { versionOk && it in LANGUAGES }
    }

    /** Stores [language] (one of [LANGUAGES]). Throws `IOException`; the old file is then untouched. */
    fun write(language: String) {
        require(language in LANGUAGES) { "unsupported language" }
        val target = file ?: return
        val json: JsonObject = buildJsonObject {
            put(VERSION_FIELD, JsonPrimitive(VERSION))
            put(LANGUAGE_FIELD, JsonPrimitive(language))
        }
        AtomicFiles.write(target, json.toString().encodeToByteArray(), ops)
    }

    companion object {
        const val FILE_NAME: String = "ui_language.json"
        const val DEFAULT: String = "vi"
        val LANGUAGES: List<String> = listOf("vi", "en")
        const val VERSION: Int = 1
        const val VERSION_FIELD: String = "version"
        const val LANGUAGE_FIELD: String = "language"
        private const val MAX_BYTES = 4 * 1024
    }
}
