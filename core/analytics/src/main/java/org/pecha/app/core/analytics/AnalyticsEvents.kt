package org.pecha.app.core.analytics

// Ported from Flutter lib/core/analytics/analytics_events.dart (generated from it, names unchanged).
// Add a name here only when Flutter has it, so both apps report into the same events.

/** PostHog event names using [object]_[verb] convention. */
object AnalyticsEvents {
    // Auth
    const val AUTH_LOGIN_SUCCEEDED = "auth_login_succeeded"
    const val AUTH_LOGIN_FAILED = "auth_login_failed"
    const val AUTH_GUEST_STARTED = "auth_guest_started"
    const val AUTH_LOGOUT = "auth_logout"
    const val ACCOUNT_DELETED = "account_deleted"

    // Onboarding
    const val ONBOARDING_COMPLETED = "onboarding_completed"

    // Plans
    const val PLAN_ENROLLED = "plan_enrolled"
    const val PLAN_VIEWED = "plan_viewed"
    const val PLAN_DAY_COMPLETED = "plan_day_completed"
    const val PLAN_PREVIEWED = "plan_previewed"
    const val PLAN_ADDED_TO_PRACTICES = "plan_added_to_practices"
    const val PLAN_UNENROLLED = "plan_unenrolled"

    // Series
    const val SERIES_VIEWED = "series_viewed"
    const val SERIES_BOOKMARKED = "series_bookmarked"
    const val SERIES_ADDED_TO_PRACTICES = "series_added_to_practices"
    const val SERIES_SEARCHED = "series_searched"

    // Search, every search box (`surface` says which)
    const val SEARCH_PERFORMED = "search_performed"
    const val SEARCH_RESULT_OPENED = "search_result_opened"

    // Group events
    const val GROUP_EVENT_VIEWED = "group_event_viewed"
    const val GROUP_EVENT_ATTENDED = "group_event_attended"
    const val GROUP_EVENT_LEFT = "group_event_left"
    const val GROUP_EVENT_PARTICIPATION_CHANGED = "group_event_participation_changed"
    const val GROUP_EVENT_LIVE_ENTERED = "group_event_live_entered"
    const val GROUP_EVENT_LINK_OPENED = "group_event_link_opened"
    const val GROUP_EVENT_LIVE_OPENED = "group_event_live_opened"
    const val GROUP_EVENT_LIVE_ENDED = "group_event_live_ended"
    const val GROUP_EVENT_REPLAY_OPENED = "group_event_replay_opened"
    const val GROUP_ACCUMULATOR_VIEWED = "group_accumulator_viewed"

    // Connect and groups (§5.11)
    const val CONNECT_TAB_VIEWED = "connect_tab_viewed"
    const val GROUP_VIEWED = "group_viewed"
    const val GROUP_FOLLOWED = "group_followed"
    const val GROUP_UNFOLLOWED = "group_unfollowed"
    const val GROUP_JOIN_REQUESTED = "group_join_requested"
    const val GROUP_ACCUMULATOR_JOINED = "group_accumulator_joined"
    const val RECITATION_COLLECTION_OPENED = "recitation_collection_opened"
    const val RECITATION_COLLECTION_ITEM_COMPLETED = "recitation_collection_item_completed"
    const val RECITATION_COLLECTION_COMPLETED = "recitation_collection_completed"
    const val GROUP_TAB_VIEWED = "group_tab_viewed"
    const val POST_VIEWED = "post_viewed"
    const val POST_OPENED = "post_opened"
    const val POST_LINK_OPENED = "post_link_opened"
    const val GROUP_POST_CREATED = "group_post_created"
    const val POST_LIKED = "post_liked"
    const val POST_UNLIKED = "post_unliked"
    const val POST_COMMENT_CREATED = "post_comment_created"
    const val POST_COMMENT_DELETED = "post_comment_deleted"

    // Audio and video
    const val AUDIO_PLAYED = "audio_played"
    const val AUDIO_SETTING_CHANGED = "audio_setting_changed"
    const val VIDEO_OPENED = "video_opened"

    // Reader settings and live recitation
    const val READER_SETTING_CHANGED = "reader_setting_changed"
    const val RECITATION_LIVE_FOLLOWED = "recitation_live_followed"

    // Bookmarks and personal collections
    const val BOOKMARK_ADDED = "bookmark_added"
    const val BOOKMARK_REMOVED = "bookmark_removed"
    const val BOOKMARKS_OPENED = "bookmarks_opened"
    const val COLLECTION_CREATED = "collection_created"
    const val COLLECTION_UPDATED = "collection_updated"
    const val COLLECTION_DELETED = "collection_deleted"

    // Mala settings
    const val MALA_SETTING_CHANGED = "mala_setting_changed"
    const val MALA_COUNT_RESET = "mala_count_reset"

    // Chat list and prayer list
    const val CHATS_LIST_OPENED = "chats_list_opened"
    const val PRAYER_REQUESTS_OPENED = "prayer_requests_opened"

    // Event creation (admins)
    const val GROUP_EVENT_PUBLISHED = "group_event_published"
    const val GROUP_EVENT_DRAFT_SAVED = "group_event_draft_saved"
    const val GROUP_EVENT_DELETED = "group_event_deleted"

    // Calendar
    const val CALENDAR_VIEWED = "calendar_viewed"
    const val CALENDAR_TYPE_CHANGED = "calendar_type_changed"
    const val PERSONAL_EVENT_CREATED = "personal_event_created"
    const val PERSONAL_EVENT_UPDATED = "personal_event_updated"
    const val PERSONAL_EVENT_DELETED = "personal_event_deleted"

    // Entry points (plan §5.1)
    const val DEEP_LINK_OPENED = "deep_link_opened"
    const val INSTALL_ATTRIBUTED = "install_attributed"
    const val PUSH_NOTIFICATION_OPENED = "push_notification_opened"
    const val LOCAL_NOTIFICATION_OPENED = "local_notification_opened"
    const val NOTIFICATION_PERMISSION_PROMPTED = "notification_permission_prompted"
    const val NOTIFICATION_PERMISSION_GRANTED = "notification_permission_granted"
    const val NOTIFICATION_PERMISSION_DENIED = "notification_permission_denied"

    // Onboarding (§5.2)
    const val ONBOARDING_STARTED = "onboarding_started"
    const val ONBOARDING_STEP_VIEWED = "onboarding_step_viewed"
    const val ONBOARDING_LANGUAGE_SELECTED = "onboarding_language_selected"
    const val ONBOARDING_LIVE_EVENT_SELECTED = "onboarding_live_event_selected"

    // Auth and guest conversion (§5.3)
    const val AUTH_LOGIN_STARTED = "auth_login_started"
    const val LOGIN_PROMPT_SHOWN = "login_prompt_shown"
    const val LOGIN_PROMPT_DISMISSED = "login_prompt_dismissed"

    // Home (§5.4)
    const val HOME_VIEWED = "home_viewed"
    const val TAB_VIEWED = "tab_viewed"
    const val HOME_CARD_TAPPED = "home_card_tapped"
    const val VERSE_LIKED = "verse_liked"
    const val VERSE_UNLIKED = "verse_unliked"
    const val VERSE_COMMENT_POSTED = "verse_comment_posted"
    const val SERIES_ENROLLED = "series_enrolled"

    // Me page
    const val ME_ITEM_TAPPED = "me_item_tapped"

    // Sharing, cross-cutting (§5.15): one event, `surface` says what was shared
    const val CONTENT_SHARED = "content_shared"

    // Practice tab and routine (§5.5)
    const val ROUTINE_ITEM_OPENED = "routine_item_opened"

    // Plans, day level (§5.6)
    const val PLAN_DAY_VIEWED = "plan_day_viewed"
    const val PLAN_TASK_COMPLETED = "plan_task_completed"
    const val PLAN_TASK_UNCOMPLETED = "plan_task_uncompleted"
    const val PLAN_SUBTASK_COMPLETED = "plan_subtask_completed"
    const val PLAN_COMPLETED = "plan_completed"

    // Reader (§5.7)
    const val READER_OPENED = "reader_opened"
    const val READER_PAGE_LOADED = "reader_page_loaded"
    const val READER_SESSION_ENDED = "reader_session_ended"
    const val READER_ACTION_TAPPED = "reader_action_tapped"

    // Mala sessions (§5.9)
    const val MALA_SESSION_STARTED = "mala_session_started"
    const val MALA_SESSION_ENDED = "mala_session_ended"
    const val MALA_MODE_CHANGED = "mala_mode_changed"
    const val MALA_OFFLINE_ROUNDS_ADDED = "mala_offline_rounds_added"
    const val MALA_SYNC_FAILED = "mala_sync_failed"

    // Timer (§5.10)
    const val TIMER_STARTED = "timer_started"
    const val TIMER_COMPLETED = "timer_completed"
    const val TIMER_DISCARDED = "timer_discarded"
    const val TIMER_CREATED = "timer_created"
    const val TIMER_UPDATED = "timer_updated"
    const val TIMER_DELETED = "timer_deleted"

    // Settings (§5.13)
    const val CONTENT_LANGUAGE_CHANGED = "content_language_changed"
    const val UI_LANGUAGE_CHANGED = "ui_language_changed"
    const val NOTIFICATION_SETTING_CHANGED = "notification_setting_changed"
    const val TRADITIONS_CHANGED = "traditions_changed"

    // Person profile
    /**
     * PostHog's own event for updating person properties without an action
     * behind it. Clarity skips it, as it skips every `$` name.
     */
    const val PERSON_PROPERTIES_SET = "\$set"

    // Practice / Routine
    const val ROUTINE_SAVED = "routine_saved"

    // Mala
    const val MALA_SCREEN_OPENED = "mala_screen_opened"
    const val MALA_ROUND_COMPLETED = "mala_round_completed"
    const val MALA_MANTRA_SWITCHED = "mala_mantra_switched"

    // Group chat
    const val GROUP_CHAT_OPENED = "group_chat_opened"
    const val DIRECT_CHAT_OPENED = "direct_chat_opened"
    const val DIRECT_MESSAGE_SENT = "direct_message_sent"
    const val GROUP_MESSAGE_SENT = "group_message_sent"
    const val GROUP_MESSAGE_DELETED = "group_message_deleted"
    const val GROUP_MESSAGE_REACTED = "group_message_reacted"
    const val GROUP_MESSAGE_REPLIED = "group_message_replied"
    const val GROUP_MESSAGE_REPORTED = "group_message_reported"

    // Prayer requests
    const val PRAYER_REQUEST_CREATED = "prayer_request_created"
    const val PRAYER_REQUEST_PRAYED = "prayer_request_prayed"
    const val PRAYER_REQUEST_COMPLETED = "prayer_request_completed"
    const val PRAYER_SUPPORTERS_VIEWED = "prayer_supporters_viewed"
    const val PRAYER_RANDOM_OPENED = "prayer_random_opened"

    // Help & contact, which is also where feedback is sent from
    const val HELP_CONTACT_OPENED = "help_contact_opened"
    const val HELP_MESSAGE_SENT = "help_message_sent"
}

/** Shared analytics property keys. */
object AnalyticsProperties {
    /** PostHog's own property. Set only to override the screen it fills in. */
    const val SCREEN_NAME = "\$screen_name"

    // Auth
    const val METHOD = "method"
    const val REASON = "reason"
    const val REASON_CODE = "reason_code"
    const val REASON_DETAIL = "reason_detail"
    const val IS_GUEST = "is_guest"

    // Plans
    const val PLAN_ID = "plan_id"
    const val PLAN_NAME = "plan_name"
    const val DAY_NUMBER = "day_number"
    const val TOTAL_DAYS = "total_days"
    const val COMPLETED_DAYS = "completed_days"

    // Routine
    const val BLOCK_COUNT = "block_count"
    const val ITEM_COUNT = "item_count"

    // Group chat
    /** The sangha; PostHog attaches `$groups` per event from it. */
    const val GROUP_ID = "group_id"
    const val ROOM_ID = "room_id"
    const val MESSAGE_ID = "message_id"
    const val PARENT_MESSAGE_ID = "parent_message_id"
    const val IS_REPLY = "is_reply"
    const val EMOJI = "emoji"
    const val ACTION = "action"
    const val SOURCE = "source"

    // Prayer requests
    const val PRAYER_COUNT = "prayer_count"

    // Help & contact
    const val TOPIC = "topic"
    const val IMAGE_COUNT = "image_count"

    // Series
    const val SERIES_ID = "series_id"
    const val SERIES_TITLE = "series_title"
    const val PLAN_COUNT = "plan_count"
    const val BOOKMARKED = "bookmarked"

    // Group events
    const val EVENT_ID = "event_id"
    const val EVENT_TITLE = "event_title"
    const val EVENT_FORMAT = "event_format"
    const val IS_RECURRING = "is_recurring"
    const val PARTICIPATION = "participation"
    const val TARGET = "target"
    const val LINK_TYPE = "link_type"
    const val SESSION = "session"
    const val VIDEO_ID = "video_id"
    const val MEDIA = "media"
    const val RECOVERED = "recovered"
    const val LAST_PLAYED_AT = "last_played_at"

    // Search
    const val QUERY_LENGTH = "query_length"
    const val RESULT_COUNT = "result_count"

    // Entry points
    const val ROUTE_KIND = "route_kind"
    const val TARGET_ID = "target_id"
    const val SESSION_TYPE = "session_type"
    const val SOURCE_ID = "source_id"
    const val APP_STATE = "app_state"
    const val TYPE = "type"
    const val MINUTES_AFTER_SCHEDULED = "minutes_after_scheduled"
    const val OS = "os"

    // Onboarding
    const val STEP = "step"
    const val STEP_INDEX = "step_index"
    const val UI_LANGUAGE = "ui_language"
    const val DURATION_MS = "duration_ms"
    const val TRADITIONS_COUNT = "traditions_count"
    const val IS_FIRST_REPORT = "is_first_report"

    // Auth
    const val IS_NEW_USER = "is_new_user"
    const val FEATURE = "feature"
    const val LOGIN_ATTEMPTED = "login_attempted"

    // Home / sharing
    const val HAS_ROUTINE = "has_routine"
    const val STREAK_CURRENT = "streak_current"
    const val SURFACE = "surface"
    const val FORMAT = "format"
    const val TAB = "tab"
    const val SECTION = "section"
    const val VERSE_ID = "verse_id"

    // Me page
    const val ITEM = "item"

    // Routine
    const val ITEM_TYPE = "item_type"
    const val ITEM_ID = "item_id"
    const val BLOCK_INDEX = "block_index"
    const val MINUTES_FROM_BLOCK_TIME = "minutes_from_block_time"
    const val SESSION_TYPES = "session_types"
    const val REMINDER_ENABLED = "reminder_enabled"
    const val EARLIEST_BLOCK_HOUR = "earliest_block_hour"

    // Plans, day level
    const val IS_ENROLLED = "is_enrolled"
    const val IS_TODAY = "is_today"
    const val IS_MISSED = "is_missed"
    const val TASK_ID = "task_id"
    const val TASK_TYPE = "task_type"
    const val IS_ON_TIME = "is_on_time"
    const val DAYS_ELAPSED = "days_elapsed"
    const val DAYS_COMPLETED = "days_completed"
    const val DAYS_SINCE_ENROLLED = "days_since_enrolled"

    // Reader
    const val TEXT_ID = "text_id"
    const val TEXT_TITLE = "text_title"
    const val LANGUAGE = "language"
    const val VERSION_ID = "version_id"
    const val SCRIPT = "script"
    const val LAYOUT = "layout"
    const val ENTRY_SEGMENT = "entry_segment"
    const val PAGE_NUMBER = "page_number"
    const val SEGMENT_COUNT = "segment_count"
    const val LOAD_MS = "load_ms"
    const val DURATION_SECONDS = "duration_s"
    const val PAGES_LOADED = "pages_loaded"
    const val MAX_SEGMENT_NUMBER = "max_segment_number"
    const val SEGMENTS_TOTAL = "segments_total"
    const val PCT_REACHED = "pct_reached"

    // Mala
    const val PRESET_ID = "preset_id"
    const val GROUP_ACCUMULATOR_ID = "group_accumulator_id"
    const val MANTRA_ID = "mantra_id"
    const val MANTRA_NAME = "mantra_name"
    const val MODE = "mode"
    const val STARTING_TOTAL = "starting_total"
    const val ROUNDS = "rounds"
    const val SECONDS_SINCE_LAST_ROUND = "seconds_since_last_round"
    const val BEADS_COUNTED = "beads_counted"
    const val ROUNDS_COMPLETED = "rounds_completed"
    const val INPUT = "input"
    const val FROM = "from"
    const val TO = "to"
    const val FROM_PRESET_ID = "from_preset_id"
    const val TO_PRESET_ID = "to_preset_id"
    const val VIA = "via"
    const val PENDING_DELTA = "pending_delta"

    // Timer
    const val WAS_BACKGROUNDED = "was_backgrounded"
    const val PAUSE_COUNT = "pause_count"
    const val ELAPSED_SECONDS = "elapsed_s"
    const val TIMER_KIND = "timer_kind"
    const val AMBIENT_SOUND_ID = "ambient_sound_id"
    const val HAS_AMBIENT_SOUND = "has_ambient_sound"
    const val STATUS = "status"
    const val UTM_SOURCE = "utm_source"
    const val UTM_MEDIUM = "utm_medium"
    const val UTM_CAMPAIGN = "utm_campaign"
    const val ACQUISITION_CHANNEL = "acquisition_channel"
    const val ACQUISITION_CAMPAIGN = "acquisition_campaign"
    const val ACQUISITION_AD_GROUP = "acquisition_ad_group"
    const val ACQUISITION_AD_CREATIVE = "acquisition_ad_creative"
    const val PCT_COMPLETE = "pct_complete"

    // Settings
    const val SETTING = "setting"
    const val ENABLED = "enabled"

    // Connect and groups
    const val SUB_TAB = "sub_tab"
    const val GROUP_TYPE = "group_type"
    const val FOLLOWED_GROUP_COUNT = "followed_group_count"
    const val IS_LIVE = "is_live"
    const val COLLECTION_ID = "collection_id"
    const val COMPLETED_COUNT = "completed_count"
    const val ACCUMULATOR_ID = "accumulator_id"
    const val POST_ID = "post_id"
    const val POSITION = "position"
    const val HAS_MEDIA = "has_media"

    /** PostHog's per-event group map, e.g. `{sangha: <group id>}`. */
    const val GROUPS = "\$groups"

    /**
     * Person properties carried on an event: `$set` overwrites, `$set_once`
     * keeps the first value.
     */
    const val PERSON_SET = "\$set"
    const val PERSON_SET_ONCE = "\$set_once"

    // Push
    const val NOTIFICATION_ID = "notification_id"
    const val CAMPAIGN = "campaign"

    // Audio, video and settings
    const val VALUE = "value"
    const val LISTENED_S = "listened_s"
    const val SPEED = "speed"
    const val REPEAT = "repeat"
    const val COMPLETED = "completed"
    const val FOLLOWING_S = "following_s"
    const val PAUSED_COUNT = "paused_count"
    const val RESUMED_COUNT = "resumed_count"

    // Collections, events, calendar
    const val ITEMS_ADDED = "items_added"
    const val ITEMS_REMOVED = "items_removed"
    const val REORDERED = "reordered"
    const val RENAMED = "renamed"
    const val IMAGE_CHANGED = "image_changed"
    const val HAS_IMAGE = "has_image"
    const val HAS_UNREAD = "has_unread"
    const val SCOPE = "scope"
    const val IS_EDIT = "is_edit"
    const val HAS_PLAN = "has_plan"
    const val HAS_SERIES = "has_series"
    const val HAS_COLLECTION = "has_collection"
    const val HAS_ACCUMULATION = "has_accumulation"
    const val CALENDAR_TYPE = "calendar_type"
    const val REPEATS = "repeats"

    // Person properties
    const val SIGNUP_METHOD = "signup_method"
    const val CONTENT_LANGUAGE = "content_language"
    const val FIRST_APP_VERSION = "first_app_version"
    const val ONBOARDING_COMPLETED_AT = "onboarding_completed_at"
    const val SIGNED_UP_AT = "signed_up_at"
    const val BACKEND_USER_ID = "backend_user_id"

    /**
     * The traditions the account follows, by name (`theravada`, `mahayana`,
     * `vajrayana`). Sent inside `$set` only, never as an event property: see
     * `TraditionAnalytics`.
     */
    const val TRADITIONS = "traditions"
}

/** PostHog group types; a sangha is a WeBuddhist group. */
object AnalyticsGroupTypes {
    const val SANGHA = "sangha"
}
