package org.pecha.app.core.error

import kotlinx.serialization.json.JsonObject

/**
 * What a repository returns when something went wrong, for the UI to show.
 * Ported from Flutter `lib/core/error/failures.dart`; equality is by value,
 * like Flutter's `Equatable`.
 */
sealed class Failure {
    abstract val message: String
}

data class NetworkFailure(override val message: String) : Failure()

data class ServerFailure(override val message: String) : Failure()

data class CacheFailure(override val message: String) : Failure()

data class ValidationFailure(override val message: String, val code: String? = null) : Failure()

data class AuthenticationFailure(override val message: String) : Failure()

/** [detail] is the refusal's `detail` object when it carries more, such as a space ban's `expires_at`. */
data class AuthorizationFailure(override val message: String, val code: String? = null, val detail: JsonObject? = null) : Failure()

data class NotFoundFailure(override val message: String) : Failure()

data class PairingFailure(override val message: String) : Failure()

data class RateLimitFailure(override val message: String, val retryAfterSeconds: Long? = null) : Failure()

data class UnknownFailure(override val message: String) : Failure()

/** A collection was saved, but adding its items failed: retry the items with [collectionId]. */
data class PartialCollectionCreateFailure(override val message: String, val collectionId: String) : Failure()

/** Some parts of a post edit were saved before a later request failed. */
data class PartialPostUpdateFailure(
    override val message: String,
    val captionSaved: Boolean,
    val mediaSaved: Boolean,
    val linksSaved: Boolean,
) : Failure()

/**
 * A repository result: [Success] or [Error]. Flutter uses fpdart's
 * `Either<Failure, T>`; this is the same idea without the library.
 */
sealed interface Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>

    data class Error(val failure: Failure) : Outcome<Nothing>
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Success -> Outcome.Success(transform(value))
    is Outcome.Error -> this
}

fun <T> Outcome<T>.getOrNull(): T? = (this as? Outcome.Success)?.value

/**
 * Runs [block] and maps anything it throws with [ExceptionMapper]. The usual
 * body of a repository method: `= outcome("Loading plans") { api.plans() }`.
 * Coroutine cancellation is rethrown, never turned into a failure.
 */
inline fun <T> outcome(context: String? = null, block: () -> T): Outcome<T> = try {
    Outcome.Success(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Outcome.Error(ExceptionMapper.map(e, context))
}
