package org.pecha.app.core.migration

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.pecha.app.core.mala.FakeGroupMalaCountDao
import org.pecha.app.core.mala.FakeMalaCountDao
import org.pecha.app.core.mala.GroupMalaCountRow
import org.pecha.app.core.mala.MalaCountRow
import org.pecha.app.core.plans.FakePendingPlanActionDao
import org.pecha.app.core.plans.FakePendingSeriesEnrollmentDao
import org.pecha.app.core.plans.PendingPlanActionRow
import org.pecha.app.core.timer.FakePendingTimerStopDao
import org.pecha.app.core.timer.PendingTimerStopRow

/** Fixture boxes in `hive/flutter_data` were written by hive 2.2.3 (`gen.dart.txt` there). */
class FlutterDataMigrationTest {
    @get:Rule val tmp = TemporaryFolder()

    private val counts = FakeMalaCountDao()
    private val groups = FakeGroupMalaCountDao()
    private val actions = FakePendingPlanActionDao()
    private val series = FakePendingSeriesEnrollmentDao()
    private val stops = FakePendingTimerStopDao()
    private val beads = mutableMapOf<String, ByteArray>()
    private val progress = object : DataMigrationProgress {
        override var done = false
        override var attempts = 0
        override var moved = emptySet<String>()
    }
    private val recorded = mutableListOf<String>()

    private val boxNames = listOf("mala_counts", "mala_group_counts", "plans_local_data", "home_local_data", "timers_local_data")

    @Before
    fun copyFixtures() {
        for (name in boxNames) File(tmp.root, "$name.hive").writeBytes(fixture(name))
    }

    private fun fixture(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/hive/flutter_data/$name.hive")) { name }.use { it.readBytes() }

    private fun migration(
        boxes: HiveBoxSource = FlutterHiveFiles(tmp.root),
        beadCache: BeadImageCache = BeadImageCache { url, bytes -> beads[url] = bytes },
    ) = FlutterDataMigration(
        boxes = boxes,
        malaCounts = counts,
        groupCounts = groups,
        planActions = actions,
        seriesEnrollments = series,
        timerStops = stops,
        beadImages = beadCache,
        progress = progress,
        nonFatals = { _, where -> recorded += where },
        now = { 50_000L },
    )

    @Test
    fun `mala counts move with their sync state, for every user`() = runTest {
        migration().runOnce()

        assertEquals(
            MalaCountRow("user-1", "preset-a", total = 216, syncedTotal = 108, totalCounted = 1000, accumulatorId = "acc-1", beadImageUrl = "https://cdn.example/bead-a.png"),
            counts.count("user-1", "preset-a"),
        )
        assertEquals(MalaCountRow("user-1", "preset-b", total = 54, syncedTotal = 54, totalCounted = 54), counts.count("user-1", "preset-b"))
        assertEquals(MalaCountRow("user-2", "preset-a", total = 7), counts.count("user-2", "preset-a"))
        assertEquals(listOf("preset-a"), counts.dirtyPresetIds("user-1"))
    }

    @Test
    fun `catalogue copies and unreadable counts are left behind`() = runTest {
        migration().runOnce()

        assertEquals(setOf("user-1" to "preset-a", "user-1" to "preset-b", "user-2" to "preset-a"), counts.rows.value.keys)
    }

    @Test
    fun `the bead picture goes into the image cache under its url`() = runTest {
        migration().runOnce()

        assertEquals(setOf("https://cdn.example/bead-a.png"), beads.keys)
        assertArrayEquals("bead-png-bytes".toByteArray(), beads.getValue("https://cdn.example/bead-a.png"))
    }

    @Test
    fun `a bead picture that fails to cache does not stop the move`() = runTest {
        migration(beadCache = { _, _ -> error("disk full") }).runOnce()

        assertEquals(216, counts.count("user-1", "preset-a")?.total)
        assertTrue(progress.done)
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun `space mala counts move`() = runTest {
        migration().runOnce()

        assertEquals(GroupMalaCountRow("user-1", "group-x", total = 30, syncedTotal = 10), groups.count("user-1", "group-x"))
    }

    @Test
    fun `plan actions move oldest first, and one naming nothing is dropped`() = runTest {
        migration().runOnce()

        assertEquals(
            listOf(
                PendingPlanActionRow(1, "user-1", "subscribe", "plan-1", 1000),
                PendingPlanActionRow(2, "user-1", "completeSubTask", "sub-1", 2000),
                PendingPlanActionRow(3, "user-1", "completeTask", "task-1", 3000),
                PendingPlanActionRow(4, "user-1", "unsubscribe", "plan-2", 5000),
            ),
            actions.pending("user-1"),
        )
        assertTrue(actions.pending("user-2").isEmpty())
    }

    @Test
    fun `series enrolments move in the order they were queued`() = runTest {
        migration().runOnce()

        assertEquals(listOf("series-2", "series-1"), series.rows.filter { it.userId == "user-1" }.sortedBy { it.createdAtMs }.map { it.seriesId })
    }

    @Test
    fun `timer stops move, and one without a timer is dropped`() = runTest {
        migration().runOnce()

        assertEquals(
            listOf(
                PendingTimerStopRow(1, "user-1", "timer-1", 600_000, 1000),
                PendingTimerStopRow(2, "user-1", "timer-2", 1_200_000, 3000),
            ),
            stops.forUser("user-1"),
        )
    }

    @Test
    fun `it runs once`() = runTest {
        migration().runOnce()
        assertTrue(progress.done)
        assertEquals(1, progress.attempts)

        counts.rows.value = emptyMap()
        migration().runOnce()

        assertTrue(counts.rows.value.isEmpty())
    }

    @Test
    fun `running again moves nothing twice and keeps native rows`() = runTest {
        migration().runOnce()
        counts.upsert(MalaCountRow("user-1", "preset-a", total = 300, syncedTotal = 300))
        progress.done = false

        migration().runOnce()

        assertEquals(300, counts.count("user-1", "preset-a")?.total)
        assertEquals(4, actions.pending("user-1").size)
        assertEquals(2, series.of("user-1").size)
        assertEquals(2, stops.forUser("user-1").size)
    }

    @Test
    fun `no Flutter app before means nothing to move`() = runTest {
        migration(boxes = FlutterHiveFiles(File(tmp.root, "missing"))).runOnce()

        assertTrue(counts.rows.value.isEmpty())
        assertTrue(actions.rows.isEmpty())
        assertTrue(progress.done)
    }

    @Test
    fun `a broken box does not block the others or startup`() = runTest {
        File(tmp.root, "plans_local_data.hive").writeBytes(byteArrayOf(9, 9, 9, 9, 9, 9, 9, 9, 9))
        File(tmp.root, "mala_counts.hive").writeBytes(fixture("mala_counts").copyOf(120))

        migration().runOnce()

        assertTrue(actions.rows.isEmpty())
        assertEquals(2, stops.forUser("user-1").size)
        assertEquals(30, groups.count("user-1", "group-x")?.total)
        assertTrue(progress.done)
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun `a box that fails to move is tried again on the next launches, then given up`() = runTest {
        var failing = true
        val boxes = HiveBoxSource { name, keep ->
            if (failing && name == "timers_local_data") throw java.io.IOException("busy")
            FlutterHiveFiles(tmp.root).read(name, keep)
        }

        migration(boxes).runOnce()
        assertFalse(progress.done)
        assertEquals(listOf("migration: move Flutter timer stops"), recorded)
        assertEquals(1, counts.dirtyPresetIds("user-1").size)

        failing = false
        migration(boxes).runOnce()
        assertTrue(progress.done)
        assertEquals(2, stops.forUser("user-1").size)
        assertEquals(4, actions.pending("user-1").size)
    }

    @Test
    fun `a retry does not move again what the first launch moved and the app has since sent`() = runTest {
        var failing = true
        val boxes = HiveBoxSource { name, keep ->
            if (failing && name == "mala_counts") throw java.io.IOException("busy")
            FlutterHiveFiles(tmp.root).read(name, keep)
        }
        migration(boxes).runOnce()
        assertFalse(progress.done)
        // The app sends the moved queues during that session, which empties them.
        actions.rows.clear()
        stops.rows.clear()
        series.rows.clear()
        groups.rows.value = emptyMap()

        failing = false
        migration(boxes).runOnce()

        assertTrue(progress.done)
        assertEquals(216, counts.count("user-1", "preset-a")?.total)
        assertTrue(actions.rows.isEmpty())
        assertTrue(stops.rows.isEmpty())
        assertTrue(series.rows.isEmpty())
        assertTrue(groups.rows.value.isEmpty())
    }

    @Test
    fun `gives up after the last attempt`() = runTest {
        val boxes = HiveBoxSource { _, _ -> throw java.io.IOException("busy") }
        repeat(FlutterDataMigration.MAX_ATTEMPTS) { migration(boxes).runOnce() }

        assertTrue(progress.done)
        assertEquals(FlutterDataMigration.MAX_ATTEMPTS, progress.attempts)
    }

    @Test
    fun `keys split at the last colon`() {
        assertEquals("google-oauth2|1" to "preset", FlutterDataMigration.userAndId("google-oauth2|1:preset"))
        assertEquals("a:b" to "c", FlutterDataMigration.userAndId("a:b:c"))
        assertNull(FlutterDataMigration.userAndId("stray"))
        assertNull(FlutterDataMigration.userAndId(":preset"))
        assertNull(FlutterDataMigration.userAndId("user:"))
    }
}
