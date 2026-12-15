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

Port `core/deep_linking` as pure Kotlin with its tests; Flutter's intent
filters; pending link through the guard; Airbridge SDK init.

## 3. Slots, shared widgets, GET cache, services

One commit each, in that order, as described in the issue.

## Deliberate changes from Flutter

- None in step 1 (structure only).
