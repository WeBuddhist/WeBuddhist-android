package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.pecha.app.core.error.AppException
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.error.ValidationException
import org.pecha.app.core.network.ErrorInterceptor
import org.pecha.app.core.network.NetworkModule

/**
 * Paths, queries and bodies as the server sees them. Ported from Flutter
 * `connect_post_detail_endpoint_test`, `connect_post_likers_endpoint_test`,
 * `connect_remote_datasource_spaces_v2_test`,
 * `group_profile_remote_datasource_events_test` (live events, attend, join
 * ban) and `group_profile_remote_datasource_practices_test`, plus Android cases.
 */
class SpacesRemoteTest {
    private val server = MockWebServer()
    private lateinit var spaces: SpacesRemote
    private lateinit var posts: PostsRemote
    private lateinit var accumulators: AccumulatorsRemote

    @Before
    fun start() {
        server.start()
        val client = OkHttpClient.Builder().addInterceptor(ErrorInterceptor()).build()
        val json = Json { ignoreUnknownKeys = true }
        val v1 = NetworkModule.retrofit(server.url("/api/v1/").toString(), client, json).create(SpacesV1Api::class.java)
        val v2 = NetworkModule.retrofit(server.url("/api/v2/").toString(), client, json).create(SpacesV2Api::class.java)
        spaces = ApiSpacesRemote(v1, v2)
        posts = ApiPostsRemote(v1)
        accumulators = ApiAccumulatorsRemote(v1)
    }

    @After fun stop() = server.close()

    private fun reply(body: String = "{}", code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun RecordedRequest.query(name: String) = url.queryParameter(name)

    private fun RecordedRequest.queries() = url.queryParameterNames.associateWith { url.queryParameter(it) }

    private suspend fun expectFailure(block: suspend () -> Unit): AppException {
        try {
            block()
        } catch (e: AppException) {
            return e
        }
        fail("expected a failure")
        error("unreachable")
    }

    // Post detail and likers

    @Test fun `one post comes from groups author posts id, with the translation asked`() = runTest {
        reply("""{"id":"p1","group_id":"g1","group_name":"Sera Monastery","caption":"Morning prayers","like_count":4}""")
        val post = parseConnectPost(posts.post("p1", translationLanguage = "BO"))
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/v1/groups/author/posts/p1", request.url.encodedPath)
        assertEquals(mapOf("translation_language" to "BO"), request.queries())
        assertEquals("Sera Monastery", post.groupName)
        assertEquals(4, post.likeCount)
    }

    @Test fun `no translation asked leaves the query out`() = runTest {
        reply("""{"id":"p1"}""")
        posts.post("p1")
        assertTrue(server.takeRequest().url.queryParameterNames.isEmpty())
    }

    @Test fun `a deleted post is a NotFoundException, a server error a ServerException`() = runTest {
        reply("""{"detail":"Post not found"}""", 404)
        assertTrue(expectFailure { posts.post("p1") } is NotFoundException)
        reply("{}", 500)
        assertTrue(expectFailure { posts.post("p1") } is ServerException)
    }

    @Test fun `likers come from likes users, page by page`() = runTest {
        reply("""{"likes":[{"user_id":"u","display_name":"tenzin_d"}],"total":21,"skip":20,"limit":20}""")
        val page = parseConnectPostLikersPage(posts.likers("p1", skip = 20, limit = 20))
        val request = server.takeRequest()
        assertEquals("/api/v1/groups/author/posts/p1/likes/users", request.url.encodedPath)
        assertEquals(mapOf("skip" to "20", "limit" to "20"), request.queries())
        assertEquals("tenzin_d", page.likers.single().user.displayName)
        assertFalse(page.hasMore)
    }

    // Spaces

    @Test fun `lists communities from v2 spaces with the sort`() = runTest {
        reply("""{"spaces":[{"id":"s","metadata":{"title":"WeBuddhist"},"space_type":"PAGE","member_count":1200}],"skip":20,"limit":20,"total":21}""")
        val page = parseGroupsPage(spaces.discover("en", skip = 20, limit = 20, sort = SpaceSort.NEWLY_ADDED), skip = 20, limit = 20)
        val request = server.takeRequest()
        assertEquals("/api/v2/spaces", request.url.encodedPath)
        assertEquals(
            mapOf("language" to "en", "space_type" to "COMMUNITY", "skip" to "20", "limit" to "20", "sort_by" to "created_at", "sort_order" to "desc"),
            request.queries(),
        )
        assertEquals("WeBuddhist", page.groups.single().title)
        assertEquals(GroupType.PAGE, page.groups.single().groupType)
        assertEquals(1200, page.groups.single().memberCount)
    }

    @Test fun `search can include joined spaces, and no sort sends none`() = runTest {
        reply()
        spaces.discover("en", skip = 0, limit = 20, search = "  Buddha ", includeJoined = true)
        val request = server.takeRequest()
        assertEquals("Buddha", request.query("search"))
        assertEquals("true", request.query("include_joined"))
        assertNull(request.query("sort_by"))
    }

    @Test fun `sorts map to the API values`() {
        assertEquals("member_count", SpaceSort.POPULAR.apiValue)
        assertEquals("created_at", SpaceSort.NEWLY_ADDED.apiValue)
        assertEquals("updated_at", SpaceSort.MOST_ACTIVE.apiValue)
    }

    @Test fun `my spaces read the v1 groups list`() = runTest {
        reply("""{"groups":[{"id":"g"}]}""")
        val page = parseGroupsPage(spaces.mySpaces("bo", skip = 0, limit = 20), skip = 0, limit = 20)
        assertEquals("/api/v1/users/me/joined/author/groups", server.takeRequest().url.encodedPath)
        assertEquals(listOf("g"), page.groups.map { it.id })
        assertEquals(1, page.total)
    }

    @Test fun `following a page and joining a community use their own paths`() = runTest {
        reply()
        reply()
        spaces.follow("g1", GroupType.PAGE)
        spaces.unfollow("g1", GroupType.COMMUNITY)
        server.takeRequest().let {
            assertEquals("POST", it.method)
            assertEquals("/api/v1/author/groups/g1/follow", it.url.encodedPath)
        }
        server.takeRequest().let {
            assertEquals("DELETE", it.method)
            assertEquals("/api/v1/author/groups/g1/join", it.url.encodedPath)
        }
    }

    @Test fun `membership is a 200, not being in it a 404`() = runTest {
        reply("""{"groups":[]}""")
        assertTrue(spaces.isMember("g1", GroupType.PAGE))
        val request = server.takeRequest()
        assertEquals("/api/v1/users/me/following/author/groups", request.url.encodedPath)
        assertEquals("g1", request.query("group_id"))
        reply("""{"detail":"Not found"}""", 404)
        assertFalse(spaces.isMember("g1", GroupType.COMMUNITY))
        assertEquals("/api/v1/users/me/joined/author/groups", server.takeRequest().url.encodedPath)
    }

    @Test fun `a banned join request carries its end date`() = runTest {
        reply("""{"detail":{"error":"GROUP_BANNED","message":"Cannot rejoin until 25 Sep 2026","expires_at":"2026-09-25T10:11:15.952092+00:00"}}""", 403)
        val error = expectFailure { spaces.requestToJoin("g1", "let me back") }
        assertEquals("""{"message":"let me back"}""", server.takeRequest().body?.utf8())
        assertEquals(Instant.parse("2026-09-25T10:11:15.952092Z"), GroupJoinBan.of(error)?.expiresAt)
    }

    @Test fun `other refusals are not a ban`() = runTest {
        reply("""{"detail":"GUEST_NOT_ALLOWED"}""", 403)
        assertNull(GroupJoinBan.of(expectFailure { spaces.requestToJoin("g1", "hi") }))
        reply("""{"detail":{"error":"GROUP_BANNED"}}""", 403)
        val ban = GroupJoinBan.of(expectFailure { spaces.requestToJoin("g1", "hi") })
        assertNull(ban?.expiresAt)
        assertTrue(ban != null)
    }

    // Events

    @Test fun `asks v2 for today's events with the agreed params`() = runTest {
        reply("""{"events":[{"id":"e1","start_time":"07:00","space_avatar_url":"https://a.test/s.png"}]}""")
        val page = parseGroupEventsPage(spaces.liveEvents("bo"), "bo")
        val request = server.takeRequest()
        assertEquals("/api/v2/events", request.url.encodedPath)
        assertEquals(
            mapOf(
                "date" to "today",
                "view" to "public",
                "language" to "bo",
                "limit" to "100",
                "include_unjoined" to "true",
                "skip" to "0",
                "include_unfollowed" to "true",
            ),
            request.queries(),
        )
        assertEquals("07:00", page.events.single().startTime)
        assertEquals("https://a.test/s.png", page.events.single().groupAvatarUrl)
    }

    @Test fun `one space's events ask for that space only`() = runTest {
        reply()
        spaces.spaceEvents("g1", "en")
        assertEquals(mapOf("space_id" to "g1", "language" to "en"), server.takeRequest().queries())
    }

    @Test fun `the Connect events leave out flags that are off`() = runTest {
        reply()
        spaces.connectEvents("en", skip = 0, limit = 20, includeUnfollowed = false)
        assertEquals(mapOf("language" to "en", "skip" to "0", "limit" to "20"), server.takeRequest().queries())
    }

    @Test fun `attending sends the participation type when one is chosen, else no body`() = runTest {
        reply()
        reply()
        spaces.attend("e1", GroupEventParticipationType.OFFLINE)
        spaces.attend("e1")
        server.takeRequest().let {
            assertEquals("POST", it.method)
            assertEquals("/api/v2/events/e1/participants", it.url.encodedPath)
            assertEquals("""{"participation_type":"offline"}""", it.body?.utf8())
        }
        assertEquals(0L, server.takeRequest().bodySize)
    }

    @Test fun `a rejected participation type surfaces`() = runTest {
        reply("""{"detail":"Event is online-only"}""", 400)
        val error = expectFailure { spaces.attend("e1", GroupEventParticipationType.OFFLINE) }
        assertTrue(error is ValidationException)
        assertEquals("Event is online-only", error.message)
    }

    @Test fun `leaving an event already left is done, other 404s are not`() = runTest {
        reply("""{"detail":"You have not joined event e1"}""", 404)
        spaces.leave("e1")
        assertEquals("/api/v2/events/e1/participants/me", server.takeRequest().url.encodedPath)
        reply("""{"detail":"Event not found"}""", 404)
        assertTrue(expectFailure { spaces.leave("e1") } is NotFoundException)
    }

    // Practices

    @Test fun `a space feed without chant books repeats types per type`() = runTest {
        reply("""{"practices":[{"type":"plan","space_id":"space-1","space_name":"Sera"}],"total":1}""")
        val json = spaces.practices("en", skip = 0, limit = 20, groupId = "space-1", types = SPACE_FEED_PRACTICE_TYPES)
        val request = server.takeRequest()
        assertEquals("/api/v2/spaces/practices", request.url.encodedPath)
        assertEquals(listOf("accumulator", "series", "plan"), request.url.queryParameterValues("types"))
        assertEquals("space-1", request.query("space_id"))
        // Read back in v1 names.
        val practice = parseGroupPracticesPage(json).practices.single()
        assertEquals("space-1", practice.groupId)
        assertEquals("Sera", practice.groupName)
    }

    @Test fun `without types the feed sends none`() = runTest {
        reply()
        spaces.practices("en", skip = 0, limit = 20, includeUnfollowed = true)
        val request = server.takeRequest()
        assertFalse("types" in request.url.queryParameterNames)
        assertEquals("true", request.query("include_unfollowed"))
    }

    @Test fun `one space's chant books ask for that space`() = runTest {
        reply()
        spaces.practices("en", skip = 0, limit = 20, groupId = "space-1", types = listOf(GroupPracticeType.COLLECTION))
        val request = server.takeRequest()
        assertEquals(listOf("collection"), request.url.queryParameterValues("types"))
        assertEquals("space-1", request.query("space_id"))
    }

    // Posts and comments

    @Test fun `a new comment is unwrapped, and a reply names its parent`() = runTest {
        reply("""{"comment":{"id":"c1","text":"Sadhu"}}""")
        reply("""{"id":"c2","text":"Sadhu"}""")
        assertEquals("c1", parseConnectPostComment(posts.createComment("p1", "Sadhu", parentCommentId = " ")).id)
        assertEquals("c2", parseConnectPostComment(posts.createComment("p1", "Sadhu", parentCommentId = "c1")).id)
        assertEquals("""{"text":"Sadhu"}""", server.takeRequest().body?.utf8())
        assertEquals("""{"text":"Sadhu","parent_comment_id":"c1"}""", server.takeRequest().body?.utf8())
    }

    @Test fun `an update that echoes the post returns it, an empty answer returns null`() = runTest {
        reply("""{"id":"p1","caption":"New"}""")
        reply("", 200)
        server.enqueue(MockResponse.Builder().code(204).build())
        assertEquals("p1", parseConnectPost(posts.updatePost("g1", "p1", "New", "PUBLISHED")!!).id)
        assertNull(posts.updatePostMedia("g1", "p1", buildJsonObject { put("media", "[]") }))
        assertNull(posts.updatePostLinks("g1", "p1", buildJsonObject { put("links", "[]") }))
        server.takeRequest().let {
            assertEquals("PATCH", it.method)
            assertEquals("/api/v1/cms/author/groups/g1/posts/p1", it.url.encodedPath)
            assertEquals("""{"caption":"New","status":"PUBLISHED"}""", it.body?.utf8())
        }
        assertEquals("/api/v1/cms/author/groups/g1/posts/p1/media", server.takeRequest().url.encodedPath)
        assertEquals("/api/v1/cms/author/groups/g1/posts/p1/links", server.takeRequest().url.encodedPath)
    }

    @Test fun `liking and unliking a post and a comment`() = runTest {
        repeat(4) { server.enqueue(MockResponse.Builder().code(204).build()) }
        posts.like("p1", liked = true)
        posts.like("p1", liked = false)
        posts.likeComment("c1", liked = true)
        posts.likeComment("c1", liked = false)
        listOf(
            "POST /api/v1/groups/author/posts/p1/likes",
            "DELETE /api/v1/groups/author/posts/p1/likes",
            "POST /api/v1/groups/author/comments/c1/likes",
            "DELETE /api/v1/groups/author/comments/c1/likes",
        ).forEach { expected ->
            val request = server.takeRequest()
            assertEquals(expected, "${request.method} ${request.url.encodedPath}")
        }
    }

    // Accumulators

    @Test fun `accumulator members sort by today or total`() = runTest {
        reply()
        reply()
        accumulators.members("a1", skip = 0, limit = 20, sortBy = GroupAccumulatorMemberSort.TODAY)
        accumulators.members("a1", skip = 20, limit = 20, sortBy = GroupAccumulatorMemberSort.TOTAL)
        server.takeRequest().let {
            assertEquals("/api/v1/group-accumulators/a1/members", it.url.encodedPath)
            assertEquals("today", it.query("sort_by"))
        }
        assertEquals("total", server.takeRequest().query("sort_by"))
    }

    @Test fun `a space's accumulators are listed in the language asked`() = runTest {
        reply("""{"accumulators":[{"id":"a1"}],"total":1}""")
        val page = parseGroupAccumulatorsPage(accumulators.list("g1", skip = 0, limit = 20, language = "bo"))
        val request = server.takeRequest()
        assertEquals("/api/v1/group-accumulators/g1/accumulators", request.url.encodedPath)
        assertEquals(mapOf("skip" to "0", "limit" to "20", "language" to "bo"), request.queries())
        assertEquals("a1", page.accumulators.single().id)
    }
}
