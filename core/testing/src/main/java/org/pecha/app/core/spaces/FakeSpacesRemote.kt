package org.pecha.app.core.spaces

import kotlinx.serialization.json.JsonObject

/**
 * A [SpacesRemote] the test scripts: each read answers from its `on…`
 * function (an empty object by default) and every call is recorded in
 * [calls] as `"name arg1 arg2"`. Throw from a function to fail that call.
 */
class FakeSpacesRemote : SpacesRemote {
    val calls = mutableListOf<String>()

    var onProfile: (groupId: String, language: String) -> JsonObject = { _, _ -> EMPTY }
    var onIsMember: (groupId: String, type: GroupType) -> Boolean = { _, _ -> false }
    var onDiscover: (skip: Int, sort: SpaceSort?) -> JsonObject = { _, _ -> EMPTY }
    var onMySpaces: (skip: Int) -> JsonObject = { EMPTY }
    var onMembers: (groupId: String, skip: Int) -> JsonObject = { _, _ -> EMPTY }
    var onRequestToJoin: (groupId: String, message: String) -> Unit = { _, _ -> }
    var onPractices: (groupId: String?, skip: Int, types: List<GroupPracticeType>?) -> JsonObject = { _, _, _ -> EMPTY }
    var onConnectEvents: (skip: Int, includeUnfollowed: Boolean) -> JsonObject = { _, _ -> EMPTY }
    var onLiveEvents: (skip: Int, limit: Int) -> JsonObject = { _, _ -> EMPTY }
    var onSpaceEvents: (groupId: String) -> JsonObject = { EMPTY }
    var onEvent: (eventId: String) -> JsonObject = { EMPTY }
    var onParticipants: (eventId: String, skip: Int) -> JsonObject = { _, _ -> EMPTY }
    var onAttend: (eventId: String, type: GroupEventParticipationType?) -> Unit = { _, _ -> }
    var onLeave: (eventId: String) -> Unit = {}
    var onFeed: (skip: Int, includeUnfollowed: Boolean) -> JsonObject = { _, _ -> EMPTY }
    var onFollow: (groupId: String, type: GroupType, follow: Boolean) -> Unit = { _, _, _ -> }

    /** Records the call before answering, so a failing call is recorded too. */
    private inline fun <T> call(vararg parts: Any?, answer: () -> T): T {
        calls += parts.joinToString(" ")
        return answer()
    }

    override suspend fun profile(groupId: String, language: String) = call("profile", groupId, language) { onProfile(groupId, language) }

    override suspend fun follow(groupId: String, type: GroupType) = call("follow", groupId, type) { onFollow(groupId, type, true) }

    override suspend fun unfollow(groupId: String, type: GroupType) = call("unfollow", groupId, type) { onFollow(groupId, type, false) }

    override suspend fun isMember(groupId: String, type: GroupType) = call("isMember", groupId, type) { onIsMember(groupId, type) }

    override suspend fun discover(language: String, skip: Int, limit: Int, search: String?, sort: SpaceSort?, includeJoined: Boolean) =
        call("discover", skip, limit, search, sort, includeJoined) { onDiscover(skip, sort) }

    override suspend fun mySpaces(language: String, skip: Int, limit: Int) = call("mySpaces", skip, limit) { onMySpaces(skip) }

    override suspend fun members(groupId: String, skip: Int, limit: Int) = call("members", groupId, skip, limit) { onMembers(groupId, skip) }

    override suspend fun requestToJoin(groupId: String, message: String) = call("requestToJoin", groupId) { onRequestToJoin(groupId, message) }

    override suspend fun practices(language: String, skip: Int, limit: Int, groupId: String?, includeUnfollowed: Boolean, types: List<GroupPracticeType>?) =
        call("practices", groupId, skip, limit, includeUnfollowed, types) { onPractices(groupId, skip, types) }

    override suspend fun connectEvents(language: String, skip: Int, limit: Int, includeUnfollowed: Boolean, eventFormat: String?) =
        call("connectEvents", skip, limit, includeUnfollowed, eventFormat) { onConnectEvents(skip, includeUnfollowed) }

    override suspend fun liveEvents(language: String, skip: Int, limit: Int) = call("liveEvents", skip, limit) { onLiveEvents(skip, limit) }

    override suspend fun spaceEvents(groupId: String, language: String) = call("spaceEvents", groupId) { onSpaceEvents(groupId) }

    override suspend fun event(eventId: String, language: String) = call("event", eventId) { onEvent(eventId) }

    override suspend fun participants(eventId: String, skip: Int, limit: Int) = call("participants", eventId, skip, limit) { onParticipants(eventId, skip) }

    override suspend fun attend(eventId: String, type: GroupEventParticipationType?) = call("attend", eventId, type) { onAttend(eventId, type) }

    override suspend fun leave(eventId: String) = call("leave", eventId) { onLeave(eventId) }

    override suspend fun feed(language: String, skip: Int, limit: Int, includeUnfollowed: Boolean) =
        call("feed", skip, limit, includeUnfollowed) { onFeed(skip, includeUnfollowed) }

    private companion object {
        val EMPTY = JsonObject(emptyMap())
    }
}
