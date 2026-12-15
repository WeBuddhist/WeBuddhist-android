package org.pecha.app.feature.auth

import org.pecha.app.core.navigation.AppRoutes
import org.pecha.app.core.navigation.FeatureRoutes
import org.pecha.app.feature.auth.ui.LoginPage

/** The sign-in routes. The sheets (drawer, guest name, phone) draw over every route; `:app` hosts them. */
fun FeatureRoutes.authGraph() {
    screen(AppRoutes.LOGIN) { LoginPage() }
}
