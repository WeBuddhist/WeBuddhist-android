package org.pecha.app.core.mala

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.AuthorizationFailure
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ServerException

/**
 * Ported from Flutter `space_mantra_repository_test.dart` (WeBuddhist-app
 * d3a07e671): its 10 repository tests, plus the space's skins. Its
 * datasource tests were ported to `MalaRemoteTest` in step 8.
 */
class SpaceMantraRepositoryTest {
    private val remote = FakeSpaceMantraRemote()
    private val appearance = FakeMalaAppearanceRemote()
    private val repository = SpaceMantraRepository(remote, appearance)
    private val draft = SpaceMalaDraft(name = "Tara", script = "ༀ་ཏཱ་རེ།")

    private fun model(id: String) = SpaceMantra(id = id, metadata = listOf(SpaceMantraMetadata("EN", "Medicine Buddha", "ཏདྱ་ཐཱ།")))

    private fun <T> Outcome<T>.value(): T = (this as Outcome.Success).value

    @Test
    fun `getSpaceMalas drops mantras with nothing to show`() = runTest {
        remote.onSpaceMantras = { listOf(model("a"), SpaceMantra(id = "b")) }

        assertEquals(listOf("a"), repository.spaceMalas("g1", "en").value().map { it.id })
    }

    @Test
    fun `getSpaceMalas leaves out the platform's mantras`() = runTest {
        remote.onSpaceMantras = { listOf(model("p1"), model("a"), model("p2")) }
        remote.onPlatformIds = { setOf("p1", "p2") }

        assertEquals(listOf("a"), repository.spaceMalas("g1", "en").value().map { it.id })
    }

    @Test
    fun `an empty space list does not ask for the platform's`() = runTest {
        assertEquals(emptyList<SpaceMala>(), repository.spaceMalas("g1", "en").value())
        assertEquals(listOf("spaceMantras g1"), remote.calls)
    }

    @Test
    fun `getSpaceMalas fails when the platform list cannot load`() = runTest {
        remote.onSpaceMantras = { listOf(model("p1")) }
        remote.onPlatformIds = { throw NetworkException("offline") }

        assertTrue(repository.spaceMalas("g1", "en") is Outcome.Error)
    }

    @Test
    fun `a 403 on the space list stays an AuthorizationFailure`() = runTest {
        remote.onSpaceMantras = { throw AuthorizationException("Forbidden") }

        assertTrue((repository.spaceMalas("g1", "en") as Outcome.Error).failure is AuthorizationFailure)
    }

    @Test
    fun `requestSpaceMala sends the built body and returns the request`() = runTest {
        remote.onCreate = { spaceId, body ->
            MalaRequest(id = "r1", spaceId = spaceId, status = MalaRequestStatus.IN_REVIEW, name = body["name"].toString().trim('"'), beadsPerRound = 54)
        }

        val request = repository.requestSpaceMala("g1", SpaceMalaDraft(name = " Tara ", script = "ༀ་ཏཱ་རེ།", beadsPerRound = 54)).value()

        assertEquals("r1", request.id)
        assertEquals(MalaRequestStatus.IN_REVIEW, request.status)
        assertEquals("Tara", request.name)
        assertEquals(54, request.beadsPerRound)
        assertEquals(listOf("createRequest g1"), remote.calls)
        assertFalse(remote.bodies.single().containsKey("background_image_key"))
    }

    @Test
    fun `requestSpaceMala uploads the image first and sends its key`() = runTest {
        remote.onUpload = { _, _ -> "images/groups/g1/mala-requests/u1/original/a.webp" }

        val result = repository.requestSpaceMala("g1", draft, MalaRequestImage(byteArrayOf(1), "reference.jpg", "image/jpeg"))

        assertTrue(result is Outcome.Success)
        assertEquals(listOf("upload g1 reference.jpg image/jpeg", "createRequest g1"), remote.calls)
        assertEquals("\"images/groups/g1/mala-requests/u1/original/a.webp\"", remote.bodies.single()["background_image_key"].toString())
    }

    @Test
    fun `a failed image upload sends no request`() = runTest {
        remote.onUpload = { _, _ -> throw ServerException("S3 down") }

        val result = repository.requestSpaceMala("g1", draft, MalaRequestImage(byteArrayOf(1), "reference.jpg", "image/jpeg"))

        assertTrue(result is Outcome.Error)
        assertEquals(listOf("upload g1 reference.jpg image/jpeg"), remote.calls)
    }

    @Test
    fun `a 403 on the request stays an AuthorizationFailure`() = runTest {
        remote.onCreate = { _, _ -> throw AuthorizationException("Forbidden") }

        assertTrue((repository.requestSpaceMala("g1", draft) as Outcome.Error).failure is AuthorizationFailure)
    }

    @Test
    fun `in-review requests are asked for by status, without blank ids`() = runTest {
        remote.onRequests = { spaceId, status ->
            listOf(
                MalaRequest(id = "r1", spaceId = spaceId, status = MalaRequestStatus.of(status), name = "Tara"),
                MalaRequest(id = "", spaceId = spaceId, status = MalaRequestStatus.of(status), name = "Broken"),
            )
        }

        val requests = repository.requestsInReview("g1").value()

        assertEquals(listOf("Tara"), requests.map { it.name })
        assertEquals(MalaRequestStatus.IN_REVIEW, requests.single().status)
        assertEquals(listOf("requests g1 IN_REVIEW"), remote.calls)
    }

    @Test
    fun `a failed request list is a Failure`() = runTest {
        remote.onRequests = { _, _ -> throw ServerException("down") }

        assertTrue(repository.requestsInReview("g1") is Outcome.Error)
    }

    @Test
    fun `the space's skins are asked for by space`() = runTest {
        appearance.onSkins = { listOf(MalaSkin("s1", "jade", "https://s3/s1.webp")) }

        assertEquals(listOf("s1"), repository.spaceSkins("g1").value().map { it.id })
        assertEquals(listOf("skins g1"), appearance.calls)
    }
}
