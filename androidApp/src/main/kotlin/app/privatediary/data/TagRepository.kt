package app.privatediary.data

import androidx.room.withTransaction
import app.privatediary.data.db.EntryTagEntity
import app.privatediary.data.db.TagEntity
import app.privatediary.shared.container.TagNames
import java.text.Normalizer
import java.util.Locale

/**
 * Tags (SPEC 3.2, 4.10). Names are unique ignoring case. SQLite's NOCASE only folds ASCII, so the comparison for
 * Vietnamese names ("Việc" / "VIỆC") is done here on NFC, lower-cased text; the NOCASE unique index stays as the
 * SPEC's last line of defence.
 */
class TagRepository(
    private val holder: DatabaseHolder,
    private val newId: () -> String = { Uuid7.generate() },
) : TagStore {
    override suspend fun all(): List<TagEntity> = holder.withDb { it.tagDao().all() }

    /** The tag with this name (ignoring case), created if missing; a new one may not be [TagNames.tooLong]. */
    override suspend fun getOrCreate(name: String, color: Int?): TagEntity {
        val clean = Normalizer.normalize(name.trim(), Normalizer.Form.NFC)
        require(clean.isNotEmpty()) { "empty tag name" }
        return holder.withDb { db ->
            val key = foldCase(clean)
            db.tagDao().all().firstOrNull { foldCase(it.name) == key } ?: run {
                require(!TagNames.tooLong(clean)) { "tag name too long" }
                TagEntity(newId(), clean, color).also { db.tagDao().insert(it) }
            }
        }
    }

    override suspend fun attach(entryId: String, tagId: String) {
        holder.withDb { it.tagDao().link(EntryTagEntity(entryId, tagId)) }
    }

    override suspend fun detach(entryId: String, tagId: String) {
        holder.withDb { it.tagDao().unlink(entryId, tagId) }
    }

    override suspend fun tagsOf(entryId: String): List<TagEntity> = holder.withDb { it.tagDao().tagsOf(entryId) }

    override suspend fun rename(id: String, name: String): Boolean {
        val clean = Normalizer.normalize(name.trim(), Normalizer.Form.NFC)
        require(clean.isNotEmpty()) { "empty tag name" }
        require(!TagNames.tooLong(clean)) { "tag name too long" }
        return holder.withDb { db ->
            db.withTransaction {
                val taken = db.tagDao().all().any { it.id != id && foldCase(it.name) == foldCase(clean) }
                if (!taken) db.tagDao().rename(id, clean)
                !taken
            }
        }
    }

    override suspend fun setColor(id: String, color: Int?) {
        holder.withDb { it.tagDao().setColor(id, color) }
    }

    override suspend fun merge(fromId: String, intoId: String) {
        require(fromId != intoId) { "a tag cannot be merged into itself" }
        holder.withDb { db ->
            db.withTransaction {
                db.tagDao().copyLinks(fromId, intoId)
                db.tagDao().delete(fromId)
            }
        }
    }

    override suspend fun delete(id: String) {
        holder.withDb { it.tagDao().delete(id) }
    }

    private fun foldCase(s: String) = Normalizer.normalize(s, Normalizer.Form.NFC).lowercase(Locale.ROOT)
}
