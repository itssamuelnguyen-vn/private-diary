package app.privatediary.data

import net.zetetic.database.sqlcipher.SQLiteDatabase

/**
 * TEMPORARY, Phase 0 (SPEC 3.3, 11.1): checks that the bundled SQLCipher has `ENABLE_FTS5`.
 * Uses an in-memory database (nothing written to disk). Remove when the real database arrives in Phase 2.
 */
object SqlCipherSelfCheck {

    data class Result(val cipherVersion: String, val hasFts5CompileOption: Boolean, val fts5TableWorks: Boolean)

    fun run(): Result {
        System.loadLibrary("sqlcipher")
        val db = SQLiteDatabase.create(null)
        try {
            val version = db.rawQuery("PRAGMA cipher_version", null).use { c ->
                if (c.moveToFirst()) c.getString(0) else ""
            }
            val options = db.rawQuery("PRAGMA compile_options", null).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0)) }
            }
            // Creates a real FTS5 table with the SPEC 3.3 tokenizer and searches without diacritics
            // (the Vietnamese text is test data).
            db.execSQL("CREATE VIRTUAL TABLE t USING fts5(body, tokenize='unicode61 remove_diacritics 2')")
            db.execSQL("INSERT INTO t(body) VALUES ('nhật ký')")
            val hits = db.rawQuery("SELECT count(*) FROM t WHERE t MATCH 'nhat ky'", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            return Result(version, "ENABLE_FTS5" in options, hits == 1)
        } finally {
            db.close()
        }
    }
}
