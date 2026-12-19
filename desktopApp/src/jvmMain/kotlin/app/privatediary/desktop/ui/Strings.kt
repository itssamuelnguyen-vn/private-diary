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
    CLOSE_ANYWAY,
    CLOSE_PENDING_PACKAGES,
    CLOSE_PENDING_STEPS,
    CLOSE_PENDING_TITLE,
    CLOSE_UNSAVED,
    CLOSE_UNSAVED_BODY,
    CLOSE_UNSAVED_TITLE,
    CONFIRM_PASSWORD,
    CONTINUE_ANYWAY,
    COUNTER_FILE_BUSY,
    CREATE,
    CREATE_EMPTY_OUTBOX,
    CREATING,
    CURRENT_PASSWORD,
    DAMAGED_DRAFT,
    DATE_LONG,
    DATE_SHORT,
    DELETE_AND_START_OVER,
    DELETE_FAILED,
    DELETE_PACKAGE,
    DEVICE_NAME,
    DEVICE_NAME_HINT,
    DEV_CAPTURE_WARNING,
    DISABLE_WINDOWS_ACCOUNT,
    DISCARD,
    DISCARD_BODY,
    DISCARD_FAILED,
    DISCARD_TITLE,
    DROP_IMAGES_HINT,
    ENABLE,
    EXPORTING,
    DRAFT_KEPT_OPEN,
    EXPORT_BODY,
    EXPORT_BODY_ONE,
    EXPORT_BUTTON,
    EXPORT_CHOOSE_FILE,
    EXPORT_DONE,
    EXPORT_DONE_HINT,
    EXPORT_DRAFT_TAGS,
    EXPORT_TITLE,
    EXPORT_TO_PHONE,
    EXPORT_TOO_MANY_TAGS,
    EXPORT_USB_HINT,
    FAVORITE,
    FORMAT_BOLD,
    FORMAT_BULLETS,
    FORMAT_HEADING,
    FORMAT_ITALIC,
    FORMAT_QUOTE,
    FORMAT_TASKS,
    HIDE_PASSWORD,
    IMAGE_COUNT,
    IMAGE_COUNT_ONE,
    IMAGE_FILTER,
    IMAGE_NOT_READABLE,
    IMAGE_PICKER_FAILED,
    IMAGE_READ_FAILED,
    IMAGE_REMOVE_FAILED,
    IMAGE_TOO_LARGE,
    IMAGE_TOO_MANY,
    KEYFILE_DAMAGED,
    KEYFILE_NEWER,
    KEY_MISSING_BODY,
    KEY_MISSING_TITLE,
    LATE_TEXT_FAILED,
    LIST_SUBTITLE_ALL,
    LIST_SUBTITLE_ALL_ONE,
    LIST_SUBTITLE_READY,
    LIST_SUBTITLE_READY_ONE,
    LIST_TITLE_ALL,
    LOCKED_OUT,
    LOCKED_OUT_SHORT,
    LOCKED_OUT_SECONDS,
    LOCKED_OUT_SECONDS_ONE,
    LOCK_AGAIN,
    LOCK_FOOTER_AUTOLOCK,
    LOCK_FOOTER_ENCRYPTED,
    LOCK_NOW,
    LOCK_SUBTITLE,
    MARKDOWN_REMOTE_IMAGE,
    MARK_SENT,
    MARK_SENT_BODY,
    MARK_SENT_BODY_ONE,
    MARK_SENT_CHANGED,
    MARK_SENT_CHANGED_ONE,
    MARK_SENT_CONFIRM,
    MARK_SENT_COPIES,
    MARK_SENT_GONE,
    MARK_SENT_GONE_ONE,
    MARK_SENT_TITLE,
    MONTH_GROUP,
    MOOD,
    MOOD_1,
    MOOD_2,
    MOOD_3,
    MOOD_4,
    MOOD_5,
    MORE,
    NAV_ALL_DRAFTS,
    NAV_READY,
    NEW_DRAFT,
    NEW_PASSWORD,
    NOTHING_OPEN,
    NOTHING_READY,
    NOTICE_CLOSE,
    NO_DATA_DIRECTORY,
    NO_RECOVERY_KEY_WARNING,
    OK,
    OLD_PASSWORD,
    ONEDRIVE_BODY,
    ONEDRIVE_TITLE,
    OR,
    OUTBOX_DAMAGED_BODY,
    OUTBOX_EMPTY,
    OUTBOX_GROUP,
    OUTBOX_MISSING_BODY,
    OUTBOX_NEWER_BODY,
    OUTBOX_PROBLEM_TITLE,
    PACKAGE_DELETE_FAILED,
    PACKAGE_FILTER,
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
    RECOVERED_NOTICE,
    RECOVERED_TITLE,
    RECOVERED_UNTITLED,
    REMOVE_TAG,
    SAVED,
    SAVE_DEVICE_NAME,
    SAVE_FAILED,
    SAVE_PICKER_FAILED,
    SETTINGS,
    SETUP_TITLE,
    SHORTCUT_LOCK,
    SHORTCUT_NEW,
    SHOW_PASSWORD,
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
    UNLOCK_FAILED,
    UNLOCK_WINDOWS_ACCOUNT,
    UNSAVED,
    UNSAVED_AFTER_LOCK,
    UNTITLED,
    WEEKDAYS_SHORT,
    WINDOWS_ACCOUNT_FAILED,
    WORD_COUNT,
    WORD_COUNT_ONE,
    WRITE_FAILED,
    WRONG_PASSWORD,

    // Composed strings (docs/design/android-ui.md, Ngôn ngữ D4) and the language setting (D1).
    TAG_CHIP,
    TAG_LIMIT,
    TAG_OVER_LIMIT,
    WITH_SHORTCUT,
    LANGUAGE,
    LANGUAGE_VI,
    LANGUAGE_EN,
    LANGUAGE_RESTART,
    NATIVE_MISSING,
    COPY_FAILED,
    PROTECTION_CAPTURE,
    PROTECTION_CLIPBOARD,
    PROTECTION_LOCK_EVENTS,
    PROTECTION_OFF,
    JAVA_OPTIONS_SET,
    PICK_DATE,
    ;

    val key: String get() = name.lowercase(Locale.ROOT)

    val text: String get() = Strings.bundle.getString(key)

    fun format(vararg args: Any): String = String.format(Strings.locale, text, *args)

    /**
     * [count] with the singular form when there is one (`<key>_one`, used for 1), else this string: "1 photo",
     * "2 photos". Vietnamese has no plural, so its `_one` strings repeat the general form.
     */
    fun plural(count: Int): String {
        val one = if (count == 1) entries.firstOrNull { it.key == key + ONE_SUFFIX } else null
        return (one ?: this).format(count)
    }

    private companion object {
        const val ONE_SUFFIX = "_one"
    }
}

/** The string bundle in use: Vietnamese by default (SPEC 1.4), English when chosen in Settings. */
object Strings {
    const val BUNDLE: String = "i18n.strings"

    var locale: Locale = Locale.forLanguageTag("vi")
        private set

    var bundle: ResourceBundle = load(locale)
        private set

    /**
     * The locale of calendars (the date picker, 7d-D K6): the app language with a region whose week starts on Monday
     * (Vietnam; Britain for English), so month and day names follow the app, not the system.
     */
    val calendarLocale: Locale
        get() = Locale.forLanguageTag(if (locale.language == "en") "en-GB" else "vi-VN")

    /** Switches to [language] ("vi" or "en"); called once at start, before any window is drawn. */
    fun use(language: String) {
        locale = Locale.forLanguageTag(language)
        bundle = load(locale)
    }

    /** Loads [locale]'s file only, without falling back to the system language. */
    fun load(locale: Locale): ResourceBundle = ResourceBundle.getBundle(
        BUNDLE,
        locale,
        ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES),
    )
}
