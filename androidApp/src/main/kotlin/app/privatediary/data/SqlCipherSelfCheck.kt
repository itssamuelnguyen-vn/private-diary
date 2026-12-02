package app.privatediary.data

import net.zetetic.database.sqlcipher.SQLiteDatabase

/**
 * TẠM THỜI cho Giai đoạn 0 (SPEC 3.3, 11.1): kiểm tra SQLCipher đóng gói có `ENABLE_FTS5`.
 * Dùng CSDL trong RAM (không ghi gì ra đĩa). Xoá khi có CSDL thật ở Giai đoạn 2.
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
            // Tạo thật bảng FTS5 với đúng tokenizer của SPEC 3.3 và thử tìm không dấu.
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
