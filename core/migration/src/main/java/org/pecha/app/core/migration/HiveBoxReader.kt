package org.pecha.app.core.migration

import java.util.zip.CRC32

/**
 * What a Flutter Hive box held: its string values by string key.
 *
 * @property skippedKeys keys whose value is not a string, or integer keys;
 *   the Flutter boxes moved over are all `Box<String>` with string keys, so
 *   this is only counted for the log.
 * @property damaged the file ends in a frame that is cut short or fails its
 *   checksum (the app was killed mid-write). Everything before it is kept, as
 *   Hive's own crash recovery does.
 */
data class HiveBox(
    val strings: Map<String, String>,
    val skippedKeys: Int = 0,
    val damaged: Boolean = false,
)

/**
 * Reads the bytes of a Hive 2.x box file (`<name>.hive`) without Hive.
 *
 * The file is a list of frames, each:
 * `uint32 length` (whole frame, little endian), key, value, `uint32 crc32`
 * (of everything before it in the frame). The key is a type byte, then a
 * `uint32` (0) or a length byte and UTF-8 (1). A frame with no value bytes
 * deletes its key; a later frame for a key replaces an earlier one. Only
 * string values (type 4: `uint32` length and UTF-8) are kept. Boxes are read
 * unencrypted, as the Flutter app opens them.
 *
 * Mirrors `BinaryReaderImpl.readFrame` in hive 2.2.3 (Flutter `pubspec.lock`).
 *
 * [read]'s `keep` picks the string keys to decode; the others are checked
 * and stepped over, so a box full of cached server copies is not decoded
 * just to find the few keys moved over.
 */
object HiveBoxReader {
    private const val KEY_UINT = 0
    private const val KEY_STRING = 1
    private const val VALUE_STRING = 4
    private const val MIN_FRAME = 8

    fun read(bytes: ByteArray, keep: (String) -> Boolean = { true }): HiveBox {
        // A key mapped to null holds a value that is not a string.
        val values = LinkedHashMap<Any, String?>()
        var offset = 0
        var damaged = false
        while (offset < bytes.size) {
            val remaining = bytes.size - offset
            if (remaining < 4) {
                damaged = true
                break
            }
            val length = uint32(bytes, offset)
            if (length < MIN_FRAME || length > remaining) {
                damaged = true
                break
            }
            val frameLength = length.toInt()
            val crc = CRC32().apply { update(bytes, offset, frameLength - 4) }.value
            if (crc != uint32(bytes, offset + frameLength - 4)) {
                damaged = true
                break
            }
            val ok = readFrame(bytes, offset + 4, offset + frameLength - 4, values, keep)
            if (!ok) {
                damaged = true
                break
            }
            offset += frameLength
        }
        val strings = LinkedHashMap<String, String>()
        var skipped = 0
        for ((key, value) in values) {
            if (key is String && value != null) strings[key] = value else skipped++
        }
        return HiveBox(strings, skipped, damaged)
    }

    /** Applies the frame in `[start, end)` to [values]; false when it is malformed. */
    private fun readFrame(
        bytes: ByteArray,
        start: Int,
        end: Int,
        values: MutableMap<Any, String?>,
        keep: (String) -> Boolean,
    ): Boolean {
        var at = start
        if (at >= end) return false
        val key: Any = when (bytes[at++].toInt() and 0xFF) {
            KEY_UINT -> {
                if (end - at < 4) return false
                uint32(bytes, at).also { at += 4 }
            }
            KEY_STRING -> {
                if (at >= end) return false
                val size = bytes[at++].toInt() and 0xFF
                if (end - at < size) return false
                String(bytes, at, size, Charsets.UTF_8).also { at += size }
            }
            else -> return false
        }
        if (key is String && !keep(key)) return true
        if (at == end) {
            values.remove(key)
            return true
        }
        val type = bytes[at++].toInt() and 0xFF
        if (type != VALUE_STRING) {
            values.remove(key)
            values[key] = null
            return true
        }
        if (end - at < 4) return false
        val size = uint32(bytes, at)
        at += 4
        if (size > end - at) return false
        values.remove(key)
        values[key] = String(bytes, at, size.toInt(), Charsets.UTF_8)
        return true
    }

    private fun uint32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xFF) or
            ((bytes[at + 1].toLong() and 0xFF) shl 8) or
            ((bytes[at + 2].toLong() and 0xFF) shl 16) or
            ((bytes[at + 3].toLong() and 0xFF) shl 24)
}
