# WeBuddhist Android

Native Android app for WeBuddhist, a Buddhist learning and practice app,
built with Kotlin and Jetpack Compose.

It is replacing the Android build of the
[Flutter app](https://github.com/WeBuddhist/WeBuddhist-app) and ships as
an update to the same Google Play listing (`org.pecha.app`). The iOS app
stays on Flutter. Until a feature reaches parity here, the Flutter app is the
live Android app and the reference for how that feature should behave.

## Getting started

Clone this repo **next to** the Flutter repo:

```
<workspace>/
  WeBuddhist-app/        Flutter app (reference, read-only from here)
  WeBuddhist-android/    this repo
```

Requirements: Android Studio (latest stable) and the JDK and SDK versions
set in `gradle/libs.versions.toml`.

```sh
./gradlew assembleDevDebug
./gradlew testDevDebugUnitTest
```

Local secrets, none of which are committed:

| File | Holds |
|---|---|
| `local.properties` | SDK path, `airbridge.app.name`, `airbridge.app.token` |
| `key.properties` | release signing per flavor (`dev.storeFile`, …) |
| `app/google-services.json` per flavor | Firebase config |

Ask the team for the values.

## Flavors

| Flavor | applicationId | Backend |
|---|---|---|
| `dev` | `org.pecha.app.dev` | dev |
| `staging` | `org.pecha.app.staging` | staging |
| `prod` | `org.pecha.app` | production |

The three flavors install side by side. A native build and a Flutter build
of the **same** flavor share an ID and signing key, so installing one
replaces the other, the same way the Play update will for users. Use this
to test the Hive-to-Room data migration.

### Choosing the backend separately

The day-to-day setup, the same as the Flutter app's
`flutter run --flavor prod -t lib/main_dev.dart`, is the **prod** flavor
(installed as `org.pecha.app`) talking to the **dev** backend:

```sh
./gradlew installProdDebug -PwbEnv=dev
```

To make that the default, including runs from Android Studio, add
`wb.env=dev` to `local.properties`. Accepted values are `dev`, `staging` and
`prod`. Without it, each flavor uses its own backend.

## Structure

```
app/                 single activity, navigation, DI
core/<area>/         network, auth, l10n, theme, storage, realtime, audio, notifications
feature/<feature>/   one module per Flutter feature slice
```

## Feature parity

| Feature | Flutter source | Status |
|---|---|---|
| Auth and onboarding | `lib/features/auth`, `onboarding` | Not started |
| Home | `lib/features/home` | Not started |
| Practice | `lib/features/practice` | Not started |
| Plans (with audio) | `lib/features/plans` | Not started |
| Mala | `lib/features/mala` | Not started |
| Timer | `lib/features/timer` | Not started |
| Calendar | `lib/features/calendar` | Not started |
| Reader, library, texts | `lib/features/reader`, `library`, `texts` | Not started |
| Recitation (incl. live) | `lib/features/recitation` | Not started |
| Poems | `lib/features/poems` | Not started |
| Learn | `lib/features/learn` | Not started |
| Connect | `lib/features/connect` | Not started |
| Groups | `lib/features/group_profile` | Not started |
| Chat | `lib/features/group_chat` | Not started |
| Spaces | `lib/features/space_create`, `space_practices` | Not started |
| Notifications and push | `lib/features/notifications`, `push_notifications` | Not started |
| Me, settings, feedback | `lib/features/more`, `feedback` | Not started |

## Background

The research behind this move, including the Flutter-to-Android library
mapping and a suggested porting order:
https://claude.ai/artifact/NoUT9qQ1MM7zJfAV1Y4SJH

## Contributing

PRs target `develop`. Note in each PR the Flutter commit the feature was
ported from, so later Flutter changes can be tracked.
