# Nhật Ký

Offline personal diary app with all data encrypted. Full specification (Vietnamese): [docs/SPEC.md](docs/SPEC.md).
Instructions for Claude Code: [CLAUDE.md](CLAUDE.md).

Display name: **Nhật Ký**. Internal names (Kotlin packages `app.privatediary.*`, data folders, file prefixes) stay
unchanged.

Status: **Phase 1** in progress (crypto core and keyfile done; onboarding and lock screen next). The Android app
only shows a library self-check screen; the desktop app is an empty window.

## Structure

| Module | Content |
| --- | --- |
| `shared/` | Kotlin Multiplatform (Android + JVM): encryption, backup format, sync protocol |
| `androidApp/` | Android app, two flavors: `full` (LAN sync) and `offline` (no network permission) |
| `desktopApp/` | Windows app (Compose Desktop) |

## Build

Every command runs on the Windows side (JDK in `D:\dev\android-sdk\jbr`). Android Studio and emulators are never
needed.

- **APK:** in VS Code press **Ctrl+Shift+B** (runs `tool/build_apk.ps1`). The script builds the release APK of both
  flavors, checks 16 KB page alignment, then copies them to `build\apk\`:
  - `privatediary-full-<version>-<yyyyMMdd-HHmm>.apk`: the regular build
  - `privatediary-offline-<version>-<yyyyMMdd-HHmm>.apk`: the build without network permission

  Copy one of them to the phone and open it to install (it installs over an older build of the same flavor).
- **Checks:** `powershell -File tool/check.ps1` (same as `./gradlew check`: detekt, Android Lint, unit tests,
  manifest permission check).
- **Desktop app:** `.\gradlew.bat :desktopApp:run`.
- **Tests on the phone** (only with a phone plugged in over USB):
  `.\gradlew.bat :androidApp:connectedFullDebugAndroidTest`. This installs a debug build and uninstalls the app
  afterwards.

The first build needs a `local.properties` file (never committed) at the repo root:

```properties
sdk.dir=C\:\\Users\\Sammy\\AppData\\Local\\Android\\sdk
```

`compileSdk` is 37.1 (required by Compose 1.13, see SPEC 1.4). Install it once with
`sdkmanager --channel=1 platforms/android-37.1`.

## CI

GitHub Actions (`.github/workflows/ci.yml`) runs on Windows for every pull request to `main`:

- `check`: `gradlew check` plus Gradle wrapper validation and dependency verification.
- `apk`: builds the `full` and `offline` release APKs and runs `tool/verify_16kb.ps1` on both.

Both checks are required by the `protect-main` ruleset. Instrumented tests need a phone and do not run on CI.

## Supply chain

- Every library version lives in `gradle/libs.versions.toml`.
- Gradle verifies each library's checksum against `gradle/verification-metadata.xml`. After adding or changing a
  library, regenerate it with a refreshed cache (otherwise parent POMs and BOMs already in the cache are missed and
  CI fails):
  `.\gradlew.bat --write-verification-metadata sha256 --refresh-dependencies check :androidApp:assembleFullRelease :androidApp:assembleOfflineRelease :androidApp:assembleFullDebugAndroidTest`
  then review the diff of that file before committing: entries may be added, existing checksums must never change.
