package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.realtime.FakeRealtimeSession
import org.pecha.app.core.realtime.FakeRealtimeSignals
import org.pecha.app.core.realtime.LiveSignals
import org.pecha.app.core.realtime.SignalFields
import org.pecha.app.core.realtime.SignalPaths

/**
 * Live events ported from Flutter `group_profile_repository_live_events_test.dart`;
 * the rest checks what Flutter's repository does with its screen cache and signals.
 */
class SpacesRepositoryTest {
    private val remote = FakeSpacesRemote()
    private val dao = FakeScreenCacheDao()
    private val signals = FakeRealtimeSignals()
    private var userId: String? = "u1"

    private fun TestScope.repository() = SpacesRepository(
        remote = remote,
        store = ScreenCacheStore(dao, backgroundScope),
        live = LiveSignals(signals, FakeRealtimeSession(signedIn = true)),
        currentUserId = { userId },
    )

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    // Live events

    private val now = Instant.parse("2026-12-05T10:00:00Z")

    /** [total] of today's events, thin as v2 sends them; only [liveIds] are inside their window at 10:00 UTC. */
    private fun servePaged(total: Int, liveIds: Set<String>, details: Map<String, JsonObject> = emptyMap()) {
        remote.onLiveEvents = { skip, limit ->
            val events = (skip until minOf(skip + limit, total)).joinToString(",") { i ->
                val live = "e$i" in liveIds
                """{"id":"e$i","timezone":"UTC","start_time":"${if (live) "09:00" else "18:00"}","end_time":"${if (live) "11:00" else "20:00"}"}"""
            }
            json("""{"events":[$events],"total":$total,"skip":$skip,"limit":$limit}""")
        }
        remote.onEvent = { id -> details[id] ?: throw ServerException("offline") }
    }

    private fun detail(id: String, participants: Int = 0) = json(
        """{"id":"$id","space_id":"space-$id","space_name":"Space $id","space_tradition":{"id":"t","code":"pali","name":"Theravada"},
        "participant_count":$participants,"timezone":"UTC","start_time":"09:00","end_time":"11:00"}""",
    )

    private fun liveSkips() = remote.calls.filter { it.startsWith("liveEvents") }.map { it.split(" ")[1].toInt() }

    @Test fun `reads later pages, so a live event past the first page is kept`() = runTest {
        servePaged(250, setOf("e3", "e230"), mapOf("e3" to detail("e3"), "e230" to detail("e230")))
        val events = repository().liveEvents("en", now).value()
        assertEquals(listOf(0, 100, 200), liveSkips())
        assertEquals(listOf("e3", "e230"), events.map { it.id })
    }

    @Test fun `stops after five pages`() = runTest {
        servePaged(10_000, setOf("e1"))
        repository().liveEvents("en", now)
        assertEquals(listOf(0, 100, 200, 300, 400), liveSkips())
    }

    @Test fun `reads the detail of live events only, for space and tradition`() = runTest {
        servePaged(5, setOf("e1", "e4"), mapOf("e1" to detail("e1", participants = 2), "e4" to detail("e4", participants = 9)))
        val events = repository().liveEvents("en", now).value()
        assertEquals(listOf("event e1", "event e4"), remote.calls.filter { it.startsWith("event ") }.sorted())
        // Ordered by participants, which only the detail has.
        assertEquals(listOf("e4", "e1"), events.map { it.id })
        assertEquals("space-e4", events.first().groupId)
        assertEquals("Space e4", events.first().groupName)
        assertEquals("pali", events.first().traditionCode)
    }

    @Test fun `keeps the thin event when its detail fails`() = runTest {
        servePaged(2, setOf("e0"))
        val event = repository().liveEvents("en", now).value().single()
        assertEquals("e0", event.id)
        assertNull(event.traditionCode)
    }

    // Cached first pages

    @Test fun `a profile shows the stored copy, then the network's`() = runTest {
        dao.put("v1:u:u1:en:group_profile:g1", """{"id":"g1","metadata":{"title":"Old"}}""")
        remote.onProfile = { _, _ -> json("""{"id":"g1","metadata":{"title":"New"}}""") }
        val titles = repository().watchProfile("g1", "en").take(2).toList().map { it.value().title }
        assertEquals(listOf("Old", "New"), titles)
    }

    @Test fun `a guest's copies are kept apart from an account's`() = runTest {
        userId = null
        remote.onProfile = { _, _ -> json("""{"id":"g1"}""") }
        repository().refreshProfile("g1", "bo")
        assertTrue(dao.entries.containsKey("v1:u:anon:bo:group_profile:g1"))
    }

    @Test fun `my spaces need an account`() = runTest {
        userId = null
        val repository = repository()
        assertTrue((repository.watchMySpaces("en").first() as Outcome.Error).failure is AuthenticationFailure)
        assertTrue((repository.refreshMySpaces("en") as Outcome.Error).failure is AuthenticationFailure)
        assertTrue(remote.calls.isEmpty())
    }

    @Test fun `the first members page is stored, later pages are not`() = runTest {
        remote.onMembers = { _, skip -> json("""{"list":[{"user_id":"m$skip"}],"total_members":40,"skip":$skip,"limit":20}""") }
        val repository = repository()
        repository.members("g1", skip = 0, limit = 20)
        repository.members("g1", skip = 20, limit = 20)
        assertEquals(listOf("m0"), repository.readStoredMembers("g1")?.members?.map { it.userId })
        assertEquals(1, dao.entries.size)
    }

    @Test fun `a first page of another size comes from the network and leaves the stored page alone`() = runTest {
        var size = 0
        remote.onMembers = { _, _ -> json("""{"list":[${(1..size).joinToString(",") { """{"user_id":"m$it"}""" }}],"total_members":60}""") }
        val repository = repository()
        size = SpacesRepository.FIRST_PAGE_LIMIT
        repository.members("g1", skip = 0, limit = SpacesRepository.FIRST_PAGE_LIMIT)
        size = 50
        assertEquals(50, repository.members("g1", skip = 0, limit = 50).value().members.size)
        assertEquals(SpacesRepository.FIRST_PAGE_LIMIT, repository.readStoredMembers("g1")?.members?.size)
    }

    @Test fun `a page of some practice types is stored apart from all types`() = runTest {
        remote.onPractices = { _, _, types -> json("""{"practices":[{"type":"${types?.first()?.name?.lowercase() ?: "series"}"}],"total":1}""") }
        val repository = repository()
        repository.practices("g1", "en", skip = 0, limit = 20)
        repository.practices("g1", "en", skip = 0, limit = 20, types = listOf(GroupPracticeType.COLLECTION))
        assertEquals(GroupPracticeType.SERIES, repository.readStoredPractices("g1", "en")?.practices?.single()?.type)
        assertEquals(GroupPracticeType.COLLECTION, repository.readStoredPractices("g1", "en", listOf(GroupPracticeType.COLLECTION))?.practices?.single()?.type)
    }

    @Test fun `each Discover sort has its own first page`() = runTest {
        remote.onDiscover = { _, sort -> json("""{"spaces":[{"id":"${sort?.name}"}],"total":1}""") }
        val repository = repository()
        repository.discoverFirstPage("en", SpaceSort.POPULAR).refresh()
        repository.discoverFirstPage("en", SpaceSort.NEWLY_ADDED).refresh()
        assertEquals("POPULAR", repository.discoverFirstPage("en", SpaceSort.POPULAR).read()?.groups?.single()?.id)
        assertEquals(2, dao.entries.size)
    }

    // Following and joining

    @Test fun `the follow state is checked, stored and can be set by hand`() = runTest {
        remote.onIsMember = { _, _ -> true }
        val repository = repository()
        assertNull(repository.readStoredFollowStatus("g1", GroupType.PAGE))
        assertEquals(true, repository.checkFollowStatus("g1", GroupType.PAGE).value())
        assertEquals(true, repository.readStoredFollowStatus("g1", GroupType.PAGE))
        // A page's state and a community's are kept apart.
        assertNull(repository.readStoredFollowStatus("g1", GroupType.COMMUNITY))
        repository.saveFollowStatus("g1", GroupType.PAGE, following = false)
        assertEquals(false, repository.readStoredFollowStatus("g1", GroupType.PAGE))
    }

    @Test fun `a banned join request keeps its end date to the screen`() = runTest {
        remote.onRequestToJoin = { _, _ ->
            throw AuthorizationException("Forbidden", "GROUP_BANNED", json("""{"error":"GROUP_BANNED","expires_at":"2026-09-25T10:11:15Z"}"""))
        }
        val failure = (repository().requestToJoin("g1", "let me back") as Outcome.Error).failure
        assertEquals(Instant.parse("2026-09-25T10:11:15Z"), GroupJoinBan.of(failure)?.expiresAt)
    }

    @Test fun `following answers its failures as an outcome`() = runTest {
        remote.onFollow = { _, _, _ -> throw ServerException("down") }
        assertTrue(repository().follow("g1", GroupType.COMMUNITY) is Outcome.Error)
        assertEquals(listOf("follow g1 COMMUNITY"), remote.calls)
    }

    // Signals

    @Test fun `a space's events are fetched again when its events change`() = runTest {
        var round = 0
        remote.onSpaceEvents = { round++; json("""{"events":[{"id":"e$round"}],"total":1}""") }
        val seen = mutableListOf<List<String>>()
        val job = launch { repository().watchSpaceEvents("g1", "en").collect { seen += it.value().events.map(GroupEvent::id) } }
        runCurrent()
        val path = SignalPaths.group("g1")
        signals.emit(path, mapOf(SignalFields.EVENTS_CHANGED_AT to Instant.ofEpochSecond(1)))
        runCurrent()
        signals.emit(path, mapOf(SignalFields.EVENTS_CHANGED_AT to Instant.ofEpochSecond(2)))
        advanceTimeBy(400)
        runCurrent()
        assertEquals(listOf(listOf("e1"), listOf("e2")), seen)
        job.cancel()
    }

    @Test fun `a posts change does not refetch the events`() = runTest {
        remote.onSpaceEvents = { json("""{"events":[],"total":0}""") }
        val job = launch { repository().watchSpaceEvents("g1", "en").collect {} }
        runCurrent()
        val path = SignalPaths.group("g1")
        signals.emit(path, mapOf(SignalFields.POSTS_CHANGED_AT to Instant.ofEpochSecond(1)))
        runCurrent()
        signals.emit(path, mapOf(SignalFields.POSTS_CHANGED_AT to Instant.ofEpochSecond(2)))
        advanceTimeBy(400)
        runCurrent()
        assertEquals(1, remote.calls.count { it.startsWith("spaceEvents") })
        job.cancel()
    }

    @Test fun `the follow state reads true only from a stored true`() = runTest {
        dao.put("v1:u:u1::group_follow_status:page:g1", buildJsonObject {}.toString())
        assertEquals(false, repository().readStoredFollowStatus("g1", GroupType.PAGE))
    }
}
