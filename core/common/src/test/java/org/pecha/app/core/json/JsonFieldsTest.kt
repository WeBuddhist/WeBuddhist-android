package org.pecha.app.core.json

import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.pecha.app.core.model.visibleUserName

class JsonFieldsTest {
    private val body = Json.parseToJsonElement(
        """{"s":"x","n":2.7,"ns":"3","b":true,"bs":"true","one":1,"zero":0,"nul":null,"arr":[{"a":1},2,null],"blank":"  "}""",
    ).jsonObject

    @Test fun `a field of another type reads as missing`() {
        assertEquals("x", body.string("s"))
        assertNull(body.string("n"))
        assertEquals(2, body.int("n"))
        assertNull(body.int("ns"))
        assertEquals(true, body.bool("b"))
        assertNull(body.bool("bs"))
        assertNull(body.string("nul"))
        assertNull(body.nonBlank("blank"))
        assertEquals(1, body.objects("arr").size)
        assertEquals(listOf("2"), body.strings("arr"))
    }

    @Test fun `looseBool accepts true, 1 and the string true`() {
        assertEquals(true, body.looseBool("b"))
        assertEquals(true, body.looseBool("bs"))
        assertEquals(true, body.looseBool("one"))
        assertEquals(false, body.looseBool("zero"))
        assertNull(body.looseBool("nul"))
        assertNull(body.looseBool("s"))
    }

    @Test fun `dates read as Dart's DateTime tryParse reads them`() {
        val kolkata = ZoneId.of("Asia/Kolkata")
        assertEquals(Instant.parse("2026-12-11T22:30:00Z"), parseApiInstant("2026-12-11T22:30:00Z", kolkata))
        assertEquals(Instant.parse("2026-12-11T17:00:00Z"), parseApiInstant("2026-12-11T22:30:00+05:30", kolkata))
        // No offset: device local time.
        assertEquals(Instant.parse("2026-12-11T17:00:00Z"), parseApiInstant("2026-12-11T22:30:00", kolkata))
        assertEquals(Instant.parse("2026-12-10T18:30:00Z"), parseApiInstant("2026-12-11", kolkata))
        // Posts send microseconds and +00:00.
        assertEquals(Instant.parse("2026-12-15T05:28:39.423803Z"), parseApiInstant("2026-12-15T05:28:39.423803+00:00", kolkata))
        assertNull(parseApiInstant("", kolkata))
        assertNull(parseApiInstant("soon", kolkata))
    }

    @Test fun `visible name order`() {
        assertEquals("Dolma", visibleUserName(" ", " Dolma ", "d"))
        assertEquals("d", visibleUserName(null, "", "d"))
        assertEquals("?", visibleUserName(null, null, null, fallback = "?"))
    }
}
