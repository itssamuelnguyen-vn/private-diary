package app.privatediary.data

import app.privatediary.data.db.EntryTagEntity
import app.privatediary.data.db.TagEntity
import java.text.Normalizer
import java.util.Locale

/**
 * Tags (SPEC 3.2, 4.10). Names are unique ignoring case. SQLite's NOCASE only folds ASCII, so the comparison for
 * Vietnamese names ("Việc" / "VIỆC") is done here on NFC, lower-cased text; the NOCASE unique index stays as the
 * SPEC's last line of defence.
 */
class TagRepository(private val holder: DatabaseHolder, private val newId: () -> String = { Uuid7.generate() }) {
    suspend fun all(): List<TagEntity> = holder.withDb { it.tagDao().all() }

    /** The tag with this name (ignoring case), created if missing. */
    suspend fun getOrCreate(name: String, color: Int? = null): TagEntity {
        val clean = Normalizer.normalize(name.trim(), Normalizer.Form.NFC)
        require(clean.isNotEmpty()) { "empty tag name" }
        return holder.withDb { db ->
            val key = foldCase(clean)
            db.tagDao().all().firstOrNull { foldCase(it.name) == key }
                ?: TagEntity(newId(), clean, color).also { db.tagDao().insert(it) }
        }
    }

    suspend fun attach(entryId: String, tagId: String) {
        holder.withDb { it.tagDao().link(EntryTagEntity(entryId, tagId)) }
    }

    suspend fun detach(entryId: String, tagId: String) {
        holder.withDb { it.tagDao().unlink(entryId, tagId) }
    }

    suspend fun tagsOf(entryId: String): List<TagEntity> = holder.withDb { it.tagDao().tagsOf(entryId) }

    private fun foldCase(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC).lowercase(Locale.ROOT)
}
