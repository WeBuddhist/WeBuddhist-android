package org.pecha.app.core.reader

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlin.coroutines.cancellation.CancellationException

/** The device's reader settings, as the sync sees them. */
interface ReaderSyncLocalStore {
    /** The current settings in their server shape, chant picks without their language. */
    suspend fun read(): ReaderSyncBlocks

    /** The content language the app is reading in. */
    suspend fun contentLanguage(): String

    suspend fun applyAppearance(appearance: JsonObject)

    suspend fun applyChant(chant: JsonObject)

    suspend fun applyListLanguage(language: String?)
}

/**
 * The two notes the sync keeps on the device (Flutter
 * `reader_settings_owner` and `reader_settings_synced`).
 */
interface ReaderSyncMarks {
    /** The account the device's settings last synced with. */
    suspend fun owner(): String?

    /** [ReaderSyncBlocks.encode] of what the server was last known to hold. */
    suspend fun synced(): String?

    suspend fun saveMarks(owner: String, synced: String)
}

/**
 * Keeps the reader's synced settings on the server, so they survive a
 * reinstall or a new device (Flutter `ReaderSettingsSync`). Signed-in
 * accounts only; guests stay on the device.
 *
 * There is no "dirty" flag: the last value known to be on the server is
 * stored ([ReaderSyncMarks]), and anything local that differs from it is what
 * needs saving. A save lost to a killed app or a dropped connection is found
 * again at the next change, reconnect or launch.
 *
 * Work runs one step at a time in [scope], so two saves cannot overwrite each
 * other's `reader` object.
 */
class ReaderSettingsSync(
    private val remote: UserSettingsRemote,
    private val local: ReaderSyncLocalStore,
    private val marks: ReaderSyncMarks,
    private val scope: CoroutineScope,
    /** How long a change waits for the next, so dragging through sizes makes one save. */
    private val debounceMillis: Long = 2_000,
    /** How long signing out waits for a last save. */
    private val signOutTimeoutMillis: Long = 3_000,
) {
    private class Session(
        val userId: String,
        /** What the server is known to hold. A local value that differs is unsaved. */
        var synced: ReaderSyncBlocks,
        /** The server's whole `reader` object, sent back with each change: a `reader` sent without its other contexts deletes them. */
        var reader: JsonObject,
        var schemaVersion: JsonElement?,
    )

    private val lock = Any()
    private var userId: String? = null
    private var session: Session? = null
    private var closed = false

    /** Bumped on every sign-in and sign-out, so work for the previous account does not finish under the next. */
    private var epoch = 0
    private var debounce: Job? = null
    private var last: Job = Job().apply { complete() }

    /** The account signed in, or null for a guest or nobody. */
    fun setSignedIn(userId: String?) {
        val id = userId?.takeIf { it.isNotEmpty() }
        synchronized(lock) {
            if (id == this.userId) return
            this.userId = id
            epoch++
            debounce?.cancel()
            session = null
        }
        if (id != null) enqueue(::startSession)
    }

    /** A setting may have changed; saves it shortly if it did. */
    fun onLocalChanged() {
        synchronized(lock) {
            if (session == null) return
            debounce?.cancel()
            debounce = scope.launch {
                delay(debounceMillis)
                enqueuePush()
            }
        }
    }

    /** The connection is back: finishes whatever could not happen without it. */
    fun onReconnected() {
        val starting = synchronized(lock) {
            if (userId == null) return
            session == null
        }
        if (starting) enqueue(::startSession) else enqueuePush()
    }

    /**
     * Saves any pending change while the token still works. Called just
     * before sign-out; never fails, and never holds sign-out up for long.
     */
    suspend fun flushBeforeSignOut() {
        val (session, epoch) = synchronized(lock) {
            debounce?.cancel()
            (session ?: return) to epoch
        }
        // Sign-out itself ends the epoch while this may still be queued; the
        // push outlives that, but not the sign-in after it.
        val job = enqueue { push(session, epoch, outlivesSignOut = true) }
        if (withTimeoutOrNull(signOutTimeoutMillis) { job.join() } == null) {
            Log.w(TAG, "Saving reader settings before sign-out timed out")
        }
    }

    fun close() {
        synchronized(lock) {
            closed = true
            debounce?.cancel()
        }
    }

    private fun enqueuePush() {
        val (session, epoch) = synchronized(lock) { (session ?: return) to epoch }
        enqueue { push(session, epoch) }
    }

    private fun enqueue(work: suspend () -> Unit): Job = synchronized(lock) {
        val previous = last
        scope.launch {
            previous.join()
            if (synchronized(lock) { closed }) return@launch
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // What failed still differs from what is stored as synced, so
                // the next change, reconnect or launch tries again.
                Log.w(TAG, "Reader settings sync failed: $e")
            }
        }.also { last = it }
    }

    private suspend fun startSession() {
        val (userId, epoch) = synchronized(lock) {
            if (session != null) return
            (userId ?: return) to epoch
        }
        val response = remote.fetch()
        if (stale(epoch)) return
        val preferences = response.preferences
        if (ReaderSyncBlocks.isNewerSchema(preferences)) {
            Log.w(TAG, "Reader settings use a newer format; not syncing")
            return
        }

        val owner = marks.owner()
        val synced = ReaderSyncBlocks.decode(marks.synced())
        val server = ReaderSyncBlocks.fromPreferences(preferences)
        val (language, blocks) = readLocal()
        // Picks saved before they carried their language count as made under the account's language.
        val plan = planReaderSettingsSync(
            userId = userId,
            owner = owner,
            synced = synced,
            local = blocks,
            server = server,
            serverHasSettings = ReaderSyncBlocks.hasSettings(preferences),
            languageMatches = languagesMatch(language, server.chantLanguage ?: response.contentLanguage),
        )

        // Each applied block is read back right after it is written, rather
        // than taken from the server: a setting this app does not recognise
        // reads as its default, and must not count as an edit. Reading it at
        // once, not after every block is written, keeps a change made
        // meanwhile to another block out of what counts as saved, so the
        // push below still sees it. Blocks going up keep the server's value,
        // so the push sees them as changed; the rest keep what the plan saw.
        var onServer = blocks.withBlocksFrom(server, plan.upload)
        suspend fun apply(block: ReaderSyncBlock, write: suspend () -> Unit) {
            if (block !in plan.apply) return
            write()
            onServer = onServer.withBlocksFrom(readLocal().second, listOf(block))
        }
        apply(ReaderSyncBlock.APPEARANCE) { local.applyAppearance(plan.target.appearance) }
        apply(ReaderSyncBlock.CHANT) { local.applyChant(plan.target.chantPicks) }
        apply(ReaderSyncBlock.LIST_LANGUAGE) { local.applyListLanguage(plan.target.listLanguage) }
        if (stale(epoch)) return

        val session = Session(
            userId = userId,
            synced = onServer,
            reader = ReaderSyncBlocks.objectOf(preferences[ReaderSyncBlocks.READER_KEY]),
            schemaVersion = preferences[ReaderSyncBlocks.SCHEMA_VERSION_KEY],
        )
        persist(session)
        synchronized(lock) {
            if (epoch != this.epoch) return
            this.session = session
        }
        push(session, epoch)
    }

    /**
     * Saves what differs from what [session] has synced. Queued work can run
     * after its account ([epoch]) signed out, so it stops before the request
     * and before claiming the device: with the next account signed in, the
     * request would carry their token. The push made at sign-out may outlive
     * the sign-out itself, but not the sign-in after it.
     */
    private suspend fun push(session: Session, epoch: Int, outlivesSignOut: Boolean = false) {
        fun stale() = synchronized(lock) { this.epoch - epoch > (if (outlivesSignOut) 1 else 0) }
        if (stale()) return
        val (language, local) = readLocal()
        if (stale()) return
        val changed = ReaderSyncBlock.entries.filter { !local.sameBlock(it, session.synced) }
        if (changed.isEmpty()) return

        // Dropping the chant picks deletes the server's, which is right only
        // when they are this language's. Another language's belong to another
        // device and stay; this device simply has none there.
        val sent = changed.filter { it != ReaderSyncBlock.CHANT || local.chant.isNotEmpty() || ownsServerChant(session, language) }
        if (sent.isNotEmpty()) {
            val response = remote.patchPreferences(changesFor(session, local, sent))
            if (stale()) return
            session.reader = ReaderSyncBlocks.objectOf(response.preferences[ReaderSyncBlocks.READER_KEY])
            session.schemaVersion = response.preferences[ReaderSyncBlocks.SCHEMA_VERSION_KEY]
        }
        session.synced = session.synced.withBlocksFrom(local, changed)
        persist(session)
    }

    private fun stale(epoch: Int) = synchronized(lock) { epoch != this.epoch }

    /** The device's content language and settings, the chant picks marked as made under it. */
    private suspend fun readLocal(): Pair<String, ReaderSyncBlocks> {
        val language = normalizeLanguage(local.contentLanguage())
        return language to local.read().withChantLanguage(language)
    }

    /** Only the blocks that changed, each one whole. A block with nothing left in it is deleted rather than saved empty. */
    private fun changesFor(session: Session, local: ReaderSyncBlocks, changed: List<ReaderSyncBlock>) = buildJsonObject {
        val version = (session.schemaVersion as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
        if (version != ReaderSyncBlocks.SCHEMA_VERSION.toDouble()) put(ReaderSyncBlocks.SCHEMA_VERSION_KEY, ReaderSyncBlocks.SCHEMA_VERSION)
        if (ReaderSyncBlock.APPEARANCE in changed) {
            put(ReaderSyncBlocks.APPEARANCE_KEY, if (local.appearance.isEmpty()) JsonNull else local.appearance)
        }
        if (ReaderSyncBlock.LIST_LANGUAGE in changed) put(ReaderSyncBlocks.LIST_LANGUAGE_KEY, local.listLanguage)
        if (ReaderSyncBlock.CHANT in changed) {
            val others = session.reader - ReaderSyncBlocks.CHANT_KEY
            put(ReaderSyncBlocks.READER_KEY, JsonObject(if (local.chant.isEmpty()) others else others + (ReaderSyncBlocks.CHANT_KEY to local.chant)))
        }
    }

    private suspend fun persist(session: Session) = marks.saveMarks(session.userId, session.synced.encode())

    private companion object {
        const val TAG = "ReaderSettingsSync"

        /** Whether the server's chant picks are this device's to delete: made under [language], or before the language was recorded. */
        fun ownsServerChant(session: Session, language: String): Boolean {
            val serverLanguage = ReaderSyncBlocks.chantLanguageOfReader(session.reader)
            return serverLanguage == null || languagesMatch(language, serverLanguage)
        }

        /** The API sends `ZH-HANS` and the app holds `zh-hans`; a server with no language has nothing to disagree with. */
        fun languagesMatch(local: String, server: String?): Boolean =
            server.isNullOrBlank() || normalizeLanguage(local) == normalizeLanguage(server)
    }
}

/** Flutter `TransliterationService.normalizeLanguage`. */
internal fun normalizeLanguage(code: String): String = code.trim().lowercase()
