package org.pecha.app.core.mala

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Remotes the test scripts: each call answers from its `on…` function and is
 * recorded in `calls` as `"name arg1 arg2"` before it answers. Throw from a
 * function to fail the call. The DAOs keep rows in memory.
 */

class FakeMalaRemote : MalaRemote {
    val calls = mutableListOf<String>()

    var onPresets: suspend (language: String?, search: String?) -> JsonObject = { _, _ -> JsonObject(mapOf("accumulators" to JsonArray(emptyList()), "total" to JsonPrimitive(0))) }
    var onGroups: (accumulatorId: String) -> JsonObject = { JsonObject(mapOf("groups" to JsonArray(emptyList()))) }
    var onDetail: (parentId: String) -> JsonObject? = { null }
    var onCreate: (parentId: String) -> MalaCount = { MalaCount(accumulatorId = "acc-$it", total = 0) }
    var onUpdate: suspend (accumulatorId: String, currentCount: Int) -> MalaCount = { id, count -> MalaCount(accumulatorId = id, total = count) }
    var onDelete: (accumulatorId: String) -> Unit = {}
    var onSubmitGroup: suspend (groupAccumulatorId: String, currentCount: Int) -> Unit = { _, _ -> }
    var onDeleteGroup: (groupAccumulatorId: String) -> Unit = {}

    override suspend fun presetsJson(language: String?, search: String?, includeRecitations: Boolean, allTraditions: Boolean): JsonObject {
        calls += "presets $language $search $includeRecitations $allTraditions"
        return onPresets(language, search)
    }

    override suspend fun accumulatorGroupsJson(accumulatorId: String, joinedOnly: Boolean, language: String?): JsonObject {
        calls += "groups $accumulatorId $joinedOnly $language"
        return onGroups(accumulatorId)
    }

    override suspend fun accumulatorDetail(parentId: String): JsonObject? {
        calls += "detail $parentId"
        return onDetail(parentId)
    }

    override suspend fun createUserAccumulator(parentId: String): MalaCount {
        calls += "create $parentId"
        return onCreate(parentId)
    }

    override suspend fun updateUserAccumulator(accumulatorId: String, currentCount: Int): MalaCount {
        calls += "update $accumulatorId $currentCount"
        return onUpdate(accumulatorId, currentCount)
    }

    override suspend fun deleteUserAccumulator(accumulatorId: String) {
        calls += "delete $accumulatorId"
        onDelete(accumulatorId)
    }

    override suspend fun submitGroupCount(groupAccumulatorId: String, currentCount: Int) {
        calls += "submitGroup $groupAccumulatorId $currentCount"
        onSubmitGroup(groupAccumulatorId, currentCount)
    }

    override suspend fun deleteGroupAccumulator(groupAccumulatorId: String) {
        calls += "deleteGroup $groupAccumulatorId"
        onDeleteGroup(groupAccumulatorId)
    }
}

class FakeMalaAppearanceRemote : MalaAppearanceRemote {
    val calls = mutableListOf<String>()

    var onSkins: (spaceId: String?) -> List<MalaSkin> = { emptyList() }

    override suspend fun deityImages(mantraId: String): List<MalaImageOption> {
        calls += "deityImages $mantraId"
        return emptyList()
    }

    override suspend fun skins(spaceId: String?): List<MalaSkin> {
        calls += "skins $spaceId"
        return onSkins(spaceId)
    }

    override suspend fun appearance(mantraId: String): MantraAppearance {
        calls += "appearance $mantraId"
        return MantraAppearance(mantraId)
    }

    override suspend fun updateAppearance(mantraId: String, deityImage: AppearancePick?, malaSkin: AppearancePick?): MantraAppearance {
        calls += "updateAppearance $mantraId ${deityImage?.id} ${malaSkin?.id}"
        return MantraAppearance(mantraId, deityImageId = deityImage?.id, malaSkinId = malaSkin?.id)
    }
}

class FakeSpaceMantraRemote : SpaceMantraRemote {
    val calls = mutableListOf<String>()
    val bodies = mutableListOf<JsonObject>()

    var onSpaceMantras: (spaceId: String) -> List<SpaceMantra> = { emptyList() }
    var onPlatformIds: () -> Set<String> = { emptySet() }
    var onUpload: (spaceId: String, fileName: String) -> String = { _, _ -> "images/key.webp" }
    var onCreate: (spaceId: String, body: JsonObject) -> MalaRequest = { spaceId, _ -> MalaRequest(id = "r1", spaceId = spaceId, status = MalaRequestStatus.IN_REVIEW, name = "") }
    var onRequests: (spaceId: String, status: String) -> List<MalaRequest> = { _, _ -> emptyList() }

    override suspend fun spaceMantras(spaceId: String): List<SpaceMantra> {
        calls += "spaceMantras $spaceId"
        return onSpaceMantras(spaceId)
    }

    override suspend fun platformMantraIds(): Set<String> {
        calls += "platformIds"
        return onPlatformIds()
    }

    override suspend fun uploadRequestImage(spaceId: String, bytes: ByteArray, fileName: String, mimeType: String): String {
        calls += "upload $spaceId $fileName $mimeType"
        return onUpload(spaceId, fileName)
    }

    override suspend fun createRequest(spaceId: String, body: JsonObject): MalaRequest {
        calls += "createRequest $spaceId"
        bodies += body
        return onCreate(spaceId, body)
    }

    override suspend fun requests(spaceId: String, status: String): List<MalaRequest> {
        calls += "requests $spaceId $status"
        return onRequests(spaceId, status)
    }
}

/** Like Room, every call fails once its coroutine is cancelled. */
class FakeMalaCountDao : MalaCountDao {
    val rows = MutableStateFlow<Map<Pair<String, String>, MalaCountRow>>(emptyMap())

    override suspend fun count(userId: String, presetId: String) = roomCall { rows.value[userId to presetId] }

    override fun observe(userId: String, presetId: String): Flow<MalaCountRow?> = rows.map { it[userId to presetId] }

    override suspend fun upsert(row: MalaCountRow) = roomCall {
        rows.value = rows.value + ((row.userId to row.presetId) to row)
    }

    override suspend fun dirtyPresetIds(userId: String) = roomCall { rows.value.values.filter { it.userId == userId && it.isDirty }.map { it.presetId } }

    override suspend fun deleteSynced(userId: String) = roomCall {
        rows.value = rows.value.filterValues { it.userId != userId || it.isDirty }
    }
}

/** Like Room, every call fails once its coroutine is cancelled. */
class FakeGroupMalaCountDao : GroupMalaCountDao {
    val rows = MutableStateFlow<Map<Pair<String, String>, GroupMalaCountRow>>(emptyMap())

    override suspend fun count(userId: String, groupAccumulatorId: String) = roomCall { rows.value[userId to groupAccumulatorId] }

    override fun observe(userId: String, groupAccumulatorId: String): Flow<GroupMalaCountRow?> = rows.map { it[userId to groupAccumulatorId] }

    override suspend fun upsert(row: GroupMalaCountRow) = roomCall {
        rows.value = rows.value + ((row.userId to row.groupAccumulatorId) to row)
    }

    override suspend fun dirtyIds(userId: String) = roomCall { rows.value.values.filter { it.userId == userId && it.isDirty }.map { it.groupAccumulatorId } }
}

/** Room's suspend DAO calls throw [kotlinx.coroutines.CancellationException] when their coroutine was cancelled. */
private suspend inline fun <T> roomCall(block: () -> T): T {
    currentCoroutineContext().ensureActive()
    return block()
}
