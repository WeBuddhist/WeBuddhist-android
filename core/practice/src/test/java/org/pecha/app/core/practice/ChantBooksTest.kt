package org.pecha.app.core.practice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ported from Flutter `my_recitation_collection_models_test.dart` and the
 * page test of `my_recitation_collections_list_test.dart` (WeBuddhist-app
 * d3a07e671).
 */
class ChantBooksTest {
    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun item(text: String) = MyRecitationCollectionItem.fromJson(json(text))

    private fun book(text: String) = MyRecitationCollection.fromJson(json(text))

    private fun detail(text: String) = MyRecitationCollectionDetail.fromJson(json(text))

    // Items

    @Test
    fun `keeps a fractional display order`() {
        assertEquals(1.4, item("""{"id":"item-1","text_id":"text-1","title":"Morning chant","display_order":1.4}""").displayOrder, 0.0)
    }

    @Test
    fun `reads playable recordings sorted by display order`() {
        val item = item(
            """{"id":"item-1","text_id":"text-1","audio":[
              {"id":"a-2","title":" Second ","url":"https://cdn/2.mp3","duration_ms":61000,"display_order":2},
              {"id":"a-blank","title":"Blank","url":"  ","display_order":0},
              {"id":"a-null","title":"No url","url":null},
              {"id":"a-1","title":"First","url":"https://cdn/1.mp3","display_order":1,"reciter_name":"Dechen Angmo","image_url":"https://cdn/1.webp"},
              "not a map"]}""",
        )

        assertTrue(item.hasAudio)
        assertEquals(listOf("a-1", "a-2"), item.audio.map { it.id })
        assertEquals("Dechen Angmo", item.audio.first().reciterName)
        assertEquals("https://cdn/1.webp", item.audio.first().imageUrl)
        assertEquals("Second", item.audio.last().title)
        assertEquals(61000, item.audio.last().durationMs)
        assertNull(item.audio.last().reciterName)
    }

    @Test
    fun `has no audio when the field is missing or not a list`() {
        for (raw in listOf("null", "\"x\"", "[]")) {
            val item = item("""{"id":"item-1","text_id":"text-1","audio":$raw}""")
            assertTrue(item.audio.isEmpty())
            assertFalse(item.hasAudio)
        }
    }

    @Test
    fun `a blank reciter name or image url is absent`() {
        val audio = MyRecitationCollectionItemAudio.fromJson(json("""{"id":"a","url":"https://cdn/a.mp3","reciter_name":"  ","image_url":""}"""))

        assertNull(audio.reciterName)
        assertNull(audio.imageUrl)
        assertEquals("", audio.title)
    }

    @Test
    fun `an item without a title needs its text from the library`() {
        val item = item("""{"id":"i1","text_id":"t1"}""")

        assertTrue(item.needsText)
        assertFalse(item.withText("Tara", "bo").needsText)
    }

    // Books in a list

    @Test
    fun `reads audio_item_count when the backend sends it`() {
        val book = book("""{"id":"c-1","name":"Morning","item_count":6,"audio_item_count":2}""")

        assertEquals(2, book.audioItemCount)
        assertTrue(book.hasAudio)
    }

    @Test
    fun `names the source owner of an import, else the owner`() {
        val imported = book("""{"id":"c-1","name":"Evening","reference":{"owner":{"name":" Tuesday Group "}},"owner":{"name":"Someone else"}}""")
        assertEquals("Tuesday Group", imported.ownerName)
        assertTrue(imported.isImported)

        val public = book("""{"id":"c-2","name":"Morning","owner":{"name":"Dechen"}}""")
        assertEquals("Dechen", public.ownerName)
        assertFalse(public.isImported)

        assertNull(book("""{"id":"c-3","name":"Mine","owner":{"name":"  "}}""").ownerName)
    }

    @Test
    fun `defaults to no audio while the field is absent`() {
        val book = book("""{"id":"c-1","name":"Morning","item_count":6}""")

        assertEquals(0, book.audioItemCount)
        assertFalse(book.hasAudio)
    }

    @Test
    fun `reads the collections page`() {
        val row = """"img_url":"https://img.test/%s.webp","created_at":"2026-09-07T08:49:25.279166""""
        val page = MyRecitationCollectionsPage.fromJson(
            json(
                """{"collections":[{"id":"c1","name":"the","item_count":1,${row.format("c1")}},
                   {"id":"c2","name":"prayers","item_count":5,${row.format("c2")}}],"skip":0,"limit":20,"total":2}""",
            ),
        )

        assertEquals(listOf("the", "prayers"), page.collections.map { it.name })
        assertEquals(1, page.collections.first().itemCount)
        assertEquals("https://img.test/c1.webp", page.collections.first().imgUrl)
        assertEquals(2, page.total)
        assertFalse(page.hasMore)
    }

    // Details

    @Test
    fun `keeps each item's audio through the detail`() {
        val detail = detail("""{"id":"c-1","name":"Morning","items":[{"id":"i-1","text_id":"t-1","display_order":1,"audio":[{"id":"a","title":"A","url":"https://cdn/a.mp3"}]}]}""")

        assertEquals("https://cdn/a.mp3", detail.items.single().audio.single().url)
    }

    @Test
    fun `items are sorted by display order`() {
        val detail = detail("""{"id":"c","name":"n","items":[{"id":"i2","text_id":"t","display_order":2.5},{"id":"i1","text_id":"t","display_order":0.5}]}""")

        assertEquals(listOf("i1", "i2"), detail.items.map { it.id })
    }

    @Test
    fun `an imported collection is marked, with its source owner`() {
        val imported = detail("""{"id":"c-2","name":"Evening","reference":{"id":"src","source_type":"GROUP","owner":{"id":"u","name":" Tenzin "}}}""")
        assertTrue(imported.isImported)
        assertEquals("Tenzin", imported.ownerName)

        val own = detail("""{"id":"c-3","name":"Mine","reference":null}""")
        assertFalse(own.isImported)
        assertNull(own.ownerName)
    }

    // Space books

    @Test
    fun `a space detail carries its space, status and owner`() {
        val detail = detail("""{"id":"c1","group_id":"s1","name":"Refuge","status":"DRAFT","items":[]}""")

        assertTrue(detail.isSpaceBook)
        assertEquals("s1", detail.spaceId)
        assertEquals(ChantBookStatus.DRAFT, detail.status)
        assertEquals(ChantBookOwner.Space("s1"), detail.owner)
    }

    @Test
    fun `a personal book has no space and belongs to the user`() {
        val detail = detail("""{"id":"c1","name":"Mine","status":"PRIVATE"}""")

        assertFalse(detail.isSpaceBook)
        assertEquals(ChantBookOwner.Me, detail.owner)
        assertEquals(ChantBookStatus.PRIVATE, detail.status)
    }

    @Test
    fun `a list row reads group_id and status, an unknown status is null`() {
        val row = book("""{"id":"c1","name":"Refuge","group_id":"s1","status":"ARCHIVED"}""")

        assertEquals("s1", row.spaceId)
        assertNull(row.status)
    }

    @Test
    fun `v2 names the space space_id, on a detail and on a list row`() {
        val detail = detail("""{"id":"c1","space_id":"s1","name":"Refuge","status":"PUBLIC","reference":null,"owner":{"name":"Buddha's Words","avatar_url":null},"items":[]}""")
        val row = book("""{"id":"c1","space_id":"s1","name":"Refuge"}""")

        assertEquals("s1", detail.spaceId)
        assertEquals(ChantBookOwner.Space("s1"), detail.owner)
        assertTrue(row.isSpaceBook)
    }

    @Test
    fun `space_id wins over group_id, and a blank one is no space`() {
        assertEquals("s1", detail("""{"id":"c1","space_id":"s1","group_id":"old","name":"Refuge"}""").spaceId)
        assertNull(detail("""{"id":"c1","space_id":" ","name":"Mine"}""").spaceId)
    }

    @Test
    fun `space recordings use asset_url and keep the list order`() {
        val item = item("""{"id":"i1","text_id":"t1","display_order":3,"audio":[{"id":"a2","title":"Lama","asset_url":"https://cdn/2.mp3"},{"id":"a1","title":"Nuns","asset_url":"https://cdn/1.mp3"}]}""")

        assertEquals(3.0, item.displayOrder, 0.0)
        assertEquals(listOf("a2", "a1"), item.audio.map { it.id })
        assertEquals("https://cdn/2.mp3", item.audio.first().url)
    }

    // Whose book it is

    @Test
    fun `the user's own book has no space, reference or owner`() {
        assertTrue(detail("""{"id":"c1","name":"Mine","status":"PRIVATE","reference":null,"owner":null,"items":[]}""").isOwn)
    }

    @Test
    fun `a space's book is not the user's own`() {
        assertFalse(detail("""{"id":"c1","space_id":"s1","name":"Refuge","reference":null,"owner":null,"items":[]}""").isOwn)
    }

    @Test
    fun `a book imported by reference is not the user's own`() {
        val detail = detail(
            """{"id":"c1","name":"Shared","reference":{"id":"r1","source_type":"USER","owner":{"name":"tashi"},"imported_at":"2026-11-20T00:00:00"},"owner":{"name":"tashi"},"items":[]}""",
        )

        assertTrue(detail.isImported)
        assertFalse(detail.isOwn)
        assertEquals("tashi", detail.ownerName)
    }

    @Test
    fun `another person's public book is not the user's own`() {
        // Read by its link, never imported: an owner but no reference.
        val detail = detail("""{"id":"c1","name":"Shared","reference":null,"owner":{"name":"tashi"},"items":[]}""")

        assertFalse(detail.isImported)
        assertTrue(detail.hasOwner)
        assertFalse(detail.isOwn)
    }

    @Test
    fun `withItems keeps whose book it is`() {
        val detail = detail("""{"id":"c1","name":"Shared","owner":{"name":"tashi"},"items":[]}""").withItems(emptyList())

        assertTrue(detail.hasOwner)
        assertFalse(detail.isOwn)
    }

    // Requests and small answers

    @Test
    fun `an update sends only the fields given`() {
        assertEquals(json("""{"name":"New"}"""), UpdateCollectionRequest(name = "New").toJson())
        assertEquals(json("""{"status":"PUBLIC"}"""), UpdateCollectionRequest(status = ChantBookStatus.PUBLIC).toJson())
        assertEquals(json("{}"), UpdateCollectionRequest(imgUrl = "").toJson())
    }

    @Test
    fun `today's completions are trimmed and blanks dropped`() {
        assertEquals(setOf("c1", "c2"), completedChantIdsOf(json("""{"completed_chant_ids":[" c1 ","",3,"c2","c1"],"date":"2026-11-29"}""")))
        assertEquals(emptySet<String>(), completedChantIdsOf(json("{}")))
    }

    @Test
    fun `an upload answers its key and a preview url`() {
        val upload = CollectionImageUpload.fromJson(json("""{"key":"images/k.webp","image":{"thumbnail":"t","original":"o"},"path":"p"}"""))

        assertEquals("images/k.webp", upload.key)
        assertEquals("o", upload.displayUrl)
    }
}
