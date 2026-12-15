package org.pecha.app.core.traditions

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.error.Outcome

/**
 * Ported from Flutter `tradition_tag_filter_provider_test.dart` and
 * `user_tradition_codes_provider_test.dart` (the analytics group waits for
 * C.7), plus `sync`, which Flutter has no tests for.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserTraditionsTest {
    private class FakeRemote : TraditionsRemote {
        var catalog = listOf(
            Tradition("chinese", "Mahayana", libraryTagId = "TAG_CH"),
            Tradition("pali", "Theravada", libraryTagId = "TAG_PA"),
            Tradition("tibetan", "Vajrayana", libraryTagId = "TAG_TI"),
        )
        var selected = listOf("tibetan")
        var fail = false
        var failCatalog = false
        var gate: CompletableDeferred<Unit>? = null
        var catalogCalls = 0
        var calls = 0
        val failSaves = mutableSetOf<String>()
        val log = mutableListOf<String>()

        override suspend fun catalog(): List<Tradition> {
            catalogCalls++
            gate?.await()
            if (fail || failCatalog) error("offline")
            return catalog
        }

        override suspend fun userTraditions(language: String): List<UserTradition> {
            calls++
            gate?.await()
            if (fail) error("offline")
            return selected.map { UserTradition("id-$it", it, it.replaceFirstChar(Char::uppercase)) }
        }

        override suspend fun save(code: String) {
            log += "save $code"
            if (code in failSaves) error("rejected")
            selected = selected + code
        }

        override suspend fun delete(userTraditionId: String) {
            log += "delete $userTraditionId"
            selected = selected.filter { "id-$it" != userTraditionId }
        }

        override suspend fun onboardingPaths(language: String) = emptyList<TraditionPath>()
    }

    private class FakeCache : TraditionsCache {
        val entries = mutableMapOf<String, String>()

        override suspend fun read(key: String) = entries[key]

        override suspend fun save(key: String, value: String) {
            entries[key] = value
        }
    }

    private val remote = FakeRemote()
    private val cache = FakeCache()
    private val session = MutableStateFlow<SessionState>(SessionState.Loading)
    private val online = MutableSharedFlow<Unit>()
    private val codes = mutableListOf<List<String>?>()
    private val tags = mutableListOf<List<String>?>()

    private val signedIn = SessionState.SignedIn("u1")

    private fun TestScope.traditions(state: SessionState = signedIn): UserTraditions {
        session.value = state
        val t = UserTraditions(remote, cache, session, online, backgroundScope)
        backgroundScope.launch { t.codes.collect { codes += it } }
        backgroundScope.launch { t.tagFilter.collect { tags += it } }
        t.start()
        return t
    }

    private fun run(test: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher()) { test() }

    // Following the session

    @Test
    fun `a local guest gets nothing at once and nothing is fetched`() = run {
        traditions(SessionState.LocalGuest)
        assertEquals(emptyList<String>(), codes.last())
        assertEquals(emptyList<String>(), tags.last())
        assertEquals(0, remote.calls)
        assertEquals(0, remote.catalogCalls)
    }

    @Test
    fun `a signed-out user gets nothing`() = run {
        traditions(SessionState.SignedOut)
        assertEquals(emptyList<String>(), codes.last())
        assertEquals(emptyList<String>(), tags.last())
    }

    @Test
    fun `a guest account is looked up like a signed-in one`() = run {
        traditions(SessionState.GuestAccount("g1"))
        assertEquals(listOf("tibetan"), codes.last())
        assertEquals(listOf("TAG_TI"), tags.last())
    }

    @Test
    fun `stays loading while the session is read, then resolves`() = run {
        traditions(SessionState.Loading)
        assertEquals(listOf<List<String>?>(null), codes)
        assertEquals(0, remote.calls)
        session.value = signedIn
        assertEquals(listOf("tibetan"), codes.last())
        assertEquals(listOf("TAG_TI"), tags.last())
    }

    @Test
    fun `codes are sorted, de-duplicated and stored, tags too`() = run {
        remote.selected = listOf("tibetan", "pali", "tibetan")
        traditions()
        assertEquals(listOf("pali", "tibetan"), codes.last())
        assertEquals("""["pali","tibetan"]""", cache.entries["tradition_codes:u1"])
        assertEquals(listOf("TAG_PA", "TAG_TI"), tags.last())
        assertEquals("""["TAG_PA","TAG_TI"]""", cache.entries["tradition_tags:u1"])
    }

    @Test
    fun `the stored values are the first, the server's replace them`() = run {
        cache.entries["tradition_codes:u1"] = """["pali"]"""
        cache.entries["tradition_tags:u1"] = """["TAG_PA"]"""
        remote.gate = CompletableDeferred()
        traditions()
        assertEquals(listOf("pali"), codes.last())
        assertEquals(listOf("TAG_PA"), tags.last())

        remote.gate!!.complete(Unit)
        assertEquals(listOf("tibetan"), codes.last())
        assertEquals(listOf("TAG_TI"), tags.last())
        assertEquals("""["tibetan"]""", cache.entries["tradition_codes:u1"])
        assertEquals("""["TAG_TI"]""", cache.entries["tradition_tags:u1"])
    }

    @Test
    fun `an unchanged server result emits nothing new`() = run {
        cache.entries["tradition_codes:u1"] = """["tibetan"]"""
        cache.entries["tradition_tags:u1"] = """["TAG_TI"]"""
        traditions()
        assertEquals(listOf(null, listOf("tibetan")), codes)
        assertEquals(listOf(null, listOf("TAG_TI")), tags)
        assertEquals(1, remote.calls)
        assertEquals(1, remote.catalogCalls)
    }

    @Test
    fun `a failed lookup keeps the stored values`() = run {
        cache.entries["tradition_codes:u1"] = """["pali"]"""
        cache.entries["tradition_tags:u1"] = """["TAG_PA"]"""
        remote.fail = true
        traditions()
        assertEquals(listOf("pali"), codes.last())
        assertEquals(listOf("TAG_PA"), tags.last())
        assertEquals("""["TAG_PA"]""", cache.entries["tradition_tags:u1"])
    }

    @Test
    fun `a failed lookup with nothing stored means none, not an error`() = run {
        remote.fail = true
        traditions()
        assertEquals(emptyList<String>(), codes.last())
        assertEquals(emptyList<String>(), tags.last())
        assertTrue(cache.entries.isEmpty())
    }

    @Test
    fun `a failed catalogue keeps the tags but still gives the codes`() = run {
        cache.entries["tradition_tags:u1"] = """["TAG_PA"]"""
        remote.failCatalog = true
        traditions()
        assertEquals(listOf("tibetan"), codes.last())
        assertEquals(listOf("TAG_PA"), tags.last())
    }

    @Test
    fun `unreadable stored values are ignored`() = run {
        cache.entries["tradition_codes:u1"] = "{not a list"
        cache.entries["tradition_tags:u1"] = "{not a list"
        remote.gate = CompletableDeferred()
        traditions()
        assertNull(codes.last())
        remote.gate!!.complete(Unit)
        assertEquals(listOf("tibetan"), codes.last())
        assertEquals(listOf("TAG_TI"), tags.last())
    }

    @Test
    fun `refresh after a tradition change looks them up again`() = run {
        val t = traditions()
        assertEquals(listOf("TAG_TI"), tags.last())

        remote.selected = listOf("pali", "tibetan")
        t.refresh()
        assertEquals(listOf("pali", "tibetan"), codes.last())
        // Both tagged traditions but not all three: still a filter.
        assertEquals(listOf("TAG_PA", "TAG_TI"), tags.last())

        remote.selected = listOf("chinese", "pali", "tibetan")
        t.refresh()
        // Every tagged tradition: "show me everything".
        assertEquals(emptyList<String>(), tags.last())
        assertEquals(3, remote.catalogCalls)
    }

    @Test
    fun `a stale lookup does not overwrite a newer session`() = run {
        val t = traditions()
        remote.selected = listOf("pali")
        remote.gate = CompletableDeferred()
        t.refresh()
        assertEquals(listOf("tibetan"), codes.last())
        session.value = SessionState.LocalGuest
        assertEquals(emptyList<String>(), codes.last())

        remote.gate!!.complete(Unit)
        assertEquals(emptyList<String>(), codes.last())
        assertEquals(emptyList<String>(), tags.last())
    }

    @Test
    fun `an older lookup finishing last does not overwrite the stored values`() = run {
        val stale = CompletableDeferred<Unit>()
        remote.gate = stale
        val t = traditions()
        remote.gate = null
        remote.selected = listOf("chinese")
        t.refresh()
        assertEquals(listOf("chinese"), codes.last())

        stale.complete(Unit)
        assertEquals("""["chinese"]""", cache.entries["tradition_codes:u1"])
        assertEquals(listOf("chinese"), codes.last())
    }

    @Test
    fun `signing out clears them`() = run {
        traditions()
        assertEquals(listOf("tibetan"), codes.last())
        session.value = SessionState.SignedOut
        assertEquals(emptyList<String>(), codes.last())
        assertEquals(emptyList<String>(), tags.last())
    }

    @Test
    fun `another account shows its own stored values, not the last account's`() = run {
        cache.entries["tradition_codes:u2"] = """["chinese"]"""
        traditions()
        assertEquals(listOf("tibetan"), codes.last())
        remote.gate = CompletableDeferred()
        session.value = SessionState.SignedIn("u2")
        assertEquals(listOf("chinese"), codes.last())
        remote.selected = listOf("pali")
        remote.gate!!.complete(Unit)
        assertEquals(listOf("pali"), codes.last())
        assertEquals("""["tibetan"]""", cache.entries["tradition_codes:u1"])
    }

    // Retrying

    @Test
    fun `a failed lookup with nothing stored is retried on reconnect`() = run {
        remote.fail = true
        traditions()
        assertEquals(emptyList<String>(), codes.last())

        remote.fail = false
        online.emit(Unit)
        assertEquals(listOf("tibetan"), codes.last())
        assertEquals(listOf("TAG_TI"), tags.last())
        assertEquals(2, remote.calls)
    }

    @Test
    fun `retryIfFailed looks up a failed lookup again and settles first`() = run {
        remote.fail = true
        val t = traditions()
        remote.fail = false
        t.retryIfFailed()
        assertEquals(listOf("tibetan"), t.codes.value)
        assertEquals("""["tibetan"]""", cache.entries["tradition_codes:u1"])
    }

    @Test
    fun `retryIfFailed waits for a lookup still running`() = run {
        remote.gate = CompletableDeferred()
        val t = traditions()
        var done = false
        backgroundScope.launch { t.retryIfFailed(); done = true }
        assertFalse(done)
        remote.gate!!.complete(Unit)
        assertTrue(done)
        assertEquals(1, remote.calls)
    }

    @Test
    fun `a failed retry keeps the values and can be retried again`() = run {
        cache.entries["tradition_codes:u1"] = """["pali"]"""
        remote.fail = true
        val t = traditions()
        t.retryIfFailed()
        assertEquals(listOf("pali"), codes.last())
        assertEquals(2, remote.calls)

        remote.fail = false
        t.retryIfFailed()
        assertEquals(listOf("tibetan"), codes.last())
        assertEquals(3, remote.calls)
    }

    @Test
    fun `a retry answering after a sign-out changes nothing`() = run {
        remote.fail = true
        val t = traditions()
        remote.fail = false
        remote.gate = CompletableDeferred()
        backgroundScope.launch { t.retryIfFailed() }
        session.value = SessionState.SignedOut
        remote.gate!!.complete(Unit)
        assertEquals(emptyList<String>(), codes.last())
        assertTrue(cache.entries.isEmpty())
    }

    @Test
    fun `nothing is retried after a successful lookup`() = run {
        val t = traditions()
        t.retryIfFailed()
        online.emit(Unit)
        assertEquals(1, remote.calls)
    }

    // Changing traditions

    @Test
    fun `sync removes, then adds, and refreshes the codes and tags`() = run {
        val t = traditions()
        val current = (t.list("en") as Outcome.Success).value
        val result = t.sync(current, setOf("pali", "chinese"), "en")
        assertEquals(listOf("delete id-tibetan", "save chinese", "save pali"), remote.log)
        assertTrue(result.saved)
        assertEquals(listOf("chinese", "pali"), (result.traditions as Outcome.Success).value.map { it.code })
        assertEquals(listOf("chinese", "pali"), codes.last())
        assertEquals(listOf("TAG_CH", "TAG_PA"), tags.last())
    }

    @Test
    fun `sync with nothing to change sends nothing`() = run {
        val t = traditions()
        val current = (t.list("en") as Outcome.Success).value
        val result = t.sync(current, setOf("tibetan"), "en")
        assertTrue(result.saved)
        assertTrue(remote.log.isEmpty())
        assertEquals(2, remote.calls)
    }

    @Test
    fun `a partly failed sync says so and still reflects what was saved`() = run {
        val t = traditions()
        remote.failSaves += "chinese"
        val current = (t.list("en") as Outcome.Success).value
        val result = t.sync(current, setOf("tibetan", "chinese", "pali"), "en")
        assertEquals(listOf("save chinese", "save pali"), remote.log)
        assertFalse(result.saved)
        assertEquals(listOf("pali", "tibetan"), codes.last())
    }

    @Test
    fun `a sync whose read-back fails is not saved`() = run {
        val t = traditions()
        val current = (t.list("en") as Outcome.Success).value
        remote.fail = true
        val result = t.sync(current, setOf("pali"), "en")
        assertFalse(result.saved)
        assertTrue(result.traditions is Outcome.Error)
    }

    @Test
    fun `add and remove refresh, and a failed add refreshes nothing`() = run {
        val t = traditions()
        assertTrue(t.add("pali"))
        assertEquals(listOf("pali", "tibetan"), codes.last())
        assertTrue(t.remove("id-tibetan"))
        assertEquals(listOf("pali"), codes.last())
        remote.failSaves += "chinese"
        val calls = remote.calls
        assertFalse(t.add("chinese"))
        assertEquals(calls, remote.calls)
    }
}
