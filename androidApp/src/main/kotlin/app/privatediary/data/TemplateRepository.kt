package app.privatediary.data

import androidx.room.withTransaction
import app.privatediary.data.db.DiaryDatabase
import app.privatediary.data.db.TemplateEntity

/** Templates (SPEC 4.4, 4.15), kept in the encrypted database and in backups. Nothing here logs a name or a text. */
class TemplateRepository(
    private val holder: DatabaseHolder,
    private val makeId: () -> String = { Uuid7.generate() },
) : TemplateStore {
    override suspend fun all(): List<TemplateEntity> = holder.withDb { it.templateDao().all() }

    override suspend fun get(id: String): TemplateEntity? = holder.withDb { it.templateDao().get(id) }

    override fun newId(): String = makeId()

    override suspend fun create(name: String, body: String, id: String): TemplateEntity =
        holder.withDb { it.addTemplate(id, name, body) }

    override suspend fun save(id: String, name: String, body: String) {
        val saved = holder.withDb { it.templateDao().update(id, name, body) }
        check(saved == 1) { "no such template" }
    }

    override suspend fun delete(id: String) = holder.withDb { it.templateDao().delete(id) }

    override suspend fun move(id: String, up: Boolean) = holder.withDb { it.moveTemplate(id, up) }
}

/** After the others; one that is there already only gets the text (a creation cut short after its insert). */
internal suspend fun DiaryDatabase.addTemplate(id: String, name: String, body: String): TemplateEntity =
    withTransaction {
        if (templateDao().update(id, name, body) == 0) {
            val last = templateDao().all().maxOfOrNull { it.position } ?: -1
            templateDao().insert(TemplateEntity(id, name, body, last + 1))
        }
        checkNotNull(templateDao().get(id))
    }

/** One place up or down; at the end of the list nothing happens. Restored templates may share a position. */
internal suspend fun DiaryDatabase.moveTemplate(id: String, up: Boolean) = withTransaction {
    val order = templateDao().all().map { it.id }.toMutableList()
    val from = order.indexOf(id)
    val to = if (up) from - 1 else from + 1
    if (from >= 0 && to in order.indices) {
        order.add(to, order.removeAt(from))
        order.forEachIndexed { position, each -> templateDao().setPosition(each, position) }
    }
}
