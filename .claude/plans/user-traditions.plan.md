# User traditions (C.2 #6, last item)

Ported from Flutter `d3a07e671`.

## Goal

The shared data layer for the traditions a user follows (`pali`, `chinese`,
`tibetan`), which calendar, home, library, poems, more and onboarding read.
It closes C.2 #6. The screens that change traditions are not here: the
picker in edit profile belongs to 5.1 #31, the onboarding step and the
live-event tradition to 5.2 #32. They will call what this builds.

## How Flutter does it

| Piece | Flutter | What it does |
|---|---|---|
| Models | `onboarding/data/models/tradition_models.dart` | `Tradition` (catalogue: code, name, regions, `library_tag_id`), `UserTradition` (id, code, name; id and code required), `TraditionPath` (onboarding copy), path order `pali, chinese, tibetan` |
| API | `onboarding_remote_datasource.dart` | `GET /traditions` (public), `GET /users/me/traditions?language=`, `POST /users/me/traditions {tradition_code}`, `DELETE /users/me/traditions/{id}`, `GET /users/me/traditions/onboarding?language=` (`paths` map) |
| Tag ids | `onboarding/domain/tradition_tag_ids.dart` | Library tags for the selected codes. Empty = no filter: nothing selected, all tagged selected, or no tags yet. Catalogue order |
| User's codes | `user_tradition_codes_provider.dart` | Sorted codes; empty for guests and signed out. Stored per user: stored value first, server value replaces it if different. Retries a failed lookup on reconnect and on Home refresh. Epoch drops late answers. Reports changes to analytics |
| Tag filter | `tradition_tag_filter_provider.dart` | Same lifecycle; catalogue + user traditions → tag ids; a failure keeps the stored value or no filter |
| Edit | `more/.../user_traditions_provider.dart` | List in the content language; `syncSelections` deletes removed codes, saves added ones, refreshes the codes and tags, reports partial failure; `removeTradition` is optimistic |

All five endpoints are in the live v1 spec with the same shapes.

## Steps

1. **Models and API** in `core/traditions` (shared by many features; moves
   to a `:core:traditions` module in the C.1 split). Retrofit interface on
   `@ApiV1`, defensive parsing as Flutter (a `UserTradition` without id or
   code is skipped, a `Tradition` without code is skipped).
2. **`resolveTraditionTagIds`** as a pure function.
3. **`UserTraditions` repository**: one class that owns
   - `codes: StateFlow<TraditionCodes>` (loading / list) and
   - `tagFilter: StateFlow<...>` with Flutter's lifecycle: follows the
     session (signed in or guest account → look up; local guest and signed
     out → empty), stored-first then server, epoch for late answers, retry
     after a failed lookup when the network returns or `retryIfFailed()` is
     called;
   - `list(language)`, `sync(selectedCodes)` and `remove(id)` for the edit
     screens, refreshing codes and tags afterwards.
4. **Storage**: the last codes and tags per user id in DataStore (Flutter
   keeps them in its screen cache, a Hive box).
5. **Tests** ported from Flutter: `tradition_tag_ids_test` (8),
   `traditions_catalog_test` (2), `tradition_tag_filter_provider_test` (12),
   `user_tradition_codes_provider_test` (23, minus the analytics cases), plus
   `sync` cases (Flutter has none: add, remove, partial failure, nothing to
   do). Hand-written fake API and store.
6. Build, test, lint; a phone check on the dev backend: codes for a signed-in
   account, empty for a local guest, a stored value shown at once on relaunch.

## Deliberate differences

- **No analytics report** of changed codes yet: analytics is C.7 #11. The
  repository exposes the codes; C.7 adds the "report when changed" step.
- **Flutter's stored codes and tags are not moved over** from its screen cache
  (Hive). They are only a cache; the first launch after the update looks them
  up again. Losing them costs one network call, not user data.
- **Guest accounts**: Flutter's `isGuest` is the local guest only, so a guest
  *account* is looked up like a signed-in user. Same here.
- One repository instead of three providers, since nothing here is UI state.
  One lookup feeds both values (Flutter fetches `/users/me/traditions`
  twice, once per provider), and a retry covers the tags as well as the
  codes (Flutter retries only the codes).
- A catalogue or user-tradition item missing its code (or id) is skipped;
  Flutter throws, which fails the whole list.
- The lookup restarts when the account id changes, not only on sign-in and
  sign-out, so a guest account merged into a full account is looked up
  again.

## Done (2026-12-15)

`core/traditions/`: `Traditions.kt` (models, parsing, tag ids),
`TraditionsApi.kt`, `UserTraditions.kt`, `TraditionsModule.kt` (DataStore
`traditions_cache`, keys `tradition_codes:<user id>` / `tradition_tags:<user id>`).
39 tests in `TraditionsTest` and `UserTraditionsTest`. The live dev and
prod catalogues parse as expected. The phone check waits for the first
screen that reads traditions (#31 or #32): nothing injects
`UserTraditions` yet.

## Open questions

1. **Where to store** the last codes and tags. Recommended: DataStore now,
   keyed by user id, moved into the screen cache when C.1 builds it.
   Alternative: wait for C.1's cache and keep this card open until then.
2. **`retryIfFailed` from Home refresh**: Home does not exist yet. Recommended:
   expose it now, wire it when Home is built (4.2 #30).
