package app.privatediary.desktop.outbox

import app.privatediary.desktop.security.FileOps
import app.privatediary.shared.crypto.Sodium
import app.privatediary.shared.crypto.SodiumPrimitives

/**
 * What an [OutboxStore] depends on, so tests can replace it: libsodium, the file-system steps (crash simulation),
 * the wall clock for `created_at`/`updated_at` (not used for any security decision), the id generator and the
 * draft limit.
 */
class OutboxOptions(
    val sodium: SodiumPrimitives = Sodium.primitives,
    val files: FileOps = FileOps.SYSTEM,
    val nowMillis: () -> Long = System::currentTimeMillis,
    val newId: () -> String = { Uuid7.generate() },
    val maxDrafts: Int = OutboxStore.MAX_DRAFTS,
)
