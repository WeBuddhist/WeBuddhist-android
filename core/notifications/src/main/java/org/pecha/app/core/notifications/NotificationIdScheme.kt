package org.pecha.app.core.notifications

/**
 * Every notification id range the app owns. Ported from Flutter
 * `lib/features/notifications/data/notification_id_scheme.dart`.
 *
 * The values must not change: updated installs hold reminders and shown
 * notifications under these ids, and the reconcile pass uses [isOurs] so it
 * never cancels an id it does not own.
 */
object NotificationIdScheme {
    /** The settings screen's test notification. */
    const val DIAGNOSTIC_TEST_ID = 9999

    // Legacy plan/series ranges. Plan and series reminders now come by push;
    // these stay only so [isOurs] lets the reconcile cancel what older
    // versions scheduled. Nothing issues new ids here.
    const val SPECIAL_PLAN_ONE_SHOT_BASE = 800
    const val SPECIAL_PLAN_ONE_SHOT_MAX = 899
    const val PLAN_ONE_SHOT_BASE = 9_000_000
    const val PLAN_ONE_SHOT_MAX = 9_009_999
    const val PLAN_SERIES_BASE = 10_000_000
    const val PLAN_SERIES_MAX = 15_004_999

    /** A routine block's own id ([blockNotificationId]); its recitation reminder uses it as is. */
    const val ROUTINE_BLOCK_MIN = 1000
    const val ROUTINE_BLOCK_MAX = 999_999

    // Parallel daily-repeat ranges, so one block holding several item kinds
    // never puts two reminders on one id.
    const val ACCUMULATOR_BLOCK_BASE = 20_000_000
    const val ACCUMULATOR_BLOCK_MAX = 20_999_999
    const val TIMER_START_BASE = 21_000_000
    const val TIMER_START_MAX = 21_999_999
    const val GROUP_COLLECTION_BASE = 23_000_000
    const val GROUP_COLLECTION_MAX = 23_999_999
    const val MY_COLLECTION_BASE = 24_000_000
    const val MY_COLLECTION_MAX = 24_999_999
    const val GROUP_ACCUMULATOR_BASE = 25_000_000
    const val GROUP_ACCUMULATOR_MAX = 25_999_999

    // A running meditation timer. Fixed ids, deliberately NOT in [isOurs]: a
    // routine sync mid-session must not cancel the user's running timer. The
    // timer owns and cancels these itself.
    const val TIMER_SESSION_ONGOING_ID = 22_000_001
    const val TIMER_SESSION_COMPLETE_ID = 22_000_002
    const val TIMER_SESSION_START_ID = 22_000_003

    private const val FNV_OFFSET = 0x811c9dc5L
    private const val FNV_PRIME = 0x01000193L

    /**
     * A routine block's stable id from its UUID: 32-bit FNV-1a over the UTF-16
     * code units, mapped to [ROUTINE_BLOCK_MIN]..[ROUTINE_BLOCK_MAX]. Same
     * result as Flutter's `RoutineBlock._generateStableNotificationId`. A block
     * that stored its own id in Flutter keeps that one instead.
     */
    fun blockNotificationId(blockUuid: String): Int {
        var hash = FNV_OFFSET
        for (ch in blockUuid) {
            hash = hash xor ch.code.toLong()
            hash = (hash * FNV_PRIME) and 0xFFFFFFFFL
        }
        return (hash % 998_999).toInt() + ROUTINE_BLOCK_MIN
    }

    fun accumulatorBlockId(blockNotificationId: Int) = ACCUMULATOR_BLOCK_BASE + (blockNotificationId - ROUTINE_BLOCK_MIN)
    fun timerStartId(blockNotificationId: Int) = TIMER_START_BASE + (blockNotificationId - ROUTINE_BLOCK_MIN)
    fun groupCollectionId(blockNotificationId: Int) = GROUP_COLLECTION_BASE + (blockNotificationId - ROUTINE_BLOCK_MIN)
    fun myCollectionId(blockNotificationId: Int) = MY_COLLECTION_BASE + (blockNotificationId - ROUTINE_BLOCK_MIN)
    fun groupAccumulatorId(blockNotificationId: Int) = GROUP_ACCUMULATOR_BASE + (blockNotificationId - ROUTINE_BLOCK_MIN)

    private val dailyRepeatRanges = listOf(
        ROUTINE_BLOCK_MIN..ROUTINE_BLOCK_MAX,
        ACCUMULATOR_BLOCK_BASE..ACCUMULATOR_BLOCK_MAX,
        TIMER_START_BASE..TIMER_START_MAX,
        GROUP_COLLECTION_BASE..GROUP_COLLECTION_MAX,
        MY_COLLECTION_BASE..MY_COLLECTION_MAX,
        GROUP_ACCUMULATOR_BASE..GROUP_ACCUMULATOR_MAX,
    )

    private val legacyRanges = listOf(
        SPECIAL_PLAN_ONE_SHOT_BASE..SPECIAL_PLAN_ONE_SHOT_MAX,
        PLAN_ONE_SHOT_BASE..PLAN_ONE_SHOT_MAX,
        PLAN_SERIES_BASE..PLAN_SERIES_MAX,
    )

    /** A routine daily repeat: the only kind the sync engine schedules locally. */
    fun isRoutineDailyRepeat(id: Int) = dailyRepeatRanges.any { id in it }

    /** Issued by a scheme here, so the reconcile may cancel it. */
    fun isOurs(id: Int) = id == DIAGNOSTIC_TEST_ID || isRoutineDailyRepeat(id) || legacyRanges.any { id in it }
}
