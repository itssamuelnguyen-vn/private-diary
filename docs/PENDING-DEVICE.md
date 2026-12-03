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

## Phase 2b

(to be added: UI checks that need the phone)
