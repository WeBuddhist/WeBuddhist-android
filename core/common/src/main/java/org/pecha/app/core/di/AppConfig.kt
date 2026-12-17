package org.pecha.app.core.di

/**
 * The build's settings that modules need: the environment's backend and keys
 * (from `env/<env>.properties`, as `BuildConfig` fields in `:app`) and
 * whether this is a debug build. `:app` provides the one instance, so no
 * library module reads `:app`'s `BuildConfig`.
 */
data class AppConfig(
    /** `dev`, `staging` or `prod`: keys the stored session, as Flutter does. */
    val environment: String,
    /** The API base, ending in `/api/v1`. */
    val baseApiUrl: String,
    val libraryApiUrl: String,
    val libraryApiKey: String,
    /** The library tag every chant carries; blank when the build has none, and the chant list then fails to load. */
    val libraryChantsTagId: String,
    val learnTabEnabled: Boolean,
    val debug: Boolean,
    /** Google sign-in's server client id (`default_web_client_id` from `google-services.json`). */
    val googleWebClientId: String,
)
