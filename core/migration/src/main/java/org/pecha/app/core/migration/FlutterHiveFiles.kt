package org.pecha.app.core.migration

import android.content.Context
import java.io.File
import java.util.Locale

/**
 * The Hive boxes the Flutter app left in its documents folder.
 *
 * Flutter calls `Hive.initFlutter()` with no sub-folder, so boxes are in
 * path_provider's documents directory, `<data dir>/app_flutter`, named
 * `<box name in lower case>.hive`. Read only: nothing is renamed, written or
 * deleted, so the Flutter files stay as they were. Reads block; call off the
 * main thread.
 */
class FlutterHiveFiles(private val dir: File) : HiveBoxSource {
    /**
     * The box [name], or null when the Flutter app never wrote it. As Hive
     * does on open, `<name>.hive` wins and `<name>.hivec` (a compaction the
     * app was killed during) is used only when there is no `.hive`. Only the
     * string keys [keep] accepts are decoded.
     */
    override fun read(name: String, keep: (String) -> Boolean): HiveBox? {
        val base = name.lowercase(Locale.ROOT)
        val file = File(dir, "$base.hive").takeIf { it.isFile }
            ?: File(dir, "$base.hivec").takeIf { it.isFile }
            ?: return null
        return HiveBoxReader.read(file.readBytes(), keep)
    }

    fun read(name: String): HiveBox? = read(name) { true }

    companion object {
        /** `applicationInfo.dataDir`, since `Context.dataDir` needs API 24 and `getDir` would create the folder. */
        fun of(context: Context) = FlutterHiveFiles(File(context.applicationInfo.dataDir, "app_flutter"))
    }
}

/** Where the move-over reads Flutter's boxes from: [FlutterHiveFiles] in the app. */
fun interface HiveBoxSource {
    /** The box [name] with only the string keys [keep] accepts, or null when there is none. */
    fun read(name: String, keep: (String) -> Boolean): HiveBox?
}
