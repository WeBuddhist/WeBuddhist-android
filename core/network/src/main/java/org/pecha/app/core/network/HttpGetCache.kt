package org.pecha.app.core.network

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * A short in-memory cache for GET responses, so screens that ask for the
 * same thing again within minutes don't wait on the network. Ported from
 * Flutter `CacheInterceptor` (`lib/core/network/interceptors`).
 *
 * - Successful (200) GETs are kept for [TTL_MILLIS], at most [maxEntries],
 *   the least recently used dropped first.
 * - Entries are scoped by whether the request carried a bearer, so an
 *   anonymous response is never served to a signed-in request or the other
 *   way round; the `X-Timezone` header is part of the key.
 * - The person's own data ([isUserSpecificPath]) is never kept, and a
 *   request can opt out with [RequestFlags.noCache].
 * - A successful POST, PUT, PATCH or DELETE drops the GETs it changes
 *   ([relatedPaths]).
 * - [clearUserScoped] runs when the account changes (`:core:auth`).
 *
 * Paths are as Flutter writes them, relative to `/api/v1`: `/plans`, and
 * `/../v2/…` for another API version. One cache serves the API and the
 * library clients; library paths (`/v2/…`) never collide with API ones.
 */
class HttpGetCache(
    private val maxEntries: Int = 200,
    private val now: () -> Long = System::currentTimeMillis,
) {
    internal class Entry(val path: String, val body: ByteArray, val contentType: MediaType?, val expiresAt: Long)

    /** Bumped by [clearUserScoped]: a signed-in response that was in flight across it is not stored. */
    @Volatile private var generation = 0

    /** In access order: the first key is the least recently used. */
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)

    internal fun get(key: String): Entry? = synchronized(entries) {
        val entry = entries[key] ?: return null
        if (now() > entry.expiresAt) {
            entries.remove(key)
            return null
        }
        entry
    }

    internal fun put(key: String, path: String, body: ByteArray, contentType: MediaType?, startedIn: Int = generation) = synchronized(entries) {
        // Sent for an account that has since changed: it may be the last account's data.
        if (key.startsWith(AUTH_SCOPE) && startedIn != generation) return
        entries.remove(key)
        entries[key] = Entry(path, body, contentType, now() + TTL_MILLIS)
        if (entries.size > maxEntries) {
            val time = now()
            entries.values.removeAll { time > it.expiresAt }
            val keys = entries.keys.iterator()
            while (entries.size > maxEntries && keys.hasNext()) {
                keys.next()
                keys.remove()
            }
        }
    }

    /** Drops everything. */
    fun clear() = synchronized(entries) { entries.clear() }

    /**
     * Drops every response fetched with a bearer: on sign-in, sign-out and an
     * account switch, so the next account never sees the last one's. Public
     * (anonymous) responses are kept.
     */
    fun clearUserScoped() = synchronized(entries) {
        generation++
        entries.keys.removeAll { it.startsWith(AUTH_SCOPE) }
    }

    internal val currentGeneration: Int get() = generation

    /** Drops the responses under [path], in both scopes and any API version. */
    fun invalidate(path: String) = synchronized(entries) {
        entries.values.removeAll { it.path.startsWith(path) || unversioned(it.path).startsWith(path) }
    }

    internal val size: Int get() = synchronized(entries) { entries.size }

    /**
     * Wires the cache into a client. [pathOf] turns a URL into the path the
     * rules read ([apiPath] for the API client). Goes after the auth and
     * timezone interceptors, which set the headers the key reads, and before
     * retry, as in Flutter's `DioClient`.
     */
    class Interceptor(private val cache: HttpGetCache, private val pathOf: (HttpUrl) -> String) : okhttp3.Interceptor {
        override fun intercept(chain: okhttp3.Interceptor.Chain): Response {
            val request = chain.request()
            val method = request.method.uppercase()
            val path = pathOf(request.url)
            val cacheable = method == "GET" && !request.flags.noCache && !isUserSpecificPath(path)
            val key = if (cacheable) keyOf(request, path) else null
            if (key != null) {
                cache.get(key)?.let { hit ->
                    return Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header(CACHE_HEADER, "HIT")
                        .body(hit.body.toResponseBody(hit.contentType))
                        .build()
                }
            }
            val startedIn = cache.currentGeneration
            val response = chain.proceed(request)
            if (method in MUTATIONS && response.code in 200..299) relatedPaths(path).forEach(cache::invalidate)
            if (key == null || response.code != 200 || !isBuffered(response)) return response
            val type = response.body.contentType()
            val bytes = response.body.bytes()
            cache.put(key, path, bytes, type, startedIn)
            return response.newBuilder().body(bytes.toResponseBody(type)).build()
        }

        private fun keyOf(request: okhttp3.Request, path: String): String {
            val scope = if (request.header("Authorization") != null) AUTH_SCOPE else ANON_SCOPE
            val params = buildList {
                val url = request.url
                for (i in 0 until url.querySize) add(url.queryParameterName(i) to (url.queryParameterValue(i) ?: ""))
                request.header(TimezoneInterceptor.HEADER)?.takeIf { it.isNotEmpty() }?.let { add(TimezoneInterceptor.HEADER to it) }
            }.sortedWith(compareBy({ it.first }, { it.second }))
            val host = request.url.host
            return if (params.isEmpty()) "$scope$host$path" else "$scope$host$path?" + params.joinToString("&") { "${it.first}=${it.second}" }
        }

        /** Only bodies Retrofit would read whole anyway: JSON and text, never audio or files. */
        private fun isBuffered(response: Response): Boolean {
            val type = response.body.contentType() ?: return true
            return type.subtype.contains("json") || type.type == "text"
        }
    }

    companion object {
        /** How long a response is kept: 5 minutes. */
        const val TTL_MILLIS = 5 * 60 * 1000L

        /** Set on a response served from the cache. */
        const val CACHE_HEADER = "X-WB-Cache"

        private const val AUTH_SCOPE = "auth|"
        private const val ANON_SCOPE = "anon|"
        private val MUTATIONS = setOf("POST", "PUT", "PATCH", "DELETE")
        private val VERSION_PREFIX = Regex("^/\\.\\./v\\d+(?=/)")
        private val ACTIONS = setOf("complete", "incomplete", "toggle", "delete", "archive", "join", "follow")
        private val UUID = Regex("^[0-9a-fA-F-]{36}$")
        private val NUMBER = Regex("^\\d+$")
        private val GROUP_JOIN = Regex("/author/groups/([^/]+)/(join|follow)")

        private fun unversioned(path: String) = path.replaceFirst(VERSION_PREFIX, "")

        /**
         * The person's own data, never cached: keys are not scoped by token.
         * Other API versions (`/../v2/users/me/…`) count too, as do chant
         * books (`/../v2/chant-collections…`), which hold the person's own
         * books and today's completions.
         */
        fun isUserSpecificPath(path: String): Boolean {
            val p = unversioned(path)
            return p == "/users/info" || p.startsWith("/users/me") || p.startsWith("/chant-collections")
        }

        /**
         * The URL's path as Flutter's API client writes it: relative to
         * [root]`/v1` (`/plans`), or `/../vN/…` for another version. A path
         * outside [root] is returned as it is.
         */
        fun apiPath(url: HttpUrl, root: String): String {
            val path = url.encodedPath
            val v1 = "$root/v1"
            if (path == v1 || path.startsWith("$v1/")) return path.removePrefix(v1).ifEmpty { "/" }
            val other = Regex("^${Regex.escape(root)}/(v\\d+)(/.*)$").find(path) ?: return path
            return "/../${other.groupValues[1]}${other.groupValues[2]}"
        }

        /** The GET paths a successful write to [path] makes stale. Flutter `_extractRelatedPaths`. */
        fun relatedPaths(path: String): List<String> {
            val segments = path.split('/').filter { it.isNotEmpty() }.toMutableList()
            if (segments.isNotEmpty() && segments.last().lowercase() in ACTIONS) segments.removeAt(segments.lastIndex)
            if (segments.isNotEmpty() && (UUID.matches(segments.last()) || NUMBER.matches(segments.last()))) {
                segments.removeAt(segments.lastIndex)
            }
            return buildList {
                add("/" + segments.joinToString("/"))
                // Task and subtask changes: the plan the task is in.
                if ("/task" in path || "/sub-task" in path) addAll(listOf("/users/me/plan", "/users/me/plans"))
                // Adding to a routine can enrol the person in its plans.
                if (path.startsWith("/routines")) addAll(listOf("/users/me/routine", "/users/me/plans"))
                // Joining or following a group: the group lists.
                GROUP_JOIN.find(path)?.let {
                    addAll(
                        listOf(
                            "/author/groups/${it.groupValues[1]}", "/author/groups",
                            "/users/me/joined/author/groups", "/users/me/following/author/groups",
                        ),
                    )
                }
                // Series enrolment may join the group.
                if (path.startsWith("/users/me/series")) {
                    addAll(listOf("/author/groups", "/users/me/joined/author/groups", "/users/me/following/author/groups"))
                }
                // Accumulator and timer sessions change the person's stats.
                if ("/accumulators" in path || "/timers" in path) add("/users/me/stats")
            }
        }
    }
}
