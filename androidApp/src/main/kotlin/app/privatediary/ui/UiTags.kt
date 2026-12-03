package app.privatediary.ui

/** Test tags for the instrumented UI tests (never shown, never contain data). */
object UiTags {
    const val INTRO_CONTINUE = "intro_continue"

    const val PASSWORD = "password"
    const val PASSWORD_CONFIRM = "password_confirm"
    const val PASSWORD_SUBMIT = "password_submit"
    const val STRENGTH = "strength"

    const val RECOVERY_GROUP_PREFIX = "recovery_group_"
    const val RECOVERY_REMINDER = "recovery_reminder"
    const val RECOVERY_CONTINUE = "recovery_continue"

    const val CONFIRM_INPUT_PREFIX = "confirm_input_"
    const val CONFIRM_SUBMIT = "confirm_submit"
    const val CONFIRM_ERROR = "confirm_error"

    const val BIO_ENABLE = "bio_enable"
    const val BIO_SKIP = "bio_skip"
    const val BIO_ERROR = "bio_error"

    const val LOCK_SCREEN = "lock_screen"
    const val LOCK_PASSWORD = "lock_password"
    const val LOCK_SUBMIT = "lock_submit"
    const val LOCK_ERROR = "lock_error"
    const val LOCKOUT = "lockout"
    const val LOCK_USE_BIO = "lock_use_bio"
    const val LOCK_USE_RECOVERY = "lock_use_recovery"
    const val LOCK_DISABLE_BIO = "lock_disable_bio"
    const val RECOVERY_HIDDEN = "recovery_hidden"
    const val RECOVERY_REVEAL_PASSWORD = "recovery_reveal_password"
    const val RECOVERY_REVEAL = "recovery_reveal"
    const val BIO_REAUTH_PASSWORD = "bio_reauth_password"
    const val BIO_REAUTH_SUBMIT = "bio_reauth_submit"
    const val ONBOARDING_ERROR = "onboarding_error"

    const val RECOVERY_INPUT = "recovery_input"
    const val RECOVERY_SUBMIT = "recovery_submit"
    const val RECOVERY_ERROR = "recovery_error"

    const val HOME = "home"
    const val HOME_LOCK = "home_lock"
    const val HOME_CHANGE_PASSWORD = "home_change_password"
    const val HOME_BIO_TOGGLE = "home_bio_toggle"

    const val CHANGE_OLD = "change_old"
    const val CHANGE_SUBMIT = "change_submit"
    const val CHANGE_ERROR = "change_error"
    const val CHANGE_DONE = "change_done"
}
