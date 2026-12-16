package org.pecha.app.core.plans

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase

/*
 * What the user did in a plan and the server has not confirmed yet, kept
 * per account so it can be sent again later. Ported from Flutter
 * `PendingPlanAction` in `plans_local_datasource.dart` (WeBuddhist-app
 * d3a07e671), which keeps the list as JSON in the `plans_local_data` box.
 */

/** [wire] is Flutter's enum name, so the Hive move-over (step 11) maps them as they are. */
enum class PendingPlanActionType(val wire: String) {
    SUBSCRIBE("subscribe"),
    UNSUBSCRIBE("unsubscribe"),
    COMPLETE_TASK("completeTask"),
    COMPLETE_SUB_TASK("completeSubTask"),
    DELETE_TASK("deleteTask"),
    ;

    companion object {
        /** Unknown reads as COMPLETE_TASK, as in Flutter. */
        fun of(wire: String?): PendingPlanActionType = entries.firstOrNull { it.wire == wire } ?: COMPLETE_TASK
    }
}

/** One unsent action. [targetId] is the plan, task or subtask id, by [type]. */
@Entity(tableName = "pending_plan_actions", indices = [Index("user_id")])
data class PendingPlanActionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "user_id") val userId: String,
    val type: String,
    @ColumnInfo(name = "target_id") val targetId: String,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
) {
    val actionType: PendingPlanActionType get() = PendingPlanActionType.of(type)
}

/** An interface, so tests use a hand-written fake instead of a database. */
@Dao
interface PendingPlanActionDao {
    /** Oldest first: the order the user did them in. */
    @Query("SELECT * FROM pending_plan_actions WHERE user_id = :userId ORDER BY id")
    suspend fun pending(userId: String): List<PendingPlanActionRow>

    @Insert
    suspend fun insert(row: PendingPlanActionRow): Long

    @Query("DELETE FROM pending_plan_actions WHERE id = :id")
    suspend fun delete(id: Long)
}

/**
 * The user's unsent plan actions: not a cache, so a schema change must
 * migrate, never drop.
 */
@Database(entities = [PendingPlanActionRow::class], version = 1, exportSchema = false)
abstract class PlansDatabase : RoomDatabase() {
    abstract fun pendingPlanActions(): PendingPlanActionDao
}
