package org.pecha.app.core.spaces

import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

/** Ported from Flutter `group_profile_model_test.dart` and `group_member_model_test.dart`, plus Android cases. */
class GroupProfileTest {
    private fun profile(tradition: String? = null) =
        parseGroupProfile(json("""{"id":"g1","group_type":"COMMUNITY","is_public":true${tradition?.let { ""","tradition":$it""" }.orEmpty()}}"""))

    @Test fun `reads the space's tradition code from the profile`() {
        val p = profile("""{"id":"t1","code":"pali","name":"Theravada"}""")
        assertEquals("pali", p.traditionCode)
        assertTrue(p.isTheravada)
    }

    @Test fun `another tradition is not Theravada`() {
        val p = profile("""{"id":"t2","code":"tibetan","name":"Vajrayana"}""")
        assertEquals("tibetan", p.traditionCode)
        assertFalse(p.isTheravada)
    }

    @Test fun `a profile with no tradition is not Theravada`() {
        assertNull(profile().traditionCode)
        assertFalse(profile().isTheravada)
        assertNull(profile("\"pali\"").traditionCode)
    }

    @Test fun `copy keeps the tradition`() {
        assertTrue(profile("""{"code":"pali"}""").copy(isFollowing = true).isTheravada)
    }

    // Android cases

    @Test fun `reads metadata, counts and the v2 space_type`() {
        val p = parseGroupProfile(
            json(
                """{"id":"g1","slug":"s","space_type":"PAGE","metadata":{"title":"T","sub_title":"S","description_long":"L"},
                "tags":["a",1,null],"social_links":[{"id":"l","platform":"x","url":"u"},"bad"],"follower_count":4,"joiner_count":2.0,
                "my_join_request_status":"pending"}""",
            ),
        )
        assertEquals(GroupType.PAGE, p.groupType)
        assertEquals("T", p.title)
        assertEquals("L", p.descriptionLong)
        assertEquals(listOf("a", "1"), p.tags)
        assertEquals(1, p.socialLinks.size)
        assertEquals(4, p.memberOrFollowerCount)
        assertEquals(2, p.joinerCount)
        assertEquals(GroupJoinRequestStatus.PENDING, p.myJoinRequestStatus)
    }

    @Test fun `metadata sent per language picks the asked one, then English, then the first`() {
        val body = json("""{"id":"g1","metadata":[{"language":"bo","title":"བོད"},{"language":"en","title":"English"}]}""")
        assertEquals("བོད", parseGroupProfile(body, "bo").title)
        assertEquals("English", parseGroupProfile(body, "zh").title)
        assertEquals("བོད", parseGroupProfile(json("""{"id":"g1","metadata":[{"language":"bo","title":"བོད"}]}"""), "zh").title)
    }

    @Test fun `an empty body falls back to empty values`() {
        val p = parseGroupProfile(json("{}"))
        assertEquals("", p.id)
        assertEquals(GroupType.COMMUNITY, p.groupType)
        assertTrue(p.isPrivateCommunity)
        assertTrue(p.series.isEmpty())
    }

    @Test fun `series read dates and the three-way group enrolment`() {
        val p = parseGroupProfile(
            json(
                """{"id":"g1","series":[
                {"id":"s1","metadata":{"title":"A"},"start_date":"2026-12-03T01:30:00Z","is_group_enrolled":1,"image":{"thumbnail":"t"}},
                {"id":"s2","is_group_enrolled":"false"},
                {"id":"s3","is_group_enrolled":null}]}""",
            ),
        )
        val (a, b, c) = p.series
        assertEquals("A", a.title)
        assertEquals(Instant.parse("2026-12-03T01:30:00Z"), a.startDate)
        assertEquals("t", a.image?.thumbnail)
        assertEquals(true, a.isGroupEnrolled)
        assertEquals(false, b.isGroupEnrolled)
        assertNull(c.isGroupEnrolled)
    }

    @Test fun `member count changes follow the space type and never go below zero`() {
        val community = GroupProfile(id = "g", joinerCount = 1, memberCount = 1)
        assertEquals(0, community.withMemberCountDelta(-2).joinerCount)
        assertEquals(2, community.withMemberCountDelta(1).memberCount)
        val page = GroupProfile(id = "g", groupType = GroupType.PAGE, followerCount = 3)
        assertEquals(4, page.withMemberCountDelta(1).followerCount)
        assertEquals(0, page.withMemberCountDelta(1).joinerCount)
    }

    // Members

    @Test fun `parses user id and admin role`() {
        val m = parseGroupMember(
            json("""{"user_id":"c9957b3d","username":"pema","fullname":"Pema Chödrön","avatar_url":"https://example.com/a.webp","role":"admin"}"""),
        )
        assertEquals("c9957b3d", m.userId)
        assertEquals("pema", m.username)
        assertTrue(m.isAdmin)
        assertFalse(m.isOwner)
        assertFalse(m.canBeRemovedByAdmin)
    }

    @Test fun `the owner is admin-tier and cannot be removed`() {
        val m = parseGroupMember(json("""{"user_id":"owner-1","username":"rinpoche","fullname":"Rinpoche","role":"OWNER"}"""))
        assertTrue(m.isOwner)
        assertTrue(m.isAdmin)
        assertFalse(m.canBeRemovedByAdmin)
    }

    @Test fun `a member without id or role cannot be removed yet`() {
        val m = parseGroupMember(json("""{"username":"ani","fullname":"Ani Tenzin","avatar_url":"","role":null}"""))
        assertEquals("", m.userId)
        assertNull(m.avatarUrl)
        assertFalse(m.isAdmin)
        assertFalse(m.canBeRemovedByAdmin)
    }

    @Test fun `a regular member with an id can be removed`() {
        assertTrue(parseGroupMember(json("""{"user_id":"u1","username":"dipa","fullname":"Dipa Ma","role":"MEMBER"}""")).canBeRemovedByAdmin)
    }

    @Test fun `displayName prefers display_name over fullname`() {
        val m = parseGroupMember(json("""{"username":"tenzin","fullname":"Tenzin Dorje","display_name":"  tenz  "}"""))
        assertEquals("tenz", m.userDisplayName)
        assertEquals("tenz", m.displayName)
    }

    @Test fun `displayName falls back to fullname when display_name is missing or blank`() {
        val missing = parseGroupMember(json("""{"username":"tenzin","fullname":"Tenzin Dorje"}"""))
        val blank = parseGroupMember(json("""{"username":"tenzin","fullname":"Tenzin Dorje","display_name":"   "}"""))
        assertNull(missing.userDisplayName)
        assertEquals("Tenzin Dorje", missing.displayName)
        assertNull(blank.userDisplayName)
        assertEquals("Tenzin Dorje", blank.displayName)
    }

    @Test fun `displayName falls back to username when both names are empty`() {
        assertEquals("tenzin", parseGroupMember(json("""{"username":"tenzin","fullname":"","display_name":null}""")).displayName)
    }

    @Test fun `members page reads the list and says whether there is more`() {
        val page = parseGroupMembersPage(json("""{"list":[{"user_id":"u1","fullname":"A"}],"skip":0,"limit":1,"total_members":3}"""))
        assertEquals(1, page.members.size)
        assertTrue(page.hasMore)
    }

    @Test fun `roles that may create content`() {
        assertTrue(GroupMemberRole.canCreateContent(" author "))
        assertTrue(GroupMemberRole.canCreateContent("ADMIN"))
        assertFalse(GroupMemberRole.canCreateContent("VIEWER"))
        assertNull(GroupMemberRole.normalize("  "))
    }
}
