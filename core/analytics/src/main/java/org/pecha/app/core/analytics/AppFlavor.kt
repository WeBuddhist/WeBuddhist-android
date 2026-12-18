package org.pecha.app.core.analytics

/**
 * `dev`, `staging` or `prod` from the `ENVIRONMENT` value (`development`,
 * `staging`, `production`), as Flutter's `Env.appFlavor` derives it. Sent as
 * `app_flavor` so dashboards filter both apps the same way.
 */
fun appFlavorOf(environment: String): String {
    val env = environment.lowercase()
    return when {
        "prod" in env -> "prod"
        "stag" in env -> "staging"
        else -> "dev"
    }
}
