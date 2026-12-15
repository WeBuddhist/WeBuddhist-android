# Shell and sign-in

Ported from Flutter `d3a07e671` (origin/develop, 2026-12-15).

## Goal

Replace the debug screens as the app's start with what a user sees:
the sign-in page, the bottom-bar shell with its tabs, the route guard that
decides between them, and the sign-in screens over the auth layer that is
already built (Google, phone code, guest account, local guest).

In:

- Navigation graph (Navigation Compose, type-safe routes) with the Flutter
  route table: real screens for this plan's routes, one shared
  "not built yet" placeholder for every feature route, so later ports only
  swap a screen in.
- The route guard, ported as a pure function with its cases tested.
- Bottom bar: Home · Practice · Connect · Me (Learn behind the same
  `LEARN_TAB_ENABLED` flag), Phosphor icons, the drawn meditation icon,
  Android back behaviour.
- Sign-in UI: login page, login drawer (bottom sheet), phone sign-in
  screen with country picker, guest-name sheet, "Last used" tag, error
  text, the "guest activity added to your account" note.
- Onboarding status: `GET /users/me/onboarding`, and the guard's onboarding
  redirect to a placeholder screen.
- Debug screens move behind a debug-only entry.

Out (later plans):

- the animated splash intro (Flutter `SplashScreen`, 3.35 s Figma
  animation with taglines); the system splash stays up until auth is ready,
  as now;
- deep links and Airbridge (`/open/...`, `webuddhist://`, the Airbridge
  hosts; 1,350 lines in `core/deep_linking`), the pending space-entry link,
  `runWhenOffSplash`; the guard keeps the hooks they need;
- onboarding screens, Me/profile, every tab's real content;
- the Apple button (iOS only in Flutter; not on Android);
- analytics events (no analytics layer yet; call sites get a TODO-free
  no-op interface so the events can be wired in one place later).

## How Flutter does it

- **Router** (`core/config/router`): one GoRouter, `initialLocation /home`.
  Root routes (`/login`, `/onboarding`, `/chats`, `/mala`, `/reader/:id`,
  `/practice/...`, …) and a `ShellRoute` whose pages share the bottom bar
  (`/home/...`, `/notifications`, `/profile`, `/about`, `/legal`, …).
  Tabs are not routes: `/home` shows `MainNavigationScreen`, which picks
  the tab from `mainNavigationIndexProvider`.
- **Guard** (`RouteGuard.redirect`, synchronous, re-run on every auth
  change), on the route pattern:
  1. auth loading (or splash hold) → `/splash`;
  2. full account: onboarding `false` → `/onboarding` (unless on it or
     `/login`); on `/onboarding` while `true`/unknown → `/home`; on
     `/login` or `/splash` → the pending route (then cleared) or `/home`.
     A guest account counts as onboarded;
  3. guest: `/onboarding`, `/login`, `/splash` → `/home`; a route that is
     not guest-accessible → `/home`;
  4. signed out: public routes stay (`/splash` → `/login`); anything else
     is remembered as the pending route and goes to `/login`.
  Guest-accessible is a prefix list (`/home`, `/practice`, `/reader`,
  `/about`, …) with `/home/timers` blocked first.
- **Shell** (`HomeShellScaffold`): bottom bar hidden under `/home/timers`;
  a tab tap pops the shell stack and goes to `/home`. Android back: pop a
  pushed page; else return to the Home tab; only Home at `/home` exits.
- **Bottom bar**: card colour background, 8 dp top padding, icon 24 +
  label `bodySmall` (bold and black/white when selected, grey 600/500
  otherwise), 300 ms icon cross-fade, red unread dot (Connect), the user's
  avatar on Me for a full account. Icons: house, usersThree, userCircle
  (Fill selected, Regular not), a drawn meditation figure for Practice, a
  drawn reels icon for Learn. Learn makes the bar dark.
- **Login page**: logo (120) + app title + tagline, then Google, Phone
  (pill buttons, 56 high, black 1 dp border, white) and "Explore as guest"
  (guest account; falls back to a local guest when the account cannot be
  had). A spinner replaces the buttons while signing in or redirecting.
- **Login drawer** (`LoginDrawer.show`): the sheet guests see when a
  feature needs an account. 20 dp top corners, handle, logo 80, title and
  subtitle, error text, Google and Phone, "Explore as guest" only without a
  session. Closes itself once there is a full account.
- **Phone sign-in screen**: pushed over everything. Number step (country
  button with flag and `+code`, starting from the phone's region, falling
  back to India; `composeE164`; Send code) and code step (6 digits, auto
  verify on the sixth, resend after 30 s, change number). Back blocked
  while busy. Leaving with a code pending cancels the sign-in. Closes on a
  full account.
- **Guest name sheet**: asked when the device has no guest yet
  (`guestNameRequired`); 50-char limit, trim, Continue; with the login
  page's fallback, a failure other than "name required" becomes a local
  guest.
- **Failure text**: `LoginFailureReason` → l10n key; `cancelled` shows
  nothing.
- **Last used**: `last_sign_in_method` (`google` / `apple` / `phone`) tags
  its button "Last used".

Tests that are the spec here: `app_routes_test`, `login_page_guest_test`,
`phone_login_screen_test` (`composeE164` cases), `start_sign_in_test`,
`last_used_tag_test`, `login_drawer_test`, `guest_merged_note_test`.

## Steps

1. **Routes and guard** (`app/navigation/`)
   - `AppRoutes`: path constants mirroring Flutter's, public and
     guest-accessible lists with the same prefix rule and `/home/timers`
     block; `isPublic`, `isGuestAccessible` ported with
     `app_routes_test`.
   - `RouteGuard.redirect(path, auth, onboarded, pending)` as a pure
     function returning a redirect or null, with every branch above
     tested, including "guest account counts as onboarded" and "unknown
     onboarding fails open". The space-entry branch is left out with a
     note (deep links plan).
   - Type-safe Navigation Compose destinations (`@Serializable` route
     classes). The guard runs on each auth or onboarding change and on
     each navigation, and the pending route survives until used or until
     sign-out, as in Flutter.

2. **Auth UI state** (`feature/auth/ui/`)
   - `SignInViewModel` over `AuthService`/`AuthController`: `isSigningIn`,
     `loginError`, `lastSignInMethod`; `signInWithGoogle`,
     `requestPhoneCode` / `verifyPhoneCode` / `cancelPhoneSignIn`,
     `startGuestAccount(name?)`, `continueAsGuest`.
   - `LoginFailureReason` and the mapping from `AuthException` codes and
     Firebase errors, with `loginFailureText` over `WbStrings`.
   - The "added to your account" note from
     `takeGuestMergedIntoAccount()` on the app's snackbar host.

3. **Onboarding status** (`feature/onboarding/data/`)
   - `GET /users/me/onboarding` (checked against the live spec), fetched
     after restore and sign-in, retried in the background when unknown
     (Flutter debounces retries 5 s). Cleared on sign-out.
   - `/onboarding` shows the placeholder with a "Continue to Home"
     button in debug builds, so a new account is not stuck until the
     onboarding plan.

4. **Sign-in screens**
   - Login page, login drawer (`ModalBottomSheet`), guest-name sheet,
     phone screen, as described above, in Compose with the theme's
     colours, and `LastUsedTag`.
   - Country picker: a searchable sheet. Country names from Android
     (`Locale("", code).getDisplayCountry(appLocale)`, so they follow the
     app language for free), flags from regional-indicator emoji, dial
     codes copied from `country_picker` 2.0.28 (MIT, in the local pub
     cache; licence kept in `docs/`).
   - `composeE164` ported with its test cases.
   - Assets copied: `webuddhist_logo.png`, `google-icon.png`.

5. **Shell**
   - `HomeShell` scaffold with the bottom bar as above; tabs as a saved
     index (Flutter's `MainTab` order and values), each tab's content a
     placeholder. Unread dot and avatar wired as parameters, fed later.
   - `MeditationIcon` ported from its painter path (and `ReelsIcon` only
     if Learn is on).
   - Back handling as in Flutter.
   - The Me placeholder offers "Sign in" (opens the drawer) for guests and
     "Sign out" for accounts, so the flows can be checked before the real
     Me tab; in debug builds it also opens the existing Theme and Auth
     debug screens.

6. **Startup wiring**: `MainActivity` hosts the nav graph instead of
   `DebugScreens`; the splash is released once auth is ready, as now.

7. **Tests, build, lint**, then a phone check: fresh install → login page;
   guest account (with and without a saved device key); Google; phone code
   (the test postponed from the core plan); drawer from a guest-blocked
   route; pending route after sign-in; back behaviour; all of it in `bo`
   for clipping.

## Deliberate differences

- No Apple button (Flutter shows it on iOS only).
- No animated splash yet (later plan): the system splash shows until the
  guard has somewhere to go.
- Deep links are not handled yet.
- Feature routes open a placeholder instead of the screen.
- Navigation 2.9.8, not 2.10: 2.10 needs minSdk 24.
- Routes are strings (Flutter's path, `:id` written `{id}`), not type-safe
  classes, so the guard runs on the same patterns as go_router and deep
  links can map straight onto them.
- The pending route is the concrete location (`/home/series/42`), where
  Flutter stores the pattern (`/home/series/:id`), which cannot be opened.
- The phone screen is a full-screen dialog over the app, as Flutter pushes
  it on the root navigator outside go_router.
- Sign-ins run in the app's scope, not the button's: the login page swaps
  its buttons for a spinner, which would cancel a sign-in started there.
- The Me tab shows no avatar yet (needs Coil, comes with the Me screen).
- Onboarding is not re-fetched on reconnect, only on navigation.

## Decided

Approved 2026-12-15 as recommended: onboarding placeholder with a
debug-only "Continue to Home"; dial codes from `country_picker` 2.0.28;
splash intro later, in its own plan.

## Open questions

1. **Onboarding placeholder.** Recommended: new accounts land on the
   placeholder with a debug-only "Continue to Home", until the onboarding
   plan. Alternative: skip the onboarding redirect entirely for now.
2. **Country dial codes.** Recommended: copy `country_picker`'s list (MIT,
   already on disk, no download), with country names from Android.
   Alternative: add Google's `libphonenumber` (a new dependency, about
   1 MB, needs a download) for its region metadata.
3. **Splash intro now or later?** Recommended later, as its own plan: it
   is a 570-line animation with per-script tagline layout and does not
   block any feature.
