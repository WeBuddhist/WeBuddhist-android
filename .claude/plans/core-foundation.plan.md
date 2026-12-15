# Core foundation plan

The layer every feature sits on: dependency injection, the API client,
error mapping, the session (tokens, refresh, guest), sign-in, the move-over
of the Flutter session, and app startup.

Flutter reference: `WeBuddhist-app` `origin/develop` at `d3a07e671`.
Stack: as decided in CLAUDE.md (Hilt, Retrofit + OkHttp +
kotlinx.serialization, DataStore).

**Release blocker this plan must meet:** a user who updates from the Flutter
app stays signed in, as the same account, with no sign-in screen.

## Scope

In: Hilt; the HTTP clients; error and result types; the session token store;
token refresh; local guests and guest accounts; Google and phone sign-in with
the backend exchange; sign-out and account deletion; the Firebase
live-updates session; reading the Flutter session on first launch; the
startup sequence; a debug screen to drive all of it.

Out (later plans):

- the real sign-in screens (login drawer, phone code screen, guest name
  sheet), with their l10n text;
- the in-memory GET cache (Flutter `CacheInterceptor`): ported with the
  first screen that lists data, so its invalidation rules can be checked
  against real use;
- migrating Hive data (plans, mala, timers…), which comes with each feature;
- push device registration (needs Messaging and the notifications plan).

## How Flutter does it (from the code; the docs are partly stale)

`TOKEN_REFRESH_FLOW.md` is obsolete (Auth0) and `GUEST_MODE_PERSISTENCE.md`
describes guests that no longer exist; the code below wins.

| Area | Flutter | Notes for the port |
|---|---|---|
| Base URLs | `BASE_API_URL` (…`/api/v1`); v2 via the path prefix `/../v2`; library client on `LIBRARY_API_URL` with `X-API-Key` | Two Retrofit base URLs (v1, v2) on one OkHttp client; library client separate |
| Timeouts | 30 s connect/send/receive; token calls 15 s, refresh 20 s | Same |
| Headers | `Accept`/`Content-Type` JSON; `X-Timezone: <IANA>` (fallback `UTC`) on every request | Same |
| Bearer | Only on `ProtectedRoutes.paths` (always) and `optionalPaths` (if a token exists); `{param}` matches any segment, trailing `/` is a prefix | Port the route list and matcher with its tests |
| Network retry | Timeouts and connection errors only: 3 retries at 1, 2, 4 s; any method unless `no_retry` | OkHttp interceptor, per-request tag for `no_retry` |
| Refresh | Proactive when JWT `exp` < 120 s or unparseable; reactive on 401, or 403 with no `Authorization` on a protected route; single flight; queued requests replay with the new token | See step 4 |
| Refresh endpoint | `POST /auth/refresh-token {token}` → `{access_token}`; refresh token not rotated | Confirmed in the live spec |
| Refresh failure | 401 → session ended (`refresh_rejected`); other 4xx → `refresh_refused`, tokens kept; 5xx/network → transient, session kept | Tests pin all three |
| Errors | 400/409 Validation(code), 401 Authentication, 403 Authorization, 404 NotFound(reason), 429 RateLimit, 5xx Server, network → Network; message from `message` → `detail.message` → `detail`; code from `code` → `detail.code` → bare `UPPER_SNAKE` detail | `ApiException` subclasses + `Failure`, mapped by `ExceptionMapper.map(e, context)` |
| Sign-in | Google and phone on Android (Apple is iOS only). Firebase sign-in → ID token → immediately sign out of Firebase → `POST /auth/firebase/exchange {firebase_token, first_name?, last_name?, guest_token?}` → `{auth:{access_token, refresh_token}}`; user id = JWT `sub` | 422 "names required" retried once with placeholder names; 409 `ACCOUNT_TAKEN_DURING_SIGN_IN` exchanged once more; a stale attempt is dropped |
| Guest account | `POST /auth/guest {device_key, name?}`; 48-char device key; renewed each launch; 400 `GUEST_NAME_REQUIRED`, 429 `TOO_MANY_GUEST_SIGNUPS` (`Retry-After`), 422 → new key once; backend refuses some features with 403 `GUEST_NOT_ALLOWED` | |
| Local guest | Only the `is_guest_mode` flag; no token; optional routes go anonymous | Fallback when no guest account can be had |
| Live updates | `POST /auth/firebase-token` → `{token, uid}` → Firebase `signInWithCustomToken`; 503 turns live updates off; backoff 2 s…60 s, 6 tries | Firestore signals need this |
| Sign-out | Push unregister and flushes while the JWT is valid → clear session, Google sign-out, guest flags, `current_user_id`, `user_data`, `sign_in_method`; `last_sign_in_method` survives | Feature flushes become hooks features register |
| Delete account | `DELETE /users/info`, clear user data, then sign out | |
| Startup | first-launch check → stored session (10 s cap, timeout counts as signed in) → guest account / signed in (refresh, onboarding, profile, 10 s each) / local guest / signed out; never stuck loading | |

## Where Flutter keeps the session (what first launch must read)

- **flutter_secure_storage 10.3.1, default Android options** (verified in
  the plugin source, BSD-3):
  - SharedPreferences file `FlutterSecureStorage`;
  - key prefix `VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIHNlY3VyZSBzdG9yYWdlCg_`;
  - values AES-GCM encrypted, the AES key wrapped with an RSA-OAEP key in
    the app's Android Keystore.
  - Keystore entries belong to the app, so they survive an update signed
    with the same key.
  - Entries: `session_tokens` = JSON `{access_token, refresh_token, server}`
    (`server` = `development` / `staging` / `production`; a mismatch means
    no session), and `guest_device_key`.
- **shared_preferences**: file `FlutterSharedPreferences`, keys prefixed
  `flutter.`:
  - `is_guest_mode`, `is_guest_account`;
  - `current_user_id`, `user_data`;
  - `sign_in_method`, `last_sign_in_method`;
  - `first_launch`;
  - `legacy_auth0_user_id`, `legacy_auth0_backend_user_id`;
  - `last_server_environment`;
  - `theme_mode`.

## Steps

Each step ends green (build, unit tests, lint) and is a separate commit you
can check.

1. **Hilt.** Add Hilt and KSP to the catalog. `WeBuddhistApplication`
   becomes `@HiltAndroidApp` and `MainActivity` an `@AndroidEntryPoint`. The
   theme controller moves from hand wiring into a Hilt module.
2. **Results and errors** (`core/error`):
   - `ApiException` subclasses and `Failure` types, mirroring Flutter's
     `failures.dart`.
   - `ExceptionMapper.map(e, context)`.
   - A `Result`-style return type for repositories.
   - Rule, as in Flutter: datasources throw, repositories catch and map.
3. **HTTP client** (`core/network`):
   - OkHttp with these interceptors, in order: timezone, auth (bearer per
     route list), network retry, error mapping, logging (masks
     `Authorization` and `X-API-Key`, debug builds only).
   - Retrofit with kotlinx.serialization: `ignoreUnknownKeys`, and lenient
     defaults so missing fields become empty values.
   - v1 and v2 base URLs, taken from `BuildConfig.BASE_API_URL` (already
     set per environment).
   - The library client with its API key.
   - Port `protected_routes.dart` and the `v2_keys` space↔group rename.
4. **Session and refresh** (`core/auth`):
   - `SessionTokenStore`: our own Keystore-wrapped AES-GCM store, one value
     `{access, refresh, server}` per environment, as Flutter.
   - `AuthService` with `getValidAccessToken()` (proactive refresh at
     120 s) and `forceRefresh()`. One in-flight refresh shared by all
     callers, and a session *generation* so a late result cannot overwrite
     a newer sign-in or a sign-out.
   - An OkHttp `Authenticator` for the reactive path: 401, and 403 without
     a header. The `GUEST_NOT_ALLOWED` 403 is passed through with a signal
     the UI can listen to.
   - Session state as a `StateFlow`: Loading, SignedOut, LocalGuest,
     GuestAccount, SignedIn(userId).
5. **Flutter session move-over** (`core/migration`), run once before
   anything reads the session:
   - Read the secure-storage entries using the plugin's own cipher code,
     vendored read-only with its BSD licence.
   - Read the shared_preferences keys above.
   - Write them into the native stores, then mark the move done.
   - Leave the Flutter files in place until a later release, so a failed
     move can be retried and a rollback to the Flutter build still works.
   - A value that can't be read means no session, and is logged to
     Crashlytics as a non-fatal with no token contents.
   - `current_user_id` keeps the legacy Auth0 mapping, so local data keyed
     by it is still found.
   - Reads the old `theme_mode` too, finishing the theme plan's leftover.
6. **Guest and sign-in** (`feature/auth` data and domain):
   - Guest accounts: device key, launch renewal, the 400/422/429 cases, and
     the fall back to local guest.
   - Google sign-in through Credential Manager. Phone sign-in through
     Firebase Auth `PhoneAuthProvider`, including instant verification and
     SMS auto-retrieval; a typed code beats a late automatic one.
   - The exchange with its 422/409 retries, sending `guest_token` when a
     guest signs in, and the one-time "merged into an existing account"
     signal.
   - Sign-out and delete account, with a hook list features add their
     flushes to.
   - The live-updates Firebase session (custom token).
7. **Startup**:
   - The Flutter startup order, as a pure function over fakes so each
     branch is unit-tested.
   - The system splash stays up (`SplashScreen.setKeepOnScreenCondition`)
     until the state leaves Loading. The 3.35 s intro animation is a UI
     plan.
   - Reconnect: going offline to online re-runs the restore.
8. **Debug auth screen**, next to the theme preview. It shows the session
   state, user id and token expiry, and has buttons for:
   - continue as guest (with and without a name);
   - Google, and phone with a code field;
   - force refresh, corrupt the access token, sign out, delete account.

## Tests

Hand-written fakes, no mocking library. OkHttp `MockWebServer` for the
client. Ported from Flutter, each naming its source test:

- `auth_service_test.dart`: the 16 cases. Among them:
  - concurrent callers share one refresh;
  - a 401 ends the session; another 4xx keeps the tokens; a 5xx or no
    connection keeps them;
  - late results after sign-in or sign-out are dropped;
  - names and placeholder rules;
  - a typed code wins;
  - device key replaced once;
  - guest token sent and flags cleared;
  - the merge note shown once;
  - the account-taken retry;
  - `last_sign_in_method` survives.
- `retry_interceptor_test.dart`: guest vs guest-account session end;
  transient errors keep the session; `no_retry`; a 401 on a marked request.
- `session_token_store_test.dart`: another server's session is removed; a
  session without `server` is removed; the pair is one value.
- `error_interceptor_code_test.dart`: a bare code in `detail`; a 404 keeps
  its reason.
- `firebase_session_providers_test.dart`: a 503 turns live updates off; a
  token minted before a sign-out never signs in the next account.
- `protected_routes` matching, and the `v2_keys` rename.
- The move-over parsing (prefs keys, the session JSON, the server check)
  as JVM tests. The decryption needs the real Keystore, so it is checked on
  a phone (below).

## Device check (needs your OK to install)

The install-over test, without the senior's keystore: debug builds of both
apps are signed with the same `~/.android/debug.keystore`.

1. Run the Flutter app in debug (`org.pecha.app`, dev backend) and sign in.
2. Build this app as `prodDebug` with `-PwbEnv=dev`.
3. Install it over the Flutter app with `adb install -r`.

Expected: the user is still signed in, with the same user id. Repeat for a
guest account and a local guest. This replaces the Flutter app on that
phone, so use a spare phone or be ready to reinstall it.

## Deliberate differences

- Network retry and refresh are separate OkHttp pieces (interceptor,
  `Authenticator`), not one Dio interceptor; the behaviour is the same.
- The sign-out "flush" steps become registered hooks, because the features
  they flush don't exist yet.
- No legacy Auth0 cleanup: it ran in Flutter builds already. Only its saved
  id mapping is honoured.
- The GET cache is deferred (see Scope).

## Open questions

1. **Models from the OpenAPI spec.** The spec has about 1,000 paths, and
   generating a full client would bring in a lot of unused code. I'd
   hand-write the DTOs each feature needs, and add a unit test that checks
   them against a copy of the spec, so drift is caught.
   **Recommended.** The other option is a generator (openapi-generator,
   Retrofit + kotlinx) limited to tagged endpoints.
2. **Vendoring flutter_secure_storage's cipher code** (about 600 of its
   3,900 lines, BSD-3) to read the old session. The alternative is
   re-implementing its default scheme by hand: less code, but it misses
   older formats from users who skip several Flutter versions.
   **Recommended: vendor.**
3. **Size.** This is the biggest piece so far: roughly 3–4k lines with
   tests. I'd deliver it as three reviewable parts:
   - steps 1–3, the client;
   - steps 4–5, session and move-over, then the device check;
   - steps 6–8, sign-in and startup.
