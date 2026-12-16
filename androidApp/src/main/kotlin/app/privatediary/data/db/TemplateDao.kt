package app.privatediary.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

/** Templates for new entries (SPEC 3.2, 4.4), in the encrypted database like the entries. */
@Dao
interface TemplateDao {
    @Query("SELECT * FROM templates ORDER BY position, id")
    suspend fun all(): List<TemplateEntity>

    @Query("SELECT * FROM templates WHERE id = :id")
    suspend fun get(id: String): TemplateEntity?

    @Insert
    suspend fun insert(template: TemplateEntity)

    @Query("UPDATE templates SET name = :name, body = :body WHERE id = :id")
    suspend fun update(id: String, name: String, body: String): Int

    @Query("UPDATE templates SET position = :position WHERE id = :id")
    suspend fun setPosition(id: String, position: Int)

    @Query("DELETE FROM templates WHERE id = :id")
    suspend fun delete(id: String)
}
