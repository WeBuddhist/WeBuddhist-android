package org.pecha.app.core.analytics.appopen

import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** The names PostHog's SDKs used. Reports query them by name; keep them. */
object AppLifecycleEvents {
    const val INSTALLED = "Application Installed"
    const val UPDATED = "Application Updated"
    const val OPENED = "Application Opened"
    const val BACKGROUNDED = "Application Backgrounded"
}

/** Version name and build number of the running app. */
data class AppBuildInfo(val version: String, val build: String)

/** Whether any of the app's screens is visible (ProcessLifecycleOwner `ON_START` / `ON_STOP`). */
enum class AppVisibility { FOREGROUND, BACKGROUND }

/**
 * Sends Application Installed / Updated / Opened / Backgrounded only when the
 * app is actually shown, in place of PostHog's automatic lifecycle events,
 * which also fire for starts with no screen (Flutter `AppOpenAnalytics`).
 *
 * The UI counts as shown on the first [AppVisibility.FOREGROUND]: the process
 * lifecycle reaching STARTED. A process started for a push, an alarm or a
 * background job never gets there; one that did gets it when the person
 * opens the app, and that becomes the process's first open. A dialog over
 * the app does not stop it, so it is not an open.
 */
class AppOpenAnalytics(
    private val store: AppOpenStore,
    private val current: AppBuildInfo?,
    private val capture: suspend (event: String, properties: Map<String, Any>) -> Unit,
    private val onFirstOpen: suspend () -> Unit,
) {
    private var hasOpened = false
    private var inBackground = false

    /** Starts following [lifecycle] (ProcessLifecycleOwner's), and counts an app that is already in the foreground. */
    fun attach(lifecycle: Lifecycle, scope: CoroutineScope) {
        // One consumer, so each change is handled after the previous one has finished.
        val changes = Channel<AppVisibility>(Channel.UNLIMITED)
        scope.launch { for (change in changes) handle(change) }
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    changes.trySend(AppVisibility.FOREGROUND)
                }

                override fun onStop(owner: LifecycleOwner) {
                    changes.trySend(AppVisibility.BACKGROUND)
                }
            },
        )
    }

    /** Handles one change. Not thread-safe: [attach] calls it from a single coroutine. */
    suspend fun handle(change: AppVisibility) {
        when (change) {
            AppVisibility.FOREGROUND -> when {
                !hasOpened -> {
                    hasOpened = true
                    inBackground = false
                    firstOpen()
                }
                inBackground -> {
                    inBackground = false
                    send(AppLifecycleEvents.OPENED, mapOf("from_background" to true))
                }
            }
            AppVisibility.BACKGROUND -> if (hasOpened && !inBackground) {
                inBackground = true
                send(AppLifecycleEvents.BACKGROUNDED, emptyMap())
            }
        }
    }

    private suspend fun firstOpen() {
        try {
            if (current != null) sendInstallOrUpdate(current)
            send(
                AppLifecycleEvents.OPENED,
                buildMap {
                    put("from_background", false)
                    if (current != null) {
                        put("version", current.version)
                        put("build", buildValue(current.build))
                    }
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Recording the app open failed: ${e.javaClass.name}")
        } finally {
            onFirstOpen()
        }
    }

    private suspend fun sendInstallOrUpdate(current: AppBuildInfo) {
        val lastBuild = store.getString(BUILD_KEY)
        val lastVersion = store.getString(VERSION_KEY)
        val existingInstall = store.getBool(EXISTING_INSTALL_KEY) ?: false

        val props = mutableMapOf<String, Any>()
        val event = when {
            lastBuild == null -> if (existingInstall) AppLifecycleEvents.UPDATED else AppLifecycleEvents.INSTALLED
            lastBuild != current.build -> {
                if (lastVersion != null) props["previous_version"] = lastVersion
                props["previous_build"] = buildValue(lastBuild)
                AppLifecycleEvents.UPDATED
            }
            else -> null
        }
        if (event != null) {
            props["version"] = current.version
            props["build"] = buildValue(current.build)
            send(event, props)
        }

        store.setString(VERSION_KEY, current.version)
        store.setString(BUILD_KEY, current.build)
        if (existingInstall) store.remove(EXISTING_INSTALL_KEY)
    }

    private suspend fun send(event: String, properties: Map<String, Any>) {
        try {
            capture(event, properties)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Capturing $event failed: ${e.javaClass.name}")
        }
    }

    companion object {
        private const val TAG = "AppOpenAnalytics"

        // Flutter's keys, in the same DataStore, so an update from it carries on.
        const val VERSION_KEY = "webuddhist.analytics.last_open_version"
        const val BUILD_KEY = "webuddhist.analytics.last_open_build"
        const val EXISTING_INSTALL_KEY = "webuddhist.analytics.existing_install"
        const val MIGRATED_KEY = "webuddhist.analytics.install_migrated"

        /** A numeric build goes out as a number, as both SDKs sent it. */
        fun buildValue(build: String): Any = build.toLongOrNull() ?: build

        /**
         * Seeds the store for installs from before this tracking, so they get
         * Application Updated rather than Installed. Must run before PostHog
         * is set up: from then on its stored version is this build's, which
         * would make a fresh install look like an update. Runs once; a failed
         * [probe] is left unmarked, so the next start tries again.
         */
        suspend fun migrate(store: AppOpenStore, probe: suspend () -> LegacyInstall?) {
            try {
                if (store.getBool(MIGRATED_KEY) == true) return
                if (store.getString(BUILD_KEY) == null) {
                    val legacy = probe()
                    val build = legacy?.build
                    if (build != null) {
                        store.setString(BUILD_KEY, build)
                        legacy.version?.let { store.setString(VERSION_KEY, it) }
                    } else if (legacy != null) {
                        store.setBool(EXISTING_INSTALL_KEY, true)
                    }
                }
                store.setBool(MIGRATED_KEY, true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Install migration failed: ${e.javaClass.name}")
            }
        }
    }
}
