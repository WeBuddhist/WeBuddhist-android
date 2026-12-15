package org.pecha.app.feature.onboarding

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import org.pecha.app.core.navigation.AppRoutes
import org.pecha.app.core.navigation.FeatureRoutes
import org.pecha.app.core.theme.WbButton
import org.pecha.app.core.ui.PlaceholderPage
import org.pecha.app.feature.onboarding.domain.OnboardingStatus

/**
 * The onboarding route. A placeholder until the onboarding screens are
 * ported; in debug builds it can mark onboarding done.
 */
fun FeatureRoutes.onboardingGraph(status: OnboardingStatus, debug: Boolean) {
    screen(AppRoutes.ONBOARDING) {
        PlaceholderPage("Onboarding", "Onboarding is not built yet.") {
            if (debug) WbButton(onClick = status::markCompleted, modifier = Modifier.fillMaxWidth()) { Text("Continue to Home") }
        }
    }
}
