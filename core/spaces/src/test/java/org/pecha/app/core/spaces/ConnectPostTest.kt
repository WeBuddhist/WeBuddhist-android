package org.pecha.app.core.spaces

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ported from Flutter `connect_post_liker_model_test.dart`,
 * `group_post_permission_test.dart` and the community-comment cases of
 * `display_name_priority_test.dart`, plus Android cases.
 */
class ConnectPostTest {
    // Likers

    @Test fun `likers read the display name and avatar`() {
        val page = parseConnectPostLikersPage(
            json(
                """{"likes":[{"user_id":"u1","first_name":"Pema","last_name":"Lhamo","display_name":"pema ✿","avatar_url":"https://example.com/a.jpg",
                "created_at":"2026-12-01T00:00:00Z"},{"user_id":"u2","first_name":"tashi","last_name":"dorje"}],"skip":0,"limit":20,"total":5}""",
            ),
        )
        assertEquals("pema ✿", page.likers.first().user.displayName)
        assertEquals("https://example.com/a.jpg", page.likers.first().user.avatarUrl)
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), page.likers.first().createdAt)
        assertEquals("Tashi Dorje", page.likers.last().user.displayName)
        assertTrue(page.hasMore)
    }

    @Test fun `likers never fall back to the email`() {
        val page = parseConnectPostLikersPage(json("""{"likes":[{"user_id":"u1","user_email":"pema@example.com"}]}"""))
        assertEquals("User", page.likers.single().user.displayName)
        assertEquals("", page.likers.single().user.email)
        assertEquals(1, page.total)
        assertFalse(page.hasMore)
    }

    // Post permission

    private fun permission(role: String? = null, isSuperAdmin: Boolean = false) =
        GroupPostPermission(groupId = "g1", role = role, isSuperAdmin = isSuperAdmin)

    @Test fun `ADMIN and OWNER roles are group admins`() {
        assertTrue(permission("ADMIN").isGroupAdmin)
        assertTrue(permission("admin").isGroupAdmin)
        assertTrue(permission("OWNER").isGroupAdmin)
        assertTrue(permission(" owner ").isGroupAdmin)
    }

    @Test fun `author, viewer and missing roles are not group admin`() {
        listOf(null, "AUTHOR", "VIEWER", "MEMBER", "  ").forEach { assertFalse(it.toString(), permission(it).isGroupAdmin) }
    }

    @Test fun `a platform super admin without the ADMIN role is not group admin`() {
        assertFalse(permission(isSuperAdmin = true).isGroupAdmin)
    }

    @Test fun `permission parses as the spec sends it`() {
        val p = parseGroupPostPermission(json("""{"group_id":"g1","has_permission":true,"can_create_content":false,"role":"AUTHOR","is_super_admin":false}"""))
        assertTrue(p.hasPermission)
        assertFalse(p.canCreateContent)
        assertEquals("AUTHOR", p.role)
        assertNull(p.authorId)
    }

    // Comments

    private fun comment(user: String) = parseConnectPostComment(json("""{"id":"c1","post_id":"p1","text":"Sadhu","user":$user}"""))

    @Test fun `a comment shows its author by display name, as typed`() {
        // Not re-capitalised: it is the name its owner chose.
        assertEquals("ani pema", comment("""{"first_name":"tenzin","last_name":"dhakar","display_name":" ani pema ","email":"tenzin@example.com"}""").user.displayName)
    }

    @Test fun `without one, first and last name, then the email name`() {
        assertEquals("Tenzin Dhakar", comment("""{"first_name":"tenzin","last_name":"dhakar","display_name":null,"email":"tenzin@example.com"}""").user.displayName)
        assertEquals("Pema.lhamo", comment("""{"email":"pema.lhamo@example.com"}""").user.displayName)
    }

    @Test fun `a comment without a user object uses user_email`() {
        val c = parseConnectPostComment(json("""{"id":"c1","user_email":"dawa@example.com","parent_comment_id":" "}"""))
        assertEquals("Dawa", c.user.displayName)
        assertEquals("dawa", c.user.mentionHandle)
        assertFalse(c.isReply)
    }

    @Test fun `a comment with nothing to go on is User`() {
        assertEquals("User", parseConnectPostComment(json("{}")).user.displayName)
        assertEquals("user", parseConnectPostComment(json("{}")).user.mentionHandle)
    }

    @Test fun `comments page reads replies and likes`() {
        val page = parseConnectPostCommentsPage(
            json("""{"comments":[{"id":"c2","post_id":"p1","parent_comment_id":"c1","like_count":3,"liked_by_me":true,"created_at":"2026-12-01T00:00:00Z"}]}"""),
        )
        val c = page.comments.single()
        assertTrue(c.isReply)
        assertEquals(3, c.likeCount)
        assertTrue(c.likedByMe)
        assertEquals(1, page.limit)
        assertFalse(page.hasMore)
    }

    // Posts

    @Test fun `a post sorts its media and links by display order`() {
        val post = parseConnectPost(
            json(
                """{"id":"p1","group_id":"g1","caption":"Hi","status":"PUBLISHED","published_at":"2026-12-01T00:00:00Z",
                "media":[{"id":"m2","media_type":"image","url":"b","display_order":2,"media_key":"k2"},{"id":"m1","media_type":"VIDEO","url":"a","display_order":1}],
                "links":[{"id":"l2","type":"web","url":"y","display_order":5},{"id":"l1","type":"web","url":"x","display_order":0}],
                "like_count":4,"liked_by_me":true}""",
            ),
        )
        assertEquals(listOf("m1", "m2"), post.media.map { it.id })
        assertFalse(post.media.first().isImage)
        assertTrue(post.media.last().isImage)
        assertEquals("k2", post.media.last().mediaKey)
        assertEquals(listOf("l1", "l2"), post.links.map { it.id })
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), post.publishedAt)
        assertEquals(4, post.likeCount)
        assertTrue(post.likedByMe)
    }

    @Test fun `a post with a null caption and media url falls back to empty`() {
        val post = parseConnectPost(json("""{"id":"p1","caption":null,"media":[{"id":"m1","url":null}]}"""))
        assertEquals("", post.caption)
        assertEquals("", post.media.single().url)
        assertEquals("", post.creatorName)
    }

    @Test fun `posts page defaults limit and total to its size`() {
        val page = parseConnectPostsPage(json("""{"posts":[{"id":"p1"},{"id":"p2"},"bad"]}"""))
        assertEquals(2, page.posts.size)
        assertEquals(2, page.limit)
        assertEquals(2, page.total)
        assertFalse(page.hasMore)
    }
}
