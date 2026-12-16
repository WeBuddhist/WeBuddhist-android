package org.pecha.app.core.timer

import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.int
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/**
 * A sound to play during a timer session (`GET /ambient-sounds`). Ported
 * from Flutter `ambient_sound.dart` and its model (WeBuddhist-app
 * d3a07e671). The links are presigned and expire, so the list is fetched
 * each time the picker opens and never stored.
 */
data class AmbientSound(
    val id: String,
    val name: String,
    val url: String,
    /** Sent, not drawn yet: cards show the waveform icon. */
    val imageUrl: String? = null,
    val isDefault: Boolean = false,
    val displayOrder: Int = 0,
) {
    companion object {
        /** The `sounds`, by `display_order` (ties keep the server's order). */
        fun listOf(json: JsonObject): List<AmbientSound> = json.objects("sounds").map {
            AmbientSound(
                id = it.string("id").orEmpty(),
                name = it.string("name").orEmpty(),
                url = it.string("url").orEmpty(),
                imageUrl = it.string("image_url"),
                isDefault = it.bool("is_default") ?: false,
                displayOrder = it.int("display_order") ?: 0,
            )
        }.sortedBy { it.displayOrder }
    }
}
