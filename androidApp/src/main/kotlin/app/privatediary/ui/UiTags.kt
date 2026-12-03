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

    // Phase 2b
    const val TAB_TIMELINE = "tab_timeline"
    const val TAB_CALENDAR = "tab_calendar"
    const val TAB_SEARCH = "tab_search"
    const val TAB_STATS = "tab_stats"
    const val TAB_SETTINGS = "tab_settings"
    const val COMING_SOON = "coming_soon"

    const val TIMELINE_LIST = "timeline_list"
    const val TIMELINE_FAB = "timeline_fab"
    const val FILTER_FAVORITES = "filter_favorites"
    const val FILTER_TAG_PREFIX = "filter_tag_"
    const val MONTH_HEADER_PREFIX = "month_"
    const val ENTRY_CARD_PREFIX = "entry_card_"

    const val EDITOR_TITLE = "editor_title"
    const val EDITOR_BODY = "editor_body"
    const val EDITOR_TOOLBAR = "editor_toolbar"
    const val EDITOR_FOCUS = "editor_focus"
    const val EDITOR_PREVIEW = "editor_preview"
    const val EDITOR_WORDS = "editor_words"
    const val EDITOR_DATE = "editor_date"
    const val EDITOR_MOOD_PREFIX = "editor_mood_"
    const val EDITOR_FAVORITE = "editor_favorite"
    const val EDITOR_TAG_INPUT = "editor_tag_input"
    const val EDITOR_TAG_PREFIX = "editor_tag_"
    const val EDITOR_UNDO = "editor_undo"
    const val EDITOR_REDO = "editor_redo"
    const val EDITOR_BACK = "editor_back"
    const val TOOL_BOLD = "tool_bold"
    const val TOOL_ITALIC = "tool_italic"
    const val TOOL_HEADING = "tool_heading"
    const val TOOL_LIST = "tool_list"
    const val TOOL_CHECKLIST = "tool_checklist"
    const val TOOL_QUOTE = "tool_quote"
    const val TOOL_RULE = "tool_rule"

    const val VIEW_SCREEN = "view_screen"
    const val VIEW_EDIT = "view_edit"
    const val VIEW_FAVORITE = "view_favorite"
    const val VIEW_DELETE = "view_delete"

    const val TAG_ITEM_PREFIX = "tag_item_"
    const val TAG_RENAME_PREFIX = "tag_rename_"
    const val TAG_MERGE_PREFIX = "tag_merge_"
    const val TAG_MERGE_TARGET_PREFIX = "tag_merge_target_"
    const val TAG_DELETE_PREFIX = "tag_delete_"
    const val TAG_COLOR_PREFIX = "tag_color_"

    const val TRASH_ITEM_PREFIX = "trash_item_"
    const val TRASH_DAYS_PREFIX = "trash_days_"
    const val TRASH_RESTORE_PREFIX = "trash_restore_"
    const val TRASH_DELETE_PREFIX = "trash_delete_"

    const val DIALOG_INPUT = "dialog_input"
    const val DIALOG_CONFIRM = "dialog_confirm"
    const val DIALOG_ERROR = "dialog_error"

    const val SETTINGS_TAGS = "settings_tags"
    const val SETTINGS_TRASH = "settings_trash"
    const val MARKDOWN_BLOCKED_IMAGE = "markdown_blocked_image"
}
