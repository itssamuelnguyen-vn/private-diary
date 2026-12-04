package app.privatediary.shared.backup

import app.privatediary.shared.crypto.RecoveryKey
import app.privatediary.shared.model.BackupCounts
import app.privatediary.shared.model.BackupManifest
import app.privatediary.shared.model.BackupSettings
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.Json

/**
 * SPEC 7.1: settings.json holds display and writing settings only, never keys or paired devices. The writer refuses
 * any other key; the reader drops (and counts) unknown keys and bad values, so a foreign backup cannot set e.g.
 * biometric_enabled or failed_attempts, while a backup from a newer app with new settings still restores.
 */
class BackupSettingsTest {
    private val pw = randomPasswordText()
    private val keys = passwordKeys(pw, RecoveryKey.generate())

    private fun sourceWith(settings: Map<String, String>) =
        MemorySource(emptyList(), emptyList(), emptyList(), BackupSettings(settings), emptyMap())

    @Test
    fun `writes every allowed display and writing setting`() {
        val all = mapOf(
            "theme" to "system", "font_scale" to "1.25", "week_start" to "saturday", "language" to "vi",
            "mood_enabled" to "true", "on_this_day_enabled" to "false",
        )
        val file = writeBackup(sourceWith(all), keys)
        val sink = RecordingSink()
        verifyWith(file, pw).use { BackupReader().read(ByteArrayInputStream(file), it.key, sink) }
        assertEquals(BackupSettings(all), sink.settings)
    }

    @Test
    fun `refuses to write a key or other setting outside the allowed list`() {
        for (bad in listOf(
            mapOf("kek_pass" to "AAAA"), mapOf("kek_rec" to "AAAA"), mapOf("biometric_enabled" to "true"),
            mapOf("failed_attempts" to "0"), mapOf("lock_timeout_sec" to "0"), mapOf("unknown" to "x"),
        )) {
            assertFailsWith<BackupException.InvalidContent>(bad.keys.single()) { writeBackup(sourceWith(bad), keys) }
        }
    }

    @Test
    fun `refuses to write a bad value of an allowed setting`() {
        for (bad in listOf(
            "theme" to "neon", "font_scale" to "9", "font_scale" to "0.1", "font_scale" to "1,0", "font_scale" to "NaN",
            "week_start" to "friday", "language" to "fr", "mood_enabled" to "yes",
        )) {
            assertFailsWith<BackupException.InvalidContent>(bad.toString()) {
                writeBackup(sourceWith(mapOf(bad)), keys)
            }
        }
    }

    @Test
    fun `drops and counts unknown keys and bad values when reading`() {
        val settings = """{"values":{"theme":"dark","kek_pass":"AAAA","biometric_enabled":"true","font_scale":"9"}}"""
        val manifest = Json.encodeToString(
            BackupManifest.serializer(),
            BackupManifest(schemaVersion = 1, appVersion = "t", createdAt = 1, counts = BackupCounts(0, 0, 0, 0),
                attachments = emptyList()),
        )
        val file = encryptPayload(
            zipOf(
                "manifest.json" to manifest.encodeToByteArray(),
                "tags.json" to "[]".encodeToByteArray(),
                "templates.json" to "[]".encodeToByteArray(),
                "settings.json" to settings.encodeToByteArray(),
                "entries.jsonl" to ByteArray(0),
            ),
            keys,
        )
        val sink = RecordingSink()
        verifyWith(file, pw).use { verified ->
            assertEquals(3, verified.summary.ignoredSettings)
            BackupReader().read(ByteArrayInputStream(file), verified.key, sink)
        }
        assertEquals(BackupSettings(mapOf("theme" to "dark")), sink.settings)
    }
}
