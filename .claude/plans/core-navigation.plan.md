# C.1 leftovers: module split, deep links, slots, shared widgets, cache, services

Issue #5. Flutter reference: `d3a07e671` (origin/develop, 2026-12-15).
Approved 2026-12-15 ("implement the plan"). Details per item are in the
issue description.

## Delivery

One branch, `feat/core-navigation`, one commit per step below, in order.
Each step follows the porting workflow (CLAUDE.md): Flutter commit
recorded, Flutter code and tests read first, payloads checked against the
OpenAPI spec, deliberate changes listed.

## 1. Module split (done first)

- `build-logic/` convention plugins: `wb.android.library` (SDK 23 / 37.1,
  Java 17, desugaring, JUnit), `wb.android.compose`, `wb.hilt` (KSP),
  `wb.android.feature` (compose + hilt + the core modules screens use).
- Core: `common` (AppScope, AppConfig, errors), `network`, `auth`,
  `migration`, `theme` (+ fonts), `l10n` (+ ARB assets, WbStrings
  generator), `ui` (Phosphor, PlaceholderPage), `navigation` (AppRoutes,
  RouteGuard, AppNavigator, FeatureRoutes, SignInPrompt), `testing`.
- Features: `auth`, `onboarding`, and one module per tab: `home`,
  `practice`, `connect`, `more` (Me tab, Flutter `features/more`), `learn`.
- Cycles broken: migration binds `SessionMigration` from its own module;
  theme bindings left `AppModule`; onboarding bindings left the auth
  feature; features ask for sign-in through `LocalSignInPrompt`.
- `AppConfig` (bound in `:app` from `BuildConfig` and google-services) so
  no library reads `:app`'s `BuildConfig`.
- `checkModuleGraph` fails on feature → feature or core → feature; run in CI.
- No behaviour change. Green: `checkModuleGraph assembleDebug
  testDebugUnitTest lintDebug` (280 tests: 277 from develop + 3 new).

## 2. Deep links and Airbridge

- `:core:deeplink`: `DeepLinkRouter` (Flutter `DeepLinkRouter`, branch for
  branch), `DeepLinkUrlBuilder`, `SpaceEntryLink`, and `DeepLinks` (Flutter
  `AppLinksDeepLinkService` + `AirbridgeDeepLinkService`: carried links,
  repeat windows, wait for the splash). Plain JVM `Link` parsing, so all of
  it is unit-tested; Flutter's router, URL builder, space entry, Airbridge,
  launch hold, in-app and analytics tests ported (49 tests).
- `RouteGuard` gets the space entry branch (`spaceEntryLocation`), with
  Flutter's guard cases.
- Manifest: Flutter's four intent filters, `singleTask` as in Flutter.
  `MainActivity` feeds `onCreate` / `onNewIntent` links, `onResume` hands
  the intent to the Airbridge SDK; the app starts the SDK (4.12.1, as the
  Flutter plugin) with the options of Flutter's `airbridge.json`.

## 3. Slots, shared widgets, GET cache, services

One commit each, in that order, as described in the issue.

- Slots (new: Flutter widgets import across features freely): `Slot<P>`
  declared in `AppSlots`, `SlotContent<P>` filled from the owning feature's
  Hilt module (`@IntoMap @StringKey`), drawn with `SlotHost`; an unfilled
  slot draws nothing. `AppSlots` is empty until a port needs one.
- Shared widgets in `:core:ui` (Flutter `lib/core/widgets`): `ErrorState`
  with the cause read from the error (`LoadErrorKind` in `:core:common`),
  `AvatarFallback`, `AudioControls` / `AudioProgressBar` (state in, taps
  out; Media3 comes with the audio card), shimmer skeletons (plan list,
  plan preview, tag grid), `NetworkImage` and `ResponsiveCoverImage` on
  Coil 3.6.3 (3.7 needs minSdk 24), `ResponsiveImage` in `:core:common`.
  Their Flutter tests are ported as pure-function tests.
- GET cache (`HttpGetCache` in `:core:network`, Flutter
  `CacheInterceptor`): in memory, 200 entries LRU, 5 minutes; keyed by
  bearer scope, host, path, sorted query and `X-Timezone`; never the
  person's own paths; `RequestFlags(noCache = true)` opts out; a
  successful write drops the GETs it makes stale; shared by the API and
  library clients, after auth and timezone, before retry. Signed-in
  entries are dropped when the account changes, by the rule of Flutter's
  `user_session_bootstrap` (`accountChanged` in `:core:auth`).
- Services (Flutter `lib/core/services`), only those Flutter uses:
  `:core:share` holds share links (`ShareUrlService`, `POST /share`, long
  link on failure), the app share message (`AppShareService`), share
  counts (`ShareCountService` for `GET /share/count` past the cache and
  `POST /share/track` resent only when it never left the phone, and the
  `ShareCounts` store shared by every screen). The force-update gate
  (`:app/update`) checks Play's in-app update API at every resume in
  release builds and blocks the app until updated.

## Deliberate changes from Flutter

- Step 1: none (structure only).
- Step 2:
  - go_router `extra` becomes query parameters on the location (reader
    `segment`, mala `presetId`, poems `poemId`, `from=deep_link`), since
    routes here are strings; they also survive process death.
  - Not ported yet, with hooks left in `DeepLinks`: the space entry
    coordinator (joins spaces and events; needs group, event and onboarding
    features), the plan and reel openers (plan links fall back to My
    Practices and reel links to Home, as Flutter does without them),
    `deep_link_opened` and Airbridge install attribution (no analytics
    layer yet).
  - Links that arrive during the splash wait in order; Flutter keeps the
    last one per service before its router exists.
  - Airbridge stays off in a build without its credentials.
  - The Airbridge manifest host is always `webuddhist`, as every Flutter
    flavor sets it (it came from the credentials before).
- Step 3, shared widgets:
  - Audio controls take state and callbacks, not a player.
  - Images: Coil sizes the decode from the layout, so Flutter's
    `memCacheWidth` sums are gone; the disk cache is bounded at 250 MB
    instead of 1,500 files / 60 days; there is no Hero (no shared-element
    transitions yet).
  - Skeletons draw their own shimmer instead of the skeletonizer package;
    the tag grid's caption bone is drawn like the others.
  - Icons are Phosphor (warning circle, retry, broken image), not Material.
  - Not ported yet, each with its first user: the destructive confirmation
    dialog, live indicators, logo label and plan progress bar.

- Step 3, GET cache:
  - A write drops the stale GETs in every API version, not only its own
    (Flutter matched the version prefix too); broader, never staler.
  - The key holds the host, so the library and API clients can never mix.
  - Only JSON and text bodies are kept, so a file or audio response is
    never buffered in memory.
  - A per-request TTL (`cache_ttl`) is not ported: nothing in Flutter sets it.
  - The account rule also counts a switch between two full accounts
    (Flutter relied on sign-out in between).
- Step 3, services:
  - Not ported, because Flutter never uses them (no caller outside their
    own files): `UpdateBanner`, `QrCodeBottomSheet` and
    `BackgroundImageService` with its `verse-bg` images. Ported with the
    first screen that needs them, if one does.
  - Updates: Play's in-app update API instead of `upgrader`'s store
    lookup; the button starts Play's full-screen update when Play allows
    it, else opens the Play listing as Flutter did.
  - Share counts: Flutter's `shareListCounts` (a Riverpod helper) is left
    to the first list that needs it; `observe` is the same call.
  - The short-link request uses the client's 30 s timeout (Flutter: 10 s
    send timeout).
  - `NetworkException` now says whether the request never left the phone
    (`notSent`), which the share resend reads (Flutter read Dio's error type).
