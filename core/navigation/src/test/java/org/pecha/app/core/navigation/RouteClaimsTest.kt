package org.pecha.app.core.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class RouteClaimsTest {
    @Test
    fun aClaimedRouteNoLongerGetsThePlaceholder() {
        val claims = RouteClaims()
        claims.claim(AppRoutes.LOGIN)
        claims.claim(AppRoutes.ONBOARDING)
        assertEquals(setOf(AppRoutes.LOGIN, AppRoutes.ONBOARDING), claims.patterns)
        assertEquals(AppRoutes.all.size - 2, claims.unclaimed().size)
        assertFalse(claims.unclaimed().any { it.pattern == AppRoutes.LOGIN })
    }

    @Test
    fun twoGraphsCannotDrawTheSameRoute() {
        val claims = RouteClaims()
        claims.claim(AppRoutes.LOGIN)
        assertThrows(IllegalArgumentException::class.java) { claims.claim(AppRoutes.LOGIN) }
    }

    @Test
    fun aRouteMustBeInFluttersTable() {
        assertThrows(IllegalArgumentException::class.java) { RouteClaims().claim("/not-a-route") }
    }

}
