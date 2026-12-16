package org.pecha.app.core.practice

import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.int

/**
 * How many series and chants the user's routine holds. Ported from Flutter
 * `RoutineInfoModel` and the `RoutineInfo` entity (WeBuddhist-app d3a07e671).
 */
data class RoutineInfo(val seriesCount: Int, val recitationCount: Int) {
    /** Plans and chants together: the "N sessions" on Home's My practices. */
    val totalCount: Int get() = seriesCount + recitationCount

    companion object {
        /** Missing counts read as 0; `{}` (no routine yet) is zero of each. */
        fun fromJson(json: JsonObject) = RoutineInfo(
            seriesCount = json.int("series_count") ?: 0,
            recitationCount = json.int("recitation_count") ?: 0,
        )
    }
}
