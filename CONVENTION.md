# CONVENTION.md — Mandatory conventions for code, commits and PRs

This file is binding. Claude Code MUST read it together with `CLAUDE.md` at the start of every session and follow it when writing code, writing tests, committing, creating branches and opening PRs.

Order of precedence when rules conflict: `docs/SPEC.md` > `CLAUDE.md` > `CONVENTION.md` > general habits. On a conflict, stop and ask; do not pick one yourself.

---

## 1. Branches, PRs and tags

### 1.1 Branches

| Kind of work | Branch name | Example |
|---|---|---|
| Part of a SPEC phase | `phase-<number><part>` | `phase-5a`, `phase-2b` |
| Bug fix | `fix/<short-description>` | `fix/startup-missing-keyfile` |
| Fixes from a review report | `fix/review-<phase>` | `fix/review-1b` |
| Documentation only | `docs/<short-description>` | `docs/commit-convention` |
| Build, CI, dependencies | `chore/<short-description>` | `chore/robolectric-offline` |

- Short description: English, lowercase, words joined with `-`, at most 40 characters.
- Always branch from the latest `main`. Never stack a branch on another unmerged branch.
- One branch = one piece of work. Never mix work from two phases in one branch.

### 1.2 The `main` branch

- `main` is protected. Every change reaches `main` through a PR.
- NEVER force push to `main`. The only exception: the repository owner explicitly asks for it in chat, for one specific occasion.
- Every commit on `main` MUST build and `./gradlew check` MUST pass. (Current environment: `cmd.exe /c gradlew.bat check`.)
- Three levels of checking:
  - While working, every commit: `cmd.exe /c gradlew.bat quickCheck` (compile, detekt and unit tests of every module;
    androidApp in fullDebug, its instrumented tests compiled but not run; no Android Lint, no release build).
    The tests of `shared` and `desktopApp` load unsigned DLLs (libsodium, JNA, Skiko); they run on the laptop since the
    owner turned Windows Smart App Control off (2026-12-18). If Windows blocks a DLL again, stop and report it; never
    work around it.
  - Before every push and before opening or updating a PR: `quickCheck`, green. When the branch changes an
    `AndroidManifest.xml` or anything under `res/`, also `cmd.exe /c gradlew.bat :androidApp:lintFullDebug`.
  - CI runs the full `check` on every push and PR: it is the final, required gate. Never merge a PR whose CI is not
    green. The full `check` need not run on the laptop.
- PR merge method: "Create a merge commit". Keep the branch's commit history so the test-first process stays traceable.

### 1.3 PRs

The PR title follows the same format as a commit subject (section 2.2). The PR description follows this template:

```markdown
## Summary
<2–4 sentences: what changed and why>

## SPEC
<relevant SPEC sections, e.g. §5.4, §7.2; SPEC sections edited in this PR>

## Tests
<commands run + short result, e.g. gradlew quickCheck — 214 tests, 0 failures>

## Device / desktop pending
<what has not yet been verified on real hardware; "None" if nothing>

## Checklist
- [ ] quickCheck passes (and lintFullDebug for manifest or res/ changes); CI runs the full check
- [ ] No libraries outside SPEC §2.2 (or approved by the repository owner)
- [ ] No change to a released file format (or BREAKING CHANGE, see §2.5)
- [ ] SPEC / PENDING-DEVICE.md updated where needed
```

### 1.4 Tags

- A tag marks a phase that has been VERIFIED, not merely written.
- Name: `phase-<number>` or `phase-<number><part>`, e.g. `phase-1`, `phase-2a`.
- Create a tag only when every item for that phase in `docs/PENDING-DEVICE.md` has passed on real hardware.
- Always use annotated tags (`git tag -a`), with a message stating the device and the verification date:

```text
Phase 2a verified on device

Device: Xiaomi <model>, Android 16 (API 36)
Date: 2026-12-04
PENDING-DEVICE: all phase 2a items passed
```

Release tags (owner, 2026-12-18):

- Name: `desktop-X.Y.Z` for the Windows app, `android-X.Y.Z` for the Android app, e.g. `desktop-1.0.0`.
- Put the tag on the exact commit the shipped file was built from, only after that file passed its device check.
- Annotated, like phase tags: the message names the device, the date, the checks that passed and the SHA-256 of the
  shipped file.
- Each release tag has a GitHub Release with the shipped file and its `.sha256`, and an entry in `CHANGELOG.md`.

---

## 2. Commit messages

Follow Conventional Commits 1.0, written in English.

### 2.1 Structure

```text
<type>(<scope>): <subject>

<body>

<footers>
```

### 2.2 Subject line

- At most 72 characters, including `type(scope): `.
- `subject` in the imperative mood, lowercase first letter, no trailing period: `add`, `fix`, `reject` — not `added`, `fixes`.
- State the OUTCOME, not the activity: `reject trailing data after final chunk`, not `update reader`.
- NEVER put status in the subject (`WIP`, `(device tests pending)`, `final`, `v2`). Status belongs in the body.

### 2.3 `type`

| type | Use when |
|---|---|
| `feat` | Adding a user-visible feature or a new API |
| `fix` | Fixing incorrect behavior |
| `test` | Adding or changing tests only |
| `refactor` | Restructuring code with no behavior change |
| `perf` | Improving performance |
| `docs` | Documentation only (SPEC, reviews, README, CONVENTION) |
| `build` | Gradle, dependencies, build configuration, verification-metadata |
| `ci` | GitHub Actions |
| `chore` | Anything that fits none of the above |
| `revert` | Reverting an earlier commit |

Security fixes still use `fix`, with a `Security:` footer (section 2.6).

### 2.4 `scope`

Required, except for `docs` and `ci`. Use only the scopes below. If a new scope is needed, ask the repository owner, then add it to this table in the same PR.

| scope | Covers |
|---|---|
| `crypto` | `shared/crypto` |
| `keyfile` | keyfile.json, wrapping/unwrapping the DEK |
| `keystore` | Android Keystore, KEK_bio |
| `lock` | SessionManager, lock screen, auto-lock, failed-attempt counter |
| `onboarding` | First-run setup, recovery key, startup flow |
| `db` | Room, SQLCipher, schema, migrations, DAOs |
| `editor` | Editor, autosave |
| `timeline` | Timeline, entry view, calendar |
| `tags` | Tags, mood, favorites |
| `trash` | Trash |
| `search` | Search, FTS |
| `attachments` | Image attachments |
| `backup` | `.pdbak` format, backup, restore |
| `package` | `.pdpkg` format |
| `container` | Shared container used by `.pdbak` / `.pdpkg` |
| `sync` | Pairing, LAN protocol |
| `desktop` | Desktop app |
| `outbox` | Desktop outbox: `OutboxStore`, drafts, `index.bin`, the outbox list, `.pdpkg` export on the desktop |
| `ui` | Shared UI, theme, navigation |
| `security` | Platform measures from SPEC §9 (FLAG_SECURE, autofill, IME, …) |
| `deps` | Adding, removing or upgrading libraries |
| `build` | Gradle, detekt, Lint, flavors |
| `test-infra` | Test infrastructure (TestApp, fixtures, Gradle test tasks) |

### 2.5 Body

- Required for every commit, except truly self-evident ones (e.g. a typo fix in documentation).
- Wrap at column 72. Separate it from the subject with one blank line.
- Explain WHY, and WHAT changes in behavior; do not narrate the code line by line.
- Record important design decisions and known limitations.
- If anything still awaits real hardware, add one line: `Device tests pending: <description or test names>`.
- Any change to a format written to disk or the wire (`.pdbak`, `.pdpkg`, `keyfile.json`, database schema, sync protocol) MUST:
  - bump that format's version number;
  - add a golden file for the new version next to the old one, keeping the old golden file and the test that reads it;
  - carry a `BREAKING CHANGE:` footer describing the change and how old data is read.

### 2.6 Footers

One footer per line, `Key: value`, in this order:

| Footer | Required | Content |
|---|---|---|
| `Phase:` | Yes | The SPEC phase, e.g. `Phase: 5a`. Work outside any phase: `Phase: none` |
| `Refs:` | When applicable | SPEC sections, e.g. `Refs: SPEC §7.2, §10.1` |
| `Review:` | When fixing a review finding | `Review: docs/reviews/<report>.md #2` |
| `Security:` | When security is touched | One sentence: which threat from SPEC §1.3 is affected, e.g. `Security: T2 — biometric no longer accepts device PIN` |
| `BREAKING CHANGE:` | When a format changes | See section 2.5 |
| `Co-Authored-By:` | Yes, when Claude wrote the change | Keep the exact line supplied by the tool |

Do NOT add session links (session URLs) to commits.

### 2.7 What a commit is

- One complete, logical change. Tests and code for the same change go in the same commit.
- Every commit builds and passes `quickCheck`, so `git bisect` always works; CI runs the full `check` on the branch (§1.2),
  the tests of `shared` and `desktopApp` included.
- Never mix `refactor` with `feat`/`fix` in one commit. Refactor first (one commit), change behavior afterwards (another commit).
- Never commit temporary files, build outputs, `local.properties`, the app signing keystore, `.env`, or any real diary content, password or recovery key.

### 2.8 Examples

Correct:

```text
feat(package): add .pdpkg writer and reader

Add the transfer package format used to move drafts from the desktop
app to the phone. It reuses the shared container from .pdbak: stream
ZIP, secretstream chunks, two-pass verify/read.

Two key-wrapping modes: a transfer passphrase (Argon2id, fresh salt
per package) and crypto_box_seal to a paired phone's X25519 key.
Sealed boxes do not authenticate the sender; the phone must show a
preview before import. Revisit crypto_box in phase 6.

Phase: 5a
Refs: SPEC §5.4, §7.1, §7.2
Security: T6 — package contents unreadable without passphrase or phone key
Co-Authored-By: Claude <noreply@anthropic.com>
```

```text
fix(lock): count failed attempts before running Argon2id

The counter was incremented after the KDF finished, so killing the app
mid-derivation skipped the count and allowed unlimited guesses.

Device tests pending: FiveWrongPasswordsInstrumentedTest

Phase: 1b
Review: docs/reviews/<report>.md #3
Security: T2 — brute force via force-stop no longer possible
Co-Authored-By: Claude <noreply@anthropic.com>
```

Wrong, and why:

```text
Phase 2a: data layer (device tests pending)    ← no type/scope, status in the subject
update stuff                                   ← says nothing about the outcome
fix: Fixed the bug in reader.                  ← past tense, capitalized, trailing period, no scope, no detail
feat(crypto): add pdpkg + refactor container + fix test   ← three changes in one commit
```

---

## 3. Code

### 3.1 Language

| Item | Language |
|---|---|
| Names of variables, functions, classes, files, packages | English |
| Code comments and KDoc | English |
| UI strings | Vietnamese, in `strings.xml` (Android) or the string resources (desktop); never hard-coded in code |
| Documents in `docs/` | Vietnamese |
| Commits, PRs, branch names | English |

Existing Vietnamese comments stay as they are. Do not edit a file only to change the language of its comments.

### 3.2 Kotlin

- Follow the official Kotlin coding conventions. detekt and Lint are the referees: do NOT disable rules, do NOT add a baseline, do NOT `@Suppress` to get a build through. If `@Suppress` is truly needed, put an explanatory comment right next to it and mention it in the PR.
- Packages follow the real directory tree in `docs/SPEC.md` §2.1; the package name matches the directory.
- No wildcard imports.
- No `!!` in production code. Allowed in tests.
- Prefer `val`, immutable data classes and read-only collections.
- The `shared` module enables `explicitApi()`. Every public API has KDoc stating its inputs, outputs, errors thrown and security requirements (e.g. "caller must wipe the returned key").
- Domain errors use `sealed` classes/interfaces (e.g. `BackupErrors`), never strings. Never catch a broad `Throwable` / `Exception` and ignore it. Broad catches belong only at boundaries (screens, root coroutines) and must turn into a meaningful error state.
- Coroutines: no `GlobalScope`; dispatchers are injected so tests can replace them; respect cancellation (never swallow `CancellationException`).
- One main public class per file; the file name matches the class name.

### 3.3 Rules for secret data

These add to the banned list in `docs/SPEC.md` §6.7; they do not replace it.

- Keys, passwords and recovery keys live in a `ByteArray` (or `CharArray`), never a `String` — except where Compose `TextField` requires one: convert immediately after reading.
- Wipe secrets in `finally` or via `use { }`; never wait for GC.
- Any class holding a secret MUST override `toString()` to return a redacted string (e.g. `"Dek(***)"`). For secret-holding types, either avoid `data class` or override `toString`, `equals` and `hashCode`.
- Never log, `println`, or put secrets or diary content into exception messages.

### 3.4 Compose (Android and desktop)

- Composables take state and callbacks; they never read repositories themselves. ViewModels hold state.
- Never place entry content, passwords or recovery keys in `rememberSaveable` / SavedState.
- Test tags live centrally in `UiTags`.
- Previews use fake data only, never real data.
- Windows and dialogs use the existing secure wrappers (`SecureAlertDialog`, `SecureDatePickerDialog`, …). A new kind of dialog needs a new wrapper, and the original import gets banned in detekt.

### 3.5 Tests

- Test names are a sentence describing behavior, in backticks: ``fun `rejects trailing data after final chunk`()``.
- One behavior per test. Assert precisely: check the exact error type and the exact value, not merely "does not throw".
- Write the test first, run it to see it fail, then write the code (except regression guards for behavior that is already correct; say so in the report).
- **Never inject keyboard or mouse input into the operating system of the owner's laptop**: no `SendKeys` (including
  `WScript.Shell`), AutoHotkey, `SendInput`, `keybd_event`, `mouse_event`, nircmd, `java.awt.Robot` or similar (owner,
  2026-12-18, after injected keys may have reached another window). Desktop UI is tested only with Compose UI tests inside
  the app's process (`jvmTest`, `smokeTestInstalledApp`), or by a Claude advisor driving the machine with the owner's
  permission. The only two exceptions (confirmed by the owner, 2026-12-18): Compose UI test events inside the test process;
  Win32 messages a test sends to windows it created itself (`SendMessage`, `PostMessage`).
- On the phone, `adb shell input` and `uiautomator` are allowed, with guards (owner, 2026-12-18): Do Not Disturb on for the
  session (`adb shell cmd notification set_dnd on`, restored at the end); before every run of `input text` or coordinate
  taps, check the focused window (`dumpsys window` → `mCurrentFocus`) is Nhật Ký's debug/benchmark build or the expected
  system screen, and stop without typing otherwise; new tests prefer UI Automator inside the test APK.
- Tests that need a real phone or the desktop screen: once written, add them to `docs/PENDING-DEVICE.md` with the command to run them.
- Fixtures with hard-coded keys or passwords MUST carry the comment `// TEST FIXTURE ONLY — not a real secret`.

### 3.6 Golden files

- A committed golden file is immutable. NEVER overwrite, regenerate or "fix it so the test passes".
- Golden-file generators MUST refuse to write when the file already exists.
- When a format changes: add a golden file for the new version next to the old one (section 2.5).
- In any PR touching file-format code: include the output of `git diff main -- <golden directory>` in the Tests section to prove old files are unchanged.

### 3.7 Dependencies

- Only libraries listed in `docs/SPEC.md` §2.2. Any new library, even test-only: ask the repository owner FIRST.
- Versions are declared in `gradle/libs.versions.toml`, never in `build.gradle.kts`.
- After changing dependencies: update `gradle/verification-metadata.xml`, in a separate commit of type `build(deps)`.

---

## 4. Documentation

- A design change or new decision: update `docs/SPEC.md` in the SAME PR as the code. SPEC and code must never drift apart.
- Review reports: `docs/reviews/<…>.md`, with a Status column once findings are addressed. The reports up to the 1.0
  releases were removed on 2026-12-19 after their open findings moved to `docs/BACKLOG.md`; read them in git history at
  `623a99b`.
- Work awaiting real hardware: `docs/PENDING-DEVICE.md`, marked with the date and device once run.

---

## 5. Review policy

An independent review is done by a separate Claude Code session that has not seen the code being written (`docs/SPEC.md` §11, Prompt C). The level depends on what the change touches; when a PR touches several areas, the strictest level applies.

| What the change touches | Review |
|---|---|
| Cryptography; file formats (`.pdbak`, `.pdpkg`); keys and passwords | **Mandatory full independent review**, with a report in `docs/reviews/` (section 4) |
| Data deletion and discard; database migrations; native / COM code | **Independent review, batched across PRs**: one review may cover several PRs and may run in parallel with other work; it need not re-run the tests (CI covers them) |
| Fixes for Low / Info review findings; UI-only changes; documentation; test-only changes | **No independent review**: tests and CI suffice |

- Re-checks after review fixes: a short answer in chat, no report file.
- The overall security review in Phase 7 still takes place.

---

## 6. Checklist before every commit

- [ ] One logical change; tests and code travel together
- [ ] `quickCheck` passes (every commit); `lintFullDebug` too before a push with manifest or `res/` changes
- [ ] Subject is `type(scope): subject`, ≤ 72 characters, imperative, no status
- [ ] Body explains why; `Phase:` footer present; `Security:` if security is touched
- [ ] No secrets, diary content, build outputs or `local.properties`
- [ ] Old golden files unchanged
- [ ] SPEC / PENDING-DEVICE.md updated where needed
