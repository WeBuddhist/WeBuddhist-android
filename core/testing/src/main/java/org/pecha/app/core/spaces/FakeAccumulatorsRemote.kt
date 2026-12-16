package org.pecha.app.core.spaces

import kotlinx.serialization.json.JsonObject

/**
 * An [AccumulatorsRemote] the test scripts: each call answers from its
 * `on…` function (an empty object by default) and is recorded in [calls]
 * as `"name arg1 arg2"` before it answers. Throw from a function to fail it.
 */
class FakeAccumulatorsRemote : AccumulatorsRemote {
    val calls = mutableListOf<String>()

    var onList: (groupId: String, skip: Int) -> JsonObject = { _, _ -> EMPTY }
    var onDetail: (accumulatorId: String) -> JsonObject = { EMPTY }
    var onDelete: (accumulatorId: String) -> Unit = {}
    var onJoin: (accumulatorId: String) -> Unit = {}
    var onMembers: (accumulatorId: String, skip: Int, sortBy: GroupAccumulatorMemberSort) -> JsonObject = { _, _, _ -> EMPTY }

    private inline fun <T> call(vararg parts: Any?, answer: () -> T): T {
        calls += parts.joinToString(" ")
        return answer()
    }

    override suspend fun list(groupId: String, skip: Int, limit: Int, language: String) = call("list", groupId, skip, limit, language) { onList(groupId, skip) }

    override suspend fun detail(accumulatorId: String, language: String) = call("detail", accumulatorId, language) { onDetail(accumulatorId) }

    override suspend fun delete(accumulatorId: String) = call("delete", accumulatorId) { onDelete(accumulatorId) }

    override suspend fun join(accumulatorId: String) = call("join", accumulatorId) { onJoin(accumulatorId) }

    override suspend fun members(accumulatorId: String, skip: Int, limit: Int, sortBy: GroupAccumulatorMemberSort) =
        call("members", accumulatorId, skip, limit, sortBy) { onMembers(accumulatorId, skip, sortBy) }

    private companion object {
        val EMPTY = JsonObject(emptyMap())
    }
}
