package org.pecha.app.core.reader

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from Flutter `reader_settings_sync_test.dart`. */
class ReaderSettingsSyncTest {
    /** Follows the API's merge rules: a top-level key sent replaces the stored value whole, one sent as null is deleted, the rest are kept. */
    private class FakeServer : UserSettingsRemote {
        val preferences = mutableMapOf<String, JsonElement>()
        var contentLanguage = "EN"
        val patches = mutableListOf<JsonObject>()
        var offline = false

        fun set(vararg pairs: Pair<String, Any?>) {
            preferences.clear()
            preferences += obj(*pairs)
        }

        private fun response() = UserSettingsResponse(contentLanguage, JsonObject(preferences.toMap()))

        override suspend fun fetch(): UserSettingsResponse {
            if (offline) error("offline")
            return response()
        }

        override suspend fun patchPreferences(preferences: JsonObject): UserSettingsResponse {
            if (offline) error("offline")
            patches += preferences
            for ((key, value) in preferences) if (value is JsonNull) this.preferences.remove(key) else this.preferences[key] = value
            return response()
        }
    }

    private class FakeLocal : ReaderSyncLocalStore {
        var blocks = ReaderSyncBlocks()
        var language = "en"

        override suspend fun read() = blocks
        override suspend fun contentLanguage() = language
        override suspend fun applyAppearance(appearance: JsonObject) { blocks = blocks.copy(appearance = appearance) }
        /** Runs while the chant picks are written, as a person changing a setting at that moment. */
        var whileApplyingChant: () -> Unit = {}

        override suspend fun applyChant(chant: JsonObject) {
            blocks = blocks.copy(chant = chant)
            whileApplyingChant()
        }
        override suspend fun applyListLanguage(language: String?) { blocks = blocks.copy(listLanguage = language) }
    }

    private class FakeMarks : ReaderSyncMarks {
        var owner: String? = null
        var synced: String? = null

        override suspend fun owner() = owner
        override suspend fun synced() = synced
        override suspend fun saveMarks(owner: String, synced: String) {
            this.owner = owner
            this.synced = synced
        }
    }

    private val server = FakeServer()
    private val local = FakeLocal()
    private val marks = FakeMarks()
    private lateinit var sync: ReaderSettingsSync
    private lateinit var scope: TestScope

    private fun build() {
        sync = ReaderSettingsSync(server, local, marks, scope, debounceMillis = 0)
    }

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        scope = this
        build()
        body()
        sync.close()
    }

    private fun TestScope.signIn(userId: String = "user-a") {
        sync.setSignedIn(userId)
        advanceUntilIdle()
    }

    private fun TestScope.signOut() {
        sync.setSignedIn(null)
        advanceUntilIdle()
    }

    private fun TestScope.edit(blocks: ReaderSyncBlocks) {
        local.blocks = blocks
        sync.onLocalChanged()
        advanceUntilIdle()
    }

    /** A later launch: same device storage, a new sync object. */
    private fun relaunch() {
        sync.close()
        build()
    }

    private fun reader() = server.preferences["reader"]?.jsonObject

    private val sky = obj("background" to "sky")
    private val gold = obj("background" to "gold")
    private val rose = obj("background" to "rose")
    private val zhPick = obj("translation_language" to "zh")
    private val hiPick = obj("translation_language" to "hi")

    private fun JsonObject.with(vararg pairs: Pair<String, Any?>) = JsonObject(this + obj(*pairs))

    // ---- first sign-in ----

    @Test
    fun `a new device restores what the account saved`() = test {
        server.set("schema_version" to 1, "reader_appearance" to sky, "reader" to obj("chant" to zhPick), "chant_list_language" to "hi")

        signIn()

        assertEquals(sky, local.blocks.appearance)
        assertEquals(zhPick, local.blocks.chant)
        assertEquals("hi", local.blocks.listLanguage)
        assertTrue("nothing to save back", server.patches.isEmpty())
    }

    @Test
    fun `an account with saved settings wins over the device`() = test {
        server.set("reader_appearance" to sky)
        local.blocks = ReaderSyncBlocks(appearance = gold, chant = zhPick, listLanguage = "hi")

        signIn()

        assertEquals(sky, local.blocks.appearance)
        assertTrue(local.blocks.chant.isEmpty())
        assertNull(local.blocks.listLanguage)
        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun `an account with nothing saved receives the device settings`() = test {
        local.blocks = ReaderSyncBlocks(appearance = gold, chant = zhPick, listLanguage = "hi")

        signIn()

        assertEquals(1, server.patches.size)
        assertEquals(
            obj("schema_version" to ReaderSyncBlocks.SCHEMA_VERSION, "reader_appearance" to gold, "chant_list_language" to "hi", "reader" to obj("chant" to zhPick.with("language" to "en"))),
            JsonObject(server.preferences),
        )
        assertEquals("the device is unchanged", gold, local.blocks.appearance)
    }

    @Test
    fun `a device left on the defaults uploads nothing`() = test {
        signIn()

        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun `settings from a newer app are left alone`() = test {
        server.set("schema_version" to 99, "reader_appearance" to sky)
        local.blocks = ReaderSyncBlocks(appearance = gold)

        signIn()
        edit(ReaderSyncBlocks(appearance = obj("spacing" to "relaxed")))

        assertEquals(obj("spacing" to "relaxed"), local.blocks.appearance)
        assertTrue(server.patches.isEmpty())
        assertEquals(sky, server.preferences["reader_appearance"])
    }

    // ---- saving a change ----

    private fun savingAChange(body: suspend TestScope.() -> Unit) = test {
        server.set("schema_version" to 1, "reader_appearance" to sky, "reader" to obj("library" to obj("translation_on" to true), "chant" to zhPick))
        signIn()
        body()
    }

    @Test
    fun `sends only the block that changed, and all of it`() = savingAChange {
        edit(ReaderSyncBlocks(appearance = obj("background" to "sky", "spacing" to "relaxed"), chant = zhPick))

        assertEquals(obj("reader_appearance" to obj("background" to "sky", "spacing" to "relaxed")), server.patches.single())
    }

    @Test
    fun `keeps the other reader contexts when chant changes`() = savingAChange {
        edit(ReaderSyncBlocks(appearance = sky, chant = hiPick))

        assertEquals(obj("library" to obj("translation_on" to true), "chant" to hiPick.with("language" to "en")), reader())
    }

    @Test
    fun `says which language the chant picks were made under`() = savingAChange {
        // The device's language, not the account's.
        server.contentLanguage = "BO"

        edit(ReaderSyncBlocks(appearance = sky, chant = hiPick))

        assertEquals(hiPick.with("language" to "en"), reader()!!["chant"])
    }

    @Test
    fun `keeps a deliberate as-written script pick`() = savingAChange {
        val asWritten = obj("scripts" to obj("bo" to null))

        edit(ReaderSyncBlocks(appearance = sky, chant = asWritten))

        val chant = reader()!!["chant"]!!.jsonObject
        assertEquals(asWritten.with("language" to "en"), chant)
        assertEquals(JsonNull, chant["scripts"]!!.jsonObject["bo"])
    }

    @Test
    fun `dropped chant picks are removed, keeping other contexts`() = savingAChange {
        // What an app language change does to the local store.
        edit(ReaderSyncBlocks(appearance = sky))

        assertEquals(obj("library" to obj("translation_on" to true)), reader())
    }

    @Test
    fun `a block back at its defaults is deleted`() = savingAChange {
        edit(ReaderSyncBlocks(chant = zhPick))

        assertFalse("reader_appearance" in server.preferences)
    }

    @Test
    fun `no change sends nothing`() = savingAChange {
        sync.onLocalChanged()
        advanceUntilIdle()

        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun `guests never reach the server`() = savingAChange {
        sync.setSignedIn(null)

        edit(ReaderSyncBlocks(appearance = gold))

        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun `quick changes make one save`() = test {
        sync = ReaderSettingsSync(server, local, marks, scope, debounceMillis = 2_000)
        server.set("schema_version" to 1, "reader_appearance" to sky)
        signIn()

        for (step in 4..7) {
            local.blocks = ReaderSyncBlocks(appearance = sky.with("original_step" to step))
            sync.onLocalChanged()
            testScheduler.advanceTimeBy(500)
        }
        advanceUntilIdle()

        assertEquals(listOf(obj("reader_appearance" to sky.with("original_step" to 7))), server.patches)
    }

    // ---- edits not saved yet ----

    private fun editsNotSavedYet(body: suspend TestScope.() -> Unit) = test {
        server.set("schema_version" to 1, "reader_appearance" to sky, "chant_list_language" to "hi")
        signIn()
        body()
    }

    @Test
    fun `a failed save is retried on reconnect`() = editsNotSavedYet {
        server.offline = true
        edit(ReaderSyncBlocks(appearance = gold, listLanguage = "hi"))
        assertEquals(sky, server.preferences["reader_appearance"])

        server.offline = false
        sync.onReconnected()
        advanceUntilIdle()

        assertEquals(gold, server.preferences["reader_appearance"])
    }

    @Test
    fun `an edit lost to a killed app goes up at the next launch`() = editsNotSavedYet {
        // Changed locally, then the app died before the debounced save ran.
        local.blocks = ReaderSyncBlocks(appearance = gold, listLanguage = "hi")
        relaunch()

        signIn()

        assertEquals(gold, server.preferences["reader_appearance"])
        assertEquals("the edit is kept", gold, local.blocks.appearance)
    }

    @Test
    fun `another device's change to another block still comes down`() = editsNotSavedYet {
        local.blocks = ReaderSyncBlocks(appearance = gold, listLanguage = "hi")
        server.preferences["chant_list_language"] = json("zh")
        relaunch()

        signIn()

        assertEquals("zh", local.blocks.listLanguage)
        assertEquals(gold, server.preferences["reader_appearance"])
        assertEquals(json("zh"), server.preferences["chant_list_language"])
    }

    @Test
    fun `another device's change comes down when nothing is pending`() = editsNotSavedYet {
        server.preferences["reader_appearance"] = gold
        relaunch()

        signIn()

        assertEquals(gold, local.blocks.appearance)
        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun `a save still pending at sign-out goes out first`() = editsNotSavedYet {
        local.blocks = ReaderSyncBlocks(appearance = gold, listLanguage = "hi")

        // In the order sign-out does it: started, then the session ends.
        val flush = async(start = CoroutineStart.UNDISPATCHED) { sync.flushBeforeSignOut() }
        sync.setSignedIn(null)
        flush.await()

        assertEquals(gold, server.preferences["reader_appearance"])
    }

    @Test
    fun `a save still waiting its turn does not reach the next account`() = editsNotSavedYet {
        local.blocks = ReaderSyncBlocks(appearance = gold)
        signIn("user-a")
        server.patches.clear()

        // Queued behind other work, and still waiting when the account
        // changes under it: user-b's token would carry it up.
        local.blocks = ReaderSyncBlocks(appearance = sky)
        sync.onReconnected()
        sync.setSignedIn(null)
        server.set("reader_appearance" to rose)
        signIn("user-b")

        assertTrue("nothing went up as user-b", server.patches.isEmpty())
        assertEquals(rose, server.preferences["reader_appearance"])
        assertEquals(rose, local.blocks.appearance)
        assertEquals("user-b", marks.owner)
    }

    @Test
    fun `the sign-out save stops short of the next account`() = editsNotSavedYet {
        local.blocks = ReaderSyncBlocks(appearance = gold)
        signIn("user-a")
        server.patches.clear()
        local.blocks = ReaderSyncBlocks(appearance = sky)

        // Sign-out stopped waiting for it, and the next account signed in before it ran.
        val flush = async(start = CoroutineStart.UNDISPATCHED) { sync.flushBeforeSignOut() }
        sync.setSignedIn(null)
        server.set("reader_appearance" to rose)
        signIn("user-b")
        flush.await()

        assertTrue(server.patches.isEmpty())
        assertEquals(rose, local.blocks.appearance)
    }

    @Test
    fun `a change made while a session starts still goes up`() = test {
        server.set("schema_version" to 1, "reader_appearance" to sky, "reader" to obj("chant" to zhPick))
        signIn()
        relaunch()
        // Text size moved while the server's chant picks are being written.
        local.whileApplyingChant = { local.blocks = local.blocks.copy(appearance = gold) }

        signIn()

        assertEquals(gold, server.preferences["reader_appearance"])
        assertEquals(gold, local.blocks.appearance)
    }

    // ---- offline at sign-in ----

    @Test
    fun `starts once the connection is back`() = test {
        server.set("reader_appearance" to sky)
        server.offline = true

        signIn()
        assertTrue(local.blocks.appearance.isEmpty())

        server.offline = false
        sync.onReconnected()
        advanceUntilIdle()

        assertEquals(sky, local.blocks.appearance)
    }

    @Test
    fun `does not save or claim the device before it knows the server`() = test {
        server.offline = true
        signIn()
        edit(ReaderSyncBlocks(appearance = gold))

        assertTrue(server.patches.isEmpty())
        assertNull(marks.owner)
    }

    // ---- another account on this device ----

    private fun anotherAccount(body: suspend TestScope.() -> Unit) = test {
        local.blocks = ReaderSyncBlocks(appearance = gold, chant = zhPick)
        signIn("user-a")
        assertEquals(gold, server.preferences["reader_appearance"])
        signOut()
        server.patches.clear()
        body()
    }

    @Test
    fun `settings stay on the device after sign-out`() = anotherAccount {
        assertEquals(gold, local.blocks.appearance)
    }

    @Test
    fun `takes that account's settings, uploading nothing`() = anotherAccount {
        server.set("reader_appearance" to sky)

        signIn("user-b")

        assertEquals(sky, local.blocks.appearance)
        assertTrue(local.blocks.chant.isEmpty())
        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun `an account with nothing saved does not receive them`() = anotherAccount {
        server.set()

        signIn("user-b")
        assertTrue(server.patches.isEmpty())
        assertTrue("back to the defaults", local.blocks.appearance.isEmpty())
        assertTrue(local.blocks.chant.isEmpty())

        // Their first edit carries only their own settings.
        edit(ReaderSyncBlocks(appearance = sky))
        assertEquals(obj("schema_version" to ReaderSyncBlocks.SCHEMA_VERSION, "reader_appearance" to sky), JsonObject(server.preferences))
    }

    @Test
    fun `clears chant picks even in another content language`() = anotherAccount {
        server.set()
        server.contentLanguage = "BO"

        signIn("user-b")

        assertTrue(local.blocks.chant.isEmpty())
    }

    @Test
    fun `the first account gets its own settings back`() = anotherAccount {
        val saved = server.preferences.toMap()
        server.set("reader_appearance" to sky)
        signIn("user-b")
        signOut()

        server.preferences.clear()
        server.preferences += saved
        signIn("user-a")

        assertEquals(gold, local.blocks.appearance)
        assertEquals(zhPick, local.blocks.chant)
        assertTrue(server.patches.isEmpty())
    }

    // ---- device in another content language ----

    @Test
    fun `restores the appearance but not the chant picks`() = test {
        server.set("reader_appearance" to sky, "reader" to obj("chant" to zhPick))
        server.contentLanguage = "BO"
        local.language = "en"

        signIn()

        assertEquals(sky, local.blocks.appearance)
        assertTrue(local.blocks.chant.isEmpty())
        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun `does not upload its own chant picks over them`() = test {
        server.set("reader" to obj("chant" to zhPick))
        server.contentLanguage = "BO"
        local.language = "en"
        local.blocks = ReaderSyncBlocks(chant = hiPick)

        signIn()

        assertEquals(hiPick, local.blocks.chant)
        assertTrue(server.patches.isEmpty())
        assertEquals(zhPick, reader()!!["chant"])
    }

    @Test
    fun `picks made under another language stay out, whatever the account reads now`() = test {
        server.set("reader" to obj("chant" to zhPick.with("language" to "bo")))
        server.contentLanguage = "EN"
        local.language = "en"

        signIn()

        assertTrue(local.blocks.chant.isEmpty())
        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun `picks made under this language come back after the account moved on`() = test {
        server.set("reader" to obj("chant" to zhPick.with("language" to "en")))
        server.contentLanguage = "BO"
        local.language = "en"

        signIn()

        assertEquals("the language stays on the wire", zhPick, local.blocks.chant)
        assertTrue(server.patches.isEmpty())
    }

    @Test
    fun `dropping its own picks leaves another language's on the server`() = test {
        val boPicks = obj("translation_language" to "zh", "language" to "bo")
        server.set("reader" to obj("chant" to boPicks))
        local.blocks = ReaderSyncBlocks(chant = hiPick)

        signIn()
        // What an app language change does to the local store.
        edit(ReaderSyncBlocks())
        relaunch()
        signIn()

        assertTrue(server.patches.isEmpty())
        assertEquals(boPicks, reader()!!["chant"])
    }

    @Test
    fun `dropping its own picks removes them from the server`() = test {
        server.set("reader" to obj("chant" to zhPick.with("language" to "en")))

        signIn()
        edit(ReaderSyncBlocks())

        assertEquals(obj(), reader())
    }

    @Test
    fun `language codes match whatever the case`() = test {
        server.set("reader" to obj("chant" to zhPick))
        server.contentLanguage = "ZH-HANS"
        local.language = "zh-Hans"

        signIn()

        assertEquals(zhPick, local.blocks.chant)
    }
}
