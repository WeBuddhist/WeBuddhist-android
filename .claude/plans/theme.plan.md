# Theme plan

Port the WeBuddhist look to Compose: colours, typography, per-language
fonts, Tibetan line metrics and digits, and light/dark/system mode.

Flutter reference: `WeBuddhist-app` `origin/develop` at `d3a07e671`.

## Scope

In:

- colour palette with light/dark pairs
- Material 3 colour schemes
- per-language system and content fonts
- type scale
- Tibetan line heights
- component defaults
- Tibetan digits and the format-locale fallback
- theme mode: storage, Android night mode, launch screen
- a preview screen to check it all on a phone

Out (later plans):

- reading the Flutter `theme_mode` preference on first launch (goes in the
  data-migration plan; the key is noted below)
- Phosphor icons
- skeleton shimmer (comes with the first list screen)
- the bottom bar (comes with the navigation shell)

## Flutter sources

| Flutter | What it holds |
|---|---|
| `lib/core/theme/app_colors.dart` | Every colour: Temple Red `#E94043` and its shades, surfaces, greys, text, feature colours (mala, chat, events, live recitation, reader) |
| `lib/core/theme/app_theme.dart` | `lightTheme` / `darkTheme`: colour scheme and component themes |
| `lib/core/theme/font_config.dart` | Fonts per language, type sizes, Tibetan line heights 1.9 / 1.5 with even leading |
| `lib/core/theme/simplified_chinese.dart` | Picks Simplified Chinese fonts from the text itself |
| `lib/core/theme/FONT_SYSTEM_GUIDE.md` | Why the Tibetan metrics were rewritten, and the clipping rules |
| `lib/core/theme/theme_notifier.dart`, `native_night_mode.dart` | Theme mode, saved as int `theme_mode` in shared_preferences (0 system, 1 light, 2 dark); passed to Android `UiModeManager.setApplicationNightMode` |
| `lib/core/utils/tibetan_numerals.dart` | `toTibetanDigits` |
| `lib/core/l10n/intl_format_locale.dart` | Falls back to `en` for `bo` dates/numbers; 24-hour clock for `mr` |
| `test/core/theme/*`, `test/core/l10n/intl_format_locale_test.dart` | Spec: metrics, Chinese script, theme notifier, input fonts |

## Where it goes

The module layout in CLAUDE.md puts this in `core/theme`. Splitting into
modules needs the stack decision (convention plugins, Hilt), so for now it
lives in `app` under `org.pecha.app.core.theme` and
`org.pecha.app.core.l10n`. Moving it to a `core/theme` module later is a
package-preserving move.

```
app/src/main/java/org/pecha/app/core/theme/
  AppColors.kt          raw palette, names as in Flutter
  WbColors.kt           light/dark pairs as a CompositionLocal (feature colours)
  ColorSchemes.kt       Material 3 light and dark schemes
  Fonts.kt              FontFamily per language, system and content
  Typography.kt         type scale, Tibetan line heights
  WeBuddhistTheme.kt    the composable that ties it together
  ThemeMode.kt          enum, isDark(), native night mode
core/l10n/
  TibetanDigits.kt
  FormatLocale.kt
app/src/test/...        unit tests ported from Flutter
```

## Steps

1. **Colours.**
   - `AppColors` copies every constant from `app_colors.dart` with the same
     names and hex values.
   - Material schemes copy `ColorScheme.light` / `.dark` from
     `app_theme.dart`. Light: primary `#E94043`, surface white, outline
     `#EDEDED`. Dark: primary `#AF3032`, surface `#222222`, outline
     `#353535`.
   - Colours outside Material roles (mala band, chat bubbles, sender
     colours, event chips, live highlight, reader yigchung, seek bubble,
     plan progress) go in a `WbColors` class with light and dark instances,
     read via `MaterialTheme.wb`. Screens never pick a colour by checking
     dark mode themselves.
   - The scaffold background is `#FBF9F4` in light and black in dark,
     not the Material surface. It gets its own `WbColors` entry.
2. **Fonts.**
   - Tibetan: the bundled `NotoSerifTibetanWB` (4 weights) and
     `WBTibetanContent` are already in `res/font`.
   - English UI and content: Inter and Source Serif 4.
   - Chinese UI and content: Noto Sans/Serif TC, and SC for Simplified.
   - `tib` maps like `bo`; `tibphono` maps like `en`.
   - Other locales fall back to Inter / Source Serif 4, with Android's
     system fallback for scripts those fonts lack (Devanagari, Thai,
     Myanmar, Sinhala), the same as Flutter.
   - Port `isSimplifiedChinese` and its character set unchanged. Content
     fonts take `(language, text)` so text labelled `zh` that contains
     Simplified characters gets SC fonts.
   - How Inter, Source Serif and the Noto CJK fonts are loaded is open
     question 1.
3. **Type scale and Tibetan metrics.**
   - Sizes as in Flutter: caption 12, label 14, body 16, body large 18,
     title 20, title large 22, content 20, content large 22, display 24.
   - For Tibetan, every text style gets line height 1.9×, or 1.5× when
     compact, with `LineHeightStyle(Alignment.Center, Trim.None)`. That is
     Compose's equivalent of Flutter's `TextLeadingDistribution.even`.
   - `includeFontPadding = false`, so the rewritten font metrics define the
     box rather than Android's extra padding.
   - Helpers matching `applyTibetanMetrics`, `getLineHeight` and
     `tabLabelStyle`, so tabs and buttons can opt into compact.
4. **Component defaults.**
   - Buttons: 12 dp corners, 24×12 padding, 14 sp medium, compact for
     Tibetan.
   - Cards: no elevation, 12 dp corners, 1 dp outline border.
   - Text fields: filled `#FEF5F6` (dark `#252525`), 10 dp corners, no
     border, 2 dp grey when focused.
   - Chips, dividers, snackbar (floating, 8 dp), top app bar (20 sp
     semibold, background matches the page).
   - Compose has no global component theme like Flutter's `ThemeData`
     slots. So these become `WbDefaults` values, plus thin wrappers
     (`WbButton`, `WbCard`, `WbTextField`) used instead of raw Material
     components.
5. **Theme mode.**
   - `ThemeMode { System, Light, Dark }` with an `isDark()` that resolves
     System from the phone, matching Flutter's `ThemeModeX.isDark`.
   - Saved to Jetpack DataStore. On change, call
     `UiModeManager.setApplicationNightMode` (Android 12+, as Flutter's
     `MainActivity` does), so the launch screen matches the app on the next
     cold start.
   - Below Android 12, `AppCompatDelegate`-style night mode is not used;
     Flutter does nothing there either.
   - DataStore is in the proposed stack. It is needed here only for one
     value; if the senior rejects it, only this file changes.
6. **Tibetan digits and format locale.**
   - `toTibetanDigits(Any)` maps 0–9 to U+0F20–0F29 and leaves other
     characters, as in Flutter.
   - `formatLocale` is open question 2.
   - The `mr` 24-hour clock rule ports as is.
7. **Launch screen and window.**
   - `Theme.WeBuddhist` in `themes.xml` becomes a `DayNight` theme with
     `values-night`, so the system splash and window background are
     `#FBF9F4` / black, not white.
   - Status and navigation bar icons switch light/dark with the theme.
8. **Preview screen.**
   - A debug-only screen, opened from `MainActivity` for now, showing:
     - the palette;
     - each text style in English, Tibetan (UI and content), Chinese TC
       and SC, Hindi and Burmese;
     - Tibetan text at UI and compact heights, truncated to one and two
       lines, inside buttons and chips;
     - Tibetan digits;
     - a theme mode switch.
   - This is what you check on a phone, against the Flutter app side by
     side.

## Tests

Ported from Flutter, as plain JUnit unless noted:

- `simplified_chinese_test.dart`: the script detection, all 53 lines' cases.
- `intl_format_locale_test.dart`: the `bo` fallback and the `mr` clock.
- `theme_notifier_test.dart`: load, unreadable value falls back to system,
  set and persist, toggle; with a fake store and a fake native-night-mode
  call.
- `toTibetanDigits`: digits, mixed text, non-digits kept.
- `tibetan_font_metrics_test.dart`: Flutter measures the line box with its
  text engine. Here, a Robolectric or instrumented test reads the font's
  ascent/descent from `Paint.getFontMetrics` and checks the same bounds:
  - UI ascent ≥ 1.08 em;
  - box centred within 0.30 ± 0.06 em;
  - and so on.
  If that is not possible without a device, it becomes a check in the
  preview screen and is noted as such.

Each test notes the Flutter test it came from.

## Deliberate differences

- Component styling via `WbDefaults` and wrappers, not a global theme
  (Compose has none).
- Font loading may differ (open question 1); glyphs and sizes stay the same.

## Open questions

1. **Inter, Source Serif 4 and Noto CJK fonts.** Flutter downloads them at
   runtime with `google_fonts`. Options on Android:
   - **(a)** Bundle Inter and Source Serif 4. About 1 MB as variable fonts,
     so they show on first launch offline. Load the four CJK families
     through Android's downloadable Google Fonts provider: each is 5–10 MB,
     too big to bundle. **Recommended.**
   - **(b)** Load all of them through the downloadable provider: smallest
     APK, but the first launch offline shows Roboto.
   - **(c)** Bundle all of them: about +35 MB.
2. **`bo` dates and numbers.** Android's ICU may have Tibetan locale data
   that `intl` lacks. If it does, dates could show in Tibetan rather than
   falling back to English. The plan is to check what ICU gives on a phone
   and, until you decide, keep Flutter's `en` fallback so both apps match.
3. **minSdk 23.** Nothing here needs 24, but `UiModeManager` night mode is
   Android 12+ only, as in Flutter.
