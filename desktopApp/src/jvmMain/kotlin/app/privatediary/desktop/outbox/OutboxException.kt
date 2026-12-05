package app.privatediary.desktop.outbox

/** Every error of the outbox (SPEC 5.3). Messages never hold diary content, keys or file names. */
sealed class OutboxException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** The session locked: the outbox keys are wiped. */
    class Closed : OutboxException("The outbox is locked")

    /** `outbox/index.bin` does not exist (SPEC 4.1 table, desktop: keyfile without outbox). */
    class IndexMissing : OutboxException("The outbox index is missing")

    class NotFound : OutboxException("No such draft or attachment")

    /** Authentication failed, a file is missing or malformed: damaged, modified or not ours. */
    class Corrupted(cause: Throwable? = null) : OutboxException("Outbox data is damaged or was modified", cause)

    class NewerVersion : OutboxException("Outbox file from a newer version of the app")

    /** The draft breaks a rule of the transfer package (SPEC 5.4), so the phone would refuse it. */
    class InvalidDraft(reason: String, cause: Throwable? = null) : OutboxException(reason, cause)

    class InvalidAttachment(reason: String) : OutboxException(reason)

    class InvalidDeviceName : OutboxException("Invalid device name")

    class TooLarge(val what: String) : OutboxException("Too large: $what")

    class TooManyDrafts : OutboxException("Too many drafts")

    class TooManyAttachments : OutboxException("Too many attachments in one draft")

    /** Export: no draft is Ready (SPEC 5.4 gathers only Ready drafts). */
    class NothingReady : OutboxException("No draft is ready to send")

    /** Export: the chosen file exists; it is never overwritten. */
    class TargetExists : OutboxException("The target file exists already")

    /**
     * Export: the transfer password is shorter than the rule for the main password (SPEC 5.4: a package travels
     * through untrusted channels, where its password can be guessed offline without limit).
     */
    class TransferPasswordTooShort : OutboxException("Transfer password too short")

    /** Export: the transfer password has a zxcvbn score below 3 (SPEC 5.4, same rule as the main password). */
    class TransferPasswordTooWeak : OutboxException("Transfer password too weak")

    /** "Mark as sent": the confirmation was already used, or belongs to another outbox. */
    class ConfirmationMismatch : OutboxException("This confirmation cannot be used here")
}

/** Runs [block] (decoding authenticated plaintext); a malformed value becomes [OutboxException.Corrupted]. */
internal inline fun <T> corruptedOnError(block: () -> T): T = try {
    block()
} catch (e: IllegalArgumentException) {
    // kotlinx.serialization.SerializationException is an IllegalArgumentException.
    throw OutboxException.Corrupted(e)
} catch (e: CharacterCodingException) {
    throw OutboxException.Corrupted(e)
}
