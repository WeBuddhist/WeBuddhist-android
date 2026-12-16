package org.pecha.app.core.cache

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** One screen's last good response, as JSON. [group] is [ScreenCacheStore.groupOf] the key, for the size limit. */
@Entity(tableName = "screen_cache", indices = [Index("cache_group")])
data class ScreenCacheRow(
    @PrimaryKey @ColumnInfo(name = "cache_key") val key: String,
    @ColumnInfo(name = "cache_group") val group: String?,
    val json: String,
    /** When the row was last written or read; the least recent go first. */
    @ColumnInfo(name = "used_at") val usedAt: Long,
)

/** The screen cache table. An interface, so tests use a hand-written fake instead of a database. */
@Dao
interface ScreenCacheDao {
    @Query("SELECT json FROM screen_cache WHERE cache_key = :key")
    suspend fun json(key: String): String?

    /** The row's JSON now and after every write to the table (Room re-runs the query; callers drop repeats). */
    @Query("SELECT json FROM screen_cache WHERE cache_key = :key")
    fun observeJson(key: String): Flow<String?>

    @Upsert
    suspend fun upsert(row: ScreenCacheRow)

    @Query("UPDATE screen_cache SET used_at = :usedAt WHERE cache_key = :key")
    suspend fun touch(key: String, usedAt: Long)

    @Query("DELETE FROM screen_cache WHERE cache_key IN (:keys)")
    suspend fun delete(keys: List<String>)

    @Query("SELECT MAX(used_at) FROM screen_cache")
    suspend fun newestUsedAt(): Long?

    @Query("SELECT cache_key FROM screen_cache WHERE cache_group = :group ORDER BY used_at DESC")
    suspend fun keysNewestFirst(group: String): List<String>
}

/**
 * Only a cache: a schema change drops it (destructive migration) instead of
 * migrating, like Flutter's `v1:` key prefix.
 */
@Database(entities = [ScreenCacheRow::class], version = 1, exportSchema = false)
abstract class ScreenCacheDatabase : RoomDatabase() {
    abstract fun screenCache(): ScreenCacheDao
}
