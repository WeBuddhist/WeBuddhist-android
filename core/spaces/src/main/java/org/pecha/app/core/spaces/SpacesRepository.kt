package org.pecha.app.core.spaces

import android.util.Log
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.outcome
import org.pecha.app.core.realtime.LiveSignals
import org.pecha.app.core.realtime.SignalChange
import org.pecha.app.core.realtime.SignalFields
import org.pecha.app.core.realtime.SignalPaths

/**
 * Spaces: profiles, the Discover and My spaces lists, members, events,
 * practices, the Connect feed, following and joining. Ported from Flutter
 * `GroupProfileRepositoryImpl` and the space parts of `ConnectRepositoryImpl`
 * (WeBuddhist-app d3a07e671).
 *
 * First pages are [CachedResource]s: `watch*` shows the stored copy, then
 * the network's if it changed. Later pages always come from the network.
 * Everything is kept per user ([currentUserId], `anon` for guests) and per
 * language, as Flutter's screen cache keys are.
 */
class SpacesRepository(
    private val remote: SpacesRemote,
    private val store: ScreenCacheStore,
    private val live: LiveSignals,
    private val currentUserId: () -> String?,
) {
    // Space profile

    fun profile(groupId: String, language: String) = userResource(
        "group_profile",
        language,
        listOf(groupId),
        "Failed to load group profile",
        fetch = { remote.profile(groupId, language) },
        parse = { parseGroupProfile(it, language) },
    )

    fun watchProfile(groupId: String, language: String) = profile(groupId, language).watch()

    suspend fun refreshProfile(groupId: String, language: String) = profile(groupId, language).refresh()

    /**
     * A space's posts and events changed (`groups/{id}` signal), folded per
     * 300 ms. The posts list and other paged screens refresh on it; nothing
     * comes while Firebase is signed out.
     */
    fun spaceChanges(groupId: String): Flow<SignalChange> =
        live.changes(SignalPaths.group(groupId), setOf(SignalFields.POSTS_CHANGED_AT, SignalFields.EVENTS_CHANGED_AT), coalesceMillis = SIGNAL_COALESCE_MILLIS)

    // Following and joining

    private fun followStatus(groupId: String, type: GroupType) = userResource(
        "group_follow_status",
        "",
        listOf(if (type.isPage) "page" else "community", groupId),
        if (type.isPage) "Failed to check follow status" else "Failed to check join status",
        fetch = { buildJsonObject { put(IS_FOLLOWING, remote.isMember(groupId, type)) } },
        parse = { (it[IS_FOLLOWING] as? JsonPrimitive)?.content == "true" },
    )

    /** The last known follow (page) or join (community) state, without asking the server. */
    suspend fun readStoredFollowStatus(groupId: String, type: GroupType): Boolean? = followStatus(groupId, type).read()

    /** Stores a state the screen already knows, such as after a follow tap. */
    suspend fun saveFollowStatus(groupId: String, type: GroupType, following: Boolean) {
        val resource = followStatus(groupId, type)
        resource.store.save(resource.key, buildJsonObject { put(IS_FOLLOWING, following) }.toString())
    }

    suspend fun checkFollowStatus(groupId: String, type: GroupType): Outcome<Boolean> = followStatus(groupId, type).refresh()

    suspend fun follow(groupId: String, type: GroupType) =
        outcome(if (type.isPage) "Failed to follow group" else "Failed to join group") { remote.follow(groupId, type) }

    suspend fun unfollow(groupId: String, type: GroupType) =
        outcome(if (type.isPage) "Failed to unfollow group" else "Failed to leave group") { remote.unfollow(groupId, type) }

    /** A refusal because the caller was removed from the space is read with [GroupJoinBan.of]. */
    suspend fun requestToJoin(groupId: String, message: String) = outcome("Failed to submit join request") { remote.requestToJoin(groupId, message) }

    // Spaces lists

    /** Discover's first page for [sort], stored per sort. */
    fun discoverFirstPage(language: String, sort: SpaceSort) = userResource(
        "discover_groups",
        language,
        listOf(sort.name.lowercase()),
        "Failed to load discover groups",
        version = 2,
        fetch = { remote.discover(language, skip = 0, limit = FIRST_PAGE_LIMIT, sort = sort) },
        parse = { parseGroupsPage(it, skip = 0, limit = FIRST_PAGE_LIMIT, language = language) },
    )

    /** Any Discover page, including searches, from the network. */
    suspend fun discover(language: String, skip: Int, limit: Int, search: String? = null, sort: SpaceSort? = null, includeJoined: Boolean = false) =
        outcome("Failed to load discover groups") {
            parseGroupsPage(remote.discover(language, skip, limit, search, sort, includeJoined), skip, limit, language)
        }

    /** The caller's spaces' first page; null for a guest, who has none. */
    fun mySpacesFirstPage(language: String): CachedResource<GroupsPage>? {
        val userId = currentUserId()?.ifEmpty { null } ?: return null
        return CachedResource(
            store = store,
            key = ScreenCacheKey.user("my_groups", userId, language),
            fetchJson = { remote.mySpaces(language, skip = 0, limit = MY_SPACES_LIMIT) },
            fromJson = { parseGroupsPage(it.jsonObject, skip = 0, limit = MY_SPACES_LIMIT, language = language) },
            failureMessage = "Failed to load my groups",
        )
    }

    fun watchMySpaces(language: String): Flow<Outcome<GroupsPage>> =
        mySpacesFirstPage(language)?.watch() ?: flowOf(Outcome.Error(NOT_SIGNED_IN))

    suspend fun refreshMySpaces(language: String): Outcome<GroupsPage> = mySpacesFirstPage(language)?.refresh() ?: Outcome.Error(NOT_SIGNED_IN)

    suspend fun mySpaces(language: String, skip: Int, limit: Int) =
        outcome("Failed to load my groups") { parseGroupsPage(remote.mySpaces(language, skip, limit), skip, limit, language) }

    // Members

    private fun members(groupId: String) = userResource(
        "group_members",
        "",
        listOf(groupId),
        "Failed to load group members",
        fetch = { remote.members(groupId, skip = 0, limit = FIRST_PAGE_LIMIT) },
        parse = ::parseGroupMembersPage,
    )

    suspend fun readStoredMembers(groupId: String): GroupMembersPage? = members(groupId).read()

    /** The first page of [FIRST_PAGE_LIMIT] refreshes the stored one; other pages come from the network. */
    suspend fun members(groupId: String, skip: Int, limit: Int): Outcome<GroupMembersPage> =
        if (skip == 0 && limit == FIRST_PAGE_LIMIT) {
            members(groupId).refresh()
        } else {
            outcome("Failed to load group members") { parseGroupMembersPage(remote.members(groupId, skip, limit)) }
        }

    // Practices

    /** A page of some types is not a page of all of them, so [types] is part of the key. */
    private fun practices(groupId: String, language: String, types: List<GroupPracticeType>?) = userResource(
        "group_practices",
        language,
        listOfNotNull(groupId, types?.joinToString("+") { it.name.lowercase() }),
        "Failed to load group practices",
        fetch = { remote.practices(language, skip = 0, limit = FIRST_PAGE_LIMIT, groupId = groupId, includeUnfollowed = true, types = types) },
        parse = { parseGroupPracticesPage(it, language) },
    )

    suspend fun readStoredPractices(groupId: String, language: String, types: List<GroupPracticeType>? = null) =
        practices(groupId, language, types).read()

    suspend fun practices(groupId: String, language: String, skip: Int, limit: Int, types: List<GroupPracticeType>? = null): Outcome<GroupPracticesPage> =
        if (skip == 0 && limit == FIRST_PAGE_LIMIT) {
            practices(groupId, language, types).refresh()
        } else {
            outcome("Failed to load group practices") {
                parseGroupPracticesPage(remote.practices(language, skip, limit, groupId, includeUnfollowed = true, types = types), language)
            }
        }

    fun connectPracticesFirstPage(includeUnfollowed: Boolean, language: String) = userResource(
        "connect_practices",
        language,
        listOf(scope(includeUnfollowed)),
        "Failed to load group practices",
        fetch = { remote.practices(language, skip = 0, limit = FIRST_PAGE_LIMIT, includeUnfollowed = includeUnfollowed) },
        parse = { parseGroupPracticesPage(it, language) },
    )

    suspend fun connectPractices(includeUnfollowed: Boolean, language: String, skip: Int, limit: Int) = outcome("Failed to load group practices") {
        parseGroupPracticesPage(remote.practices(language, skip, limit, includeUnfollowed = includeUnfollowed), language)
    }

    // Events

    fun spaceEvents(groupId: String, language: String) = userResource(
        "group_events",
        language,
        listOf(groupId),
        "Failed to load group events",
        fetch = { remote.spaceEvents(groupId, language) },
        parse = { parseGroupEventsPage(it, language) },
    )

    /** A space's events, fetched again whenever its events change (`events_changed_at`). */
    fun watchSpaceEvents(groupId: String, language: String): Flow<Outcome<GroupEventsPage>> {
        val events = spaceEvents(groupId, language)
        return channelFlow {
            launch {
                live.changes(SignalPaths.group(groupId), setOf(SignalFields.EVENTS_CHANGED_AT), coalesceMillis = SIGNAL_COALESCE_MILLIS)
                    .collect { events.refresh() }
            }
            events.watch().collect { send(it) }
        }
    }

    suspend fun refreshSpaceEvents(groupId: String, language: String) = spaceEvents(groupId, language).refresh()

    fun event(eventId: String, language: String) = userResource(
        "group_event",
        language,
        listOf(eventId),
        "Failed to load group event",
        fetch = { remote.event(eventId, language) },
        parse = { parseGroupEvent(it, language) },
    )

    fun watchEvent(eventId: String, language: String) = event(eventId, language).watch()

    suspend fun refreshEvent(eventId: String, language: String) = event(eventId, language).refresh()

    private fun participants(eventId: String) = userResource(
        "group_event_participants",
        "",
        listOf(eventId),
        "Failed to load group event participants",
        fetch = { remote.participants(eventId, skip = 0, limit = FIRST_PAGE_LIMIT) },
        parse = ::parseGroupEventParticipantsPage,
    )

    suspend fun readStoredParticipants(eventId: String): GroupEventParticipantsPage? = participants(eventId).read()

    suspend fun participants(eventId: String, skip: Int, limit: Int): Outcome<GroupEventParticipantsPage> =
        if (skip == 0 && limit == FIRST_PAGE_LIMIT) {
            participants(eventId).refresh()
        } else {
            outcome("Failed to load group event participants") { parseGroupEventParticipantsPage(remote.participants(eventId, skip, limit)) }
        }

    /** Also switches an existing participation when [type] is set. */
    suspend fun attend(eventId: String, type: GroupEventParticipationType? = null) = outcome("Failed to attend event") { remote.attend(eventId, type) }

    suspend fun leave(eventId: String) = outcome("Failed to leave event") { remote.leave(eventId) }

    fun connectEventsFirstPage(includeUnfollowed: Boolean, language: String, eventFormat: String? = null) = userResource(
        "connect_events",
        language,
        listOf(scope(includeUnfollowed), eventFormat ?: "all"),
        "Failed to load events",
        fetch = { remote.connectEvents(language, skip = 0, limit = FIRST_PAGE_LIMIT, includeUnfollowed = includeUnfollowed, eventFormat = eventFormat) },
        parse = { parseGroupEventsPage(it, language) },
    )

    suspend fun connectEvents(includeUnfollowed: Boolean, language: String, skip: Int, limit: Int, eventFormat: String? = null) =
        outcome("Failed to load group events") {
            parseGroupEventsPage(remote.connectEvents(language, skip, limit, includeUnfollowed, eventFormat), language)
        }

    /**
     * Events live at [now], with their space and tradition. The backend
     * matches the day only, so a page can hold no event inside its daily
     * window while a later one does: every page is read, up to
     * [LIVE_MAX_PAGES], before filtering. Today's items carry no space,
     * image, place or participants, so each live one's detail is read; a
     * failed detail keeps the thin event.
     */
    suspend fun liveEvents(language: String, now: Instant = Instant.now()): Outcome<List<GroupEvent>> = outcome("Failed to load live events") {
        val today = mutableListOf<GroupEvent>()
        for (page in 0 until LIVE_MAX_PAGES) {
            val fetched = parseGroupEventsPage(remote.liveEvents(language, skip = today.size, limit = LIVE_PAGE_SIZE), language)
            today += fetched.events
            if (fetched.events.isEmpty() || !fetched.hasMore) break
        }
        val detailed = coroutineScope {
            today.filter { it.isLiveAt(now) }.map { event -> async { liveDetail(event, language) } }.awaitAll()
        }
        liveEventsAt(detailed, now)
    }

    private suspend fun liveDetail(event: GroupEvent, language: String): GroupEvent = try {
        parseGroupEvent(remote.event(event.id, language), language)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Live event ${event.id} detail failed: ${e.message}")
        event
    }

    /** An event was featured or unfeatured (`app/events`): live and paged event lists on screen refresh. */
    fun featuredEventChanges(): Flow<SignalChange> =
        live.changes(SignalPaths.FEATURED_EVENTS, setOf(SignalFields.FEATURED_CHANGED_AT), coalesceMillis = SIGNAL_COALESCE_MILLIS)

    // Connect feed

    fun connectFeedFirstPage(includeUnfollowed: Boolean, language: String) = userResource(
        "connect_feed",
        language,
        listOf(scope(includeUnfollowed)),
        "Failed to load feed",
        fetch = { remote.feed(language, skip = 0, limit = FIRST_PAGE_LIMIT, includeUnfollowed = includeUnfollowed) },
        parse = { parseConnectFeedPage(it, language) },
    )

    suspend fun connectFeed(includeUnfollowed: Boolean, language: String, skip: Int, limit: Int) =
        outcome("Failed to load feed") { parseConnectFeedPage(remote.feed(language, skip, limit, includeUnfollowed), language) }

    /** A user-scoped resource: the signed-in user's, or `anon`'s for a guest. */
    private fun <T : Any> userResource(
        screen: String,
        language: String,
        params: List<String>,
        failureMessage: String,
        version: Int = 1,
        fetch: suspend () -> JsonElement,
        parse: (JsonObject) -> T,
    ) = CachedResource(
        store = store,
        key = ScreenCacheKey.user(screen, currentUserId(), language, version, params),
        fetchJson = fetch,
        fromJson = { parse(it.jsonObject) },
        failureMessage = failureMessage,
    )

    private fun scope(includeUnfollowed: Boolean) = if (includeUnfollowed) "discover" else "mine"

    companion object {
        /** The size of every stored first page; ask for later pages from `skip = page size`. */
        const val FIRST_PAGE_LIMIT = 20
        private const val TAG = "SpacesRepository"
        private const val MY_SPACES_LIMIT = 20
        private const val LIVE_PAGE_SIZE = 100
        private const val LIVE_MAX_PAGES = 5
        private const val SIGNAL_COALESCE_MILLIS = 300L
        private const val IS_FOLLOWING = "is_following"
        private val NOT_SIGNED_IN = AuthenticationFailure("Not authenticated")
    }
}
