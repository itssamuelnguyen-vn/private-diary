# App icon and name "Nhật Ký" (option B: open notebook under the moon)

## Package content

```text
android/res/drawable/ic_launcher_background.xml   background layer (colour #2B2540)
android/res/drawable/ic_launcher_foreground.xml   foreground layer: crescent moon + open notebook
android/res/drawable/ic_launcher_monochrome.xml   monochrome version for themed icons (Android 13+)
android/res/mipmap-anydpi-v26/ic_launcher.xml     adaptive icon
android/res/mipmap-anydpi-v26/ic_launcher_round.xml
desktop/icon.ico                                  Windows icon (16–256 px)
desktop/icon.png                                  512 px, used for the desktop app window
desktop/icon.svg                                  vector source
preview/                                          previews (not shipped in the app)
```

Everything is vector, so no per-density PNG files are needed (minSdk 29 supports adaptive icons).

## How to use

1. Unpack this package into `private_diary/tool/nhatky-icon/` (the `tool/` folder already exists in the repo).
2. Open a new Claude Code session in the project folder and send the prompt below.

## Prompt for Claude Code

```text
Read CLAUDE.md. Small task outside the phases: replace the app icon and change the display name to "Nhật Ký".
Do not do any Phase 1 work.
The icon files are in tool/nhatky-icon/ (read GUIDE.md there). Do NOT redraw or edit the artwork.

Android (androidApp):
1. Delete every old launcher icon (all ic_launcher* files in res/mipmap-*/ and res/drawable*/, PNG/WebP included).
2. Copy the 3 files from tool/nhatky-icon/android/res/drawable/ and the 2 files from mipmap-anydpi-v26/ into the
   matching res folders.
3. Manifest: android:icon="@mipmap/ic_launcher", android:roundIcon="@mipmap/ic_launcher_round".
4. App name: app_name = "Nhật Ký" in res/values/strings.xml, marked translatable="false", and remove app_name from
   the other language string files (the name is the same in every language).
5. Do NOT change applicationId, namespace or Kotlin package names.

Desktop (desktopApp):
6. Copy icon.ico and icon.png into desktopApp (icon.png into the resources folder for painterResource).
7. Window: title = "Nhật Ký", icon = icon.png.
8. nativeDistributions: windows.iconFile points to icon.ico. Try "Nhật Ký" as the display name of the installer and
   shortcut; if jpackage/WiX fails on Vietnamese characters, use packageName = "NhatKy" (ASCII only) and tell me.

SPEC:
9. In docs/SPEC.md section 1: replace "PrivateDiary (tên tạm)" with the display name "Nhật Ký"; state that internal
   names (package, data folder, file prefixes) stay unchanged.

Checks:
10. Run `cmd.exe /c gradlew.bat check` until green (do not disable any Lint rule).
11. Install the APK on the phone over adb. Tell me so I can check the icon on the home screen myself.
12. Do not commit until I confirm the icon looks right.
```

## Manual check on an Android 16 phone

- The icon shows correctly on the home screen and in the app drawer, named "Nhật Ký".
- Turn on themed icons (long-press the home screen → Wallpaper & style → Themed icons): the icon switches to the
  monochrome version tinted by the wallpaper colours.
- If the launcher masks icons as circles or rounded squares, the moon and notebook stay fully inside.
