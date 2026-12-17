# Review bảo mật gộp: #101 release-signing, #103 android-password-compare, #105 await-cleanup

**Phạm vi:** `git diff origin/main HEAD` trên bản gộp `main` với các nhánh, có 19 file. Tôi lần theo cả code liên quan nằm ngoài diff: các chỗ gọi `lock()` và `awaitCleanup`, các listener khoá, `DatabaseHolder.acquire`, `WipeDiary.lockAndClose`, `AutoBackup.checkDue/handOff`, `.gitignore`, bước CI chặn file bí mật, `gradle.properties` (AGP 9.5.3, configuration cache tắt, build cache bật). Tôi chỉ đọc code: không chạy Gradle, test, adb hay keytool.

## Kết luận

**Không có mục Cao hay Trung bình.** Có 5 mục Thấp và 4 mục Thông tin.

Ba điểm chính đều đúng:
- Bản release không có đường nào lặng lẽ ký bằng debug key: nếu không có khoá thì `signingConfig` là null, và `checkReleaseKey` chặn build.
- So ô nhập lại mật khẩu đã hằng thời gian ở cả Android và desktop.
- `awaitCleanup` không còn trả lời cho lượt dọn cũ trong trường hợp một luồng gọi `lock()`.

Các mục Thấp chủ yếu là để gia cố thêm. Vài chỗ tôi chưa xác nhận được nên ghi là Nghi ngờ.

## Bảng phát hiện

| # | PR | Mức độ | file:dòng | Mô tả | Kịch bản | Cách sửa đề xuất |
|---|---|---|---|---|---|---|
| 1 | #105 | Thấp | `androidApp/.../security/SessionManager.kt:101-102` | Nếu một listener khoá ném ngoại lệ thì dòng `cleanupThread.execute(task)` không bao giờ chạy. Từ PR này, `lastCleanup` lại trỏ tới đúng task không bao giờ chạy đó. Hai hệ quả "DEK không được xoá, CSDL không đóng" đã có từ trước. Hệ quả mới: `awaitCleanup` trả `false` mãi cho tới lần `lock()` sau. | (1) `lock()` được gọi từ luồng nền: `WipeDiary.lockAndClose` (`WipeDiary.kt:206`) chạy trong `complete()`, nơi bắt `Exception`. (2) Một listener ném ngoại lệ, ví dụ `leaveProtectedScreens` gặp lỗi Navigation. (3) Task giữ DEK nằm trong `lastCleanup` mà không chạy, nên DEK không bị xoá và CSDL vẫn mở. (4) Nếu sau đó người dùng mở khoá, mọi truy vấn kẹt mãi trong vòng `while (!awaitCleanup(...))` ở `DatabaseHolder.kt:116`. Trên luồng main, ngoại lệ làm app crash, tiến trình chết và DEK mất theo. Các listener đang có đều đơn giản, nên khả năng xảy ra thấp. | `try { toNotify.forEach { runCatching(it) } } finally { cleanupThread.execute(task) }`. Thêm test: listener ném ngoại lệ thì `awaitCleanup` vẫn trả `true` và DEK đã bị xoá. |
| 2 | #101 | Thấp | `androidApp/build.gradle.kts:31`, `tool/build_apk.ps1:19,33` | `providers.gradleProperty("unsignedRelease").isPresent` coi mọi giá trị là bật, kể cả `-PunsignedRelease=false`. Nó cũng nhận cờ từ `~/.gradle/gradle.properties` hoặc biến `ORG_GRADLE_PROJECT_unsignedRelease`. Khi đó build release không ký mà vẫn qua `checkReleaseKey`. | (1) Cờ lọt vào cấu hình chung của máy chủ dự án. (2) `build_apk.ps1` build ra `*-release-unsigned.apk` rồi chép `androidApp-$flavor-release.apk`. Nếu file đó không có thì `Copy-Item` lỗi, đây là trường hợp an toàn. Nếu còn file cũ ký khoá release từ lần trước (Nghi ngờ: chưa xác nhận AGP có để lại không), file cũ được dán dấu thời gian mới và vẫn qua `-Signed`. Chủ dự án sẽ cài bản cũ mà tưởng là bản mới. Không gây lộ dữ liệu. | Chỉ nhận cờ khi giá trị là `"true"`, và chỉ khi `CI=true`. Trong `build_apk.ps1`: xoá `androidApp\\build\\outputs\\apk\\*\\release\\*.apk` trước khi build, và báo lỗi nếu cờ có trong môi trường. |
| 3 | #101 | Thấp | `tool/verify_release_apk.ps1:51` | `-Signed` chỉ từ chối `CN=Android Debug`. APK ký bằng bất kỳ khoá nào khác cũng PASS. | `keystore.properties` trỏ nhầm keystore hoặc alias khác. Build xanh, verify PASS. Lúc cài, máy báo `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, và cách "chữa" dễ nghĩ tới nhất là gỡ app, tức là mất nhật ký trên máy. | Ghim SHA-256 của chứng chỉ chủ dự án (giá trị công khai), ví dụ thêm `certSha256=` vào `keystore.properties`. So với dòng `certificate SHA-256 digest` của `apksigner --print-certs`. |
| 4 | #101 | Thấp (Nghi ngờ) | `tool/build_apk.ps1:15-25` | Mật khẩu có thể còn lại sau khi build xong. (a) Tiến trình con sinh ra trong lần build kế thừa `PD_RELEASE_KEY_PASSWORD` trong khối môi trường. `gradlew --stop` dừng Gradle daemon và worker của nó, nhưng **không dừng Kotlin daemon**. Nếu Kotlin daemon được khởi động trong lần build này, nó giữ biến đó cho tới khi tự tắt. (b) Chưa xác nhận: log `--debug` của Gradle có ghi biến môi trường không, và AGP 9 có lưu mật khẩu ký thành giá trị input trong `.gradle/*/executionHistory` không. | Một tiến trình cùng user đọc khối môi trường của Kotlin daemon. Phải đã có mã độc chạy dưới user của chủ dự án; kẻ đó cũng có thể ghi lại phím gõ. Configuration cache đang tắt nên không có rủi ro từ đó. `output-metadata.json` không chứa thông tin ký. | Thêm `-Pkotlin.compiler.execution.strategy=in-process` vào lệnh build release, hoặc dừng cả Kotlin daemon. Kiểm một lần bằng keystore và mật khẩu giả: sau khi build, tìm chuỗi mật khẩu trong `.gradle\\`, `androidApp\\build\\` và `%USERPROFILE%\\.gradle\\daemon\\`. Không bao giờ chạy `build_apk` kèm `--debug` hay `--scan`. |
| 5 | #105 | Thấp (Thông tin) | `SessionManager.kt:91-103` | Hai luồng gọi `lock()` cùng lúc. Thứ tự task được ghi vào `lastCleanup` (trong guard) có thể khác thứ tự `execute` (sau listener). Khi đó `awaitCleanup` có thể trả `true` trong khi lượt dọn giữ DEK chưa chạy. Code cũ cũng bị y như vậy. | (1) Main gọi `lock()` (tắt màn hình), tạo A giữ DEK, rồi chạy listener. (2) Luồng IO của `WipeDiary` gọi `lock()`, tạo B (không có DEK), chạy B: lưu rồi đóng CSDL. (3) `awaitCleanup` của WipeDiary thấy B xong và chạy tiếp. (4) A chạy sau. Tôi đã lần theo: `checkDue` gặp CSDL đã đóng nên `due=false`, hand-off bị bỏ, bước đóng chạy lại (idempotent), DEK bị xoá trễ vài ms. Không có hại thực tế. Đường mở khoá gần như không chạm tới được, vì mọi `lock()` khác trong app đều chạy trên main. | Trong guard: `execute` một task chờ một latch, latch được mở trong `finally` sau khi listener chạy xong. Thứ tự FIFO khi đó trùng thứ tự guard. Cách này sửa luôn mục 1. |
| 6 | #105 | Thông tin | `SessionManager.kt:123-132` | Gọi `awaitCleanup` từ trong listener khoá (hoặc code chạy đồng bộ từ listener) giờ luôn chờ hết timeout rồi trả `false`, vì task chưa được `execute`. Không có chỗ nào trong code chính làm vậy; test mới dựa đúng vào hành vi này. | Ai đó sau này gọi `awaitCleanup(5_000)` trong một listener: `lock()` trên main bị chặn 5 giây, dễ gây ANR. | Ghi rõ trong KDoc: không gọi `awaitCleanup` từ listener khoá. |
| 7 | #103 | Thông tin | `shared/.../crypto/SameSecret.kt:13`, `androidApp/.../domain/PasswordPolicy.kt:16` | Tham số `memcmp`/`equal` là public. Production không thay được nếu không sửa code: DI tạo `PasswordPolicy()` (`AppModule.kt:188`), desktop gọi giá trị mặc định (`PasswordFields.kt:174`). | Không có kịch bản tấn công. Một thay đổi sau này có thể truyền vào phép so thường. | Tuỳ chọn: tách thành hàm `internal` có tham số, để hàm public chỉ dùng `Sodium`. |
| 8 | #101 | Thông tin | `README.md:52-79`, `docs/design/phase-7-audit.md:64` | Tài liệu cần chỉnh nhỏ. (a) File PKCS12 lại mang đuôi `.jks`, dễ nhầm; nên dùng `.p12` (`.gitignore` đã chặn cả hai). (b) DN nhập lúc chạy keytool hiện trong mọi APK (`--print-certs`); nên dùng tên không định danh. (c) Hướng dẫn sao lưu đặt keystore và mật khẩu cùng một password manager; nên để hai thứ ở hai nơi khác nhau. (d) Hàng 12 của phase-7-audit vẫn ghi "Chọn khoá ký release" dù chủ dự án đã chọn. (e) Gõ mật khẩu rỗng thì `$env:X = ''` xoá luôn biến, và lỗi báo ra lại là "not set: build with tool/build_apk.ps1". Build vẫn thất bại, chỉ có câu báo lỗi gây hiểu nhầm. | (không cần) | Sửa câu chữ. |
| 9 | #101 | Thông tin | `.github/workflows/mobsf.yml:48-80` | MobSF giờ quét APK không ký, nên báo cáo có thể có mục "APK not signed". Mục chứng chỉ debug cũng không còn kiểm được trên CI. Artifact không ký chỉ giữ 1 ngày và không cài được, nên không thể bị nhầm là bản phát hành. | (không cần) | Ghi ngoại lệ có lý do khi tóm tắt MobSF vào `docs/`. Kiểm chứng chỉ release bằng `-Signed` trên máy. |

## Đã kiểm và thấy đúng

**Ký release (#101)**
- `signingConfig = signingConfigs.findByName("release")` chỉ có hai khả năng: khoá release, hoặc null (không ký). Không có đường nào về debug key cho build type `release`.
- `checkReleaseKey` gắn vào `package<Variant>` và `sign<Variant>Bundle`, áp dụng cho cả hai flavor full và offline (`onVariants(withBuildType("release"))`). Vì vậy `assemble*Release`, `install*Release` và `bundle*Release` đều phải qua nó.
- `lintVital` không tạo APK. `packageFullReleaseUniversalApk` không gắn vào `checkReleaseKey`, nhưng nếu thiếu khoá thì cùng lắm ra APK không ký và không cài được.
- Sai mật khẩu hoặc sai alias thì AGP báo lỗi khi package, và câu lỗi không in mật khẩu.
- `build_apk.ps1`: dùng `SecureString`, gọi `ZeroFreeBSTR`, xoá biến môi trường trong `finally`, `--stop` Gradle daemon, giữ mã thoát trước khi chạy `--stop`. Giá trị nhập qua `Read-Host` không vào lịch sử PSReadLine. Mật khẩu không đi qua dòng lệnh.
- `keystore.properties`, `*.jks`, `*.p12` đã có trong `.gitignore`, và bước `git ls-files` của CI cũng chặn chúng.
- CI và MobSF build bằng `-PunsignedRelease`. ci.yml không upload APK nào.
- Benchmark dùng `initWith(release)` rồi ghi đè bằng debug key. Benchmark cài đè lên bản ký khoá release sẽ thất bại, tức là an toàn. Việc chạy instrumented test trên máy có nhật ký thật đã bị cấm sẵn trong `PENDING-DEVICE.md:27-28`.
- Lệnh keytool đúng: PKCS12, RSA 4096 hoặc EC P-256, 10 000 ngày (khoảng 27 năm), mật khẩu nhập qua prompt chứ không nằm trên dòng lệnh.

**So mật khẩu (#103)**
- `sameSecret` trả sớm khi độ dài khác nhau; độ dài không phải bí mật, đã ghi rõ.
- Mảng UTF-16 được tạo không phụ thuộc dữ liệu, rồi so bằng `sodium_memcmp`: hằng thời gian khi cùng độ dài.
- Hai bản sao được xoá trong `finally`, kể cả khi `memcmp` ném ngoại lệ. `require(a.size == b.size)` của Lazysodium không bao giờ bị vi phạm. Chuỗi rỗng được xử lý riêng.
- Cả 4 chỗ dùng `newPasswordForm` (Onboarding, đổi mật khẩu, khôi phục bằng recovery key, mật khẩu backup) đều đi qua `PasswordPolicy.matches`. Desktop dùng `sameSecret` của `shared`.
- Grep cả ba module: không còn `==` hay `contentEquals` nào trên mật khẩu. Các `contentEquals` còn lại chỉ so magic, salt, hash hoặc ciphertext công khai (ví dụ `BackupPasswordTries.kt:76`, `NewRecoveryKey.kt:197`, `KeyfileKeks.kt:32`). `ByteArray.wipe` nằm trong commonMain.
- Test kiểm đúng các ý: có đi qua phép so được tiêm vào, khác độ dài thì không so, bản sao bị xoá, so cả byte cao (`"A"` với `"Ł"`).

**Lượt dọn khi khoá (#105)**
- `FutureTask` được tạo và gán vào `lastCleanup` trong guard, trước `mutableState.value = Locked`. `lastCleanup` là `@Volatile` và được đọc trong guard.
- Không tìm thấy deadlock:
  - guard chỉ được giữ cho các thao tác trong bộ nhớ;
  - `awaitCleanup` chờ bên ngoài guard (khoá `synchronized` cho vào lại được);
  - không bước dọn nào gọi `lock()` hay `awaitCleanup`: `DatabaseHolder` bỏ qua `awaitCleanup` khi `cleanupAccess()` đúng, còn AutoBackup dùng một `SessionManager` riêng;
  - nếu có ai gọi `lock()` trên luồng dọn thì task chỉ xếp hàng sau, và `awaitCleanup` có timeout;
  - executor không bao giờ bị shutdown.
- Test mới phân biệt được code cũ và code mới: code cũ trả `true` từ lượt dọn trước, code mới trả `false`, rồi `true` khi việc đóng xong. Test không phủ trường hợp listener ném ngoại lệ (mục 1) hay hai luồng khoá cùng lúc (mục 5).

## Kết quả xử lý

| # | Kết quả |
|---|---|
| 1, 5 | Đã sửa: lượt dọn được xếp hàng trong guard (đúng thứ tự khoá) và chỉ chạy sau listener; listener ném lỗi vẫn để lượt dọn chạy, có test. |
| 2 | Đã sửa: `-PunsignedRelease` chỉ nhận "true" và chỉ khi `CI=true`; `build_apk.ps1` xoá APK cũ trước khi build. |
| 3 | Đã sửa: ghim SHA-256 chứng chỉ (`certSha256` trong `keystore.properties`), `verify_release_apk.ps1 -CertSha256`. |
| 4 | Đã sửa: build release biên dịch Kotlin trong tiến trình Gradle; README cấm `--debug`, `--scan`. Phần "Nghi ngờ" về history của Gradle: chưa kiểm (cần khoá giả, làm khi chủ dự án tạo khoá). |
| 6 | Đã ghi KDoc: không gọi `awaitCleanup` từ listener khoá. |
| 7 | Ghi nhận, chưa sửa. |
| 8 | Đã sửa README (đuôi `.p12`, `-dname` không định danh, mật khẩu để riêng), bảng audit, câu báo khi mật khẩu rỗng. |
| 9 | Ghi nhận: tóm tắt MobSF sẽ nêu APK của CI không ký, có chủ ý. |
