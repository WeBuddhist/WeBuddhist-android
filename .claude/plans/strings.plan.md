# Strings, app language and Tibetan formatting plan

The layer every screen needs before it shows a word: the app's UI strings
in 13 languages with Tolgee's live overrides, the chosen app language (and
the Flutter user's choice carried over), Tibetan digits and date/number
formatting, and the icon set.

Flutter reference: `WeBuddhist-app` `origin/develop` at `d3a07e671`
(l10n last changed in `e9f739a50`).

**Fonts are already done.** The theme work shipped the WeBuddhist Tibetan
builds, Inter and Source Serif 4 (bundled), Noto CJK through the Play
services font provider, per-language font choice and the Tibetan line
heights (`core/theme/Fonts.kt`, `Typography.kt`, licences in `docs/fonts`).
This plan only connects them to the chosen app language.

## Scope

In:

- every key of `app_en.arb` (1,693) usable from Kotlin as
  `strings.sign_in`, `strings.ai_greeting(name)`, with the same names as the
  ARB keys so a string can be traced 1:1 between the two apps;
- the 13 bundled ARBs as the offline values, Tolgee CDN as the live
  override;
- the app language: default, choice, the Flutter user's choice migrated,
  Material components and the theme following it;
- Tibetan digits and the `bo` fallback for date and number formatting;
- Phosphor icons, as each feature needs them;
- the debug screen showing all of it on a phone.

Out:

- writing to Tolgee (push, intentions): the Flutter repo's sync tool and CI
  keep doing that; this app only reads;
- prayer-intention keys (`prayer_intention_{slug}_*`): the lookup supports
  any Tolgee key, the feature that shows intentions uses it;
- content languages and the reader's language list (each feature).

## How Flutter does it

| Concern | Flutter | Where |
|---|---|---|
| Bundled strings | gen-l10n from 13 ARBs; a key missing in a locale shows English, and one missing in `zh_Hans` shows Traditional (`AppLocalizationsZhHans extends AppLocalizationsZh`) | `lib/core/l10n/`, `l10n.yaml` |
| Placeholders | 130 `String`, 86 `int`, none with a `format`; 27 plurals, 0 selects | `app_en.arb` |
| Live override | `GET {base}/{tag}.json`, flat JSON, 15 s timeout, any failure = empty; base `https://cdn-tolgee.webuddhist.com/98ea5e8e6dd1af9deaa582e1908240bf/webuddhist` | `tolgee_cdn.dart` |
| Tags | `bo`→`bo-IN`, `zh`→`zh-Hant-TW`, `zh-Hans`→`zh-Hans-CN`, `vi`→`vi-VN`, others bare | `tolgee_locale_map.dart` |
| Lookup | Remote value only when the payload is for the language on screen; empty value = absent; ICU formatted with the bundled value as fallback if it fails to parse; `} }` normalised | `tolgee_bridge.dart` |
| Refresh | At launch; on foreground at most every 5 min; keeps the old payload on screen while fetching and on failure; reloads only if it changed; switching language drops the old payload first | `tolgee_service.dart` |
| Persistence of the payload | None: each cold start shows the bundled text until the fetch lands | |
| App language | `shared_preferences` key `locale`, a language tag (`bo`, `zh-Hans`); default `en`; unsupported = refused | `locale_notifier.dart` |
| Tibetan digits | `toTibetanDigits(value)`: ASCII digits → U+0F20–0F29, everything else kept | `tibetan_numerals.dart` |
| Date/number locale | `intlFormatLocale`: `en` when intl has no data (Tibetan); Marathi's one-letter am/pm swapped for 24-hour | `intl_format_locale.dart` |
| Icons | `phosphor_flutter` (a fork pinned to a commit): 165 icons used, 136 regular, 21 fill, 8 bold | `pubspec.yaml` |

## Steps

1. **Bundled strings and the generated accessors** (`core/l10n`).
   - Copy the 13 ARBs into `app/src/main/assets/l10n/`, unchanged, so
     keys and values stay byte-for-byte what Flutter ships.
   - A Gradle task (no plugin, plain Kotlin in `build-logic` or the app
     script) reads `app_en.arb` at build time and generates `WbStrings`:
     one property per plain key and one function per placeholder key, typed
     `String` / `Int` from the ARB metadata, with the ARB description as
     KDoc. Generated into `build/`, never committed, so it cannot drift.
   - At run time `BundledStrings` loads the current language's ARB from
     assets (and `en`, and `zh` under `zh-Hans`) into maps. Fallback chain
     as in Flutter: language → (`zh` for `zh-Hans`) → `en`.
2. **Message formatter** (pure Kotlin, no ICU dependency).
   - The subset the ARBs and Tolgee use: `{name}`, `{n, plural, =0 {…}
     one {…} other {…}}` with `#` and nested placeholders, `select` for
     safety; Flutter's `} }` normalisation. An apostrophe is a plain
     character, as in Flutter's gen-l10n (no `use-escaping`), not ICU
     quoting.
   - CLDR cardinal rules for the 13 languages (one/other or other only),
     hand-written as a small table with a test per language. `android.icu`
     needs API 24, and minSdk is 23.
   - `#` and int placeholders print ASCII digits, as Flutter's formatter
     does for `bo`; screens that show Tibetan digits convert the number
     themselves (`toTibetanDigits`, step 5), as the 36 Flutter call sites
     do.
   - A malformed message never crashes a screen: the Tolgee value falls
     back to the bundled one, a broken bundled one shows the key.
3. **Tolgee override** (`core/l10n/tolgee`).
   - `TolgeeCdn` (OkHttp, own client, 15 s, no auth) and the tag map, as in
     Flutter.
   - `TolgeeStrings` holds one payload with its language; lookup and
     refresh rules exactly as Flutter (table above).
   - Refresh at launch and on foreground (5-minute throttle), from the
     process lifecycle.
   - **Deliberate change:** the last good payload is saved per language in
     app storage and read at launch, so a cold start shows Tolgee's text at
     once instead of switching after the fetch. Open question 1.
4. **App language** (`core/l10n/AppLanguage`).
   - A DataStore value holding the tag; `en` by default; the 13 supported
     tags only.
   - Flutter migration: `flutter.locale` copied once by the existing
     move-over (added beside `theme_mode`), only if no native value is set.
   - Exposed as a `StateFlow`; the app's root reads it and provides
     `LocalWbStrings`, `LocalWbLanguage` (the theme's fonts and Tibetan line
     heights) and a `Configuration` locale so Material's own strings
     (date picker, accessibility labels) follow it. Android has no `bo`
     resources, so those fall back to English, like Flutter's
     `MaterialLocalizationsBo`.
   - Read before the first frame with the theme, inside the existing splash
     hold, so the first frame is in the right language.
5. **Tibetan digits and formatting** (`core/l10n/Formatting.kt`).
   - `toTibetanDigits` and the reverse map, ported with their tests.
   - Number and date formatters for the app language. Before choosing the
     workaround, check on the phone what Android's own data gives for `bo`,
     `mr` and `my` (Flutter's fallback exists because Dart's intl has no
     `bo` data; Android's ICU may). Port `clockTimeFormat` (the Marathi
     one-letter am/pm rule) only if Android shows the same problem.
6. **Icons.** Phosphor as Compose `ImageVector`s, added per feature with
   the icons it needs (open question 2). This step adds the mechanism and
   the icons the auth and shell screens will use.
7. **Debug screen.** The Theme tab gets a language switch for all 13
   languages (persisted, the real app language), a strings sample (plain,
   placeholder, plural with 0/1/5), whether Tolgee is loaded and its age,
   Tibetan digits, a date and a number, and the icon set.

## Tests

Ported from `test/core/l10n/` and `test/core/utils/`:

- `tolgee_bridge_test`, `tolgee_cdn_test` (MockWebServer),
  `tolgee_locale_map_test`, `tolgee_service_test` (throttle, keep-on-
  failure, language switch drops the old payload, unchanged payload does
  not reload);
- `intl_format_locale_test` where it still applies after step 5;
- Tibetan numerals.

New:

- formatter: placeholders, every plural rule, `=0`, `#`, nested braces,
  quoting, malformed input;
- every ARB: each message parses with the formatter, and every placeholder
  in a translation exists in `app_en.arb` (the Flutter `doctor`'s
  structural check, run on the copy this app ships);
- fallback chain (`zh-Hans` → `zh` → `en`), empty Tolgee value ignored,
  wrong-language payload ignored;
- language store and the Flutter `locale` migration;
- the generated accessors: the number of members equals the number of ARB
  keys.

## Device check

On your phone, from the debug Theme tab: switch through the 13 languages
and check each renders (Tibetan, Devanagari, Myanmar and Sinhala through
the fallback fonts, Thai, Chinese both scripts), Tibetan vowel signs not
clipped on the type scale, plurals at 0/1/5, Tolgee loaded, restart keeps
the language.

## Deliberate differences

Found while implementing:

- `ThemeModeController` read the saved theme as soon as it was created,
  which could be before the Flutter move-over wrote the Flutter theme; it
  now reads on `ensureInitialized()`, after the move-over. The language
  controller works the same way.
- Play's per-language bundle splits are off (`bundle.language.enableSplit
  = false`): the language is chosen in the app, so Material's resources for
  every language must be installed.
- The Phosphor fork (`514f0a8`) only fixes a Flutter compile change; its
  icons are stock Phosphor 2.1, shipped as icon fonts.

- The Tolgee payload is cached on disk (open question 1).
- Strings are looked up from parsed ARBs at run time rather than compiled
  Dart classes; the call shape (`strings.key(args)`) is the same.

## Open questions

1. **Cache the Tolgee payload on disk?** Recommended yes: later launches
   show Tolgee's wording from the first frame, offline too. Flutter
   doesn't, so the first frame there shows bundled text.
2. **Icons:** (a) convert the official Phosphor SVGs (MIT) for just the
   icons used, with a small script kept in the repo; or (b) a Compose
   Phosphor library, all icons, shrunk by R8. Recommended (a): no third-
   party dependency, and it matches the fork pinned in Flutter if that fork
   changed any glyph. To check before choosing: what the fork changes.
3. **Keeping the ARBs in step with Flutter:** copy by hand when Flutter's
   weekly Tolgee sync PR merges, or a Gradle task that copies them from
   `../WeBuddhist-app` (read-only) on request. Your call; the task saves a
   manual copy of 13 files each time.
