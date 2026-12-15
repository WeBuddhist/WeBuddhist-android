# CLAUDE.md

Guidance for Claude Code working in this repository.

## The app

`WeBuddhist-android` is the native Android rewrite of WeBuddhist, a Buddhist
learning and practice app. It replaces the Flutter app's Android build and
ships as an **update to the same Play listing**, so the application IDs,
signing keys and flavors below are fixed. The iOS app stays on Flutter.

The Flutter app is the **behaviour reference**. When porting a feature, read
how it works there first and match it, including edge cases, before
improving on it.

| | |
|---|---|
| Flutter reference repo | `../WeBuddhist-app` (GitHub: `WeBuddhist/WeBuddhist-app`) |
| Flutter default branch for PRs | `develop` |
| Background research | https://claude.ai/artifact/NoUT9qQ1MM7zJfAV1Y4SJH |

`../WeBuddhist-app` is **read-only from here**. Never edit, format, commit,
switch branches or run `pub get` / `flutter` commands in it. Reading it and
read-only git (`git -C ../WeBuddhist-app log/show/diff`) are fine. It is
reachable through `additionalDirectories` in `.claude/settings.json`.

## Identity: do not change

- **One app**: `applicationId` and `namespace` are `org.pecha.app`, named
  `WeBuddhist`. There are no flavors and no `.dev` / `.staging` apps
  (decided 2026-12-15). Every build replaces the installed WeBuddhist,
  Flutter or native.
- The **environment** only picks the backend and keys, from the gitignored
  `env/<env>.properties`: debug builds use `dev`, release builds `prod`;
  override with `-PwbEnv=staging` or `wb.env=…` in `local.properties`.
- Release builds use the **same upload key** as the Flutter app's prod
  build. CI reads it from `CM_KEYSTORE_PATH`, `CM_KEYSTORE_PASSWORD`,
  `CM_KEY_ALIAS`, `CM_KEY_PASSWORD`; locally from the `prod.` entries of an
  untracked `key.properties` (`prod.storeFile`, `.storePassword`,
  `.keyAlias`, `.keyPassword`). Never commit keys or `key.properties`.
- `versionCode` must be **higher than the last Flutter release on Play**
  (Flutter `pubspec.yaml` was `2.52.0+105` on 2026-12-14; check Play Console
  for the real latest). Play rejects a lower code, and users would not get the
  update.
- `minSdk` 23, to match the Flutter app. Moving to 24 (newest Compose,
  Firebase BoM 35, DataStore 1.3) is planned if Play Console shows Android 6
  under about 0.5% of installs; until then keep the version pins in
  `gradle/libs.versions.toml`.
- Airbridge credentials come from `AIRBRIDGE_APP_NAME` / `AIRBRIDGE_SDK_TOKEN`
  or `local.properties`, as in the Flutter `android/app/build.gradle.kts`.

## Stack (decided 2026-12-15)

| Concern | Library | Flutter equivalent |
|---|---|---|
| UI | Kotlin, Jetpack Compose + Material 3, single activity | Flutter widgets |
| Navigation | Navigation Compose | go_router |
| State | ViewModel + `StateFlow` | Riverpod notifiers |
| Dependency injection | Hilt | Riverpod providers |
| Networking | Retrofit + OkHttp + kotlinx.serialization; OkHttp `Authenticator` for token refresh, OkHttp WebSocket for live recitation | Dio + interceptors |
| Storage | Room (structured data), DataStore (settings), Keystore-backed storage (tokens) | Hive, shared_preferences, flutter_secure_storage |
| Audio | Media3 (ExoPlayer + `MediaSessionService`) | audio_service + just_audio |
| Images | Coil | cached_network_image |
| Firebase | Auth, Firestore, Messaging, Crashlytics, Analytics | same projects |
| Background | WorkManager / AlarmManager | flutter_local_notifications, workmanager |
| Tests | JUnit, Turbine, Compose UI tests, hand-written fakes | flutter_test |

Retrofit was chosen over Ktor because no Kotlin Multiplatform sharing with
iOS or web is planned; revisit only if that changes. Libraries are added when
the first feature needs them, not up front.

## Commands

```sh
./gradlew assembleDebug               # debug build, dev backend
./gradlew installDebug                # replaces WeBuddhist on the phone
./gradlew testDebugUnitTest           # unit tests
./gradlew lintDebug                   # Android lint
./gradlew checkModuleGraph            # features depend only on core
```

## Architecture

Modules mirror the Flutter feature slices so a port can be traced 1:1:

```
app/                 single activity, NavHost, bottom bar, AppConfig from BuildConfig, debug screens
core/<area>/         common, network, auth, migration, theme, l10n, ui, navigation, deeplink, share, testing
feature/<feature>/   data (API + DTOs + repository), domain, ui (screens, ViewModels)
build-logic/         convention plugins: wb.android.library, .compose, wb.hilt, wb.android.feature
```

- One Gradle module per feature, named after the Flutter slice
  (`lib/features/more` → `:feature:more`), each with its own Hilt `@Module`
  and graph, `fun FeatureRoutes.<feature>Graph()`, that claims its
  `AppRoutes` patterns with `screen(...)`. Unclaimed routes show a
  placeholder.
- Imports only go downward: a feature depends on `:core:*`, never on another
  feature (`checkModuleGraph` fails the build). To reach another feature,
  navigate to its `AppRoutes` location with `LocalAppNavigator`; to show
  its widget inside another feature's screen, declare a `Slot` in
  `AppSlots` (`:core:navigation/Slots.kt`), fill it from the owning
  feature's Hilt module and draw it with `SlotHost`; or use a core API such
  as `LocalSignInPrompt`.
- Library modules never read `:app`'s `BuildConfig`; inject `AppConfig`.
- Fakes shared by several modules' tests live in `:core:testing`
  (`testImplementation` only).

Conventions carried over from the Flutter app:

- Datasources throw; repositories catch and return a result type that maps
  errors to a `Failure`, like Flutter's `ExceptionMapper.map(e, context: ...)`.
- Pagination state keeps the `isLoading` / `isLoadingMore` / `hasMore` /
  `skip` / `total` shape (Flutter canonical version:
  `lib/features/connect/presentation/providers/connect_post_comments_providers.dart`).
- Icons are Phosphor (the Flutter app uses a fork of `phosphor_flutter`),
  not Material icons.
- Colors come from the theme with a light/dark pair (Flutter:
  `lib/core/theme/app_colors.dart`).
- DTO parsing is defensive: missing fields fall back to empty values rather
  than crashing.

## Where things are in the Flutter reference

| Port this | From `../WeBuddhist-app/` |
|---|---|
| Feature behaviour | `lib/features/<feature>/` (data / domain / presentation) |
| Routes and deep links | `lib/core/config/router/app_router.dart`, `lib/core/deep_linking/`, `android/app/src/main/AndroidManifest.xml` |
| Auth and token refresh | `docs/architecture/AUTH_IMPLEMENTATION.md`, `TOKEN_REFRESH_FLOW.md`, `GUEST_MODE_PERSISTENCE.md` |
| Local-first caching | `docs/architecture/LOCAL_FIRST_ARCHITECTURE.md` |
| Realtime | `lib/core/realtime/` (Firestore signals), `lib/features/recitation/data/datasource/recitation_live_client.dart` (WebSocket) |
| Background audio | `lib/core/services/audio/audio_handler.dart` |
| Fonts and Tibetan metrics | `assets/fonts/README.md`, `lib/core/theme/FONT_SYSTEM_GUIDE.md` |
| Strings | `lib/core/l10n/app_*.arb`, `lib/core/l10n/tolgee/`, `docs/tolgee.md` |
| Tests as behaviour spec | `test/features/<feature>/` |

## Porting workflow

1. Record the Flutter commit you port from in the PR description
   (`git -C ../WeBuddhist-app rev-parse --short origin/develop`).
2. Read the feature's Flutter code **and its tests**; the tests are the
   clearest spec of edge cases.
3. Confirm payloads against the live OpenAPI spec, not the Dart DTOs alone.
4. Port, then list any behaviour you deliberately changed.

To see what changed in Flutter since a feature was ported:

```sh
git -C ../WeBuddhist-app log --oneline <ported-hash>..origin/develop -- lib/features/<feature>
```

## API

Same backend as the Flutter app; it needs no changes for this client.

```sh
curl -s https://api.webuddhist.com/api/v1/openapi.json
curl -s https://api.webuddhist.com/api/v2/openapi.json
```

The root `/openapi.json` path returns 404. Prefer generating or checking
models against the spec over copying field names from Dart. Known traps:
chat room members carry `firstname` / `lastname` but no avatar (avatars only
from `/chat/groups/{group_id}/people`); split unread counts are on
`/api/v2/chat/rooms` as `unread: {TEXT, PRAYER}`.

Realtime: Firestore documents are change *signals* (server timestamps saying
when something changed, never what), at `chat_rooms/{id}`, `groups/{id}`,
`groups/{id}/posts/{id}` and `app/events`; on a change, refetch over REST.
Live recitation uses `WS /events/{event_id}/recitation/live`.

## Localization

**13 locales**: `en`, `bo` (Tibetan), `zh` (Traditional), `zh-Hans`, `hi`,
`mr`, `mn`, `ne`, `th`, `my`, `vi`, `si`, `it`. The Flutter CLAUDE.md says
six; that is out of date.

- The shared **Tolgee** project is the source of truth for string text, and
  it overrides bundled strings at runtime from `cdn-tolgee.webuddhist.com`.
  Android string resources are compile-time, so strings go through a lookup
  layer that checks the Tolgee override first, then the bundled value.
- Keep the **same keys** as the Flutter ARBs so both apps share one Tolgee
  project. Writing to Tolgee affects the live Flutter app: leave pushes to
  the developer.

## Tibetan

- Ship the WeBuddhist font builds from `../WeBuddhist-app/assets/fonts/`
  (`NotoSerifTibetanWB` 4 weights, `WBTibetanContent`, `WBTibetanUchen`) with
  their OFL licence files. They have **rewritten vertical metrics**; never
  swap in upstream files.
- The metrics were tuned against Flutter's text engine. Check every Tibetan
  screen on a device for clipped vowel signs and off-centre labels.
- Render numbers in Tibetan digits when the locale is `bo` (Flutter:
  `toTibetanDigits`).
- Date and number formatting needs a fallback locale for `bo` (Flutter:
  `intlFormatLocaleOf`). Check what Android ICU provides before copying the
  workaround.

## Transliteration

On-device only; the backend will never serve it. Port
`lib/features/reader/domain/transliteration/` (EWTS, Tibetan phonetics, Pali
via `pali_script_convertor`) as pure Kotlin with its Flutter tests ported
alongside. It applies only to library texts opened in the reader, not to
typed plan content or home cards.

## Data migration

Existing users update in place, so the first launch must migrate what the
Flutter app stored: Hive boxes (home, plans, mala, timers, notifications,
user stats, screen cache), `shared_preferences`, and session tokens in
`flutter_secure_storage`. Losing the session or plan progress on update is a
release blocker.

## Testing

Hand-written fakes implementing the real interface; no mocking framework.
Extract pure functions so logic can be tested without Compose.

## Working rules

- Never commit or push unless asked; leave changes uncommitted.
- PRs target `develop`. Feature branches must not track `develop`
  (`git switch -c <branch> --no-track`).
- Write a plan in `.claude/plans/<feature>.plan.md` and get it approved
  before implementing a feature.
