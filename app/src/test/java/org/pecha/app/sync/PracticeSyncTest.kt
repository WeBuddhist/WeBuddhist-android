package org.pecha.app.sync

import java.io.IOException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PracticeSyncTest {
    private val calls = mutableListOf<String>()
    private val ready = MutableStateFlow(false)
    private val online = MutableSharedFlow<Unit>()

    private fun TestScope.sync(
        queues: List<Pair<String, suspend () -> Unit>> = listOf(
            "plans" to { calls += "plans" },
            "series" to { calls += "series" },
            "timers" to { calls += "timers" },
        ),
    ) = PracticeSync(
        ready = ready,
        backOnline = online,
        startMala = { calls += "mala start" },
        malaToBackground = { calls += "mala background" },
        queues = queues,
        installGuestSignInHook = { calls += "guest hook" },
        scope = backgroundScope,
    )

    @Test
    fun `the syncs start only once the launch state is known`() = runTest(UnconfinedTestDispatcher()) {
        sync().start()
        assertEquals(listOf("guest hook"), calls)

        ready.value = true

        assertEquals(listOf("guest hook", "mala start", "plans", "series", "timers"), calls)
    }

    @Test
    fun `queues left from before, or moved from Flutter, go out at launch without a reconnect`() = runTest(UnconfinedTestDispatcher()) {
        ready.value = true

        sync().start()

        assertEquals(listOf("plans", "series", "timers"), calls.filter { it in setOf("plans", "series", "timers") })
    }

    @Test
    fun `starting twice does nothing more`() = runTest(UnconfinedTestDispatcher()) {
        ready.value = true
        val sync = sync()
        sync.start()
        sync.start()

        assertEquals(listOf("guest hook", "mala start", "plans", "series", "timers"), calls)
    }

    @Test
    fun `back online sends each queue`() = runTest(UnconfinedTestDispatcher()) {
        sync().start()
        calls.clear()

        online.emit(Unit)
        online.emit(Unit)

        assertEquals(listOf("plans", "series", "timers", "plans", "series", "timers"), calls)
    }

    @Test
    fun `a queue that fails does not hold up the others or later reconnects`() = runTest(UnconfinedTestDispatcher()) {
        sync(
            listOf(
                "plans" to { throw IOException("offline again") },
                "timers" to { calls += "timers" },
            ),
        ).start()
        calls.clear()

        online.emit(Unit)
        online.emit(Unit)

        assertEquals(listOf("timers", "timers"), calls)
    }

    @Test
    fun `going to the background sends the mala counts`() = runTest(UnconfinedTestDispatcher()) {
        sync().onAppBackground()

        assertEquals(listOf("mala background"), calls)
    }
}
