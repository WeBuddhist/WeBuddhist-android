package org.pecha.app.core.mala

import kotlinx.serialization.json.JsonObject
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.image
import org.pecha.app.core.json.int
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage

/*
 * How the user's mala looks: the bead skin and the deity picture per mantra.
 * Ported from Flutter `mala_skin.dart`, `mala_image_option.dart`,
 * `mantra_appearance.dart` and the parsing in
 * `mala_appearance_remote_datasource.dart` (WeBuddhist-app d3a07e671).
 */

/** A bead skin (`GET /v2/mala-skins`). */
data class MalaSkin(val id: String, val name: String, val url: String, val isDefault: Boolean = false) {
    /** "bodhi_seed" reads "Bodhi seed". */
    val displayName: String
        get() = name.replace('_', ' ').trim().replaceFirstChar { it.uppercaseChar() }

    companion object {
        /** The `mala_skins` of a body; a skin without an id or a url is left out, as there is nothing to draw. */
        fun listOf(json: JsonObject?): List<MalaSkin> = json?.objects("mala_skins").orEmpty().mapNotNull { item ->
            val id = item.string("id") ?: return@mapNotNull null
            val url = item.string("url")?.ifEmpty { null } ?: return@mapNotNull null
            MalaSkin(id, item.string("name").orEmpty(), url, isDefault = item.bool("default") == true || item.bool("is_default") == true)
        }
    }
}

/** A deity picture a mantra offers (`GET /v2/mantras/{id}/images`). */
data class MalaImageOption(val id: String, val image: ResponsiveImage, val isDefault: Boolean = false) {
    companion object {
        /** The `deity_images`, by `display_order` (ties keep the server's order); ones without an id or a picture are left out. */
        fun listOf(json: JsonObject?): List<MalaImageOption> = json?.objects("deity_images").orEmpty()
            .mapIndexedNotNull { index, item ->
                val id = item.string("id") ?: return@mapIndexedNotNull null
                val image = item.image("image")?.takeUnless { it.isEmpty } ?: return@mapIndexedNotNull null
                (item.int("display_order") ?: index) to MalaImageOption(id, image, isDefault = item.bool("is_default") == true)
            }
            .sortedBy { it.first }
            .map { it.second }
    }
}

/** What the user picked for a mantra (`GET/PATCH /v2/users/me/mantras/{id}/appearance`). Null ids: the default. */
data class MantraAppearance(
    val mantraId: String,
    val deityImageId: String? = null,
    val malaSkinId: String? = null,
    val deityImage: ResponsiveImage? = null,
    val malaSkinUrl: String? = null,
) {
    companion object {
        fun fromJson(mantraId: String, json: JsonObject?) = MantraAppearance(
            mantraId = json?.string("mantra_id") ?: mantraId,
            deityImageId = json?.string("deity_image_id"),
            malaSkinId = json?.string("mala_skin_id"),
            deityImage = json?.image("deity_image")?.takeUnless { it.isEmpty },
            malaSkinUrl = json?.string("mala_skin_url")?.ifEmpty { null },
        )
    }
}

/** A change to one appearance field: [id] null goes back to the default. A field not passed is left as it is. */
data class AppearancePick(val id: String?)
