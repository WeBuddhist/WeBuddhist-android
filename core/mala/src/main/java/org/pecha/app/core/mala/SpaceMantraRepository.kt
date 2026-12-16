package org.pecha.app.core.mala

import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.outcome

/** A picture picked for a mala request. */
class MalaRequestImage(val bytes: ByteArray, val fileName: String, val mimeType: String)

/**
 * A space's own malas and its mala requests. Ported from Flutter
 * `SpaceMantraRepositoryImpl` (WeBuddhist-app d3a07e671). Network only: the
 * bead pictures are presigned and expire, so nothing here is stored.
 */
class SpaceMantraRepository(private val remote: SpaceMantraRemote, private val appearance: MalaAppearanceRemote) {
    /**
     * The space's malas in [language]. The server's list includes the
     * platform's mantras, which are not the space's own, so they are taken
     * out. One request after the other, so a refusal on the space's list
     * comes back as that refusal.
     */
    suspend fun spaceMalas(spaceId: String, language: String): Outcome<List<SpaceMala>> = outcome("Failed to load space malas") {
        val mantras = remote.spaceMantras(spaceId)
        if (mantras.isEmpty()) return@outcome emptyList()
        val platformIds = remote.platformMantraIds()
        mantras.filterNot { it.id in platformIds }.mapNotNull { it.toMala(language) }
    }

    /** Sends a mala request; a picture is uploaded first, and when its upload fails no request is sent. */
    suspend fun requestSpaceMala(spaceId: String, draft: SpaceMalaDraft, image: MalaRequestImage? = null): Outcome<MalaRequest> =
        outcome("Failed to request a space mala") {
            val key = image?.let { remote.uploadRequestImage(spaceId, it.bytes, it.fileName, it.mimeType) }
            remote.createRequest(spaceId, malaRequestBody(draft, backgroundImageKey = key))
        }

    /** The requests waiting for the team's review; ones without an id are left out. */
    suspend fun requestsInReview(spaceId: String): Outcome<List<MalaRequest>> = outcome("Failed to load mala requests") {
        remote.requests(spaceId, status = "IN_REVIEW").filter { it.id.isNotEmpty() }
    }

    /** The bead skins the space added. */
    suspend fun spaceSkins(spaceId: String): Outcome<List<MalaSkin>> = outcome("Failed to load space skins") { appearance.skins(spaceId) }
}
