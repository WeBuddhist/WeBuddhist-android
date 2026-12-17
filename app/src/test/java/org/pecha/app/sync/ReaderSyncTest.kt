package org.pecha.app.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderSyncTest {
    private val calls = mutableListOf<String>()
    private val signedIn = MutableStateFlow<String?>(null)
    private val language = MutableStateFlow("en")
    private val changes = MutableSharedFlow<Unit>()
    private val online = MutableSharedFlow<Unit>()
    private val languageRead = CompletableDeferred(Unit)

    private fun TestScope.sync(failLanguage: Boolean = false) = ReaderSync(
        signedIn = signedIn,
        language = language,
        awaitLanguage = { languageRead.await() },
        changes = changes,
        backOnline = online,
        setSignedIn = { calls += "signed in $it" },
        syncLayoutLanguage = {
            if (failLanguage) error("disk")
            calls += "language $it"
        },
        onLocalChanged = { calls += "changed" },
        onReconnected = { calls += "online" },
        scope = backgroundScope,
    )

    @Test
    fun `follows sign-in, the language, changes and the connection`() = runTest(UnconfinedTestDispatcher()) {
        sync().start()
        assertEquals(listOf("signed in null", "language en"), calls)
        calls.clear()

        signedIn.value = "user-a"
        language.value = "bo"
        changes.emit(Unit)
        online.emit(Unit)
        signedIn.value = null

        assertEquals(listOf("signed in user-a", "language bo", "changed", "online", "signed in null"), calls)
    }

    @Test
    fun `starting twice does not double anything`() = runTest(UnconfinedTestDispatcher()) {
        val sync = sync()
        sync.start()
        sync.start()
        calls.clear()

        changes.emit(Unit)

        assertEquals(listOf("changed"), calls)
    }

    @Test
    fun `a failed language check does not stop the next`() = runTest(UnconfinedTestDispatcher()) {
        sync(failLanguage = true).start()
        calls.clear()

        language.value = "bo"
        changes.emit(Unit)

        assertEquals(listOf("changed"), calls)
    }

    @Test
    fun `the language is checked only once the saved one is read`() = runTest(UnconfinedTestDispatcher()) {
        val notRead = CompletableDeferred<Unit>()
        ReaderSync(
            signedIn = signedIn,
            language = language,
            awaitLanguage = { notRead.await() },
            changes = changes,
            backOnline = online,
            setSignedIn = {},
            syncLayoutLanguage = { calls += "language $it" },
            onLocalChanged = {},
            onReconnected = {},
            scope = backgroundScope,
        ).start()
        assertEquals("the default is not checked", emptyList<String>(), calls)

        language.value = "bo"
        notRead.complete(Unit)

        assertEquals(listOf("language bo"), calls)
    }
}
