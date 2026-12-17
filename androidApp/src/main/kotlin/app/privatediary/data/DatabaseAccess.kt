package app.privatediary.data

import app.privatediary.data.db.DiaryDatabase

/** Runs work on the open diary database (SPEC 2.3): [DatabaseHolder] in the app, an in-memory database in tests. */
interface DatabaseAccess {
    /** Runs [block] on an IO thread with the open database. Throws `SessionLockedException` while locked. */
    suspend fun <T> withDb(block: suspend (DiaryDatabase) -> T): T
}
