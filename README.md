# Nhật Ký

A private diary for Android, with a Windows companion for writing on a laptop. Everything is encrypted on your own
device. No account, no server, no ads, no data collection ([privacy policy](docs/PRIVACY.md)). Version **1.0.0**.

**User guide (Vietnamese):** [docs/HUONG-DAN-SU-DUNG.md](docs/HUONG-DAN-SU-DUNG.md).

## For users

### Android

- Install the APK `privatediary-<version>-<date>.apk`. Release 1.0 has no network permission at all.
- **Check the download before installing.** Next to the APK is `<apk>.sha256`. On Windows, run
  `certutil -hashfile privatediary-….apk SHA256`; on Linux or macOS, `sha256sum -c privatediary-….apk.sha256`. The
  hash must match the file exactly; if it does not, do not install it.
- Your diary is opened with your password (or fingerprint). **Write down the recovery key** shown once at setup, on
  paper, and keep it safe: forgetting the password *and* losing the recovery key means the diary is lost for good.
  Nobody, the developer included, can recover it.
- **Back up**, encrypted: Settings → "Sao lưu và khôi phục". Keep copies in more than one place. A backup opens with
  your app password or your recovery key.

### Windows (portable)

The Windows app 1.0 follows the Android release, as a portable zip for personal use (`NhatKy-<version>-<date>.zip`).

- **The app is not code-signed.** Its launcher and libraries (`libsodium.dll`, `jnidispatch.dll`, Skiko) carry no
  signature, so **Windows Smart App Control blocks them**: the PC must have Smart App Control **off** (Windows Security
  → App & browser control → Smart App Control), or you need a signed build. If a library is blocked, the app shows its
  name and exits.
- **Keep the rest of Windows' protection on:** Microsoft Defender **real-time protection** and **cloud-delivered
  protection** (Windows Security → Virus & threat protection → Manage settings), and **SmartScreen** (App & browser
  control → Reputation-based protection). Only install a zip whose SHA-256 you checked.
- **Check the download before installing:** `certutil -hashfile NhatKy-….zip SHA256` must match the SHA-256 published
  with the zip exactly.
- **Install or update** (no admin rights): unzip, open PowerShell in that folder, run
  `powershell -NoProfile -ExecutionPolicy Bypass -File install.ps1`, then open "Nhật Ký" from the Start Menu. Data lives
  in `%LOCALAPPDATA%\PrivateDiary` and is never touched by installing or updating. `uninstall.ps1` (in the installed
  version's folder) removes the app and asks separately whether to delete the data.
- The laptop app is an *outbox*: write with a keyboard, export an encrypted `.pdpkg` package, import it on the phone,
  then mark the entries as sent so they are destroyed on the laptop. The laptop never keeps your diary's history.
- A Microsoft Store version is optional and may come later. **Uninstalling a Store version would delete the desktop
  data**, unsent drafts included: export and import every draft before uninstalling it.
- The desktop password has no recovery key: forgetting it loses only the unsent drafts.
- The app does not start while `_JAVA_OPTIONS`, `JAVA_TOOL_OPTIONS` or `JDK_JAVA_OPTIONS` is set (another Java tool may
  have set it for the whole PC): those options could undo its protections. It names the variable; remove it, then start
  the app again.
- **BitLocker or Device encryption** is recommended, not required ([how](https://support.microsoft.com/help/4502379)): it
  also encrypts what Windows writes from memory to disk (`hiberfil.sys` when hibernating, `pagefile.sys`). When Windows
  announces sleep or hibernation, the app locks and usually wipes its keys in time (it waits at most 1.5 s); a sudden
  hibernation (empty battery) can come first, and copies left in memory can still reach those files. Without
  BitLocker, keep "Nhớ mật khẩu trên tài khoản Windows" off, and you can turn hibernation off (`powercfg /h off` in an
  administrator terminal). If your PC has
  **Windows Recall**, add Nhật Ký to Recall's filter list
  ([how](https://support.microsoft.com/en-us/windows/filtering-apps-websites-and-sensitive-information-in-recall-a4c28bee-e200-4a4a-b60d-c0522b404a5b)).

## For developers

Full specification (Vietnamese): [docs/SPEC.md](docs/SPEC.md). Instructions for Claude Code: [CLAUDE.md](CLAUDE.md).

Display name: **Nhật Ký**. Internal names (Kotlin packages `app.privatediary.*`, data folders, file prefixes) stay
unchanged.

### Structure

| Module | Content |
| --- | --- |
| `shared/` | Kotlin Multiplatform (Android + JVM): encryption, backup format, sync protocol |
| `androidApp/` | Android app, two flavors: `full` (LAN sync) and `offline` (no network permission) |
| `desktopApp/` | Windows app (Compose Desktop) |

### Build

Every command runs on the Windows side (JDK in `D:\dev\android-sdk\jbr`). Android Studio and emulators are never
needed.

- **APK:** in VS Code press **Ctrl+Shift+B** (runs `tool/build_apk.ps1`). The script builds the release APK, checks
  16 KB page alignment, then copies it to `build\apk\privatediary-<version>-<yyyyMMdd-HHmm>.apk` with its SHA-256 next
  to it (`.apk.sha256`, the `sha256sum` format). Copy the APK to the phone and open it to install; it installs over
  an older build. The script asks for the password of the release key (below) and checks that the APK carries its
  signature.

  Release 1.0 ships the `offline` flavor only: no network permission at all. The `full` flavor (LAN sync, QR
  pairing) waits for 1.1; CI still builds it so it keeps compiling.
- **Checks:** `powershell -File tool/check.ps1` (same as `./gradlew check`: detekt, Android Lint, unit tests,
  manifest permission check).
- **Desktop app:** `.\gradlew.bat :desktopApp:run`. Portable zip: `tool/build_portable.ps1` (prints the zip path and its
  SHA-256), then `install.ps1` from the zip.
- **Tests on the phone** (only with a phone plugged in over USB):
  `.\gradlew.bat :androidApp:connectedOfflineDebugAndroidTest`. This installs the debug build and uninstalls it
  afterwards. Debug and benchmark builds have their own package (`app.privatediary.debug`, `app.privatediary.benchmark`),
  launcher name ("Nhật Ký (thử)", "Nhật Ký (benchmark)") and icon colour, so they install next to the release app
  (`app.privatediary`) and never touch its data. Run any adb uninstall, `pm clear` or `run-as` through
  `tool/adb_guard.ps1`, which refuses the release package. Gradle refuses `uninstall*Release` and `uninstallAll`, and
  `-PtestBuildType` accepts only `debug` or `benchmark`.

The first build needs a `local.properties` file (never committed) at the repo root:

```properties
sdk.dir=C\:\\Users\\Sammy\\AppData\\Local\\Android\\sdk
```

`compileSdk` is 37.1 (required by Compose 1.13, see SPEC 1.4). Install it once with
`sdkmanager --channel=1 platforms/android-37.1`.

### Release key (owner only)

SPEC 9.3: release APKs are signed with the owner's own key, never with the debug key; a release build without it
fails. CI builds release APKs unsigned on purpose (`-PunsignedRelease`) and never ships them.

1. **Create the key once** (the owner runs it; keytool asks for the password, which never goes on the command line):

   ```powershell
   & 'D:\dev\android-sdk\jbr\bin\keytool.exe' -genkeypair -v -storetype PKCS12 -keystore D:\keys\nhatky-release.p12 -alias nhatky -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Nhat Ky"
   ```

   10 000 days is about 27 years. For EC P-256 instead, replace `-keyalg RSA -keysize 4096` by
   `-keyalg EC -groupname secp256r1`. The name (`-dname`) is visible in every APK: keep it non-identifying. Keep the
   key **outside** the repository.
2. **Name it in `keystore.properties`** at the repository root (git-ignored; path and alias only, never a password):

   ```properties
   storeFile=D:/keys/nhatky-release.p12
   keyAlias=nhatky
   ```

   The first build adds `certSha256=…` (the SHA-256 of the certificate, read with the password typed then; a public
   value, it is in every APK): compare it with `keytool -list -v` once. From then on `tool/verify_release_apk.ps1`
   refuses an APK signed by any other key.

3. **Build** with Ctrl+Shift+B: `tool/build_apk.ps1` asks for the password (`Read-Host -AsSecureString`), gives it to
   that one Gradle run only (`PD_RELEASE_KEY_PASSWORD`, Kotlin compiled inside Gradle), removes it and stops the Gradle
   daemon afterwards. Never build releases with `--debug` or `--scan`.
4. **Back the key up in two places outside the laptop** (for example an encrypted USB drive and an encrypted cloud
   folder), and keep the password apart from the key file (in a password manager that holds no copy of the key). Once a year, check that a copy opens
   (`keytool -list -keystore <copy>`). Without the key no update can be installed over the app: it would have to be
   uninstalled (which deletes the phone's diary) and the diary restored from a `.pdbak`.
5. **Moving from the debug key**: Android refuses an update signed by another key. Before keeping a real diary,
   uninstall the build signed with the debug key and install the first one signed with the release key
   (`docs/PENDING-DEVICE.md`).

The desktop app is not concerned: release 1.0 is an unsigned portable zip, checked by its SHA-256 (SPEC 5.6); an optional
Microsoft Store version would be signed by the Store.

### CI

GitHub Actions (`.github/workflows/ci.yml`) runs on Windows for every pull request to `main`:

- `check`: `gradlew check` plus Gradle wrapper validation and dependency verification.
- `apk`: builds the `full` and `offline` release APKs and runs `tool/verify_16kb.ps1` on both.

Both checks are required by the `protect-main` ruleset. Instrumented tests need a phone and do not run on CI.

### Supply chain

- Every library version lives in `gradle/libs.versions.toml`.
- Gradle verifies each library's checksum against `gradle/verification-metadata.xml`. After adding or changing a
  library, regenerate it with a refreshed cache (otherwise parent POMs and BOMs already in the cache are missed and
  CI fails):
  `.\gradlew.bat --write-verification-metadata sha256 --refresh-dependencies check :androidApp:assembleFullRelease :androidApp:assembleOfflineRelease :androidApp:assembleFullDebugAndroidTest`
  then review the diff of that file before committing: entries may be added, existing checksums must never change.
