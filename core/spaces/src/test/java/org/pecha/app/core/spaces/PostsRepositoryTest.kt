package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.cache.FakeScreenCacheDao
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.Failure
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NetworkFailure
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.NotFoundFailure
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.PartialPostUpdateFailure
import org.pecha.app.core.error.ServerException
import org.pecha.app.core.error.ServerFailure
import org.pecha.app.core.error.UnknownFailure
import org.pecha.app.core.realtime.FakeRealtimeSession
import org.pecha.app.core.realtime.FakeRealtimeSignals
import org.pecha.app.core.realtime.LiveSignals
import org.pecha.app.core.realtime.SignalFields
import org.pecha.app.core.realtime.SignalPaths

/**
 * Ported from Flutter `group_post_repository_impl_test.dart` (partial
 * updates) and `connect_repository_get_post_test.dart`, plus request bodies,
 * stored first pages and the comments signal.
 */
class PostsRepositoryTest {
    private val remote = FakePostsRemote()
    private val dao = FakeScreenCacheDao()
    private val signals = FakeRealtimeSignals()

    private fun TestScope.repository() = PostsRepository(
        remote = remote,
        store = ScreenCacheStore(dao, backgroundScope),
        live = LiveSignals(signals, FakeRealtimeSession(signedIn = true)),
        currentUserId = { "u1" },
    )

    private fun <T> Outcome<T>.failure(): Failure = (this as Outcome.Error).failure

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    // Partial updates

    private val media = listOf(GroupPostMediaRequest(mediaKey = "k", displayOrder = 1))
    private val links = listOf(GroupPostLinkRequest(type = "WEB", url = "https://x.y", displayOrder = 1))

    private fun failOn(vararg parts: String) {
        if ("caption" in parts) remote.onUpdatePost = { _, _ -> throw ServerException("caption failed") }
        if ("media" in parts) remote.onUpdatePostMedia = { throw ServerException("media failed") }
        if ("links" in parts) remote.onUpdatePostLinks = { throw ServerException("links failed") }
    }

    private fun updateCalls() = remote.calls.map { it.substringBefore(' ') }

    @Test fun `reports which parts persisted when a later request fails`() = runTest {
        failOn("links")
        val failure = repository().updatePost("g1", "p1", caption = "hi", media = media, links = links).failure() as PartialPostUpdateFailure
        assertTrue(failure.captionSaved)
        assertTrue(failure.mediaSaved)
        assertFalse(failure.linksSaved)
        assertEquals(listOf("updatePost", "updatePostMedia", "updatePostLinks"), updateCalls())
    }

    @Test fun `stops at the first failure`() = runTest {
        failOn("media")
        val failure = repository().updatePost("g1", "p1", caption = "hi", media = media, links = links).failure() as PartialPostUpdateFailure
        assertTrue(failure.captionSaved)
        assertFalse(failure.mediaSaved)
        assertFalse(failure.linksSaved)
        assertEquals(listOf("updatePost", "updatePostMedia"), updateCalls())
    }

    @Test fun `returns a plain failure when nothing persisted`() = runTest {
        failOn("caption")
        val failure = repository().updatePost("g1", "p1", caption = "hi", media = media).failure()
        assertTrue(failure is ServerFailure)
        assertEquals(listOf("updatePost"), updateCalls())
    }

    @Test fun `succeeds with null when every request returns no body`() = runTest {
        assertNull(repository().updatePost("g1", "p1", caption = "hi").value())
    }

    @Test fun `succeeds with the last post the server echoed`() = runTest {
        remote.onUpdatePost = { _, _ -> json("""{"id":"p1","caption":"hi"}""") }
        val post = repository().updatePost("g1", "p1", caption = "hi", media = media).value()
        assertEquals("hi", post?.caption)
    }

    @Test fun `media and links go out as their full lists`() = runTest {
        var mediaBody: JsonObject? = null
        var linksBody: JsonObject? = null
        remote.onUpdatePostMedia = { mediaBody = it; null }
        remote.onUpdatePostLinks = { linksBody = it; null }
        repository().updatePost("g1", "p1", media = media, links = links)
        assertEquals(
            """{"media":[{"media_type":"IMAGE","media_key":"k","thumbnail_key":null,"width":null,"height":null,"duration_ms":null,"display_order":1}]}""",
            mediaBody.toString(),
        )
        assertEquals("""{"links":[{"type":"WEB","url":"https://x.y","display_order":1}]}""", linksBody.toString())
        // No caption given: no caption request.
        assertEquals(listOf("updatePostMedia", "updatePostLinks"), updateCalls())
    }

    @Test fun `a new post sends caption, status, date, media and links`() = runTest {
        var sent: JsonObject? = null
        remote.onCreatePost = { _, body -> sent = body; json("""{"id":"p9"}""") }
        val request = CreateGroupPostRequest(
            caption = "Morning prayers",
            publishedAt = Instant.parse("2026-12-16T05:00:00Z"),
            links = listOf(GroupPostLinkRequest(type = "WEB", url = "https://x.y", displayOrder = 1, label = "Site")),
        )
        assertEquals("p9", repository().createPost("g1", request).value().id)
        assertEquals(
            """{"caption":"Morning prayers","status":"PUBLISHED","published_at":"2026-12-16T05:00:00Z","media":[],""" +
                """"links":[{"type":"WEB","url":"https://x.y","label":"Site","display_order":1}]}""",
            sent.toString(),
        )
        assertEquals("""{"caption":"","status":"PUBLISHED","media":[],"links":[]}""", CreateGroupPostRequest().toJson().toString())
    }

    // One post

    @Test fun `a post is returned, with the id and language passed on`() = runTest {
        remote.onPost = { _, _ -> json("""{"id":"p1","group_name":"Sera Monastery"}""") }
        assertEquals("Sera Monastery", repository().post("p1", translationLanguage = "BO").value().groupName)
        assertEquals(listOf("post p1 BO"), remote.calls)
    }

    @Test fun `a post's failures map to their kinds, and anything else is unknown, not a crash`() = runTest {
        val repository = repository()
        remote.onPost = { _, _ -> throw NotFoundException("Post not found") }
        assertTrue(repository.post("p1").failure() is NotFoundFailure)
        remote.onPost = { _, _ -> throw NetworkException("No internet connection") }
        assertTrue(repository.post("p1").failure() is NetworkFailure)
        remote.onPost = { _, _ -> throw ServerException("down") }
        assertTrue(repository.post("p1").failure() is ServerFailure)
        remote.onPost = { _, _ -> throw IllegalStateException("bad shape") }
        assertTrue(repository.post("p1").failure() is UnknownFailure)
    }

    // Stored first pages

    @Test fun `the first posts page is stored per space, later pages are not`() = runTest {
        remote.onPosts = { _, skip -> json("""{"posts":[{"id":"p$skip"}],"total":40}""") }
        val repository = repository()
        repository.posts("g1", skip = 0, limit = 20)
        repository.posts("g1", skip = 20, limit = 20)
        assertEquals(listOf("p0"), repository.readStoredPosts("g1")?.posts?.map { it.id })
        assertEquals(setOf("v1:u:u1::group_posts:g1"), dao.entries.keys)
    }

    @Test fun `the permission is stored per space`() = runTest {
        remote.onPermission = { json("""{"group_id":"$it","has_permission":true,"can_create_content":true,"role":"ADMIN"}""") }
        val permission = repository().refreshPermission("g1").value()
        assertTrue(permission.canCreateContent)
        assertTrue(dao.entries.containsKey("v1:u:u1::group_post_permission:g1"))
    }

    // Comments

    @Test fun `a reply passes its parent on`() = runTest {
        remote.onCreateComment = { _, text, _ -> json("""{"id":"c2","text":"$text"}""") }
        assertEquals("Sadhu", repository().comment("p1", "Sadhu", parentCommentId = "c1").value().text)
        assertEquals(listOf("createComment p1 c1"), remote.calls)
    }

    @Test fun `comments are fetched again when someone comments`() = runTest {
        var round = 0
        remote.onComments = { _, _ -> round++; json("""{"comments":[{"id":"c$round"}],"total":1}""") }
        val seen = mutableListOf<List<String>>()
        val job = launch { repository().watchComments("g1", "p1", limit = 20).collect { seen += it.value().comments.map { c -> c.id } } }
        runCurrent()
        val path = SignalPaths.groupPost("g1", "p1")
        signals.emit(path, mapOf(SignalFields.COMMENTS_CHANGED_AT to Instant.ofEpochSecond(1)))
        runCurrent()
        signals.emit(path, mapOf(SignalFields.COMMENTS_CHANGED_AT to Instant.ofEpochSecond(2)))
        runCurrent()
        assertEquals(listOf(listOf("c1"), listOf("c2")), seen)
        assertTrue(dao.entries.containsKey("v1:u:u1:all:post_comments:p1"))
        job.cancel()
    }

    @Test fun `likes and unlikes go to the post or the comment`() = runTest {
        val repository = repository()
        repository.like("p1")
        repository.unlike("p1")
        repository.likeComment("c1")
        repository.unlikeComment("c1")
        assertEquals(listOf("like p1 true", "like p1 false", "likeComment c1 true", "likeComment c1 false"), remote.calls)
    }
}
