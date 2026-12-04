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

- [ ] `fileOnDiskIsNotPlainSqliteAndOpensWithNoOtherKey`: header is not `SQLite format 3`; plain SQLite and another DEK cannot open it; the right DEK can (SPEC 10.2).
- [ ] `sqlcipherSettingsAndFts5`: `PRAGMA cipher_memory_security` = 1; `compile_options` has `ENABLE_FTS5` (SPEC 3.3, 6.2). If FTS5 is missing: stop and report (SPEC 3.3 says FTS4 + tell the owner).
- [ ] `createReadUpdateKeepsVersionWordCountAndTimes`
- [ ] `tagsAreCaseInsensitiveAndFollowTheirEntry` (Vietnamese case folding, `entry_tags` cascade)
- [ ] `softDeleteRestoreAndDeleteForever`
- [ ] `trashIsPurgedAfterThirtyDaysWhenTheDatabaseOpens`
- [ ] `ftsFollowsInsertUpdateDeleteAndIgnoresDiacritics` ("nhat ky" finds "nhật ký"; the 3 triggers)
- [ ] `searchInputIsNotFtsSyntax`
- [ ] `afterLockEveryQueryIsRefused` (SPEC 10.2: DAO fails after the lock)
- [ ] `textTypedJustBeforeTheLockIsSaved` (autosave flushed by the lock before the database closes)
- [ ] `lockWhileWritingLeavesConsistentData`
- [ ] `lockThenUnlockAtOnceWaitsForTheCleanupAndWorks`
- [ ] `fiveThousandEntriesListQuickly`: median of a 50-entry page among 5,000 entries < 100 ms (SPEC 10.4). Record the `PERF` line here: ______

Also changed in 2a: `security/ScreenOffInstrumentedTest.screenOffLocksAtOnceAndWipesTheDek` now waits for the lock
cleanup before checking the DEK wipe (it is wiped after save → close).

## Phase 1b: carried over (written, compiled, never run on a phone)

- [ ] `ui/FlowsInstrumentedTest` (onboarding, unlock, lockout, recovery key, change password, fingerprint re-auth)
- [ ] `ui/NavLockInstrumentedTest` (back stack cleared by the lock button and the background timeout)
- [ ] `ui/SecretInputsInstrumentedTest` (no undo after submit, no cut/copy on recovery fields, no secret in saved state)
- [ ] `ui/OnboardingKeyInstrumentedTest` (recovery key hidden in the background, shown again with the password)
- [ ] `ui/ImeFlagsInstrumentedTest`
- [ ] `security/BiometricFailureInstrumentedTest`
- [ ] `security/RecoveryInputInstrumentedTest`
- [ ] `security/LockInstrumentedTest`
- [ ] `security/KeystoreKeysInstrumentedTest`
- [ ] `security/SecureWindowInstrumentedTest`
- [ ] `crypto/SodiumAndroidInstrumentedTest`
- [ ] `security/ScreenOffInstrumentedTest` (alone, last)

## Manual checks on the phone

- [ ] Review 1b finding 11: no password manager (Google, and one third-party such as Bitwarden) offers to save or fill on the 4 password screens.
- [ ] Release APK installs over the previous one and the lock / unlock flows behave as in phase 1b.

## Phase 2b: UI

Covered on the JVM already (Robolectric + Compose, `gradlew.bat check`): editor logic and screen (autosave, back
saves, focus mode, toolbar, undo, no saveable content, IME flag), timeline data and screen, trash, tags, bottom bar.
What still needs the phone:

- [ ] `ui/DiaryFlowInstrumentedTest.writeLockUnlockAndTheEntryIsStillThere`: write through the UI on the real
  SQLCipher database, lock, unlock, the entry is in the timeline and opens (SPEC 11.1 phase 2).
- [ ] `ui/DiaryFlowInstrumentedTest.goingToTheBackgroundSavesTheTextWithoutLeavingTheEditor`: HOME key while typing
  flushes the autosave (SPEC 4.4).
- [ ] The 1b UI tests were updated for the new main screen (Settings tab): run `ui/FlowsInstrumentedTest`,
  `ui/NavLockInstrumentedTest`, `security/BiometricFailureInstrumentedTest` again.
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

- [ ] `keyfileAndDatabaseShowTheLockScreen`, `onlyThePreviousKeyfileStillShowsTheLockScreen` (yes / yes)
- [ ] `noKeyfileAndNoDatabaseStartOnboarding` (no / no)
- [ ] `databaseWithoutKeyfileExplainsAndDeletesOnlyAfterTheWordIsTyped`: nothing deleted by itself; XOÁ deletes the
  database, `att/` and the old KEK_bio, then onboarding (no / yes)
- [ ] `theWipeWorksWithoutAFingerprintKeyAndThenOnboardingCreatesANewDiary` (NFD, lower case `xóa`)
- [ ] `theOrphanedDiaryScreenSurvivesARelaunch`
- [ ] `keyfileWithoutDatabaseAsksBeforeCreatingAnEmptyOne`, `keyfileWithoutDatabaseCanLockAgainWithoutCreatingAnything`
  (yes / no)

## Phase 5b: keyfile store refactor (`GuardedFileStore`)

`KeyfileStore` now delegates its atomic write and `.prev` rules to `shared/crypto/keyfile/GuardedFileStore`, shared
with the desktop keyfile. No behavior change: `KeyfileStoreTest` and the other keyfile tests pass unchanged on the
JVM. The phone still runs the real file system through it, so run the keyfile flows again:

- [ ] `ui/StartupCasesInstrumentedTest` (all 8, above), above all `onlyThePreviousKeyfileStillShowsTheLockScreen`
- [ ] `ui/FlowsInstrumentedTest` (onboarding writes the keyfile; change password rewrites it and deletes `.prev`)
- [ ] `crypto/SodiumAndroidInstrumentedTest`

Desktop core (phase 5b): nothing pending on hardware. Its tests run on the Windows JVM through `gradlew.bat`, so
the atomic renames, the instance lock (including a killed child process) and the data-directory paths ran on NTFS.
The Windows hooks (Win+L, sleep, screen capture, clipboard) arrive with 5c and will add items here.
