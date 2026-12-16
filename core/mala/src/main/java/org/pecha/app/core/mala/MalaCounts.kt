package org.pecha.app.core.mala

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/*
 * The user's mala counts on the phone, per account. Ported from Flutter
 * `MalaLocalDataSource` (WeBuddhist-app d3a07e671), which keeps them as JSON
 * in the `mala_counts` and `mala_group_counts` Hive boxes under
 * `userId:presetId`. A tap is written here first and sent later, so these
 * rows hold counts the server may not have yet: a future version must
 * migrate them, never drop them.
 */

/**
 * One preset's count. [total] only grows (a reset clears the row);
 * [syncedTotal] is what the server confirmed, so the row is dirty while
 * [total] is ahead of it.
 */
@Entity(tableName = "mala_counts", primaryKeys = ["user_id", "preset_id"])
data class MalaCountRow(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "preset_id") val presetId: String,
    val total: Int = 0,
    @ColumnInfo(name = "synced_total") val syncedTotal: Int = 0,
    /** The server's lifetime count, resets included, raised on each sync. */
    @ColumnInfo(name = "total_counted") val totalCounted: Int = 0,
    /** The user's accumulator on the server; null until the first sync creates it, and after a reset. */
    @ColumnInfo(name = "accumulator_id") val accumulatorId: String? = null,
    /** So the strand can be drawn offline before the server answers. */
    @ColumnInfo(name = "bead_image_url") val beadImageUrl: String? = null,
) {
    val isDirty: Boolean get() = total > syncedTotal

    /**
     * Merges the server's [detail] in, as Flutter's counter does when the
     * screen opens. With an accumulator on the server the larger count wins
     * and the server's is what it has; without one (never synced, or reset
     * elsewhere) its stale count is ignored, so a reset tally does not come
     * back, and everything here is unsent.
     */
    fun withDetail(detail: MalaCount): MalaCountRow {
        val serverId = detail.accumulatorId
        return copy(
            total = if (serverId != null) maxOf(total, detail.total) else total,
            syncedTotal = if (serverId != null) detail.total else 0,
            totalCounted = maxOf(totalCounted, detail.totalCounted),
            accumulatorId = serverId ?: accumulatorId,
            beadImageUrl = detail.beadImageUrl ?: beadImageUrl,
        )
    }
}

/** The user's count in one space accumulation. */
@Entity(tableName = "mala_group_counts", primaryKeys = ["user_id", "group_accumulator_id"])
data class GroupMalaCountRow(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "group_accumulator_id") val groupAccumulatorId: String,
    val total: Int = 0,
    @ColumnInfo(name = "synced_total") val syncedTotal: Int = 0,
) {
    val isDirty: Boolean get() = total > syncedTotal
}

@Dao
interface MalaCountDao {
    @Query("SELECT * FROM mala_counts WHERE user_id = :userId AND preset_id = :presetId")
    suspend fun count(userId: String, presetId: String): MalaCountRow?

    @Query("SELECT * FROM mala_counts WHERE user_id = :userId AND preset_id = :presetId")
    fun observe(userId: String, presetId: String): Flow<MalaCountRow?>

    @Upsert
    suspend fun upsert(row: MalaCountRow)

    @Query("SELECT preset_id FROM mala_counts WHERE user_id = :userId AND total > synced_total")
    suspend fun dirtyPresetIds(userId: String): List<String>

    /** Fully sent rows, for shared phones; unsent ones stay. */
    @Query("DELETE FROM mala_counts WHERE user_id = :userId AND total <= synced_total")
    suspend fun deleteSynced(userId: String)
}

@Dao
interface GroupMalaCountDao {
    @Query("SELECT * FROM mala_group_counts WHERE user_id = :userId AND group_accumulator_id = :groupAccumulatorId")
    suspend fun count(userId: String, groupAccumulatorId: String): GroupMalaCountRow?

    @Query("SELECT * FROM mala_group_counts WHERE user_id = :userId AND group_accumulator_id = :groupAccumulatorId")
    fun observe(userId: String, groupAccumulatorId: String): Flow<GroupMalaCountRow?>

    @Upsert
    suspend fun upsert(row: GroupMalaCountRow)

    @Query("SELECT group_accumulator_id FROM mala_group_counts WHERE user_id = :userId AND total > synced_total")
    suspend fun dirtyIds(userId: String): List<String>
}

/** Mala counts not yet sent. Version 1; never destructively migrated. */
@Database(entities = [MalaCountRow::class, GroupMalaCountRow::class], version = 1, exportSchema = false)
abstract class MalaDatabase : RoomDatabase() {
    abstract fun counts(): MalaCountDao

    abstract fun groupCounts(): GroupMalaCountDao
}

/**
 * Reads and edits of the counts. Every edit reads, changes and writes the row
 * under one lock, so a tap landing while a sync writes its answer is never
 * lost: each edit sees the other's result.
 */
class MalaCountStore(private val counts: MalaCountDao, private val groups: GroupMalaCountDao) {
    private val edits = Mutex()

    suspend fun read(userId: String, presetId: String): MalaCountRow = counts.count(userId, presetId) ?: MalaCountRow(userId, presetId)

    fun observe(userId: String, presetId: String): Flow<MalaCountRow> =
        counts.observe(userId, presetId).map { it ?: MalaCountRow(userId, presetId) }

    /** Changes the row, a new one if there is none, and returns what was written. */
    suspend fun edit(userId: String, presetId: String, change: (MalaCountRow) -> MalaCountRow): MalaCountRow = edits.withLock {
        change(read(userId, presetId)).also { counts.upsert(it) }
    }

    /** Adds [beads] to the total (one tap, or rounds counted offline). Nothing for 0 or less. */
    suspend fun add(userId: String, presetId: String, beads: Int = 1): MalaCountRow =
        if (beads <= 0) read(userId, presetId) else edit(userId, presetId) { it.copy(total = it.total + beads) }

    /** After a reset: back to zero with no accumulator; the lifetime count and bead picture stay. */
    suspend fun clearSession(userId: String, presetId: String) {
        edit(userId, presetId) { MalaCountRow(userId, presetId, totalCounted = it.totalCounted, beadImageUrl = it.beadImageUrl) }
    }

    suspend fun dirtyPresetIds(userId: String): List<String> = counts.dirtyPresetIds(userId)

    suspend fun pruneSynced(userId: String) = edits.withLock { counts.deleteSynced(userId) }

    // Space accumulations

    suspend fun readGroup(userId: String, groupAccumulatorId: String): GroupMalaCountRow =
        groups.count(userId, groupAccumulatorId) ?: GroupMalaCountRow(userId, groupAccumulatorId)

    fun observeGroup(userId: String, groupAccumulatorId: String): Flow<GroupMalaCountRow> =
        groups.observe(userId, groupAccumulatorId).map { it ?: GroupMalaCountRow(userId, groupAccumulatorId) }

    suspend fun editGroup(userId: String, groupAccumulatorId: String, change: (GroupMalaCountRow) -> GroupMalaCountRow): GroupMalaCountRow =
        edits.withLock { change(readGroup(userId, groupAccumulatorId)).also { groups.upsert(it) } }

    suspend fun addGroup(userId: String, groupAccumulatorId: String, beads: Int = 1): GroupMalaCountRow =
        if (beads <= 0) readGroup(userId, groupAccumulatorId) else editGroup(userId, groupAccumulatorId) { it.copy(total = it.total + beads) }

    /** After a reset: back to zero. The user stays joined; the next tap counts again. */
    suspend fun clearGroupSession(userId: String, groupAccumulatorId: String) {
        editGroup(userId, groupAccumulatorId) { GroupMalaCountRow(userId, groupAccumulatorId) }
    }

    suspend fun dirtyGroupIds(userId: String): List<String> = groups.dirtyIds(userId)
}
