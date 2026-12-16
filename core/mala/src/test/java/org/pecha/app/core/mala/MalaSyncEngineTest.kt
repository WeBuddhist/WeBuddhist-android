package org.pecha.app.core.mala

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.Outcome

/**
 * Ported from Flutter `mala_sync_manager_test.dart` (WeBuddhist-app
 * d3a07e671), 17 of its 18 tests; plus the triggers (debounce, round,
 * reconnect, retry), the second sweep and the synced events. Flutter's
 * "waits for a sync that starts while it reads the user" is not ported: the
 * user id is read here without suspending, so no sync can start in between.
 */
class MalaSyncEngineTest {
    private val userA = "user-a"
    private val userB = "user-b"
    private val presetId = "preset-1"
    private val groupAccId = "group-acc-1"

    private val countDao = FakeMalaCountDao()
    private val groupDao = FakeGroupMalaCountDao()
    private val counts = MalaCountStore(countDao, groupDao)
    private val remote = FakeMalaRemote()
    private val failures = mutableListOf<Pair<SyncReason, Int>>()
    private val backOnline = MutableSharedFlow<Unit>()

    private fun TestScope.engine(userId: String? = userA) =
        MalaSyncEngine(counts, remote, currentUserId = { userId }, scope = backgroundScope, backOnline = backOnline) { reason, delta ->
            failures += reason to delta
        }

    private suspend fun write(row: MalaCountRow) = countDao.upsert(row)

    private suspend fun writeGroup(row: GroupMalaCountRow) = groupDao.upsert(row)

    private suspend fun read(userId: String = userA) = counts.read(userId, presetId)

    private fun updates() = remote.calls.filter { it.startsWith("update") }

    @Test
    fun `flushAfterIdle waits for a running sync, then sends what it missed`() = runTest {
        write(MalaCountRow(userA, presetId, total = 10, accumulatorId = "acc-1"))
        val firstPush = CompletableDeferred<MalaCount>()
        var calls = 0
        remote.onUpdate = { id, count -> if (++calls == 1) firstPush.await() else MalaCount(accumulatorId = id, total = count) }
        val engine = engine()

        val running = launch { engine.flush(SyncReason.DEBOUNCE) }
        runCurrent()
        counts.add(userA, presetId, 5) // counted while the first push is on the wire
        val handoff = async { engine.flushAfterIdle(SyncReason.GUEST_SIGN_IN) }
        runCurrent()
        firstPush.complete(MalaCount(accumulatorId = "acc-1", total = 10))
        running.join()
        handoff.await()

        assertEquals(listOf("update acc-1 10", "update acc-1 15"), updates())
        assertFalse(read().isDirty)
    }

    @Test
    fun `flushAfterIdle also sends taps that land while it sends, before it returns`() = runTest {
        write(MalaCountRow(userA, presetId, total = 10, accumulatorId = "acc-1"))
        val firstPush = CompletableDeferred<MalaCount>()
        var calls = 0
        remote.onUpdate = { id, count -> if (++calls == 1) firstPush.await() else MalaCount(accumulatorId = id, total = count) }
        val engine = engine()

        val handoff = async { engine.flushAfterIdle(SyncReason.GUEST_SIGN_IN) }
        runCurrent()
        counts.add(userA, presetId, 3) // tapped while the sign-in send is on the wire
        assertFalse(engine.flush(SyncReason.DEBOUNCE)) // only asks for another sweep
        firstPush.complete(MalaCount(accumulatorId = "acc-1", total = 10))
        handoff.await()

        // Before the session is handed over, not by a later sync under the new account.
        assertEquals(listOf("update acc-1 10", "update acc-1 13"), updates())
        assertFalse(read().isDirty)
    }

    @Test
    fun `a count whose accumulator was deleted elsewhere gets a new one, and the rest still go`() = runTest {
        write(MalaCountRow(userA, presetId, total = 30, syncedTotal = 20, accumulatorId = "acc-gone"))
        write(MalaCountRow(userA, "preset-2", total = 5))
        writeGroup(GroupMalaCountRow(userA, groupAccId, total = 9))
        remote.onUpdate = { id, count ->
            if (id == "acc-gone") throw NotFoundException("Accumulator not found")
            MalaCount(accumulatorId = id, total = count)
        }

        engine().flush(SyncReason.DEBOUNCE)

        assertTrue("create $presetId" in remote.calls)
        assertTrue("update acc-$presetId 30" in remote.calls)
        assertEquals("acc-$presetId", read().accumulatorId)
        assertFalse(read().isDirty)
        assertFalse(counts.read(userA, "preset-2").isDirty)
        assertFalse(counts.readGroup(userA, groupAccId).isDirty)
    }

    @Test
    fun `a count the server refuses for good is kept, does not block the rest, and is not hammered`() = runTest {
        writeGroup(GroupMalaCountRow(userA, groupAccId, total = 9))
        write(MalaCountRow(userA, presetId, total = 5))
        remote.onSubmitGroup = { _, _ -> throw AuthorizationException("You left this space") }
        val engine = engine()

        engine.flush(SyncReason.DEBOUNCE)
        remote.calls.clear()
        advanceTimeBy(5 * 60_000)
        runCurrent()

        assertFalse(read().isDirty)
        assertTrue(counts.readGroup(userA, groupAccId).isDirty)
        assertTrue("no quick retries for a refusal", remote.calls.isEmpty())
    }

    @Test
    fun `existing accumulator updates with the absolute total (no create)`() = runTest {
        write(MalaCountRow(userA, presetId, total = 50, syncedTotal = 40, accumulatorId = "acc-1"))

        engine().flush(SyncReason.DEBOUNCE)

        assertEquals(listOf("update acc-1 50"), remote.calls) // absolute total, never a create
        assertEquals(50, read().syncedTotal)
        assertFalse(read().isDirty)
    }

    @Test
    fun `first sync creates once (parent_id) then updates the absolute total`() = runTest {
        write(MalaCountRow(userA, presetId, total = 12))
        remote.onCreate = { MalaCount(accumulatorId = "new-acc", total = 0) }

        engine().flush(SyncReason.LAUNCH)

        assertEquals(listOf("create $presetId", "update new-acc 12"), remote.calls)
        assertEquals("new-acc", read().accumulatorId) // kept for later updates
        assertEquals(12, read().syncedTotal)
    }

    @Test
    fun `does not create again once an id is stored`() = runTest {
        write(MalaCountRow(userA, presetId, total = 5, accumulatorId = "acc-1"))

        engine().flush(SyncReason.LAUNCH)

        assertEquals(listOf("update acc-1 5"), remote.calls)
    }

    @Test
    fun `a created id survives a failed update, so it is not created twice`() = runTest {
        write(MalaCountRow(userA, presetId, total = 5))
        remote.onUpdate = { _, _ -> throw NetworkException("offline") }
        val engine = engine()

        engine.flush(SyncReason.LAUNCH)
        remote.onUpdate = { id, count -> MalaCount(accumulatorId = id, total = count) }
        engine.flush(SyncReason.LAUNCH)

        assertEquals(listOf("create $presetId", "update acc-$presetId 5", "update acc-$presetId 5"), remote.calls)
    }

    @Test
    fun `server ahead is adopted via max() into total and syncedTotal`() = runTest {
        write(MalaCountRow(userA, presetId, total = 30, syncedTotal = 20, accumulatorId = "acc-1"))
        remote.onUpdate = { _, _ -> MalaCount(accumulatorId = "acc-1", total = 100) } // another device got it to 100

        engine().flush(SyncReason.RECONNECT)

        assertEquals(100, read().total)
        assertEquals(100, read().syncedTotal)
    }

    @Test
    fun `the lifetime count grows by what was newly synced`() = runTest {
        write(MalaCountRow(userA, presetId, total = 30, syncedTotal = 20, totalCounted = 500, accumulatorId = "acc-1"))

        engine().flush(SyncReason.DEBOUNCE)

        assertEquals(510, read().totalCounted)
    }

    @Test
    fun `failed flush keeps the entry dirty for retry`() = runTest {
        write(MalaCountRow(userA, presetId, total = 5, accumulatorId = "acc-1"))
        remote.onUpdate = { _, _ -> throw NetworkException("offline") }

        engine().flush(SyncReason.DEBOUNCE)

        assertEquals(0, read().syncedTotal)
        assertTrue(read().isDirty)
    }

    @Test
    fun `a failed flush reports mala_sync_failed once with the pending delta`() = runTest {
        write(MalaCountRow(userA, presetId, total = 15, syncedTotal = 10, accumulatorId = "acc-1"))
        writeGroup(GroupMalaCountRow(userA, groupAccId, total = 7))
        remote.onUpdate = { _, _ -> throw NetworkException("offline") }
        val engine = engine()

        engine.flush(SyncReason.DEBOUNCE)
        engine.flush(SyncReason.TAP) // still failing: no second report

        assertEquals(listOf(SyncReason.DEBOUNCE to 12), failures)
        assertEquals("debounce", failures.single().first.wire)
    }

    @Test
    fun `does nothing when not logged in`() = runTest {
        write(MalaCountRow(userA, presetId, total = 5, accumulatorId = "acc-1"))

        engine(userId = null).flush(SyncReason.LAUNCH)

        assertTrue(remote.calls.isEmpty())
    }

    @Test
    fun `only flushes the current user's entries (namespacing)`() = runTest {
        write(MalaCountRow(userA, presetId, total = 5, accumulatorId = "acc-a"))
        write(MalaCountRow(userB, presetId, total = 9, accumulatorId = "acc-b"))

        engine(userId = userA).flush(SyncReason.LAUNCH)

        assertEquals(listOf("update acc-a 5"), remote.calls) // never touches user B
        assertTrue(read(userB).isDirty)
    }

    @Test
    fun `reset flushes dirty tail then soft-deletes the active accumulator`() = runTest {
        write(MalaCountRow(userA, presetId, total = 50, syncedTotal = 40, totalCounted = 90, accumulatorId = "acc-old", beadImageUrl = "bead"))

        val result = engine().resetAccumulator(presetId)

        assertEquals(Outcome.Success(Unit), result)
        assertEquals(listOf("update acc-old 50", "delete acc-old"), remote.calls)
        val after = read()
        assertNull(after.accumulatorId)
        assertEquals(0, after.total)
        assertEquals(0, after.syncedTotal)
        assertFalse(after.isDirty)
        assertEquals(100, after.totalCounted) // the lifetime count and bead picture stay
        assertEquals("bead", after.beadImageUrl)
    }

    @Test
    fun `reset skips PUT when fully synced then soft-deletes accumulator`() = runTest {
        write(MalaCountRow(userA, presetId, total = 50, syncedTotal = 50, accumulatorId = "acc-old"))

        engine().resetAccumulator(presetId)

        assertEquals(listOf("delete acc-old"), remote.calls)
        assertNull(read().accumulatorId)
        assertEquals(0, read().total)
        assertEquals(0, read().syncedTotal)
    }

    @Test
    fun `reset with no server accumulator only clears local session`() = runTest {
        write(MalaCountRow(userA, presetId))

        engine().resetAccumulator(presetId)

        assertTrue(remote.calls.isEmpty())
        assertNull(read().accumulatorId)
        assertEquals(0, read().total)
    }

    @Test
    fun `a failed reset keeps the count and says why`() = runTest {
        write(MalaCountRow(userA, presetId, total = 50, syncedTotal = 50, accumulatorId = "acc-old"))
        remote.onDelete = { throw NetworkException("offline") }

        val result = engine().resetAccumulator(presetId)

        assertTrue(result is Outcome.Error)
        assertEquals(50, read().total)
        assertEquals("acc-old", read().accumulatorId)
    }

    @Test
    fun `reset signed out fails without a request`() = runTest {
        val result = engine(userId = null).resetAccumulator(presetId)

        assertTrue((result as Outcome.Error).failure is AuthenticationFailure)
        assertTrue(remote.calls.isEmpty())
    }

    @Test
    fun `flushes dirty group counts via POST absolute total`() = runTest {
        writeGroup(GroupMalaCountRow(userA, groupAccId, total = 42, syncedTotal = 30))

        engine().flush(SyncReason.DEBOUNCE)

        assertEquals(listOf("submitGroup $groupAccId 42"), remote.calls)
        assertEquals(42, counts.readGroup(userA, groupAccId).syncedTotal)
        assertFalse(counts.readGroup(userA, groupAccId).isDirty)
    }

    @Test
    fun `failed group flush keeps entry dirty for retry`() = runTest {
        writeGroup(GroupMalaCountRow(userA, groupAccId, total = 10))
        remote.onSubmitGroup = { _, _ -> throw NetworkException("offline") }

        engine().flush(SyncReason.LAUNCH)

        assertEquals(0, counts.readGroup(userA, groupAccId).syncedTotal)
        assertTrue(counts.readGroup(userA, groupAccId).isDirty)
    }

    @Test
    fun `group flush only touches current user entries`() = runTest {
        writeGroup(GroupMalaCountRow(userA, groupAccId, total = 5))
        writeGroup(GroupMalaCountRow(userB, "group-acc-b", total = 9))

        engine(userId = userA).flush(SyncReason.LAUNCH)

        assertEquals(listOf("submitGroup $groupAccId 5"), remote.calls)
        assertTrue(counts.readGroup(userB, "group-acc-b").isDirty)
    }

    @Test
    fun `group reset flushes dirty tail then soft-deletes group count`() = runTest {
        writeGroup(GroupMalaCountRow(userA, groupAccId, total = 50, syncedTotal = 40))

        engine().resetGroupAccumulator(groupAccId)

        assertEquals(listOf("submitGroup $groupAccId 50", "deleteGroup $groupAccId"), remote.calls)
        assertEquals(GroupMalaCountRow(userA, groupAccId), counts.readGroup(userA, groupAccId))
    }

    @Test
    fun `group reset skips POST when fully synced then soft-deletes`() = runTest {
        writeGroup(GroupMalaCountRow(userA, groupAccId, total = 50, syncedTotal = 50))

        engine().resetGroupAccumulator(groupAccId)

        assertEquals(listOf("deleteGroup $groupAccId"), remote.calls)
        assertEquals(0, counts.readGroup(userA, groupAccId).total)
    }

    // Triggers

    @Test
    fun `a tap sends after 5 quiet seconds, and each tap restarts the wait`() = runTest {
        val engine = engine()
        counts.add(userA, presetId)
        engine.onTap(roundComplete = false)
        advanceTimeBy(4_000)
        counts.add(userA, presetId)
        engine.onTap(roundComplete = false)
        advanceTimeBy(4_000)
        runCurrent()

        assertTrue(remote.calls.isEmpty())

        advanceTimeBy(1_001)
        runCurrent()

        assertEquals(listOf("create $presetId", "update acc-$presetId 2"), remote.calls)
    }

    @Test
    fun `a finished round sends at once`() = runTest {
        val engine = engine()
        counts.add(userA, presetId, 108)

        engine.onTap(roundComplete = true)
        runCurrent()

        assertEquals(listOf("create $presetId", "update acc-$presetId 108"), remote.calls)
    }

    @Test
    fun `start sends what was left, and again when back online`() = runTest {
        write(MalaCountRow(userA, presetId, total = 3, accumulatorId = "acc-1"))
        val engine = engine()

        engine.start()
        runCurrent()
        counts.add(userA, presetId)
        backOnline.emit(Unit)
        runCurrent()

        assertEquals(listOf("update acc-1 3", "update acc-1 4"), updates())
    }

    @Test
    fun `a failure is retried after 2 then 4 seconds`() = runTest {
        write(MalaCountRow(userA, presetId, total = 5, accumulatorId = "acc-1"))
        var fail = 2
        remote.onUpdate = { id, count -> if (fail-- > 0) throw NetworkException("offline") else MalaCount(accumulatorId = id, total = count) }
        val engine = engine()

        engine.flush(SyncReason.DEBOUNCE)
        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(2, updates().size)
        advanceTimeBy(4_001)
        runCurrent()

        assertEquals(3, updates().size)
        assertFalse(read().isDirty)
    }

    @Test
    fun `a trigger during a sync only asks it to sweep again`() = runTest {
        write(MalaCountRow(userA, presetId, total = 10, accumulatorId = "acc-1"))
        val firstPush = CompletableDeferred<MalaCount>()
        var calls = 0
        remote.onUpdate = { id, count -> if (++calls == 1) firstPush.await() else MalaCount(accumulatorId = id, total = count) }
        val engine = engine()

        launch { engine.flush(SyncReason.DEBOUNCE) }
        runCurrent()
        counts.add(userA, presetId, 2)
        assertFalse(engine.flush(SyncReason.TAP)) // collapsed into the running one
        firstPush.complete(MalaCount(accumulatorId = "acc-1", total = 10))
        runCurrent()

        assertEquals(listOf("update acc-1 10", "update acc-1 12"), updates())
    }

    @Test
    fun `each confirmed count is announced`() = runTest {
        write(MalaCountRow(userA, presetId, total = 1, accumulatorId = "acc-1"))
        writeGroup(GroupMalaCountRow(userA, groupAccId, total = 1))
        val engine = engine()
        val events = mutableListOf<SyncedCount>()
        backgroundScope.launch { engine.synced.collect { events += it } }
        runCurrent()

        engine.flush(SyncReason.LAUNCH)
        runCurrent()

        assertEquals(listOf(SyncedCount.Personal(presetId), SyncedCount.Group(groupAccId)), events)
    }
}
