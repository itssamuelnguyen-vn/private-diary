package app.privatediary.desktop.security

import java.io.IOException

/**
 * The attempt counter (`attempts.json`) could not be written because another program kept the file open for the
 * whole retry window (antivirus, search indexer, OneDrive). The attempt was not counted, so the caller must not run
 * the KDF; after a right password, the DEK must be wiped and the app stays locked. The message names no file: the
 * cause (with the path) is kept only for debugging and never shown.
 */
class AttemptsFileBusy(cause: IOException) : IOException("Attempt counter busy", cause)
