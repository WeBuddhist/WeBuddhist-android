package org.pecha.app.core.network

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class V2KeysTest {
    @Test
    fun `renames space words in keys only, at any depth`() {
        val v2 = Json.parseToJsonElement("""{"space_id":"s1","spaces":[{"is_space_enrolled":true,"name":"my space"}],"workspace":1}""")
        val v1 = Json.parseToJsonElement("""{"group_id":"s1","groups":[{"is_group_enrolled":true,"name":"my space"}],"workspace":1}""")
        assertEquals(v1, v1KeysFromV2(v2))
    }
}
