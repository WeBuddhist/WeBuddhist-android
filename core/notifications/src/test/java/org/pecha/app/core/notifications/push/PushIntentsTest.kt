package org.pecha.app.core.notifications.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushIntentsTest {
    @Test
    fun `FCM's launch extras keep the push data and drop FCM's own keys`() {
        val extras = mapOf(
            "google.message_id" to "0:1",
            "google.sent_time" to "1",
            "gcm.n.analytics_data" to "x",
            "from" to "123",
            "collapse_key" to "org.pecha.app",
            "session_type" to "EVENT",
            "source_id" to "e1",
        )
        assertEquals(mapOf("session_type" to "EVENT", "source_id" to "e1"), pushDataOfExtras(extras))
    }

    @Test
    fun `extras without an FCM message id are not a push`() {
        assertNull(pushDataOfExtras(mapOf("session_type" to "EVENT")))
        assertNull(pushDataOfExtras(emptyMap()))
    }
}
