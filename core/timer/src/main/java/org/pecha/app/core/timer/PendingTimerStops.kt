package org.pecha.app.core.timer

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
 * Finished timer sessions the server has not recorded yet, per account.
 * Ported from Flutter `PendingTimerStop` in `timers_local_datasource.dart`
 * (WeBuddhist-app d3a07e671), which keeps the list as JSON under
 * `pending_timer_stops:<user>` in the `timers_local_data` box.
 */

@Entity(tableName = "pending_timer_stops", indices = [Index("user_id")])
data class PendingTimerStopRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "timer_id") val timerId: String,
    @ColumnInfo(name = "duration_ms") val durationMs: Int,
    @ColumnInfo(name = "created_at_ms") val createdAtMs: Long,
)

@Dao
interface PendingTimerStopDao {
    /** Oldest first. */
    @Query("SELECT * FROM pending_timer_stops WHERE user_id = :userId ORDER BY id")
    suspend fun forUser(userId: String): List<PendingTimerStopRow>

    @Insert
    suspend fun insert(row: PendingTimerStopRow): Long

    @Query("DELETE FROM pending_timer_stops WHERE id = :id")
    suspend fun delete(id: Long)
}

/** Holds sessions the server has not recorded: never destructively migrated. */
@Database(entities = [PendingTimerStopRow::class], version = 1, exportSchema = false)
abstract class TimersDatabase : RoomDatabase() {
    abstract fun pendingStops(): PendingTimerStopDao
}
