package org.pecha.app.core.cache

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** The screen cache table in memory. Like Room, [observeJson] emits again after any write to the table. */
class FakeScreenCacheDao : ScreenCacheDao {
    val rows = MutableStateFlow<Map<String, ScreenCacheRow>>(emptyMap())

    /** Set to make every write fail, as a full disk would. */
    var failWrites: Exception? = null

    /** The stored JSON by key, for assertions. */
    val entries: Map<String, String> get() = rows.value.mapValues { it.value.json }

    /** Puts a row in place directly, as an earlier launch would have left it. */
    fun put(key: String, json: String, usedAt: Long = 0) =
        rows.update { it + (key to ScreenCacheRow(key, ScreenCacheStore.groupOf(key), json, usedAt)) }

    /** Runs after every read has taken its value, to let a test slip another write in before the reader goes on. */
    var afterRead: (suspend (key: String) -> Unit)? = null

    override suspend fun json(key: String): String? {
        val json = rows.value[key]?.json
        afterRead?.invoke(key)
        return json
    }

    override fun observeJson(key: String): Flow<String?> = rows.map { it[key]?.json }

    override suspend fun upsert(row: ScreenCacheRow) {
        failWrites?.let { throw it }
        rows.update { it + (row.key to row) }
    }

    override suspend fun touch(key: String, usedAt: Long) =
        rows.update { all -> all[key]?.let { all + (key to it.copy(usedAt = usedAt)) } ?: all }

    override suspend fun delete(keys: List<String>) = rows.update { it - keys.toSet() }

    override suspend fun newestUsedAt(): Long? = rows.value.values.maxOfOrNull { it.usedAt }

    override suspend fun keysNewestFirst(group: String): List<String> =
        rows.value.values.filter { it.group == group }.sortedByDescending { it.usedAt }.map { it.key }
}
