# Checks pending a real phone

Everything here needs the Android 16 phone over adb (no emulator: CLAUDE.md). `gradlew.bat check` does not run
instrumented tests. Tick an item only after it ran on the phone; record the date and the result. Add new items at
the end of their phase (2b: UI checks that Robolectric/Compose JVM tests cannot cover).

## How to run

From WSL, with the phone plugged in, USB debugging on and the screen unlocked:

```sh
# One class
cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.DatabaseInstrumentedTest"

# Everything except ScreenOffInstrumentedTest (it really turns the screen off: run it alone, last)
cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.notClass=app.privatediary.security.ScreenOffInstrumentedTest"

# Then
cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.security.ScreenOffInstrumentedTest"
```

Reports: `androidApp\build\reports\androidTests\connected\`. The performance line is printed to logcat:
`adb logcat -d -s System.out | findstr PERF`.

The tests use their own test database (`test-<uuid>.db`) and delete it; `TestApp.reset()` deletes the app's
keyfile, so do not run them on a phone that holds a real diary.

## Phase 2a: data layer (`data/DatabaseInstrumentedTest`, 13 tests)

- [x] `fileOnDiskIsNotPlainSqliteAndOpensWithNoOtherKey`: header is not `SQLite format 3`; plain SQLite and another DEK cannot open it; the right DEK can (SPEC 10.2). — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `sqlcipherSettingsAndFts5`: `PRAGMA cipher_memory_security` = 1; `compile_options` has `ENABLE_FTS5` (SPEC 3.3, 6.2). If FTS5 is missing: stop and report (SPEC 3.3 says FTS4 + tell the owner). — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [ ] `createReadUpdateKeepsVersionWordCountAndTimes` — **FAIL** (xem "Lần chạy 2026-12-04").
- [x] `tagsAreCaseInsensitiveAndFollowTheirEntry` (Vietnamese case folding, `entry_tags` cascade) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `softDeleteRestoreAndDeleteForever` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `trashIsPurgedAfterThirtyDaysWhenTheDatabaseOpens` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [ ] `ftsFollowsInsertUpdateDeleteAndIgnoresDiacritics` ("nhat ky" finds "nhật ký"; the 3 triggers) — **FAIL** (xem "Lần chạy 2026-12-04").
- [ ] `searchInputIsNotFtsSyntax` — **FAIL** (xem "Lần chạy 2026-12-04").
- [x] `afterLockEveryQueryIsRefused` (SPEC 10.2: DAO fails after the lock) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `textTypedJustBeforeTheLockIsSaved` (autosave flushed by the lock before the database closes) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `lockWhileWritingLeavesConsistentData` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `lockThenUnlockAtOnceWaitsForTheCleanupAndWorks` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [ ] `fiveThousandEntriesListQuickly`: median of a 50-entry page among 5,000 entries < 100 ms (SPEC 10.4). Record the `PERF` line here: `PERF list page of 50 among 5000: median 287 ms, all [257, 269, 287, 289, 291]` (bản debug, 2026-12-04) — **FAIL**: median 287 ms (xem "Lần chạy 2026-12-04").

Also changed in 2a: `security/ScreenOffInstrumentedTest.screenOffLocksAtOnceAndWipesTheDek` now waits for the lock
cleanup before checking the DEK wipe (it is wiped after save → close).

## Phase 1b: carried over (written, compiled, never run on a phone)

- [x] `ui/FlowsInstrumentedTest` (onboarding, unlock, lockout, recovery key, change password, fingerprint re-auth) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [ ] `ui/NavLockInstrumentedTest` (back stack cleared by the lock button and the background timeout) — **FAIL** 0/2 (xem "Lần chạy 2026-12-04").
- [ ] `ui/SecretInputsInstrumentedTest` (no undo after submit, no cut/copy on recovery fields, no secret in saved state) — **FAIL** 3/5 (xem "Lần chạy 2026-12-04").
- [x] `ui/OnboardingKeyInstrumentedTest` (recovery key hidden in the background, shown again with the password) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `ui/ImeFlagsInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [ ] `security/BiometricFailureInstrumentedTest` — **FAIL** 1/2 (xem "Lần chạy 2026-12-04").
- [x] `security/RecoveryInputInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/LockInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/KeystoreKeysInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/SecureWindowInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `crypto/SodiumAndroidInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/ScreenOffInstrumentedTest` (alone, last) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).

## Manual checks on the phone

- [ ] Review 1b finding 11: no password manager (Google, and one third-party such as Bitwarden) offers to save or fill on the 4 password screens.
- [ ] Release APK installs over the previous one and the lock / unlock flows behave as in phase 1b.

## Phase 2b: UI

Covered on the JVM already (Robolectric + Compose, `gradlew.bat check`): editor logic and screen (autosave, back
saves, focus mode, toolbar, undo, no saveable content, IME flag), timeline data and screen, trash, tags, bottom bar.
What still needs the phone:

- [x] `ui/DiaryFlowInstrumentedTest.writeLockUnlockAndTheEntryIsStillThere`: write through the UI on the real
  SQLCipher database, lock, unlock, the entry is in the timeline and opens (SPEC 11.1 phase 2). — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `ui/DiaryFlowInstrumentedTest.goingToTheBackgroundSavesTheTextWithoutLeavingTheEditor`: HOME key while typing
  flushes the autosave (SPEC 4.4). — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [ ] The 1b UI tests were updated for the new main screen (Settings tab): run `ui/FlowsInstrumentedTest`,
  `ui/NavLockInstrumentedTest`, `security/BiometricFailureInstrumentedTest` again. — Flows đạt; NavLock và BiometricFailure **FAIL** (xem "Lần chạy 2026-12-04").
- [ ] Timeline with Paging on the phone: scroll a long list (e.g. after `fiveThousandEntriesListQuickly`, or 100+
  entries written by hand), month headers in place, filters Favourites / tag update the list. paging-compose's
  presenter is not reliable under Robolectric, so the JVM test renders a plain list.
- [ ] Manual, keyboard (SPEC 1.5, 4.4): in the editor, type past the bottom of the screen with Gboard open; the line
  being typed stays visible above the keyboard (imePadding), also in focus mode and in landscape.
- [ ] Manual, predictive back gesture (Android 16): swipe back from the editor saves (reopen the entry: text there).
- [ ] Manual, Gboard incognito icon in every editor field: title, body, tag input, tag rename dialog (SPEC 9.1).
- [ ] Manual, no password manager / autofill prompt in the editor fields (SPEC 9.1).
- [ ] Manual, date picker dialog: screenshot blocked (FLAG_SECURE) while it is open.
- [ ] Manual, rotate the phone in the editor and the entry view: text kept (ViewModel); kill the app from
  developer options while in the background and come back: text reloaded from the database, nothing lost.
- [ ] Manual, large font size and a wide screen (split screen): editor and timeline still usable (SPEC 1.5).

## Startup checks: keyfile × database (SPEC 4.1, 6.2; `ui/StartupCasesInstrumentedTest`, 8 tests)

Written test-first: before the fix, the 5 tests of the two new cases failed on the phone (2026-12-04) and the 3
regression guards passed.

- [x] `keyfileAndDatabaseShowTheLockScreen`, `onlyThePreviousKeyfileStillShowsTheLockScreen` (yes / yes) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `noKeyfileAndNoDatabaseStartOnboarding` (no / no) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `databaseWithoutKeyfileExplainsAndDeletesOnlyAfterTheWordIsTyped`: nothing deleted by itself; XOÁ deletes the
  database, `att/` and the old KEK_bio, then onboarding (no / yes) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `theWipeWorksWithoutAFingerprintKeyAndThenOnboardingCreatesANewDiary` (NFD, lower case `xóa`) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `theOrphanedDiaryScreenSurvivesARelaunch` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `keyfileWithoutDatabaseAsksBeforeCreatingAnEmptyOne`, `keyfileWithoutDatabaseCanLockAgainWithoutCreatingAnything`
  (yes / no) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).

## Phase 5b: keyfile store refactor (`GuardedFileStore`)

`KeyfileStore` now delegates its atomic write and `.prev` rules to `shared/crypto/keyfile/GuardedFileStore`, shared
with the desktop keyfile. No behavior change: `KeyfileStoreTest` and the other keyfile tests pass unchanged on the
JVM. The phone still runs the real file system through it, so run the keyfile flows again:

- [x] `ui/StartupCasesInstrumentedTest` (all 8, above), above all `onlyThePreviousKeyfileStillShowsTheLockScreen` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `ui/FlowsInstrumentedTest` (onboarding writes the keyfile; change password rewrites it and deletes `.prev`) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `crypto/SodiumAndroidInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).

Desktop core (phase 5b): nothing pending on hardware. Its tests run on the Windows JVM through `gradlew.bat`, so
the atomic renames, the instance lock (including a killed child process) and the data-directory paths ran on NTFS.
The Windows hooks (Win+L, sleep, screen capture, clipboard) arrive with 5c and will add items here.

## Lần chạy 2026-12-04 trên điện thoại: các case FAIL cần sửa

Thiết bị: Xiaomi 23078PND5G (corot), Android 16 (API 36), bản `fullDebug`, code của nhánh `phase-5c` (HEAD `549f8d4`;
phần Android giống `main`, chỉ khác `shared`: `Password.codePointCount`, tham số `FileRename` của `GuardedFileStore`).
Lệnh: như mục "How to run", từng nhóm class. Tổng: 69 test, 60 đạt, 9 fail. Mỗi class fail ở nhóm 1b đã chạy lại một
lần và fail y hệt; các class của 2a chưa chạy lại (chủ dự án cần rút điện thoại, yêu cầu chạy hết rồi ghi lại).
Chưa sửa gì.

Kết quả theo class: `FlowsInstrumentedTest` 6/6, `OnboardingKeyInstrumentedTest` 1/1, `ImeFlagsInstrumentedTest` 2/2,
`RecoveryInputInstrumentedTest` 4/4, `LockInstrumentedTest` 4/4, `KeystoreKeysInstrumentedTest` 8/8,
`SecureWindowInstrumentedTest` 3/3, `SodiumAndroidInstrumentedTest` 7/7, `DiaryFlowInstrumentedTest` 2/2,
`StartupCasesInstrumentedTest` 8/8, `ScreenOffInstrumentedTest` 2/2; `NavLockInstrumentedTest` 0/2,
`SecretInputsInstrumentedTest` 3/5, `BiometricFailureInstrumentedTest` 1/2, `DatabaseInstrumentedTest` 9/13.

### Lỗi phía test (app làm đúng SPEC)

- [ ] `NavLockInstrumentedTest` (cả 2 test): `IllegalStateException: You cannot access the NavBackStackEntry's
  ViewModels after the NavBackStackEntry is destroyed` ở `NavLockInstrumentedTest.kt:91` (`entry.viewModelStore`).
  Navigation Compose 2.10.2 cấm đọc `viewModelStore` của entry đã huỷ. Các kiểm tra trước đó đạt (chỉ còn màn hình
  khoá, entry cũ `DESTROYED`). Sửa: coi lỗi này là bằng chứng ViewModel đã bị xoá, hoặc kiểm `onCleared()`.
- [ ] `SecretInputsInstrumentedTest.typedPasswordAndRecoveryKeyAreNotInTheSavedState` (dòng 175) và
  `displayedRecoveryKeyIsNotInTheSavedState` (dòng 197): `No compose hierarchies found in the app`, ngay sau lần gọi
  đầu của `savedStateBytes()` (`callActivityOnSaveInstanceState` trên Activity đang chạy). Khả năng cao:
  `ComponentActivity.onSaveInstanceState` hạ lifecycle xuống `CREATED`, Compose test không còn thấy cây UI. Kiểm tra đầu
  tiên của mỗi test đạt (mật khẩu không có trong saved state); phần recovery key và cut/copy ở ô xác nhận **chưa được
  kiểm**. Sửa: lấy saved state ở cuối test, hoặc `scenario.moveToState(RESUMED)` sau khi lấy.
- [ ] `BiometricFailureInstrumentedTest.brokenFingerprintSlotNeverCrashesAndCanBeTurnedOffFromTheLockScreen`:
  `ComposeTimeoutException` chờ `LOCK_ERROR` (dòng 68). Test tự gọi `bio.prepareUnlock()` ở dòng 62, việc này bật
  `failedThisProcess` (`BiometricInteractor.kt:156`), nên màn hình khoá đúng SPEC 4.2 không tự mở vân tay và không có lỗi
  để hiện. Phần "bấm Tắt thì xoá mục `bio`" **chưa được kiểm**. Sửa: đặt lại cờ sau lời gọi kiểm tra, hoặc dùng một
  `BiometricInteractor` riêng.

### Lỗi phía app hoặc test/app lệch nhau (cần xem)

- [ ] `DatabaseInstrumentedTest.ftsFollowsInsertUpdateDeleteAndIgnoresDiacritics` và `searchInputIsNotFtsSyntax`:
  `IllegalStateException: Missing column 'origin' for a NON-NULL value, column not found in result` ở
  `SearchDao_Impl.summaries`. **Lỗi app:** câu `EntryQueries.SEARCH` (`data/db/Daos.kt`) không chọn cột `origin`, trong
  khi `EntrySummary` có trường `origin` (thêm ở 2b). Tìm kiếm FTS hiện hỏng trên máy thật; Robolectric không bắt được.
- [ ] `DatabaseInstrumentedTest.createReadUpdateKeepsVersionWordCountAndTimes`: `Expected <4>, actual <6>` (dòng 126)
  với tiêu đề "Ngày đầu" và nội dung "Hôm nay trời đẹp". Code đếm cả tiêu đề (2 + 4 = 6), test (viết ở 2a) chỉ đếm nội
  dung. Cần quyết định `word_count` gồm tiêu đề hay không (SPEC 3.2/4.4 chưa nói rõ), rồi sửa bên sai. Desktop
  (`EditorState.wordCount`, 5c) đang đếm tiêu đề + nội dung.
- [ ] `DatabaseInstrumentedTest.fiveThousandEntriesListQuickly`: median 287 ms (257–291), ngưỡng SPEC 10.4 là 100 ms.
  Đo trên bản **debug** (chưa R8, có debug của SQLCipher/Room). Cần đo lại trên bản release trước khi kết luận; nếu vẫn
  vượt thì xem truy vấn trang (index, `LIMIT/OFFSET` so với keyset).

