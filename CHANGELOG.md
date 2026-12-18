# Changelog

Releases of Nhật Ký. The Android and Windows apps are released separately; each release has an annotated tag
(`android-X.Y.Z`, `desktop-X.Y.Z`, see CONVENTION §1.4) and a GitHub Release with the file and its SHA-256.

## Android

### android-1.0.0: not released yet

Waits for the 7d-A device check and the 7e-A review (SPEC 11.1).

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
