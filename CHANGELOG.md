# Changelog

Releases of Nhật Ký. The Android and Windows apps are released separately; each release has an annotated tag
(`android-X.Y.Z`, `desktop-X.Y.Z`, see CONVENTION §1.4) and a GitHub Release with the file and its SHA-256.

## Android

### android-1.0.0: 2026-12-19

First release, the `offline` build (no Internet permission) for Android 10 and later, built from `e7f3b3d`.

- File: `privatediary-1.0.0-20261219-1601.apk`, SHA-256
  `50dbaf8f03f125956c919a13124585bd7af91949c403082860296423fdbc51e4`. Signed with the release key; installed outside
  Google Play.
- A private diary encrypted on the phone: entries in Markdown with date, mood, tags and photos (no EXIF or GPS),
  templates, a daily reminder, timeline, search, calendar, "on this day" and statistics.
- Opens with a password, optionally a fingerprint; a recovery key for a forgotten password. Locks when the app leaves
  the screen; no screenshots; the keyboard does not learn what is typed; secret inputs are wiped when the app leaves.
- Encrypted backups (`.pdbak`), by hand or automatic, restored by merge or replace; import of `.pdpkg` packages
  written on the laptop; export to Markdown on request.
- Checked on the phone: 7d-A (`docs/PENDING-DEVICE.md`); reviewed: 7e-A (review `phase-7e-android` (lịch sử git, `623a99b`)).
  Items moved to 1.0.1 are listed in `docs/BACKLOG.md`.

## Windows (desktop)

### desktop-1.0.0: 2026-12-18

First release, a portable zip for Windows 10/11 x64, built from `22bb664`.

- File: `NhatKy-1.0.0-20261218-1604.zip`, SHA-256
  `1eab563c67755caadff78898548fc395325410f1a9ae4757e532b01ee23b7e5e`.
- Write entries with a keyboard (title, Markdown, date, mood, tags, photos without EXIF or GPS); drafts are encrypted
  on the laptop and open with a password, optionally with the Windows account.
- Outbox: export entries as an encrypted `.pdpkg` package, import it on the phone, then mark them as sent to delete
  them from the laptop.
- Locks with Windows, on sleep and when idle; the window cannot be captured; copied text stays out of the clipboard
  history and is cleared after 60 seconds.
- Not code-signed: Smart App Control must be off and SmartScreen may warn (README).
- Checked on the installed build: 7d-D and the reduced rc1 check (`docs/PENDING-DEVICE.md`). Visual checks moved to
  1.0.1 are listed in `docs/BACKLOG.md`.
