package app.privatediary.desktop.ui

import java.util.Locale
import java.util.ResourceBundle

/**
 * Every UI string of the desktop app (CONVENTION 3.1: in resources, never in code). The texts are in
 * `i18n/strings_vi.properties` (default, SPEC 1.4) and `i18n/strings_en.properties`; a test checks that both have
 * exactly these keys.
 */
enum class S {
    ADD_IMAGES,
    ADD_TAG,
    ALREADY_RUNNING,
    APP_TITLE,
    BACK,
    BAD_DEVICE_NAME,
    BODY,
    CANCEL,
    CANNOT_START,
    CANNOT_START_TITLE,
    CHANGE_PASSWORD,
    CLOSE,
    CONFIRM_PASSWORD,
    CONTINUE_ANYWAY,
    CREATE,
    CREATE_EMPTY_OUTBOX,
    CREATING,
    CURRENT_PASSWORD,
    DAMAGED_DRAFT,
    DELETE_AND_START_OVER,
    DELETE_FAILED,
    DELETE_PACKAGE,
    DEVICE_NAME,
    DEVICE_NAME_HINT,
    DEV_CAPTURE_WARNING,
    DISABLE_WINDOWS_ACCOUNT,
    DISCARD,
    DISCARD_BODY,
    DISCARD_TITLE,
    DROP_IMAGES_HINT,
    ENABLE,
    EXPORTING,
    EXPORT_BODY,
    EXPORT_BUTTON,
    EXPORT_CHOOSE_FILE,
    EXPORT_DONE,
    EXPORT_DONE_HINT,
    EXPORT_TITLE,
    EXPORT_USB_HINT,
    FAVORITE,
    HIDE_PASSWORD,
    IMAGE_NOT_READABLE,
    IMAGE_PICKER_FAILED,
    IMAGE_READ_FAILED,
    IMAGE_TOO_LARGE,
    IMAGE_TOO_MANY,
    KEYFILE_DAMAGED,
    KEYFILE_NEWER,
    KEY_MISSING_BODY,
    KEY_MISSING_TITLE,
    LOCKED_OUT,
    LOCKED_OUT_SHORT,
    LOCK_AGAIN,
    LOCK_NOW,
    LOCK_FOOTER_AUTOLOCK,
    LOCK_FOOTER_ENCRYPTED,
    LOCK_SUBTITLE,
    MARKDOWN_REMOTE_IMAGE,
    MARK_SENT,
    MARK_SENT_BODY,
    MARK_SENT_CHANGED,
    MARK_SENT_CONFIRM,
    MARK_SENT_COPIES,
    MARK_SENT_GONE,
    MARK_SENT_TITLE,
    MOOD,
    NEW_DRAFT,
    NEW_PASSWORD,
    NOTHING_READY,
    NO_DATA_DIRECTORY,
    NO_RECOVERY_KEY_WARNING,
    OK,
    OLD_PASSWORD,
    OR,
    ONEDRIVE_BODY,
    ONEDRIVE_TITLE,
    OUTBOX_DAMAGED_BODY,
    OUTBOX_EMPTY,
    OUTBOX_MISSING_BODY,
    OUTBOX_NEWER_BODY,
    OUTBOX_PROBLEM_TITLE,
    PASSWORD,
    PASSWORDS_DIFFER,
    PASSWORD_HINT,
    PASSWORD_NOT_ACCEPTED,
    PASSWORD_STRONG,
    PASSWORD_TOO_SHORT,
    PASSWORD_TOO_WEAK,
    PREVIEW,
    QUIT,
    REMEMBER_ON_WINDOWS,
    REMEMBER_ON_WINDOWS_WARNING,
    REMOVE,
    SAVED,
    SAVE_DEVICE_NAME,
    SAVE_FAILED,
    SETTINGS,
    SHOW_PASSWORD,
    SETUP_TITLE,
    STATE_DAMAGED,
    STATE_DRAFT,
    STATE_READY,
    STRENGTH_FAIR,
    STRENGTH_STRONG,
    STRENGTH_VERY_STRONG,
    STRENGTH_WEAK,
    TARGET_EXISTS,
    THEME,
    THEME_DARK,
    THEME_LIGHT,
    THEME_SYSTEM,
    TITLE,
    TRANSFER_PASSWORD,
    TYPE_DELETE_TO_CONFIRM,
    UNEXPECTED_ERROR,
    UNLOCK,
    UNLOCKING,
    UNLOCK_CANCELLED,
    UNLOCK_WINDOWS_ACCOUNT,
    UNSAVED,
    UNTITLED,
    WINDOWS_ACCOUNT_FAILED,
    WORD_COUNT,
    WRITE_FAILED,
    WRONG_PASSWORD,
    ;

    val key: String get() = name.lowercase(Locale.ROOT)

    val text: String get() = Strings.bundle.getString(key)

    fun format(vararg args: Any): String = String.format(Strings.locale, text, *args)
}

/** The string bundle in use: Vietnamese by default (SPEC 1.4). */
object Strings {
    const val BUNDLE: String = "i18n.strings"

    var locale: Locale = Locale.forLanguageTag("vi")
        private set

    var bundle: ResourceBundle = load(locale)
        private set

    /** Loads [locale]'s file only, without falling back to the system language. */
    fun load(locale: Locale): ResourceBundle = ResourceBundle.getBundle(
        BUNDLE,
        locale,
        ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES),
    )
}
