package app.privatediary.domain

import app.privatediary.shared.backup.BackupException
import kotlinx.coroutines.CancellationException

/**
 * Why a backup cannot be made, told to the user so they can fix it (SPEC 7.1, 7.3). Shown on the screen only, never
 * logged: a tag name and an entry title are diary content.
 */
sealed interface BackupProblem {
    /** Anything else: a write error, a provider error. */
    data object Unknown : BackupProblem

    /** The diary is over the limits of a backup (SPEC 7.1): nothing the user did wrong, but it cannot be written. */
    data object TooLarge : BackupProblem

    /** A tag name over 256 characters, from before there was a limit: rename it. */
    class LongTag(val name: String) : BackupProblem {
        override fun toString() = "LongTag(***)"
    }

    /** A photo file that is gone or damaged, in the entry of [day] titled [title]: remove the photo. */
    class DamagedPhoto(val day: String, val title: String) : BackupProblem {
        override fun toString() = "DamagedPhoto(***)"
    }

    /** True for the problems only the user can fix: an automatic backup waits for them (SPEC 7.3). */
    val needsUser: Boolean get() = this !is Unknown
}

/** Finds what a [BackupProblem] names: the tag, the entry of a photo. */
interface BackupProblemLookup {
    suspend fun tagName(tagId: String): String?

    /** The day and title of the entry holding the photo [attachmentId]. */
    suspend fun photoEntry(attachmentId: String): Pair<String, String>?

    companion object {
        /** Finds nothing: the problems are told without a name. */
        val NONE = object : BackupProblemLookup {
            override suspend fun tagName(tagId: String): String? = null

            override suspend fun photoEntry(attachmentId: String): Pair<String, String>? = null
        }
    }
}

/** The problem [error] (or one of its causes) stands for; [BackupProblem.Unknown] for anything else. */
suspend fun BackupProblemLookup.problemOf(error: Throwable): BackupProblem {
    val cause = generateSequence(error) { it.cause.takeIf { next -> next !== it } }.take(MAX_CAUSES)
        .firstOrNull { it is BackupException }
    return when (cause) {
        is BackupException.TooLarge -> BackupProblem.TooLarge
        is BackupException.TagTooLong -> tagName(cause.tagId)?.let(BackupProblem::LongTag) ?: BackupProblem.Unknown
        is BackupException.AttachmentMismatch ->
            photoEntry(cause.id)?.let { (day, title) -> BackupProblem.DamagedPhoto(day, title) }
                ?: BackupProblem.Unknown
        else -> BackupProblem.Unknown
    }
}

/**
 * [problemOf], and never fails itself: a lookup that fails (locked, database error) tells the problem without a name.
 */
suspend fun BackupProblemLookup.problemOrUnknown(error: Throwable): BackupProblem = try {
    problemOf(error)
} catch (e: CancellationException) {
    throw e
} catch (@Suppress("TooGenericExceptionCaught") expected: Exception) {
    BackupProblem.Unknown
}

private const val MAX_CAUSES = 8
