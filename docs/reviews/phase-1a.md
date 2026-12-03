# Security review: Phase 1a (crypto core + keyfile)

- Reviewed commit: `22053d1` (`phase-1a`), "Phase 1a: crypto core + keyfile"
- Date: 2026-12-03
- Reference: `docs/SPEC.md` sections 1.3, 4.1, 6 (all), 9.1, 10.1; `CLAUDE.md`
- Scope: `shared/src/{commonMain,jvmSharedMain,jvmMain,androidMain}/.../shared/crypto/**`,
  `androidApp/src/main/.../security/KeystoreKeys.kt`, and all their tests (`shared/src/jvmTest/.../crypto/**`,
  `androidApp/src/androidTest/.../crypto/SodiumAndroidInstrumentedTest.kt`,
  `androidApp/src/androidTest/.../security/KeystoreKeysInstrumentedTest.kt`).
- No code was changed by this review.

## Verification run

- `cmd.exe /c gradlew.bat check` with `JAVA_HOME=D:\dev\android-sdk\jbr` (as in `tool/check.ps1`) plus
  `:shared:jvmTest --rerun` so the JVM tests really executed instead of being UP-TO-DATE:
  **BUILD SUCCESSFUL**, 14 test classes, **81 tests, 0 failures, 0 errors, 0 skipped** (result XML timestamps from
  this run). The JVM tests run on the Windows JVM, so the lazysodium-java binding (including Argon2id through JNA
  `NativeLong` on Windows x64) was exercised for real.
- Note: without `JAVA_HOME`, `gradlew.bat` prints an error, and when piped (`| tail`) the shell reports exit code 0.
  Always read the output (as the global CLAUDE.md already says).
- Instrumented tests (`SodiumAndroidInstrumentedTest`, `KeystoreKeysInstrumentedTest`) are **not** part of
  `check` and were **not** run here (no phone connected). Everything about `KeystoreKeys` below is from reading
  the code only.
- The KDF / BLAKE2b / Base32 / check-group vectors in `KnownAnswerTest` were recomputed independently with Python
  `hashlib.blake2b` and `base64.b32encode`: all match.

## Findings

No High findings. Nonces, `.prev` handling, AEAD use and constant-time comparison are correct (see the last section).

| # | Severity | file:line | Description | Attack scenario / consequence | Suggested fix | Status |
|---|---|---|---|---|---|---|
| 1 | Medium | `shared/src/commonMain/kotlin/app/privatediary/shared/crypto/keyfile/KeyfileService.kt:88-96` | `resetPassword(keyfile, dek, …)` and `rotateRecoveryKey(keyfile, dek)` re-wrap whatever 32-byte array the caller passes. Nothing proves it is the DEK of this keyfile. `wrapAndVerify` only checks that the new slot round-trips the same bytes, so an all-zero array (a DEK already wiped by the lock flow, SPEC 6.6) passes. | Lock runs `dek.wipe()` while a "create new recovery key" action still holds the same array (race, or a bug in phase 1b). The user is shown a brand-new recovery key that actually unwraps 32 zero bytes. `KeyfileStore.write` then deletes `.prev`. Nothing fails until the day the user forgets the password and needs the recovery key: **permanent data loss**. Same for `resetPassword`: the pass slot would wrap the wrong key (recoverable via the recovery slot, but confusing). | Never take a bare DEK. Either (a) have these functions derive the DEK themselves from a credential (`rotateRecoveryKey(keyfile, password)`, like `changePassword`), or (b) take an unlock-result object that holds the DEK together with the slot it came from and re-open that slot inside the service with the KEK still in RAM. At minimum reject an all-zero DEK and check the DEK against an existing slot before writing. Add tests that pass a wiped DEK / a different random DEK and expect a failure. | **Fixed.** No API takes a bare DEK any more: `resetPassword(keyfile, recoveryKey, newPassword)` and `rotateRecoveryKey(keyfile, password)` derive the DEK themselves and wipe it (option a). Rotating now needs the password. Repro test (old API accepted a wiped and a foreign DEK) failed first. Tests: `KeyfileServiceTest.*EvenIfTheSessionDekWasWiped`, `rotateRecoveryKeyNeedsTheRightPassword`, `resetPasswordNeedsTheRightRecoveryKey`. |
| 2 | Medium | `shared/src/commonMain/kotlin/app/privatediary/shared/crypto/SodiumPrimitives.kt:11-44` | SPEC 6.1 lists `crypto_box_seal`/`crypto_box_seal_open` (X25519 sealed box) and `crypto_hash_sha256`. Neither exists in the crypto core. SPEC 11.1 phase 1 "Done when": "`shared/crypto` có đủ primitive mục 6.1". | Phase 1 cannot be declared done against the SPEC. Later phases (5.4 `.pdpkg`, 7 backup SHA-256) would add them without the SPEC 10.1-style tests the crypto core got here. | Add both primitives (binding + thin wrapper) with round-trip, wrong-key, tampered and truncated tests and a SHA-256 known-answer vector, or record in SPEC that they are deferred to the phase that uses them. | **Fixed.** `SealedBox` + `BoxKeyPair` (`crypto_box_keypair`, `crypto_box_seal`, `crypto_box_seal_open`) and `Sha256` (`crypto_hash_sha256`) in both bindings. `SealedBoxTest` (round trip, wrong key, flipped bit, truncated/extended, invalid keys, PyNaCl vector) and `Sha256Test` (FIPS 180-2 + hashlib vectors). |
| 3 | Medium | `shared/src/jvmTest/kotlin/app/privatediary/shared/crypto/Argon2idTest.kt` (whole file); `AeadTest.kt`; `SecretStreamTest.kt` | No known-answer test for Argon2id, XChaCha20-Poly1305 or secretstream. Every test is self-consistent (encrypt then decrypt with the same binding). Only the BLAKE2b KDF has independent vectors (`KdfTest.kt:52`). | A binding mistake that is symmetric (wrong `alg` constant such as `ARGON2I13`, ops/mem swapped, a lazysodium upgrade changing an enum value, `NativeLong` vs `size_t` differences between Android arm64 and Windows x64) passes every test, yet keyfiles and later `.pdbak` files become unreadable on the other platform or after an upgrade: data loss. The current binding code is correct (checked by reading), but nothing would catch a regression. | Add fixed vectors computed outside this code (e.g. Python `argon2-cffi` with `type=ID`, v1.3, 32 MiB / ops 2; the XChaCha20-Poly1305 IETF draft vector; a secretstream vector from libsodium's test suite), marked as PUBLIC FIXTURE, in `jvmTest` and in `SodiumAndroidInstrumentedTest`. | **Fixed.** `IndependentVectorsTest`: Argon2id at 3 presets (argon2-cffi = PyNaCl), XChaCha20-Poly1305 draft A.3.1, secretstream (Python construction = PyNaCl pull). Same vectors in `SodiumAndroidInstrumentedTest` (compiled, not run: no phone). Mutation check: with mem/2 in Argon2id and reversed keys in AEAD and secretstream, all 81 old tests passed and the 3 new vectors failed. |
| 4 | Medium | `shared/src/commonMain/kotlin/app/privatediary/shared/crypto/SecretStream.kt:63-77` | `SecretStreamDecryptor.pull` returns each chunk's plaintext as soon as that chunk authenticates. Whether the stream is complete is only known when `finish()` is called. SPEC 6.4: "không gặp `TAG_FINAL` … không hiển thị phần đã giải mã". The API leaves that rule to every future caller. The decryptor also cannot see trailing bytes after the `TAG_FINAL` chunk if the caller stops reading. | A phase 2 Coil fetcher or a backup reader that streams `pull()` output straight into an image decoder or the database shows or imports a truncated attachment or backup (T6: attacker cuts the file). Garbage appended after the final chunk is silently ignored unless the file reader checks EOF. | Offer a safe high-level API: `decryptAll(...)` (or a file reader) that buffers plaintext and returns it only after `TAG_FINAL` **and** after checking that no bytes follow it. Keep the chunk API `internal`, or document loudly that its output is not usable before `finish()`. Add tests: data after final at the file level, and a caller that never calls `finish()`. | **Fixed.** New `SecretStreamCipher.encrypt/decrypt` for a whole value (`header` + 64 KiB chunks): returns plaintext only after TAG_FINAL and with no byte after it, wipes the buffer on error. Chunk API is now `internal` with a warning (for the `.pdbak` streaming reader in `shared`). Tests: `SecretStreamCipherTest`. |
| 5 | Low | `androidApp/src/main/kotlin/app/privatediary/security/KeystoreKeys.kt:53-62` | `createKey()` deletes the existing key first, then generates. Only `StrongBoxUnavailableException` triggers the fallback. | (a) If generation fails (no enrolled biometric, keystore error), the old key is gone while `keyfile.json` still has a `bio` slot: the next fingerprint unlock gets `KeyMissing`. (b) Some devices report a StrongBox failure as `ProviderException`/`KeyStoreException`, so enabling the fingerprint fails instead of falling back. | Generate under a new alias (or generate first, delete the old key only after the new `bio` slot is written), and treat `KeyMissing` like `KeyInvalidated` (drop the slot). Also fall back to non-StrongBox on `ProviderException` raised while StrongBox is requested. | **Partly fixed (phase 1b).** (b) fixed: any `ProviderException` while StrongBox is requested falls back to a regular key (`generateWithStrongBoxFallback`; `KeystoreErrorsTest`, `KeystoreKeysInstrumentedTest.strongBoxFailureReportedAsProviderExceptionFallsBackToARegularKey`). `KeyMissing` is handled like `KeyInvalidated` (slot dropped, password asked; `BiometricInteractor`). (a) not changed: `createKey` still deletes before generating; it is only called when no `bio` slot exists. |
| 6 | Low | `androidApp/src/main/kotlin/app/privatediary/security/KeystoreKeys.kt:96-104` | Every `IllegalBlockSizeException` from `doFinal` is mapped to `NotAuthenticated`. | Other Keystore failures (hardware error, key invalidated during the operation) look like "not authenticated", so the UI may loop on `BiometricPrompt` instead of dropping the slot and asking for the password. Not a confidentiality issue. | Inspect the cause (`KeyStoreException` / `UserNotAuthenticatedException` / `KeyPermanentlyInvalidatedException`) and map only the authentication case to `NotAuthenticated`. Map anything else to a generic failure. | **Fixed (phase 1b).** `classifyDoFinalError`: only a missing authentication (`UserNotAuthenticatedException`, or on API 33+ a `KeyStoreException` with `requiresUserAuthentication()`) maps to `NotAuthenticated`; `KeyPermanentlyInvalidatedException` → `KeyInvalidated`; anything else → new `Failed` (drop to the password). On API 29–32 the hidden Keystore cause maps to `Failed`. Tests: `KeystoreErrorsTest`, `KeystoreKeysInstrumentedTest.doFinalErrorsAreClassifiedByTheirCause`. |
| 7 | Low | `androidApp/src/main/kotlin/app/privatediary/security/KeystoreKeys.kt:80-84` | SPEC 6.2: every self-written keyfile (including "bật/tắt vân tay") is test-opened with the new KEK before writing. `wrapDek` does not test-open the new `bio` slot. A second `BiometricPrompt` would be needed, since the key requires authentication for each use. | If the Keystore produced a bad slot, the user only finds out at the next fingerprint unlock (falls back to the password; no data loss). | Accept it and record the exception in SPEC 6.2, or run a decrypt prompt right after enabling the fingerprint ("touch again to confirm") before writing the keyfile. | Open (Low: not part of this fix pass, which covered High and Medium only). |
| 8 | Low | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/crypto/keyfile/KeyfileStore.kt:132-138` | `syncDirectory()` swallows `IOException` on every platform, Android included. No test proves that the directory fsync actually happens on Android. | If `FileChannel.open(dir)` fails on some Android version, the renames are not guaranteed durable and nobody notices. After a power loss right after a password change, the old `keyfile.json` can reappear: the change is silently undone, the new password fails, and only the old one (or the recovery key) opens the app. | Swallow the error only on Windows (`File.separatorChar == '\\'`) and rethrow elsewhere. Add an instrumented test that calls `write()` in `noBackupFilesDir` with directory-sync errors turned into failures. Consider `android.system.Os.fsync` on Android. | Open (Low: not part of this fix pass, which covered High and Medium only). |
| 9 | Low | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/crypto/keyfile/KeyfileStore.kt:43-60` | When the read-back comparison fails, `write()` throws `KeyfileWriteFailed`, but the new `keyfile.json` is already in place (and `.prev` holds the old one). There is no lock against concurrent `write()` calls. | The UI tells the user "password change failed", yet the new password is now the one in force. A user who keeps using the old password is locked out until they remember the new one (the recovery key still works). | Distinguish "not written" from "written but not verified" in the exception, or restore `.prev` → `keyfile.json` before throwing. Serialize writes with a `Mutex`/`synchronized`. | Open (Low: not part of this fix pass, which covered High and Medium only). |
| 10 | Low | `shared/src/jvmTest/kotlin/app/privatediary/shared/crypto/keyfile/KeyfileCodecTest.kt:77-89`; `KeyfileServiceTest.kt:131-142` | Assertions that always pass. In `KeyfileCodecTest`, `CountingSodium` is created but never passed to anything (`KeyfileCodec` takes no sodium), so `assertEquals(0, counting.argon2Calls)` is vacuous, and `assertEquals(MIN_OPS, TEST_KDF.opsLimit)` checks nothing about the code under test. In `KeyfileServiceTest`, `decode` throws while the argument is evaluated, so `KeyfileService(counting).unlockWithPassword` never runs and the counter can only be 0. | False sense of coverage. The real protection (rejection inside `KdfParams.of` during decode) is still tested through the exception type, so no bug is hidden today. | Remove the dead counters and the unrelated `TEST_KDF` assert. If "before any KDF" should be proven end to end, run the real flow (`KeyfileStore.read()` → `KeyfileService(counting).unlockWithPassword`) on a tampered file and assert the counter there. | Open (Low: not part of this fix pass, which covered High and Medium only). |
| 11 | Low | `androidApp/src/androidTest/kotlin/app/privatediary/security/KeystoreKeysInstrumentedTest.kt:128` | The test asserts `userAuthenticationValidityDurationSeconds == 0` on every API level. On API 29 the production spec uses `setUserAuthenticationValidityDurationSeconds(-1)`, and `KeyInfo` reports -1. The StrongBox fallback path and `KeyInvalidated` mapping have no test. | The test fails on an Android 10 phone (minSdk 29) even though the code is right. The fallback path stays unverified. | Expect `-1` below API 30. Add a test that forces `strongBox=true` on a device without StrongBox (via the injectable spec) and checks the fallback. Add `KeyInvalidated` to the manual checklist (SPEC 10.3). | Open (Low: not part of this fix pass, which covered High and Medium only). |
| 12 | Low | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/crypto/PasswordNfc.kt:12-13` | `encodeToByteArray()` silently turns unpaired surrogates into U+FFFD. | Two different malformed passwords map to the same bytes. Practically harmless (an IME rarely produces lone surrogates), but the KDF input is no longer injective. | Use `encodeToByteArray(throwOnInvalidSequence = true)` and report "invalid character" to the user. | Open (Low: not part of this fix pass, which covered High and Medium only). |
| 13 | Low | `shared/src/commonMain/kotlin/app/privatediary/shared/crypto/Argon2id.kt:52-56, 62-67` | A closed (wiped) `Password` or `RecoveryKey` can still be used. It silently derives a key from zero bytes. | A caller bug (use after `close`) produces a KEK from an all-zero password instead of failing loudly. In `changePassword`, that would wrap the DEK under "password = zeros" and lock the user out. | Keep a `closed` flag and throw `InvalidInput` when used after `close()`. | Open (Low: not part of this fix pass, which covered High and Medium only). |
| 14 | Low (design, matches SPEC) | `shared/src/commonMain/kotlin/app/privatediary/shared/crypto/keyfile/KeyfileService.kt:78-96`; `KeyfileStore.kt:43-60` | Changing the password or rotating the recovery key never changes the DEK (as SPEC 6.3 says). Any older copy of `keyfile.json` (a `.prev` left after a crash, the deleted file's blocks still on flash, a copy an attacker took earlier) plus the old password or old recovery key still yields the DEK. | T1: someone who saw the old password and later reads the storage (or took a copy earlier) still decrypts everything after the user "changed the password". The `.prev` deletion narrows the window but cannot close it. | Accept and document it in SPEC 6.3 (users should not think a password change revokes a known password), or, later, offer a "re-encrypt with a new DEK" option (`PRAGMA rekey` plus re-wrapping the attachment keys). | Open (Low: not part of this fix pass, which covered High and Medium only). |
| 15 | Low (accepted limit) | `shared/src/{jvmMain,androidMain}/.../LazySodium*Primitives.kt:27-63`; `RecoveryKey.kt:14-16, 41-69` | JNA copies `byte[]` arguments (keys, password, DEK) into temporary native memory, which is freed without being zeroed. The recovery key exists as `String` (display, `normalize`) and cannot be wiped. | Only relevant to T8 (RAM read on a rooted or infected device), which is out of scope. Listed so the limit is known. | Nothing to do now. If needed later, use lazysodium's `Pointer`/`Memory` APIs with `sodium_memzero`, or note it under SPEC 6.6. | Open (Low: not part of this fix pass, which covered High and Medium only). |

### SPEC 10.1 coverage for this phase

All rows of the groups that belong to phase 1a have tests:

| SPEC 10.1 row | Test |
|---|---|
| AEAD: encrypt then decrypt | `AeadTest.roundTripForSeveralSizes`, `KeyfileServiceTest.createdKeyfile…` |
| AEAD: wrong key; 1 bit flipped; AD changed | `AeadTest.wrongKeyIsRejected`, `flippedBitAnywhereInCiphertextOrTagIsRejected`, `flippedBitInNonceIsRejected`, `differentAdIsRejected`, `KeyfileServiceTest.tampered*`, `adBindsEachWrapToItsSlot` |
| AEAD: same data 1,000 times gives 1,000 nonces | `AeadTest.thousandEncryptionsOfSameDataUseThousandDistinctNonces` |
| Argon2id: parameters below or above the limits rejected before the KDF | `Argon2idTest.paramsOutsideLimitsAreRejected`, `KeyfileCodecTest.kdfParamsOutsideLimits…`, `KeyfileStoreTest.unreadableMainFallsBackToPrev` |
| Secretstream: last chunk dropped; chunks reordered; chunk duplicated | `SecretStreamTest.droppingLastChunkIsReportedAsTruncated`, `reorderedChunksAreRejected`, `duplicatedChunkIsRejected` |

Missing tests (besides findings 1, 3, 4, 10, 11): no test that the encoded keyfile never contains the DEK or the recovery
key (in any encoding); no test that an `IOException` during the second rename leaves a readable keyfile; no test of
`Argon2id.calibrate` on a real slow device (only the decision function is unit-tested). The Backup and Sync rows of
SPEC 10.1 belong to later phases.

### Outside the 1a scope (noted from SPEC 9.1, not findings)

- `androidApp/proguard-rules.pro` has no `-assumenosideeffects` rule for `android.util.Log` yet (SPEC 9.1, due before
  phase 7). There are no `Log`/`println` calls in the crypto code today.
- `SodiumSelfCheck` (phase 0) is still in `androidMain`. It handles only random throw-away data and is scheduled for
  removal in 1b.

## Checked and found CORRECT

1. **Primitives and parameters (SPEC 6.1):** Argon2id through `crypto_pwhash` with `PWHASH_ALG_ARGON2ID13`, 16-byte salt,
   32-byte output. Presets: Android 64 MiB / ops 3, slow-device fallback 32 MiB / ops 4 when the measurement exceeds
   1.5 s, desktop 256 MiB / ops 3. XChaCha20-Poly1305 IETF with a 32-byte key, a 24-byte nonce and AD on every call.
   Secretstream with 64 KiB chunks and `TAG_FINAL` on the last chunk. BLAKE2b `crypto_kdf_derive_from_key`. Unkeyed
   `crypto_generichash`. `randombytes_buf`. `sodium_memcmp`.
2. **KDF ids and contexts (SPEC 6.2):** `pdrecov_`/1, `pdsqlcph`/1, `pdbackup`/2, all exactly 8 bytes. The outputs
   match independently computed BLAKE2b vectors.
3. **Keyfile format (SPEC 6.2):** keys `v, kdf{alg,ops,mem}, pass{salt,nonce,ct}, recovery{nonce,ct}, bio{alias,iv,ct}|null`.
   Unknown fields are rejected. `v` is checked before anything else. `alg` must be `argon2id13`. The file must be at most
   64 KiB, checked both on the byte count and on the file length (it never allocates by a declared length). Exact
   sizes: salt 16, nonce 24, pass/recovery ct 48, bio iv 12, bio ct 48. Bad Base64 and malformed JSON become
   `MalformedKeyfile`. No secret is ever stored in clear.
4. **AD (SPEC 6.2):** `pd-keywrap-v1|pass`, `pd-keywrap-v1|recovery`, `pd-keywrap-v1|bio`. The bio AD goes through
   `Cipher.updateAAD` before `doFinal`. A slot wrapped with another slot's AD is rejected (tested).
5. **Nonces:** a new random 24-byte nonce from `randombytes_buf` inside `Aead.seal` for every encryption. There is no API
   that accepts a caller-supplied nonce for encryption. No counter nonces. No hard-coded key, salt or nonce in main
   code. Test fixtures that are constant (bytes 0..31, RFC 4648 vectors, the Vietnamese NFC sample) are labelled
   PUBLIC FIXTURE. Test passwords are random.
6. **AEAD authentication:** `aeadDecrypt` returns null and wipes its buffer on failure. `Aead.open` throws
   `AuthenticationFailed` and never returns unauthenticated bytes. Ciphertext shorter than the tag is rejected before
   any native call. `WrongPassword`/`WrongRecoveryKey` wrap (not swallow) the authentication error. No `catch` block
   anywhere in scope swallows a decryption error.
7. **Constant-time comparison:** `secretEquals` → `sodium_memcmp` is used for the wrap self-check and the recovery-key
   check group. The only `contentEquals` in main code (`KeyfileStore.kt:57`) compares public keyfile JSON, not a secret.
8. **Argon2id limits from a file:** `KdfParams` can only be built through `of()`, which rejects ops ∉ [2, 10] and
   mem ∉ [32 MiB, 1 GiB] (inclusive bounds; negative values and `Long.MAX_VALUE` are rejected too). This happens during
   decode, before any KDF. `Argon2id.deriveKey` checks again. Values above 1 GiB can never reach the 32-bit `NativeLong`
   on Windows.
9. **NFC:** `Password` has an `internal` constructor. The only public way to build one is `Password.fromChars`, which
   applies NFC and does not trim. The only other construction (`Argon2id.measure`) uses random bytes. Both KDF entry
   points (`create`/`changePassword`/`resetPassword` and `unlockWithPassword`) take a `Password`. Composed and decomposed
   Vietnamese input give the same bytes and the same key (tested).
10. **Recovery key (SPEC 4.1, 6.2):** 32 random bytes; 13 Base32 groups plus 1 check group = the first 4 characters of
    Base32(BLAKE2b-256(key)); 14 × 4 characters. Parsing drops whitespace and `-`, ignores case, maps `0→O`, `1→I`,
    `8→B`, and rejects wrong length, unknown characters, non-zero trailing bits and a wrong check group with
    `RecoveryKeyTypo` before any KDF (tested with a call counter). The key is never stored: no field in `Keyfile`, no
    serialization, no `toString` override. `close()` wipes it.
11. **`.prev` (SPEC 6.2):** `KeyfileStore.read()` uses `.prev` only when `keyfile.json` is missing or fails with
    `MalformedKeyfile`/`UnsupportedKeyfileVersion`/`KdfParamsOutOfRange`. The store never sees a password, so there is
    **no path from a wrong password or a wrong recovery key to `.prev`** (tested in
    `wrongPasswordOnReadableMainNeverUsesPrev`). `.prev` is deleted after a successful unlock from the main file and
    promoted back to `keyfile.json` after a successful unlock from `.prev`.
12. **Atomic write:** write `.tmp` → `fd.sync()` → rename `keyfile.json` to `.prev` → rename `.tmp` to `keyfile.json`
    (`ATOMIC_MOVE`) → fsync the directory → read back and compare byte by byte → delete `.prev`. A crash between the two
    renames leaves `.prev` only, which `read()` picks up. A stale `.tmp` is ignored and then overwritten.
13. **Keystore (SPEC 6.3):** AES-256 `AES/GCM/NoPadding`. `setUserAuthenticationRequired(true)`.
    `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)` on API 30+ and `setUserAuthenticationValidityDurationSeconds(-1)`
    on API 29. `setInvalidatedByBiometricEnrollment(true)`. `setIsStrongBoxBacked(true)` with a fallback on
    `StrongBoxUnavailableException`. The encrypt cipher is initialized without an IV (the Keystore generates it;
    randomized encryption is required by default). The IV is read back from `cipher.iv`. Decryption uses
    `GCMParameterSpec(128, iv)`. `KeyPermanentlyInvalidatedException` → `KeyInvalidated`. The alias from the file is
    checked against the instance alias before use, so a modified keyfile cannot point to another Keystore key. The
    authentication-free spec exists only in `androidTest` (`KeystoreKeysInstrumentedTest.authFreeTestSpec`). Main code
    builds `KeystoreKeys` only through `production()`.
14. **Secretstream:** only `TAG_MESSAGE`/`TAG_FINAL` are accepted (`PUSH`/`REKEY` are rejected and the buffer wiped).
    Data after `TAG_FINAL`, oversized chunks and chunks shorter than `ABYTES` are rejected before decryption. No
    `TAG_FINAL` → `TruncatedStream` from `finish()`. The state (which holds the key) is zeroed in both the Java copy and
    native memory on `close()`.
15. **Memory hygiene:** keys always live in `ByteArray`, never in `String`. KEKs are wiped in `finally` right after use.
    The wrap self-check buffer is wiped. A failed AEAD or secretstream decryption wipes its output. `Sealed`, `Keyfile`,
    the slot classes, `Created` and `RecoveryKey` are plain classes (not `data class`), so no `toString` prints key
    material. Exception messages hold only field names, never data.
16. **Banned list (SPEC 6.7):** no AES/ECB, no AES/CBC, no `java.util.Random`/`kotlin.random`, no `MessageDigest`, no
    PBKDF2, no fixed or counter nonce, no hand-made encrypt-then-MAC or handshake, no `Log`/`println`/`printStackTrace`
    in scope.
17. **Platform rules:** no Android 17-only API is used. The API branch in `KeystoreKeys` is `>= R` (30) with an API 29
    fallback. No new library was added outside SPEC 2.2.
18. **Backup exclusion (SPEC 9.1, relevant to `noBackupFilesDir`):** `allowBackup=false`, `fullBackupContent=false`, and
    `data_extraction_rules.xml` excludes every domain for both `cloud-backup` and `device-transfer`.
