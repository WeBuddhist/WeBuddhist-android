package org.pecha.app.core.notifications.push

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ServerFailure
import retrofit2.HttpException
import retrofit2.Response

/** The register body and the unregister outcomes (Flutter `push_messaging_repository_impl.dart`). */
class ApiPushDeviceRemoteTest {
    private class FakeApi : PushDeviceApi {
        var lastBody: JsonObject? = null
        var response: JsonObject = buildJsonObject { put("id", "dev-1") }
        var unregisterCode: Int? = null

        override suspend fun register(body: JsonObject): JsonObject {
            lastBody = body
            return response
        }

        override suspend fun unregister(id: String) {
            unregisterCode?.let { throw HttpException(Response.error<Any>(it, "".toResponseBody())) }
        }
    }

    private val api = FakeApi()
    private val remote = ApiPushDeviceRemote(api)

    @Test
    fun `register sends the token as ANDROID with the device id and the routine gate`() = runTest {
        val result = remote.register("tok", "device-1", mapOf("routine" to false))

        assertEquals(Outcome.Success("dev-1"), result)
        val body = api.lastBody!!
        assertEquals(JsonPrimitive("tok"), body["token"])
        assertEquals(JsonPrimitive("ANDROID"), body["platform"])
        assertEquals(JsonPrimitive("device-1"), body["device_id"])
        assertEquals(buildJsonObject { put("routine", false) }, body["notification_preferences"])
    }

    @Test
    fun `a response without an id registers with none`() = runTest {
        api.response = buildJsonObject { put("id", "") }
        assertEquals(Outcome.Success(null), remote.register("tok", "device-1", emptyMap()))
        api.response = JsonObject(emptyMap())
        assertEquals(Outcome.Success(null), remote.register("tok", "device-1", emptyMap()))
    }

    @Test
    fun `a registration the backend no longer has counts as removed`() = runTest {
        api.unregisterCode = 404
        assertEquals(Outcome.Success(Unit), remote.unregister("dev-1"))
    }

    @Test
    fun `another unregister error is a failure`() = runTest {
        api.unregisterCode = 500
        val result = remote.unregister("dev-1")
        assertTrue(result is Outcome.Error && result.failure is ServerFailure)
    }
}
