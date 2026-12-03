package app.privatediary.data

import app.privatediary.domain.AutosaveRegistry
import app.privatediary.security.SessionManager

/**
 * Hooks the data layer into the session (SPEC 6.6 order on lock): save every open editor (autosave flush), then
 * close the database; the session wipes the DEK after both. Called once, in DI (and by the tests).
 */
fun installDataLayer(session: SessionManager, autosave: AutosaveRegistry, holder: DatabaseHolder) {
    session.addSaveStep { autosave.flushAll() }
    session.addCloseStep { holder.close() }
}
