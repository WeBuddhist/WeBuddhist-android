package org.pecha.app.core.migration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Fixtures in `src/test/resources/hive/` were written by hive 2.2.3 itself
 * (the version in Flutter's `pubspec.lock`), with `gen.dart.txt` next to them.
 */
class HiveBoxReaderTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun fixture(name: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/hive/$name")) { name }.use { it.readBytes() }

    @Test
    fun `reads string values as Hive left them`() {
        val box = HiveBoxReader.read(fixture("mixed_box.hive"))

        assertEquals("hello", box.strings["plain"])
        assertEquals("second", box.strings["overwritten"])
        assertEquals("བཀྲ་ཤིས་བདེ་ལེགས།", box.strings["tibetan"])
        assertEquals("x".repeat(300), box.strings["long"])
        assertEquals("""{"total":108,"syncedTotal":27,"accumulatorId":null}""", box.strings["json"])
        assertEquals("", box.strings["empty"])
        assertFalse(box.damaged)
    }

    @Test
    fun `a deleted key is gone`() {
        val box = HiveBoxReader.read(fixture("mixed_box.hive"))

        assertFalse("deleted" in box.strings)
    }

    @Test
    fun `only the keys asked for are read, an overwritten one at its last value`() {
        val box = HiveBoxReader.read(fixture("mixed_box.hive")) { it == "plain" || it == "overwritten" }

        assertEquals(mapOf("plain" to "hello", "overwritten" to "second"), box.strings)
        assertFalse(box.damaged)
    }

    @Test
    fun `integer keys are skipped and counted`() {
        val box = HiveBoxReader.read(fixture("mixed_box.hive"))

        assertEquals(setOf("plain", "overwritten", "tibetan", "long", "json", "empty"), box.strings.keys)
        assertEquals(1, box.skippedKeys)
    }

    @Test
    fun `values that are not strings are skipped and counted`() {
        val box = HiveBoxReader.read(fixture("untyped.hive"))

        assertEquals(mapOf("str" to "kept"), box.strings)
        assertEquals(2, box.skippedKeys)
    }

    @Test
    fun `reads a Flutter mala box with per-user keys`() {
        val box = HiveBoxReader.read(fixture("mala_counts.hive"))

        assertEquals(
            mapOf(
                "user-1:preset-a" to """{"total":216,"syncedTotal":108,"totalCounted":1000}""",
                "user-2:preset-a" to """{"total":5,"syncedTotal":5}""",
            ),
            box.strings,
        )
    }

    @Test
    fun `an empty file is an empty box`() {
        val box = HiveBoxReader.read(ByteArray(0))

        assertEquals(HiveBox(emptyMap()), box)
    }

    @Test
    fun `a frame cut short keeps the frames before it`() {
        val bytes = fixture("mala_counts.hive")

        val box = HiveBoxReader.read(bytes.copyOf(bytes.size - 3))

        assertEquals(setOf("user-1:preset-a"), box.strings.keys)
        assertTrue(box.damaged)
    }

    @Test
    fun `a frame failing its checksum keeps the frames before it`() {
        val bytes = fixture("mala_counts.hive")
        bytes[bytes.size - 10] = (bytes[bytes.size - 10] + 1).toByte()

        val box = HiveBoxReader.read(bytes)

        assertEquals(setOf("user-1:preset-a"), box.strings.keys)
        assertTrue(box.damaged)
    }

    @Test
    fun `garbage is a damaged empty box, not a crash`() {
        val box = HiveBoxReader.read(byteArrayOf(0x7F, 0, 0, 0, 1, 2, 3))

        assertEquals(emptyMap<String, String>(), box.strings)
        assertTrue(box.damaged)
    }

    @Test
    fun `files are found by lower-case name`() {
        File(tmp.root, "mala_counts.hive").writeBytes(fixture("mala_counts.hive"))

        val box = FlutterHiveFiles(tmp.root).read("Mala_Counts")

        assertEquals(2, box?.strings?.size)
    }

    @Test
    fun `a box the Flutter app never wrote is null`() {
        assertNull(FlutterHiveFiles(tmp.root).read("plans_local_data"))
    }

    @Test
    fun `a compacted file is used only when there is no hive file`() {
        File(tmp.root, "mala_counts.hivec").writeBytes(fixture("mala_counts.hive"))
        assertEquals(2, FlutterHiveFiles(tmp.root).read("mala_counts")?.strings?.size)

        File(tmp.root, "mala_counts.hive").writeBytes(ByteArray(0))
        assertEquals(0, FlutterHiveFiles(tmp.root).read("mala_counts")?.strings?.size)
    }

    @Test
    fun `reading leaves the Flutter files untouched`() {
        val file = File(tmp.root, "mala_counts.hivec").apply { writeBytes(fixture("mala_counts.hive")) }

        FlutterHiveFiles(tmp.root).read("mala_counts")

        assertTrue(file.exists())
        assertFalse(File(tmp.root, "mala_counts.hive").exists())
    }
}
