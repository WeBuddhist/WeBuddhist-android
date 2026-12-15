package org.pecha.app.core.navigation

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Asks a guest to sign in (Flutter `LoginDrawer.show`), for features that
 * need an account. `:feature:auth` draws the sheet; other features only
 * see this, so they don't depend on it.
 */
fun interface SignInPrompt {
    /** Shows the sign-in sheet; [feature] says what asked, for analytics. */
    fun showLoginDrawer(feature: String)
}

val LocalSignInPrompt = staticCompositionLocalOf<SignInPrompt> { error("No SignInPrompt: the app's NavHost provides it") }
