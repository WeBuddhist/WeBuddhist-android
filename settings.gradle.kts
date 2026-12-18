pluginManagement {
    includeBuild("build-logic")
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The Airbridge SDK only.
        maven("https://sdk-download.airbridge.io/maven") {
            content { includeGroup("io.airbridge") }
        }
    }
}

rootProject.name = "WeBuddhist"
include(":app")

// Core: one module per area. Features depend on core, never on each other.
include(":core:common")
include(":core:network")
include(":core:auth")
include(":core:migration")
include(":core:theme")
include(":core:l10n")
include(":core:ui")
include(":core:navigation")
include(":core:deeplink")
include(":core:share")
include(":core:traditions")
include(":core:realtime")
include(":core:cache")
include(":core:spaces")
include(":core:chat")
include(":core:timer")
include(":core:practice")
include(":core:mala")
include(":core:plans")
include(":core:library")
include(":core:texts")
include(":core:reader")
include(":core:notifications")
include(":core:analytics")
include(":core:testing")

// Features: one module per Flutter slice (lib/features/<name>).
include(":feature:auth")
include(":feature:onboarding")
include(":feature:home")
include(":feature:practice")
include(":feature:connect")
include(":feature:more")
include(":feature:learn")
