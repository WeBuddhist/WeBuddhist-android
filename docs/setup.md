# WeBuddhist-android: setup guide

Step-by-step setup for the new native Android repo,
`https://github.com/WeBuddhist/WeBuddhist-android`. It starts from the empty
repo and ends with a dev build on a phone, CI on pull requests, and Claude
Code able to read the Flutter app.

Commands are PowerShell, run from the `Dharmaduta` folder unless a step says
otherwise.

**Already fixed, do not change:**

- Application IDs `org.pecha.app` (prod), `org.pecha.app.staging`, `org.pecha.app.dev`
- Namespace `org.pecha.app`
- The same upload keystore as the Flutter app

These are what make the native app an *update* to the existing Play listing.

---

## 0. Before you start

You need:

- [ ] Write access to `WeBuddhist/WeBuddhist-android`. On 2026-12-14 it existed and was empty.
- [ ] Android Studio, latest stable. No separate JDK install is needed. Use
  the JDK bundled with Android Studio (JBR) as the **Gradle JDK**
  (Settings → Build Tools → Gradle). On this machine that is OpenJDK 25.0.2 at
  `C:\Program Files\Android\Android Studio\jbr`, which `JAVA_HOME` already
  points to. The Flutter app builds the same way: Gradle 9.1 on JBR 25
  locally, and Temurin 17 in CI. "Java 17" in this guide means the
  bytecode target (`sourceCompatibility` / `targetCompatibility` /
  `jvmTarget`), not the JDK you install.
- [ ] The Flutter repo cloned at `Dharmaduta/WeBuddhist-app`.
- [ ] From the team, never from git:
  - the upload keystore (`.jks`) and its passwords and alias, the same ones the Flutter `android/key.properties` uses;
  - the Airbridge app name and SDK token;
  - the values in the Flutter `.env.dev`, `.env.staging` and `.env.prod`.

## 1. Clone next to the Flutter repo

Your SSH config uses the `github-dharmaduta` host alias for this organisation,
the same one the Flutter repo's remote uses:

```powershell
cd C:\Users\Harshal\Desktop\Dharmaduta
```

```powershell
git clone git@github-dharmaduta:WeBuddhist/WeBuddhist-android.git
```

Teammates without that alias can clone with
`git clone https://github.com/WeBuddhist/WeBuddhist-android.git`.

The layout must be:

```
Dharmaduta/
  WeBuddhist-app/        Flutter app, read-only reference
  WeBuddhist-android/    new repo
```

## 2. Create the Android project

In Android Studio, choose **File → New → New Project → Empty Activity** (the
Compose template) and fill in:

| Field | Value |
|---|---|
| Name | `WeBuddhist` |
| Package name | `org.pecha.app` |
| Save location | `C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-android` |
| Minimum SDK | API 23 |
| Build configuration language | Kotlin DSL (`build.gradle.kts`) + version catalog |

If Android Studio complains that the folder is not empty (it holds `.git`),
create the project in a temporary folder and move everything except `.git`
into the clone.

Unlike the Flutter repo, **commit `gradlew`, `gradlew.bat` and
`gradle/wrapper/gradle-wrapper.jar`**. Do not copy the Flutter
`android/.gitignore`, which ignores them.

## 3. Add the drafted docs

```powershell
$src = "C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-app\.claude\plans\native-android-repo"
$dst = "C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-android"
Copy-Item "$src\CLAUDE.md","$src\README.md" $dst -Force
New-Item -ItemType Directory -Force "$dst\.claude","$dst\docs" | Out-Null
Copy-Item "$src\.claude\settings.json" "$dst\.claude\settings.json"
Copy-Item "$src\SETUP.md" "$dst\docs\setup.md"
```

`.claude/settings.json` adds `../WeBuddhist-app` as an extra directory, so
Claude Code sessions in the new repo can read the Flutter code.

## 4. `.gitignore`

Add these lines to the template's `.gitignore`:

```gitignore
# secrets
local.properties
key.properties
*.jks
*.keystore
env/*.properties

# Claude Code: keep settings.json shared, personal files local
.claude/settings.local.json
```

## 5. Flavors, signing and environment

> **Changed 2026-12-15:** the flavors below were removed. There is one app,
> `org.pecha.app`; debug builds use the dev env, release builds prod, and
> `-PwbEnv` overrides. Signing reads only the `prod.` entries of
> `key.properties`. `app/build.gradle.kts` and the README are current; this
> section is kept as the record of the original setup.

Copy each Flutter env file into a gitignored `env/` folder. The `KEY=value`
format already works as a Java properties file:

```powershell
$app = "C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-app"
$dst = "C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-android"
New-Item -ItemType Directory -Force "$dst\env" | Out-Null
Copy-Item "$app\.env.dev" "$dst\env\dev.properties"
Copy-Item "$app\.env.staging" "$dst\env\staging.properties"
Copy-Item "$app\.env.prod" "$dst\env\prod.properties"
```

Put `key.properties` at the repo root, using the same format as the Flutter
app:

```properties
dev.storeFile=C:/path/to/upload-keystore.jks
dev.storePassword=...
dev.keyAlias=...
dev.keyPassword=...
staging.storeFile=...
prod.storeFile=...
```

In `local.properties` add `airbridge.app.name=webuddhist` and
`airbridge.app.token=...`.

Then make `app/build.gradle.kts` look like this. Keep the `plugins`,
`dependencies` and `compileSdk` that the template generated; this is adapted
from the Flutter app's `android/app/build.gradle.kts`:

```kotlin
import java.util.Properties

fun props(path: String) = Properties().apply {
    rootProject.file(path).takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val keystoreProperties = props("key.properties")
val localProperties = props("local.properties")

// Same keys as the Flutter .env files
val envKeys = listOf(
    "BASE_API_URL", "ENVIRONMENT",
    "LIBRARY_API_URL", "LIBRARY_CHANTS_TAG_ID", "LIBRARY_API_KEY",
    "POSTHOG_API_KEY", "POSTHOG_HOST", "POSTHOG_ENABLED",
    "CLARITY_PROJECT_ID", "CLARITY_ENABLED",
    "LOCATIONIQ_TOKEN", "STT_API_URL",
    "LEARN_TAB_ENABLED", "REELS_API_BASE_URL",
)
fun com.android.build.api.dsl.ApplicationProductFlavor.env(flavor: String) {
    val p = props("env/$flavor.properties")
    envKeys.forEach { k ->
        val v = p.getProperty(k, "").trim().trim('"')
        buildConfigField("String", k, "\"$v\"")
    }
}

android {
    namespace = "org.pecha.app"

    buildFeatures {
        compose = true
        buildConfig = true
    }

    defaultConfig {
        applicationId = "org.pecha.app"
        minSdk = 23
        versionCode = 106          // must be above the last Flutter release on Play; check Play Console
        versionName = "3.0.0"

        val airbridgeName = System.getenv("AIRBRIDGE_APP_NAME")
            ?: localProperties.getProperty("airbridge.app.name", "")
        val airbridgeToken = System.getenv("AIRBRIDGE_SDK_TOKEN")
            ?: localProperties.getProperty("airbridge.app.token", "")
        buildConfigField("String", "AIRBRIDGE_APP_NAME", "\"$airbridgeName\"")
        buildConfigField("String", "AIRBRIDGE_SDK_TOKEN", "\"$airbridgeToken\"")
        manifestPlaceholders["airbridgeAppName"] = airbridgeName
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    // CI sets CM_KEYSTORE_*; locally key.properties is used (same as Flutter)
    val ciKeystore = System.getenv("CM_KEYSTORE_PATH")
    val isCi = !ciKeystore.isNullOrBlank()
    signingConfigs {
        listOf("dev", "staging", "prod").forEach { flavor ->
            val store = if (isCi) ciKeystore
                else keystoreProperties["$flavor.storeFile"]?.toString()
            if (store.isNullOrBlank()) return@forEach
            create("${flavor}Release") {
                storeFile = file(store)
                storePassword = if (isCi) System.getenv("CM_KEYSTORE_PASSWORD")
                    else keystoreProperties["$flavor.storePassword"]?.toString()
                keyAlias = if (isCi) System.getenv("CM_KEY_ALIAS")
                    else keystoreProperties["$flavor.keyAlias"]?.toString()
                keyPassword = if (isCi) System.getenv("CM_KEY_PASSWORD")
                    else keystoreProperties["$flavor.keyPassword"]?.toString()
            }
        }
    }

    flavorDimensions += "environment"
    productFlavors {
        create("dev") {
            dimension = "environment"
            applicationId = "org.pecha.app.dev"
            versionNameSuffix = "-dev"
            resValue("string", "app_name", "[Dev] WeBuddhist")
            signingConfigs.findByName("devRelease")?.let { signingConfig = it }
            env("dev")
        }
        create("staging") {
            dimension = "environment"
            applicationId = "org.pecha.app.staging"
            versionNameSuffix = "-staging"
            resValue("string", "app_name", "[Stage] WeBuddhist")
            signingConfigs.findByName("stagingRelease")?.let { signingConfig = it }
            env("staging")
        }
        create("prod") {
            dimension = "environment"
            applicationId = "org.pecha.app"
            resValue("string", "app_name", "WeBuddhist")
            signingConfigs.findByName("prodRelease")?.let { signingConfig = it }
            env("prod")
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs) // add to libs.versions.toml
    // ...template dependencies
}
```

Finally:

- Delete the `app_name` entry from `app/src/main/res/values/strings.xml`.
  Each flavor now defines it with `resValue`, and keeping both fails the
  build with a duplicate resource error.
- Make sure `AndroidManifest.xml` uses `android:label="@string/app_name"`.

The Auth0 placeholders in the Flutter build only existed to clear legacy
sessions. Leave them out.

## 6. Firebase

The Flutter repo commits its `google-services.json` files, so copy them:

```powershell
$app = "C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-app\android\app"
$dst = "C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-android\app"
New-Item -ItemType Directory -Force "$dst\src\dev","$dst\src\prod" | Out-Null
Copy-Item "$app\src\dev\google-services.json" "$dst\src\dev\"
Copy-Item "$app\src\prod\google-services.json" "$dst\src\prod\"
Copy-Item "$app\google-services.json" "$dst\"
```

Next:

1. Add the `com.google.gms.google-services` and
   `com.google.firebase.crashlytics` plugins, with the versions from Firebase's
   Android setup docs, through `libs.versions.toml`.
2. Add the Firebase BoM with Auth, Firestore, Messaging, Analytics and
   Crashlytics.

**Check the staging flavor.** All three Flutter files only list clients for
`org.pecha.app` and `org.pecha.app.dev`. The google-services plugin fails a
build whose package isn't listed. Ask the team whether staging is registered
in another Firebase project. If not, register `org.pecha.app.staging` and add
its file under `app/src/staging/`.

**Google sign-in on debug builds** needs each developer's debug-keystore SHA-1
in Firebase. You can find yours with `./gradlew signingReport`. If you already
sign in with Google on Flutter debug builds, it's registered.

## 7. Tibetan fonts

Android resource names must be lowercase with underscores. Copy the
WeBuddhist builds and never use the upstream fonts, whose vertical metrics
differ:

```powershell
$f = "C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-app\assets\fonts"
$res = "C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-android\app\src\main\res\font"
New-Item -ItemType Directory -Force $res | Out-Null
Copy-Item "$f\NotoSerifTibetanWB-Regular.ttf"  "$res\noto_serif_tibetan_wb_regular.ttf"
Copy-Item "$f\NotoSerifTibetanWB-Medium.ttf"   "$res\noto_serif_tibetan_wb_medium.ttf"
Copy-Item "$f\NotoSerifTibetanWB-SemiBold.ttf" "$res\noto_serif_tibetan_wb_semibold.ttf"
Copy-Item "$f\NotoSerifTibetanWB-Bold.ttf"     "$res\noto_serif_tibetan_wb_bold.ttf"
Copy-Item "$f\WBTibetanContent.ttf"            "$res\wb_tibetan_content.ttf"
Copy-Item "$f\WBTibetanUchen.ttf"              "$res\wb_tibetan_uchen.ttf"
$docs = "C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-android\docs\fonts"
New-Item -ItemType Directory -Force $docs | Out-Null
Copy-Item "$f\OFL-*.txt","$f\README.md" $docs
```

The OFL licences must ship alongside the fonts. Copy app icons from the
Flutter `android/app/src/main/res/mipmap-*` folders the same way.

## 8. Build and check on a phone

```powershell
cd C:\Users\Harshal\Desktop\Dharmaduta\WeBuddhist-android
```

```powershell
.\gradlew assembleDebug
```

```powershell
.\gradlew installDebug
```

The app appears as **WeBuddhist** and replaces the WeBuddhist on the phone.
If the install fails with a signature mismatch, the installed app was signed
with another key (a Play install, for example): uninstall it first, or use a
release build signed with the upload key.

### Install-over test (do it once, early)

This proves the Play update path works:

1. Install the current Flutter **prod release** APK on a test phone and sign in.
2. Build the native release with `.\gradlew assembleRelease`.
3. Install it over the Flutter app:
   `adb install -r app\build\outputs\apk\release\app-release.apk`.

It must install with no `INSTALL_FAILED_UPDATE_INCOMPATIBLE` error (a
signature mismatch) and no `INSTALL_FAILED_VERSION_DOWNGRADE` error
(`versionCode` too low).

## 9. First commit and branches

From the repo root, check that no secrets are staged before committing:

```powershell
git add .
```

```powershell
git status
```

`key.properties`, `local.properties`, `env/` and `*.jks` must **not** be
listed. If they are, fix `.gitignore` before going on.

```powershell
git commit -m "chore: initial native Android project"
```

```powershell
git push -u origin main
```

```powershell
git switch -c develop
```

```powershell
git push -u origin develop
```

Feature branches start from `develop` without tracking it, so a plain
`git push` never goes to `develop`:

```powershell
git switch -c feat/<name> --no-track origin/develop
```

## 10. GitHub repo settings

On GitHub, open **Settings** for `WeBuddhist/WeBuddhist-android`:

- **General → Default branch:** `develop`, to match the Flutter repo where PRs target `develop`.
- **Branches → rulesets:** protect `main` and `develop`, require a PR and passing CI.
- **Secrets and variables → Actions:** use the same names as the Flutter repo, so the values can be copied:
  - `ANDROID_KEYSTORE_BASE64`
  - `ANDROID_KEYSTORE_PASSWORD`
  - `ANDROID_KEY_ALIAS`
  - `ANDROID_KEY_PASSWORD`
  - `AIRBRIDGE_SDK_TOKEN`
  - `PLAY_SERVICE_ACCOUNT_JSON` (for release uploads later)
  - per-flavor API values: `LIBRARY_API_KEY`, `DEV_LIBRARY_API_KEY`, `STAGING_LIBRARY_API_KEY`, the matching `*_LIBRARY_CHANTS_TAG_ID` and `*_POSTHOG_API_KEY` secrets, `LOCATIONIQ_TOKEN`, `STT_API_URL`

## 11. CI on pull requests

Create `.github/workflows/ci.yml`:

```yaml
name: CI

on:
  pull_request:
    branches: [develop, main]

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'
      - uses: gradle/actions/setup-gradle@v4
      - name: Build, test, lint (dev debug)
        run: ./gradlew assembleDebug testDebugUnitTest lintDebug
```

CI runs Gradle on Temurin 17, like the Flutter repo's `build-android.yml`.
Gradle 9 needs at least Java 17 to run, and the app targets Java 17, so this
works even though local builds use JBR 25. If a build passes locally but
fails in CI on a Java API, that difference is the first thing to check.

Debug builds need no keystore or secrets: a missing `env/dev.properties`
leaves the BuildConfig values empty. Release builds and Play uploads come
later, modelled on the Flutter repo's `build-android.yml` and
`release-prod.yml`. Versioning is also undecided: the Flutter repo derives the
version from commit messages, so pick a scheme for this repo before the first
Play upload.

## 12. Claude Code in the new repo

Start a new Claude Code session with `WeBuddhist-android` as the folder, then
ask it to read `../WeBuddhist-app/lib/features/timer`. If it can, the extra
directory works.

`CLAUDE.md` already tells it to treat the Flutter repo as read-only, to record
the Flutter commit each port comes from, and to plan before implementing.

## 13. Project board

Create the epic issue from `github-issue.md` in the new repo and add it to the
project board. Open the per-feature issues listed at its end as the work
starts.

---

## Done when

- [ ] Repo cloned next to `WeBuddhist-app`; project created with package `org.pecha.app`
- [ ] CLAUDE.md, README, `.claude/settings.json` and `docs/setup.md` committed
- [ ] Three flavors with the fixed IDs; signing from `key.properties` / `CM_KEYSTORE_*`
- [ ] Secrets (`key.properties`, `local.properties`, `env/`, keystore) ignored and not committed
- [ ] Firebase files in place; staging Firebase client confirmed
- [ ] Tibetan fonts and licences copied
- [ ] `[Dev] WeBuddhist` runs on a phone
- [ ] Native prod release installs over the Flutter prod app
- [ ] `main` and `develop` pushed, `develop` the default and protected
- [ ] CI passes on a first PR
- [ ] Claude Code in the new repo can read `../WeBuddhist-app`
- [ ] Epic issue on the project board
