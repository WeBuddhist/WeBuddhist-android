package org.pecha.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter test/core/config/protected_routes_*_test.dart. */
class ProtectedRoutesTest {
    private val v2 = ProtectedRoutes.V2

    private fun protected(vararg paths: String) = paths.forEach { assertTrue(it, ProtectedRoutes.isProtected(it)) }

    private fun optional(vararg paths: String) = paths.forEach { assertTrue(it, ProtectedRoutes.isOptional(it)) }

    @Test
    fun `v2 chant books are protected`() {
        val base = "$v2/chant-collections"
        protected(base, "$base/images", "$base/c1", "$base/c1/items", "$base/c1/items/i1", "$base/c1/completions", "$base/c1/completions/days")
    }

    @Test
    fun `v2 chat routes send the token`() = protected("$v2/chat/rooms", "$v2/chat/rooms/r1/read")

    @Test
    fun `v2 event participation sends the token`() = protected("$v2/events/e1/participants", "$v2/events/e1/participants/me")

    @Test
    fun `v2 event list and detail, and v1 today, are optional`() = optional("$v2/events", "$v2/events/e1", "/events/today")

    @Test
    fun `feedback and text requests are protected, not optional`() {
        protected("/feedback", "/text-requests")
        assertFalse(ProtectedRoutes.isOptional("/feedback"))
        assertFalse(ProtectedRoutes.isOptional("/text-requests"))
    }

    @Test
    fun `mala appearance routes always send the token`() = protected("$v2/mantras/m1/images", "$v2/users/me/mantras/m1/appearance")

    @Test
    fun `mala request routes always send the token, the public feed is not caught`() {
        val space = "$v2/spaces/127792ce"
        protected("$space/mala-requests", "$space/mala-requests/images", "$space/mala-requests/r1")
        assertFalse(ProtectedRoutes.isProtected("$v2/spaces/feed"))
    }

    @Test
    fun `poems feed is optional, a single poem is public`() {
        optional("/poems")
        assertFalse(ProtectedRoutes.isProtected("/poems"))
        assertFalse(ProtectedRoutes.isOptional("/poems/p1"))
        assertFalse(ProtectedRoutes.isProtected("/poems/p1"))
    }

    @Test
    fun `verse of the day`() {
        optional("/verse-of-day/today", "/verse-of-day/v1/comments", "/verse-of-day/v1/comments/c1")
        assertFalse(ProtectedRoutes.isProtected("/verse-of-day/today"))
        assertFalse(ProtectedRoutes.isProtected("/verse-of-day/v1/comments"))
        protected("/verse-of-day/v1/likes", "/verse-of-day/comments/c1", "/verse-of-day/v1/likes/users", "/verse-of-day/comments/c1/likes")
    }

    @Test
    fun `prefix patterns catch users me and chat`() = protected("/users/me/language", "/chat/rooms", "/chat/groups/g1/messages")

    @Test
    fun `request paths map to the list's form`() {
        assertEquals("/users/me", ProtectedRoutes.apiPath("/api/v1/users/me"))
        assertEquals("$v2/spaces", ProtectedRoutes.apiPath("/api/v2/spaces"))
        assertNull(ProtectedRoutes.apiPath("/texts/123"))
    }
}
