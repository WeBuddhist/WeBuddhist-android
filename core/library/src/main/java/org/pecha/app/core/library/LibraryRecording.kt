package org.pecha.app.core.library

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.nonBlank
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/*
 * Performances and their audio files. Ported from Flutter
 * `library/data/models/library_recording.dart` (WeBuddhist-app 19a2d0e2a).
 */

/**
 * One audio file of a performance, from `/v2/editions/{id}/recordings` or
 * `/v2/audios/{id}/recordings`. A recording with an [editionId] follows that
 * edition's text, so its cues can highlight that edition's verses.
 */
data class LibraryRecording(
    val id: String,
    val title: Map<String, String> = emptyMap(),
    val durationMs: Int? = null,
    val audioId: String? = null,
    val textId: String? = null,
    val editionId: String? = null,
    val format: String? = null,
) {
    /** Title in [language], else English, else any title, else empty. */
    fun titleIn(language: String?): String = pickLocalized(title, language)

    companion object {
        /** Null without an `id`. */
        fun fromJson(json: JsonObject): LibraryRecording? {
            val id = json.nonBlank("id") ?: return null
            return LibraryRecording(
                id = id,
                title = json.stringMap("title"),
                durationMs = json.int("duration_ms"),
                audioId = json.string("audio_id"),
                textId = json.string("text_id"),
                editionId = json.string("edition_id"),
                format = json.string("format"),
            )
        }
    }
}

/**
 * A performance of a text, from `/v2/texts/{id}/audios`: its title,
 * language, performers and the ids of its [recordingIds].
 */
data class LibraryAudio(
    val id: String,
    val title: Map<String, String> = emptyMap(),
    val language: String? = null,
    val textId: String? = null,
    val performerNames: List<String> = emptyList(),
    val recordingIds: List<String> = emptyList(),
) {
    fun titleIn(language: String?): String = pickLocalized(title, language)

    companion object {
        /** Null without an `id`. */
        fun fromJson(json: JsonObject): LibraryAudio? {
            val id = json.nonBlank("id") ?: return null
            return LibraryAudio(
                id = id,
                title = json.stringMap("title"),
                language = json.string("language"),
                textId = json.string("text_id"),
                performerNames = json.objects("contributions")
                    .map { pickLocalized(it.stringMap("name"), null) }
                    .filter { it.isNotEmpty() },
                recordingIds = json.stringList("recordings"),
            )
        }
    }
}

/**
 * A presigned [url] any player can open without an API key, valid for
 * [expiresIn] seconds or until [expiresAt]. Flutter reads
 * `/v2/recordings/{id}/audio-url` (`expires_in`); the library spec now
 * serves `/v2/recordings/{id}/content/url` (`expires_at`), so both are read.
 */
data class LibraryAudioUrl(
    val url: String,
    val expiresIn: Int? = null,
    val expiresAt: Instant? = null,
) {
    companion object {
        fun fromJson(json: JsonObject) = LibraryAudioUrl(
            url = json.string("url").orEmpty().trim(),
            expiresIn = json.int("expires_in"),
            expiresAt = json.instant("expires_at"),
        )
    }
}
