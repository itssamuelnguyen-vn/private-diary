# Đặc tả dự án: App nhật ký riêng tư (Android + Desktop)

Phiên bản: 2026-12-04

## 0. Cách dùng tài liệu này với Claude Code

Tài liệu này là nguồn sự thật duy nhất của dự án: xuất ra Markdown, lưu ở gốc repo thành `SPEC.md`, và cho Claude Code làm **từng giai đoạn một** theo mục 11.

**Thiết lập một lần:**

1. Xuất tài liệu này ra Markdown, đặt vào `docs/SPEC.md` trong repo mới.
2. Tạo file `CLAUDE.md` ở gốc repo với nội dung trong khối dưới đây.
3. Mỗi phiên Claude Code chỉ giao **một giai đoạn** (prompt mẫu ở mục 11). Xong giai đoạn nào thì commit, rồi mới sang giai đoạn tiếp.

```markdown
# CLAUDE.md

Đọc docs/SPEC.md trước khi làm bất cứ việc gì. SPEC.md là nguồn sự thật; nếu yêu cầu của tôi mâu thuẫn với SPEC, hỏi lại.

## Quy tắc bắt buộc
- Chỉ làm giai đoạn được giao. Trước khi code: liệt kê file sẽ tạo/sửa và chờ tôi duyệt.
- KHÔNG tự viết thuật toán mã hoá. Chỉ dùng libsodium (Lazysodium) và noise-java theo mục 6 và 8 của SPEC.
- Ngoại lệ duy nhất cho quy tắc chỉ dùng libsodium: AES/GCM/NoPadding của Android Keystore cho KEK_bio (SPEC 6.2/6.3), IV do Keystore tự sinh.
- KHÔNG thêm thư viện ngoài danh sách mục 2 khi chưa hỏi. Tuyệt đối không thêm SDK analytics, crash report, quảng cáo, Firebase.
- KHÔNG log nội dung nhật ký, mật khẩu, khoá, token dưới bất kỳ hình thức nào (kể cả bản debug).
- KHÔNG hardcode khoá, salt, nonce. Mọi nonce sinh ngẫu nhiên mới cho mỗi lần mã hoá.
- KHÔNG ghi bản rõ (plaintext) của nhật ký hoặc ảnh ra đĩa, kể cả file tạm, cache.
- Ngoại lệ duy nhất cho quy tắc không ghi bản rõ: tính năng xuất Markdown (SPEC 4.15/4.5) — chỉ ghi vào nơi người dùng tự chọn qua SAF, ghi luồng thẳng, không qua tệp tạm/cache/thư mục app, sau cảnh báo và nhập lại mật khẩu.
- Mọi hàm mã hoá/giải mã phải có unit test: round-trip, sai khoá, dữ liệu bị sửa, dữ liệu bị cắt cụt.
- Máy chính là Android 16 (API 36); app phải chạy đầy đủ trên cả Android 16 và 17 (SPEC mục 1.5). Mọi API của Android 17 phải nằm sau if (Build.VERSION.SDK_INT >= 37). Mọi thư viện native phải căn trang 16 KB.
- Trong lúc làm: mỗi commit phải qua `quickCheck` (`cmd.exe /c gradlew.bat quickCheck`: biên dịch, detekt, unit test mọi module, androidApp chỉ fullDebug, không Android Lint). Test của `shared` và `desktopApp` chạy lại trên máy từ 2026-12-18, khi chủ dự án đã tắt Smart App Control; nếu Windows lại chặn DLL (libsodium, JNA, Skiko) thì dừng và báo, không tìm cách lách. Trước khi push hoặc mở PR chỉ cần `quickCheck` xanh; nếu có sửa `AndroidManifest.xml` hoặc `res/` thì chạy thêm lint trên máy (`cmd.exe /c gradlew.bat :androidApp:lintFullDebug`). `check` đầy đủ để CI chạy: đó là kiểm tra bắt buộc cuối cùng, chỉ merge khi CI xanh.
- KHÔNG BAO GIỜ gửi phím hay chuột ảo vào hệ điều hành trên laptop của chủ dự án: `SendKeys` (kể cả `WScript.Shell`), AutoHotkey, `SendInput`, `keybd_event`, `mouse_event`, nircmd, `java.awt.Robot` hay công cụ tương tự (chủ dự án, 2026-12-18, sau khi phím ảo có thể đã rơi vào cửa sổ khác). Kiểm giao diện desktop chỉ bằng Compose UI test trong tiến trình app (`jvmTest`, `smokeTestInstalledApp`), hoặc để Claude cố vấn điều khiển máy khi chủ dự án cho phép. Hai ngoại lệ duy nhất (chủ dự án xác nhận 2026-12-18): sự kiện giả lập của Compose UI test bên trong tiến trình test; message Win32 mà test gửi tới cửa sổ do chính nó tạo (`SendMessage`, `PostMessage`).
- Điện thoại: được dùng `adb shell input` và `uiautomator` (quy tắc trên không áp dụng), với rào chắn (chủ dự án, 2026-12-18): buổi kiểm bật Không làm phiền (`adb shell cmd notification set_dnd on`, ghi trạng thái cũ và trả lại cuối buổi); trước mỗi chuỗi `input text` hay chạm theo toạ độ, kiểm cửa sổ đang focus (`adb shell dumpsys window | grep mCurrentFocus`) là app Nhật Ký bản debug/benchmark hoặc đúng màn hệ thống dự kiến, sai thì dừng, không gõ; test mới ưu tiên UI Automator chạy trong APK test.
- Kết thúc giai đoạn: báo cáo theo mục "Hoàn thành khi" của giai đoạn đó trong SPEC, liệt kê những gì CHƯA làm.
```

**Vì sao chia giai đoạn:** một prompt chứa cả dự án sẽ khiến AI viết nhiều code nông và khó kiểm tra. Mỗi giai đoạn ở mục 11 đủ nhỏ để bạn chạy thử và review trước khi xây tiếp.

## 1. Tổng quan, phạm vi và mô hình mối đe doạ

**Nhật Ký** (tên hiển thị) là app nhật ký cá nhân, chạy offline hoàn toàn: dữ liệu chỉ nằm trên thiết bị của chủ sở hữu, và mọi thứ rời khỏi thiết bị (backup, đồng bộ) đều đã mã hoá đầu-cuối. Không có server, không tài khoản, không cloud của bên thứ ba.

Tên nội bộ vẫn giữ `PrivateDiary`/`privatediary`: package (`app.privatediary`), thư mục dữ liệu (`%LOCALAPPDATA%\PrivateDiary\`), tiền tố file (`PrivateDiary-….pdbak`) và prologue Noise. Chỉ tên hiển thị (launcher, tiêu đề cửa sổ, bộ cài) là "Nhật Ký".

### 1.1 Mục tiêu

- **G1.** App Android đầy đủ tính năng nhật ký: viết, sửa, tag, tâm trạng, ảnh, tìm kiếm, lịch, nhắc nhở, thống kê.
- **G2.** Toàn bộ dữ liệu trên điện thoại được mã hoá khi lưu; mở bằng mật khẩu hoặc vân tay.
- **G3.** Backup mã hoá, khôi phục được trên máy mới chỉ với mật khẩu hoặc recovery key.
- **G4.** App desktop (Windows .exe) để viết bằng bàn phím laptop và gửi sang điện thoại qua LAN/WiFi, có cách dự phòng bằng file mã hoá.
- **G5.** Áp dụng mọi biện pháp riêng tư hợp lý ở cấp nền tảng: chặn chụp màn hình, chặn bàn phím học nội dung, chặn auto-backup của hệ điều hành, không có SDK bên thứ ba.

### 1.2 Ngoài phạm vi (không làm)

- Server, tài khoản, đồng bộ qua Internet, nhiều người dùng, chia sẻ nhật ký.
- iOS, web app.
- Đồng bộ hai chiều ở bản 1.0: desktop chỉ gửi bài mới sang điện thoại (xem mục 8).
- Tính năng AI, nhận dạng giọng nói qua cloud, lấy vị trí/thời tiết tự động.

### 1.3 Mô hình mối đe doạ

Mọi quyết định bảo mật trong SPEC phải chỉ ra được nó chống lại dòng nào trong bảng này.

| Mã | Đối tượng | Họ làm được gì | Biện pháp chính | Phạm vi |
| --- | --- | --- | --- | --- |
| T1 | Người nhặt/trộm được điện thoại đang khoá | Tháo bộ nhớ, đọc file của app | SQLCipher + khoá bọc bằng Argon2id/Keystore (mục 6) | Trong |
| T2 | Người cầm điện thoại đã mở khoá (mượn máy) | Mở app, xem danh sách app gần đây | Khoá app riêng, tự khoá khi rời app, FLAG\_SECURE | Trong |
| T3 | App khác trên máy (không root) | Đọc clipboard, dùng accessibility/autofill, nhận thông báo | Không export component, clipboard nhạy cảm, tắt autofill, thông báo không nội dung | Trong |
| T4 | Bàn phím (IME) và dịch vụ backup của hệ điều hành | Học và đồng bộ chữ đã gõ; đẩy dữ liệu app lên cloud | IME\_FLAG\_NO\_PERSONALIZED\_LEARNING, allowBackup=false | Trong |
| T5 | Kẻ cùng mạng WiFi | Nghe lén, giả mạo laptop/điện thoại (MITM) | Noise XX + ghim khoá qua QR + mã SAS (mục 8) | Trong |
| T6 | Nơi lưu backup (Google Drive, USB, máy khác) | Đọc hoặc sửa file backup | Mã hoá xác thực (AEAD), phát hiện file bị cắt cụt (mục 7) | Trong |
| T7 | Người truy cập laptop | Đọc thư mục dữ liệu app desktop | Outbox mã hoá, xoá bản nháp sau khi gửi (crypto-shredding) | Trong |
| T8 | Máy đã root/jailbreak hoặc nhiễm mã độc cấp hệ thống | Đọc bộ nhớ RAM, ghi lại phím gõ | Chỉ cảnh báo, không chống được hoàn toàn | Ngoài |
| T9 | Bị ép cung cấp mật khẩu | Buộc chủ sở hữu mở app | Không xử lý ở 1.0 (có thể thêm PIN giả ở bản sau) | Ngoài |

### 1.4 Giả định nền tảng

- Android: `minSdk 29` (Android 10), `targetSdk 37` (Android 17), `compileSdk 37.1` (chỉ ở `androidApp`; `shared` dùng `compileSdk 37`).
  - Lý do dùng 37.1: Compose 1.13.0 (Compose BOM `2026.11.01`, bản ổn định mới nhất khi kiểm tra 2026-12-02) khai báo `minCompileSdk=37`, `minCompileMinorSdk=1` trong `aar-metadata.properties` của `ui-android`, `foundation-android`, `foundation-layout-android`, `animation-android`. compileSdk thấp hơn thì build dừng ở `checkAarMetadata`.
  - SDK Platform 37.1 (`platform-37.1_r01`) là API chính thức (`PreviewSdkInt=0`, không có codename), nhưng lúc kiểm tra `sdkmanager` chỉ phát hành nó ở kênh beta (`--channel=1`). Cài: `sdkmanager --channel=1 platforms/android-37.1`.
  - compileSdk chỉ quyết định API nào dùng được lúc biên dịch; `targetSdk` vẫn là 37, hành vi chạy không đổi. Khi Compose ổn định không còn đòi 37.1, hoặc 37.1 lên kênh ổn định, xem lại mục này.
- Desktop: Windows 10/11 x64. Code viết đa nền tảng (JVM) để sau này build thêm macOS/Linux, nhưng 1.0 chỉ kiểm thử trên Windows.
- Giao diện mặc định tiếng Việt, có sẵn file chuỗi tiếng Anh. Android: `values/` tiếng Việt, `values-en/` tiếng Anh đầy đủ, `locales_config` (vi, en) cho "Ngôn ngữ của ứng
  dụng" của Android (API 33+; API 29–32 theo ngôn ngữ hệ thống), `localeFilters` chỉ giữ vi và en. Mọi chuỗi hiển thị
  nằm trong resource: Lint `HardcodedText`, `MissingTranslation`, `ExtraTranslation` là lỗi, `NoHardcodedUiTextTest`
  quét code Compose. Ngày luôn theo ngôn ngữ đang dùng (`DateLabels`), không in ISO. Thuật ngữ: `docs/design/glossary.md`.
- Một người dùng, một điện thoại chính, tối đa 3 máy desktop đã ghép đôi.

### 1.5 Tương thích Android 16 và Android 17

Máy chính hiện tại chạy **Android 16 (API 36)** và có thể lên Android 17 sau này, nên một APK duy nhất phải chạy đầy đủ trên cả hai. App vẫn đặt `targetSdk 37`. Mọi API chỉ có từ Android 17 phải nằm sau `if (Build.VERSION.SDK_INT >= 37)`, và mọi tính năng phải kiểm thử trên máy Android 16 thật trước.

| Khía cạnh | Android 16 (API 36) | Android 17 (API 37+) | App phải làm |
| --- | --- | --- | --- |
| Truy cập mạng LAN | Mở với quyền `INTERNET`; cơ chế chặn chỉ áp dụng cho app tự đăng ký (opt-in) | Bị chặn mặc định với app nhắm SDK 37 | Không đăng ký opt-in trên 16; chỉ xin `ACCESS_LOCAL_NETWORK` khi `SDK_INT >= 37` (mục 8.5) |
| Thư viện native, trang bộ nhớ 16 KB | Một số máy chạy chế độ trang 16 KB | Như Android 16 | Mọi file `.so` phải căn 16 KB. SQLCipher hỗ trợ từ 4.6.1 ([nguồn](https://www.zetetic.net/blog/2025/06/26/sqlcipher-for-android-16kb-page-size-support/)). Lazysodium/JNA phải kiểm tra ở giai đoạn 0; không đạt thì dùng Tink + Bouncy Castle (Java thuần) |
| Hiển thị tràn viền (edge-to-edge) | Bắt buộc, không thể tắt với app nhắm SDK 36+ | Như Android 16 | Xử lý `WindowInsets` cho mọi màn hình; trình soạn thảo dùng `imePadding()` để bàn phím không che chữ |
| Nút Back | Predictive back bật mặc định; `onBackPressed` không còn được gọi | Như Android 16 | Dùng `BackHandler` / `OnBackPressedDispatcher`; trình soạn thảo lưu bài trước khi thoát |
| Màn hình lớn (máy gập, tablet) | Khóa xoay và giới hạn kích thước bị bỏ qua trên màn hình từ 600 dp | Như Android 16 | Không khoá orientation; bố cục co giãn theo chiều ngang |
| Sinh trắc học, Keystore, Photo Picker, FLAG\_SECURE | Như nhau | Như nhau | Một nhánh code chung |

Nguồn về thay đổi của Android 16: [Behavior changes: apps targeting Android 16](https://developer.android.com/about/versions/16/behavior-changes-16).

## 2. Kiến trúc và công nghệ

Dự án là một monorepo Kotlin Multiplatform. Phần nhạy cảm (mã hoá, định dạng backup, giao thức đồng bộ) viết một lần trong module `shared`, cả hai app cùng dùng, nên hai bên không bao giờ lệch nhau.

Sơ đồ (dạng chữ): App Android (nơi lưu chính) ← nhận bài mới từ App Desktop qua LAN (Noise) hoặc file .pdpkg; cả hai app dùng chung module `shared` (mã hoá libsodium, định dạng backup .pdbak, giao thức đồng bộ Noise XX); App Android → ghi file .pdbak mã hoá ra nơi lưu backup (USB, Google Drive, máy tính khác).

Điện thoại là nơi lưu chính. Laptop chỉ giữ bản nháp chưa gửi; khi gửi, điện thoại là bên chủ động kết nối tới laptop.

### 2.1 Cấu trúc repo

```text
private-diary/
├─ CLAUDE.md
├─ docs/SPEC.md
├─ gradle/libs.versions.toml      # version catalog, mọi phiên bản thư viện ở đây
├─ gradle/verification-metadata.xml  # Gradle dependency verification (SHA-256)
├─ config/detekt/detekt.yml
├─ tool/                          # build_apk.ps1, check.ps1, verify_16kb.ps1
├─ shared/                        # KMP: commonMain, androidMain, jvmMain, jvmTest
│  └─ src/commonMain/kotlin/app/privatediary/shared/
│     ├─ model/        # Entry, Tag, Attachment, Mood (data class thuần)
│     ├─ crypto/       # interface CryptoProvider, KeyWrap, Kdf, SecretStream
│     ├─ backup/       # đọc/ghi định dạng .pdbak và .pdpkg
│     └─ sync/         # message, framing, state machine của giao thức
├─ androidApp/
│  └─ src/
│     ├─ main/kotlin/app/privatediary/
│     │  ├─ MainActivity.kt
│     │  ├─ ui/        # màn hình Compose + ViewModel
│     │  ├─ domain/    # use case
│     │  ├─ data/      # Room, DAO, repository, AttachmentStore
│     │  └─ security/  # SessionManager, KeystoreKeys, AppLock, BiometricUnlock
│     ├─ full/kotlin/app/privatediary/
│     │  └─ sync/      # SyncClient (chỉ có trong flavor full)
│     └─ androidTest/kotlin/app/privatediary/  # test chạy trên máy thật qua adb
└─ desktopApp/
   └─ src/jvmMain/kotlin/app/privatediary/desktop/
      ├─ Main.kt
      ├─ ui/           # Compose Desktop
      ├─ outbox/       # OutboxStore mã hoá, xuất .pdpkg
      ├─ security/     # DesktopVault, DesktopSession, auto-lock, keyfile, thư mục dữ liệu
      └─ sync/         # SyncServer
```

Thư mục mã nguồn luôn khớp package (`app.privatediary`, `app.privatediary.shared`, `app.privatediary.desktop`); detekt `InvalidPackageDeclaration` kiểm tra điều này.

### 2.2 Thư viện

Claude Code phải kiểm tra phiên bản mới nhất của từng thư viện lúc bắt đầu, và hỏi trước khi thay thư viện nào trong bảng.

| Mục đích | Android | Desktop | Ghi chú |
| --- | --- | --- | --- |
| Giao diện | Jetpack Compose, Material 3, Navigation Compose | Compose Multiplatform Desktop, Material 3 (`org.jetbrains.compose.material3`, cùng phiên bản Compose Multiplatform) | Dark mode, cỡ chữ điều chỉnh được |
| CSDL | Room + `net.zetetic:sqlcipher-android` | Không dùng CSDL; outbox là file mã hoá | Không dùng `android-database-sqlcipher`, thư viện này đã ngừng phát triển ([nguồn](https://github.com/sqlcipher/android-database-sqlcipher)). Giai đoạn 2a chọn **Room 2.8.5** (dòng 2.x ổn định mới nhất) với `SupportOpenHelperFactory` của SQLCipher 4.21.0, không chọn Room 3 (`androidx.room3`): theo quyết định của chủ dự án, Room 2.x là dòng lâu đời, nhiều tài liệu, và đường tích hợp SQLCipher qua `SupportSQLiteOpenHelper` đã được dùng rộng rãi. Bộ biên dịch Room chạy qua KSP. |
| Mã hoá | `lazysodium-android` | `lazysodium-java` | Cùng primitives libsodium ở hai bên |
| Kênh đồng bộ | `noise-java` | `noise-java` | `Noise_XX_25519_ChaChaPoly_BLAKE2b`, Java thuần |
| Tích hợp Windows | Không có | `jna-platform` (cùng phiên bản JNA mà lazysodium dùng) | Giai đoạn 5c: chặn chụp màn hình, sự kiện khoá phiên/ngủ/tắt màn hình, clipboard, DPAPI, đổi tên file bền (mục 5.5, 9.2) |
| Khoá phần cứng | Android Keystore + `androidx.biometric` | Không có | Không dùng `androidx.security:security-crypto` (EncryptedSharedPreferences), đã ngừng phát triển ([nguồn](https://developer.android.com/reference/androidx/security/crypto/package-summary)) |
| Serialize | kotlinx.serialization (JSON) | như Android |  |
| QR | `zxing-android-embedded` (quét) | `zxing core` (sinh mã) | Không dùng ML Kit để không phụ thuộc Google Play Services. Chỉ cho Giai đoạn 6 (bản 1.1): chưa có trong catalog cho tới lúc đó (dọn 2026-12-17, 7a) |
| Ảnh | `android.graphics.ImageDecoder` của nền tảng (không thêm thư viện); ảnh đã giải mã chỉ nằm trong một LRU cache trong RAM | Compose image (Skia) | Quyết định 2026-12-15 (Giai đoạn 3a): không dùng Coil. `ImageDecoder` tự xoay theo EXIF, thu nhỏ khi giải mã; không cần `androidx.exifinterface` |
| Markdown | `multiplatform-markdown-renderer` | như Android |  |
| Độ mạnh mật khẩu | `zxcvbn4j` | `zxcvbn4j` |  |
| Nền | WorkManager, Paging 3, DataStore (chỉ cài đặt không nhạy cảm) | Không có |  |
| DI | Koin | Không dùng (khởi tạo tay trong `AppServices`) |  |
| Kiểm tra | kotlin.test, Robolectric (chạy offline; các jar `android-all-instrumented` khai báo qua Gradle để có checksum, mục 9.3), Compose UI test, `androidx.room:room-testing` (cùng phiên bản Room 2.8.5, chỉ trong test: `MigrationTestHelper` cho test migration) | kotlin.test, kotlinx-coroutines-test, Compose UI test trên JVM (`org.jetbrains.compose.ui:ui-test-junit4`, cùng phiên bản Compose Multiplatform; kéo theo Truth/Guava, chỉ trong test) | detekt + Android Lint chạy trong `./gradlew check` |
| Phụ trợ (thêm khi rà 7a, 2026-12-17) | `androidx.activity:activity-compose`, `androidx.core:core-ktx`, `androidx.lifecycle` (runtime-compose, viewmodel-compose, process), `androidx.sqlite`, `androidx.room:room-paging`, `kotlinx-coroutines-core`, JNA (`net.java.dev.jna:jna@aar`, cho lazysodium-android); trong test: JUnit 4 (runner của Robolectric), `androidx.test` (runner, core, ext-junit), `androidx.paging:paging-testing`, `androidx.compose.ui:ui-test-manifest`, `kotlinx-coroutines-test` | `kotlinx-coroutines-core`, `kotlinx-coroutines-swing`, JNA (`net.java.dev.jna:jna`, cùng bản lazysodium dùng); trong test: JUnit 4 | Thư viện của chính Android/Kotlin hoặc thư viện đi kèm thư viện trong bảng; không gửi dữ liệu đi đâu |

Nếu Lazysodium không còn được duy trì hoặc không build được với SDK 37, dùng Google Tink cho AEAD và Argon2id từ Bouncy Castle. Phải hỏi tôi trước khi đổi.

### 2.3 Kiến trúc trong app Android

- Ba lớp: `ui` (Compose + ViewModel, state bằng `StateFlow`), `domain` (use case), `data` (repository, DAO, lưu file).
- `SessionManager` là singleton giữ DEK (khoá dữ liệu) khi app đã mở khoá. Mọi repository lấy CSDL qua `SessionManager`; khi khoá app, `SessionManager` đóng CSDL và xoá khoá khỏi RAM.
- Navigation có route `lock` bắc buộc: khi session bị khoá, mọi màn hình khác bị xoá khỏi back stack.
- Coroutines cho I/O; không chạy truy vấn CSDL trên main thread.

### 2.4 Hai bản build (product flavor)

| Flavor | Có đồng bộ LAN | Quyền | Dùng khi |
| --- | --- | --- | --- |
| `full` | Có | INTERNET, ACCESS\_LOCAL\_NETWORK, CAMERA, POST\_NOTIFICATIONS, USE\_BIOMETRIC, RECEIVE\_BOOT\_COMPLETED | Bạn muốn viết trên laptop |
| `offline` | Không (module sync không được biên dịch vào) | POST\_NOTIFICATIONS, USE\_BIOMETRIC, RECEIVE\_BOOT\_COMPLETED | Bạn muốn bảo đảm tuyệt đối app không thể kết nối mạng |

Bản `offline` vẫn nhận được bài từ laptop bằng file `.pdpkg` (mục 5.4).

**Tên gói theo build type** (chủ dự án, 2026-12-18): chỉ bản `release` là `app.privatediary`; bản `debug` là
`app.privatediary.debug`, bản `benchmark` là `app.privatediary.benchmark` (APK test: thêm `.test`). Nhờ vậy bản thử cài song
song với bản release, dữ liệu tách hẳn, và không thao tác thử nào chạm tới nhật ký thật. Bản thử có tên trên màn hình chính
"Nhật Ký (thử)" / "Nhật Ký (benchmark)" (tiếng Anh "Diary (test)" / "Diary (benchmark)") và nền icon khác màu (đỏ cam / xanh lá),
đặt trong source set `debug`/`benchmark`; bản release không đổi. Mọi màn hình của bản thử, kể cả màn khoá và thiết lập, có dải
màu hổ phách "BẢN THỬ — dữ liệu ở đây có thể bị xoá khi kiểm thử" ("TEST BUILD — data here may be wiped during testing"), khác
dải đỏ của chế độ cho phép chụp màn hình (mục 9.1; hai dải có thể cùng hiện). Dải và chữ của nó nằm trong `src/testBuilds` (dùng
chung cho debug và benchmark); bản release có bản thay thế rỗng trong `src/release`, không có chuỗi đó (test `TestBuildBannerTest`,
`ReleaseAlwaysSecureTest`, `TestBuildBannerInstrumentedTest`). Rào chắn: task `verify<Variant>Permissions` làm build thất bại
nếu tên gói của một build type lệch quy tắc trên; `GuardedTestRunner` dừng mọi test trên điện thoại nếu app được test không
phải bản debug/benchmark; mọi lệnh adb gỡ app, `pm clear`, `run-as` đi qua `tool/adb_guard.ps1`, script này từ chối mọi lệnh nêu gói
`app.privatediary` trừ vài lệnh chỉ đọc, và từ chối ký tự ghép lệnh trong lệnh xoá (test `AdbGuardTest`); Gradle từ chối
`uninstall*Release`, `uninstallAll`, và `-PtestBuildType` khác `debug`/`benchmark` (review `fix/separate-debug-packages`).

**Bản 1.0 chỉ phát hành `offline`** (chủ dự án, 2026-12-17): `tool/build_apk.ps1` chỉ build và ký bản này; MobSF và job
emulator chạy trên nó. Flavor `full` để dành cho 1.1 (đồng bộ LAN, quét QR); CI vẫn build nó để chắc còn biên dịch được,
nhưng không phát hành.

`RECEIVE_BOOT_COMPLETED` (chủ dự án duyệt 2026-12-15, Giai đoạn 3d) chỉ để đặt lại lịch nhắc sau khi máy khởi động lại (mục
4.12). Chỉ `ReminderReceiver` của app nghe sự kiện này; receiver cùng loại do WorkManager thêm bị gỡ khỏi manifest.

## 3. Mô hình dữ liệu

Mọi dữ liệu nhật ký nằm trong một CSDL SQLCipher duy nhất trên điện thoại; ảnh nằm ngoài CSDL dưới dạng file mã hoá, khoá của từng file nằm trong CSDL.

### 3.1 Quy ước chung

- ID: UUIDv7 dạng chuỗi (sắp xếp được theo thời gian, sinh được ở cả laptop và điện thoại mà không trùng).
- Thời điểm: `INTEGER` epoch mili-giây UTC. Ngày của bài viết (`entry_date`) là chuỗi `YYYY-MM-DD` theo giờ địa phương lúc viết, kèm `tz_offset_min`.
- Xoá mềm: bài bị xoá vào Thùng rác 30 ngày, sau đó xoá thật (kèm file ảnh).
- Nội dung bài là Markdown thuần văn bản.
- Migration Room viết tay, có test cho từng phiên bản schema. Không dùng `fallbackToDestructiveMigration`.
  - **Phiên bản schema hiện tại: 2.** 1 → 2 (2026-12-05): thêm `idx_entries_timeline` (`is_deleted ASC, entry_date DESC, created_at DESC, id DESC`, khớp đúng `ORDER BY` của timeline, `page`, `pageAfter`) và bỏ `idx_entries_deleted` (cột duy nhất của nó là cột đầu của index mới, nên index mới làm được mọi việc của nó). Giữ `idx_entries_date` cho các truy vấn lọc theo ngày mà không có `is_deleted`. Lý do: trước đó mỗi trang đọc qua `idx_entries_deleted` rồi sắp xếp cả 5.000 bài trong một B-tree tạm (`USE TEMP B-TREE FOR ORDER BY`), 110 ms trên bản `benchmark` (mục 10.4). Bảng FTS và trigger không đổi. Schema xuất ra `androidApp/schemas/.../1.json` (giữ nguyên) và `2.json`; test: `DiaryMigrationsTest` (JVM) và `DiaryMigrationInstrumentedTest` (điện thoại, `MigrationTestHelper`).

### 3.2 Schema

```sql
CREATE TABLE entries (
  id              TEXT PRIMARY KEY NOT NULL,   -- UUIDv7
  entry_date      TEXT NOT NULL,               -- 'YYYY-MM-DD' giờ địa phương
  tz_offset_min   INTEGER NOT NULL,
  created_at      INTEGER NOT NULL,
  updated_at      INTEGER NOT NULL,
  title           TEXT NOT NULL DEFAULT '',
  body            TEXT NOT NULL DEFAULT '',    -- Markdown
  mood            INTEGER,                     -- 1..5, NULL = không chọn
  is_favorite     INTEGER NOT NULL DEFAULT 0,
  is_deleted      INTEGER NOT NULL DEFAULT 0,
  deleted_at      INTEGER,
  word_count      INTEGER NOT NULL DEFAULT 0,   -- số từ của tiêu đề + nội dung (chuỗi chữ cái/chữ số liền nhau)
  origin          TEXT NOT NULL,               -- 'android' | 'desktop' | 'import'
  origin_device   TEXT,                        -- device_id của máy desktop đã ghép đôi (giai đoạn 6); NULL khi nhập .pdpkg (device_id trong gói chưa xác thực, mục 5.4)
  version         INTEGER NOT NULL DEFAULT 1   -- tăng mỗi lần sửa
);
CREATE INDEX idx_entries_date    ON entries(entry_date);
CREATE INDEX idx_entries_updated ON entries(updated_at);
-- Schema 2 (2026-12-05) thay idx_entries_deleted bằng index khớp đúng ORDER BY của timeline (mục 10.4):
CREATE INDEX idx_entries_timeline ON entries(is_deleted ASC, entry_date DESC, created_at DESC, id DESC);

CREATE TABLE tags (
  id     TEXT PRIMARY KEY NOT NULL,
  name   TEXT NOT NULL UNIQUE COLLATE NOCASE,
  color  INTEGER                               -- ARGB, NULL = mặc định
);

CREATE TABLE entry_tags (
  entry_id TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,
  tag_id   TEXT NOT NULL REFERENCES tags(id)    ON DELETE CASCADE,
  PRIMARY KEY (entry_id, tag_id)
);

CREATE TABLE attachments (
  id          TEXT PRIMARY KEY NOT NULL,
  entry_id    TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,
  kind        TEXT NOT NULL,                   -- 'image'
  mime        TEXT NOT NULL,                   -- sau khi chuẩn hoá: image/jpeg hoặc image/webp
  file_name   TEXT NOT NULL,                   -- tên ngẫu nhiên trên đĩa, không phải tên gốc
  file_key    BLOB NOT NULL,                   -- 32 byte, khoá riêng của file
  size_bytes  INTEGER NOT NULL,                -- kích thước bản rõ
  width       INTEGER, height INTEGER,
  sha256      TEXT NOT NULL,                   -- của bản rõ, dùng kiểm tra toàn vẹn khi backup
  position    INTEGER NOT NULL DEFAULT 0,
  created_at  INTEGER NOT NULL
);

CREATE TABLE templates (
  id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, body TEXT NOT NULL, position INTEGER NOT NULL
);

CREATE TABLE settings_secure (                 -- cài đặt nhạy cảm, chỉ đọc được sau khi mở khoá
  key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL
);

CREATE TABLE sync_peers (                      -- máy desktop đã ghép đôi
  peer_id        TEXT PRIMARY KEY NOT NULL,
  name           TEXT NOT NULL,
  static_pubkey  BLOB NOT NULL,                -- X25519, 32 byte
  paired_at      INTEGER NOT NULL,
  last_host      TEXT, last_port INTEGER,
  last_sync_at   INTEGER
);

CREATE TABLE received_items (                  -- chống nhận trùng khi đồng bộ
  item_id      TEXT PRIMARY KEY NOT NULL,
  peer_id      TEXT NOT NULL,
  received_at  INTEGER NOT NULL
);
```

### 3.3 Tìm kiếm toàn văn (FTS5)

```sql
CREATE VIRTUAL TABLE entries_fts USING fts5(
  title, body,
  content='entries', content_rowid='rowid',
  tokenize='unicode61 remove_diacritics 2'     -- gõ "nhat ky" vẫn tìm ra "nhật ký"
);
-- 3 trigger AFTER INSERT / AFTER DELETE / AFTER UPDATE trên entries để đồng bộ entries_fts
```

- Bảng `entries` giữ `rowid` ngầm (không khai báo `WITHOUT ROWID`) để FTS dùng làm `content_rowid`.
- Bảng FTS nằm trong cùng file SQLCipher nên cũng được mã hoá.
- `remove_diacritics 2` bỏ dấu thanh và dấu mũ (`nhật` → `nhat`) nhưng **không** đổi `đ`/`Đ` thành `d`: `đ` là một chữ cái riêng, không phải `d` cộng dấu, nên index lưu `đường` thành `đuong` (đo trên điện thoại ngày 2026-12-05, SQLite 3.54.1 của SQLCipher 4.21.0). Xử lý ở phía truy vấn, không đổi schema: mỗi từ gõ vào thành một chuỗi FTS5 trong ngoặc kép, các từ nối bằng `AND` tường minh, và mỗi chữ `d`/`đ` trong từ (tối đa 3 chữ đầu) được thử cả hai cách: `duong` → `("duong" OR "đuong")`. Gõ `duong`, `DUONG` hay `đường` đều ra bài có `đường`. Giới hạn để câu `MATCH` không phình to: tối đa 8 biến thể mỗi từ, chỉ 10 từ đầu được tìm, mỗi từ cắt còn 50 ký tự (theo code point).
- **Từ đang gõ dở (quyết định 2026-12-16, Giai đoạn 3b).** Từ **cuối cùng** khớp cả khi mới là phần đầu của một từ (`"nha" *`): gõ `nha` đã ra `nhật`; các từ trước phải khớp nguyên từ. Gõ quá 10 từ thì không từ nào khớp theo phần đầu (từ đang gõ đã bị cắt). Từ không có chữ cái hay chữ số nào (`-`, `...`) bị bỏ qua, vì index không có từ như vậy và một vế rỗng làm cả câu không ra gì.
- Room không hỗ trợ FTS5 bằng annotation: tạo bằng SQL thuần trong `RoomDatabase.Callback.onCreate` và trong migration.
- **Kiểm tra bắt buộc:** chạy `PRAGMA compile_options` với SQLCipher đã đóng gói và xác nhận có `ENABLE_FTS5`. Nếu không có, dùng FTS4 (Room hỗ trợ `@Fts4`) và báo lại cho tôi.

### 3.4 Lưu trữ file ảnh

- Thư mục: `context.noBackupFilesDir/att/` (không bao giờ nằm trong bản auto-backup của Android).
- Mỗi file: `att/<file_name>.bin`, mã hoá bằng `crypto_secretstream_xchacha20poly1305` với `file_key` của chính nó, chunk 64 KiB (chi tiết mục 6.4).
- Xoá ảnh = xoá dòng trong CSDL (khoá mất) rồi xoá file.
- **Hiện thực 3a (2026-12-15).** File được mã hoá và ghi (`AttachmentFiles.write`, khoá mới, tên ngẫu nhiên) **trước**
  khi chèn dòng; tiến trình chết ở giữa thì chỉ còn file mồ côi, bước dọn lúc mở CSDL xoá sau 10 phút ân hạn (mục 7.5).
  File và thư mục được `fsync` trước khi chèn dòng, nên mất điện cũng không để lại dòng thiếu file (kể cả khi khôi phục và
  nhập gói).
  Xoá ảnh: xoá dòng và commit trước, rồi mới xoá file; lỗi ở bước xoá file để lại file mồ côi, cũng được dọn như trên.
  Dòng mới có `kind = 'image'`, `position` = vị trí cuối + 1 của bài; thêm hay xoá ảnh tăng `version` và `updated_at`
  của bài trong cùng transaction (ảnh là một phần của bài). Giới hạn 20 ảnh/bài được kiểm **trong transaction chèn**,
  không chỉ ở hộp chọn ảnh; bài không còn hoặc đang ở thùng rác thì không nhận ảnh. Schema không đổi (vẫn 2).

### 3.5 Dữ liệu ngoài CSDL (đọc được trước khi mở khoá)

Chỉ được chứa thứ không nhạy cảm, lưu bằng DataStore thường:

| Khoá | Ví dụ | Vì sao được để ngoài |
| --- | --- | --- |
| `theme` | `system` | Màn hình khoá cần biết để vẽ. DataStore riêng `ui_settings` chỉ chứa khoá này (`system`/`light`/`dark`, giá trị lạ hoặc file hỏng = `system`) |
| `lock_timeout_sec` | `30` | Cần biết khi app đang khoá. DataStore riêng `lock_settings`; chỉ nhận `0`, `30`, `60`, `300`, giá trị khác hoặc file hỏng = `30` |
| `wipe_after_failures` | `false` | Cùng DataStore: "Xoá sau 20 lần sai" (4.2) phải đọc được khi app đang khoá. File hỏng = tắt. Người đọc được file của app (T1) biết tuỳ chọn đang bật hay tắt |
| `biometric_enabled` | `true` | Quyết định có hiện nút vân tay |
| `failed_attempts`, `lockout_until` | `3`, epoch | Chống đoán mật khẩu |
| `reminder_time` | `21:30` | WorkManager đặt lịch khi app đang khoá. DataStore riêng `reminder` chỉ chứa khoá này; tắt nhắc thì khoá bị xoá |

**Giới hạn đã biết (3d, 2026-12-16):** người đọc được file của app (T1) biết được **giờ nhắc** (từ `reminder_time`, và từ lịch
trong CSDL của WorkManager), tức biết bạn có bật nhắc và thường định viết lúc mấy giờ. Không có gì khác: không biết đã viết hay
chưa, vì điều đó không được lưu ở đâu ngoài CSDL mã hoá. Cỡ chữ, ngày đầu tuần, công tắc tâm trạng và "Ngày này năm xưa" nằm
trong `settings_secure`.

CSDL `androidx.work.workdb` của WorkManager (SQLite thường, trong `no_backup`) ghi thời điểm xếp mỗi việc backup tự
động, tức các lần khoá đến hạn backup: lộ mốc thời gian dùng app cho người đọc được file của app (T1), không có nội
dung hay khoá nào; được chấp nhận để backup tự động chạy được (review 4b-3/4b-4 #12, mục 7.3).

File rỗng `wipe_pending` trong `no_backup` (3e-1) là dấu "đang xoá toàn bộ dữ liệu" (4.1, 4.15); chỉ có trong lúc xoá.

File `keyfile.json` (mục 6.2) cũng nằm ngoài CSDL, nhưng chỉ chứa khoá đã bọc và tham số KDF. Không có gợi ý mật khẩu, không có số lượng bài viết hay tiêu đề nào ở ngoài CSDL.

## 4. App Android: tính năng theo màn hình

App có 15 màn hình dưới đây, cộng 2 màn hình kiểm tra lúc khởi động ở mục 4.1 ("Không tìm thấy tệp khoá", "Không tìm thấy dữ liệu nhật ký"); mỗi mục ghi rõ hành vi bắt buộc và các trường hợp biên mà Claude Code phải xử lý.

### 4.1 Thiết lập lần đầu (Onboarding)

1. Màn giới thiệu ngắn: dữ liệu chỉ nằm trên máy, quên mật khẩu và mất recovery key là mất dữ liệu vĩnh viễn.
2. Tạo mật khẩu: tối thiểu 10 ký tự và điểm zxcvbn ≥ 3. Có thanh độ mạnh và ô nhập lại. Gợi ý dùng cụm từ 4–6 từ.
3. Sinh **recovery key**: 32 byte ngẫu nhiên, hiển thị 14 nhóm × 4 ký tự (định dạng ở mục 6.2), kèm lời nhắc: "Chép tay ra giấy và cất ở nơi an toàn. Không chụp ảnh, không lưu trên điện thoại này." Không có nút sao chép, in hay lưu PDF: một bản recovery key dạng rõ nằm trên chính điện thoại cho phép bất kỳ ai cầm máy vượt qua mật khẩu (T1, T2). Màn hình giữ sáng (`FLAG_KEEP_SCREEN_ON`) khi key đang hiện. Tắt màn hình hoặc app vào nền thì key bị ẩn ngay; muốn hiện lại phải nhập mật khẩu vừa tạo (tính vào bộ đếm ở 4.2). Không sinh key mới.
4. Xác nhận đã ghi lại: bắt nhập lại 2 nhóm chọn ngẫu nhiên.
5. Bật mở khoá bằng vân tay (tuỳ chọn), chỉ khi máy có sinh trắc học loại `BIOMETRIC_STRONG`. Bước này không bắt nhập lại mật khẩu (vừa đặt vài giây trước, trong cùng luồng): xác nhận recovery key xong thì được cấp một lần bật vân tay, dùng một lần duy nhất.
6. Xin quyền thông báo nếu người dùng bật nhắc nhở (từ 3d: chỉ xin trong Cài đặt, lúc bật; không hỏi ở bước thiết lập).
7. Ngay sau khi ghi `keyfile.json` ở bước 4, app mở phiên và tạo CSDL trống bằng DEK mới, để "có keyfile mà không có CSDL" luôn có nghĩa là dữ liệu đã mất (xem bảng dưới). Nếu app bị khoá đúng giữa hai việc này (vài mili giây), CSDL chưa được tạo và lần mở khoá sau sẽ báo nhầm "Không tìm thấy dữ liệu nhật ký"; chấp nhận rủi ro này vì không mất gì.

**Kiểm tra lúc khởi động.** Trước khi hiện màn hình đầu tiên, app xét keyfile (có `keyfile.json` **hoặc** `keyfile.json.prev`, mục 6.2) và file CSDL (`diary.db`):

| Keyfile | CSDL | Hành vi |
|---|---|---|
| Có | Có | Màn hình khoá (4.2). |
| Không | Không | Onboarding (bước 1). |
| Không | Có | Màn hình giải thích: "Không tìm thấy tệp khoá. Nhật ký cũ không thể mở được." (thuật ngữ "tệp khoá", không nhầm với khoá khôi phục: `docs/design/glossary.md`) Hai lựa chọn: "Khôi phục từ backup" (ẩn cho đến giai đoạn 4b) và "Xoá dữ liệu cũ, bắt đầu lại". Nút xoá chỉ bật khi người dùng gõ `XOÁ` hoặc `XÓA` (không phân biệt hoa thường; chuỗi gõ vào được chuẩn hoá NFC trước khi so, vì bộ gõ Telex có thể sinh dạng tổ hợp). Khi xác nhận: xoá CSDL (kèm `-wal`, `-shm`, `-journal`), thư mục ảnh `att/` (3.4) và khoá KEK_bio cũ trong Android Keystore (bỏ qua nếu không có), rồi mới vào onboarding. |
| Có | Không | Màn hình khoá như thường. Sau khi mở khoá: báo "Không tìm thấy dữ liệu nhật ký, có thể đã bị xoá", với hai lựa chọn "Tạo nhật ký trống" và "Khoá lại". CSDL trống chỉ được tạo khi người dùng chọn tạo. |

App **không bao giờ** tự xoá dữ liệu ở bước kiểm tra này, và không crash ở bất kỳ ô nào của bảng. Hàm xoá từ chối chạy nếu có keyfile (nhật ký đó vẫn mở được).

**Ngoại lệ duy nhất (chủ dự án quyết định 2026-12-16):** khi "Xoá toàn bộ dữ liệu" (4.15) bị cắt ngang, lần mở app sau xoá nốt
**chỉ khi CÓ dấu `wipe_pending` VÀ không còn keyfile** (cả `keyfile.json` lẫn `.prev`): lúc đó nhật ký đã không thể mở được nữa.
Có dấu mà keyfile còn thì không xoá gì, gỡ dấu và vào màn hình khoá như thường. Không có dấu thì theo bảng trên.

### 4.2 Màn hình khoá

- Nhập mật khẩu hoặc vân tay; có liên kết "Dùng recovery key".
- Lỗi vân tay hoặc Keystore bất kỳ không bao giờ làm app crash: hiện mã lỗi (chỉ loại lỗi, không có nội dung), giữ ô mật khẩu, ẩn lựa chọn vân tay đến hết phiên chạy của app. Khi có mục `bio`, màn hình khoá luôn có nút "Tắt mở khoá bằng vân tay" (xoá mục `bio`, không cần mật khẩu vì chỉ bớt đi một cách mở).
- Sai mật khẩu: sau 5 lần sai, khoá 30 giây; từ đó mỗi lần sai tiếp thì gấp đôi (tối đa 1 giờ). Bộ đếm và mốc thời gian lưu trong DataStore.
  - Bộ đếm được tăng và ghi xuống đĩa **trước** khi chạy Argon2id, và chỉ reset khi mở khoá thành công (bằng mật khẩu, vân tay hay recovery key), nên tắt app giữa chừng không lách được.
  - Thời gian khoá đo bằng `SystemClock.elapsedRealtime`, không bao giờ dùng giờ hệ thống (người dùng tự chỉnh được). Mốc lưu kèm `Settings.Global.BOOT_COUNT`; nếu máy đã khởi động lại (BOOT_COUNT khác, hoặc `elapsedRealtime` nhỏ hơn mốc) thì thời gian khoá được tính lại đủ từ đầu kể từ lúc đó: khởi động lại máy chỉ làm khoá lâu hơn.
  - Tính vào bộ đếm: mật khẩu ở màn hình khoá, mật khẩu cũ ở màn hình đổi mật khẩu (nếu không, người cầm máy đã mở khoá dò được mật khẩu qua màn hình đổi mật khẩu), mật khẩu nhập lại khi bật vân tay (6.3), mật khẩu nhập lại để hiện lại recovery key trong onboarding (4.1), mật khẩu app nhập lại trước mỗi backup thủ công và khi bật backup tự động (7.3), mật khẩu nhập lại khi tạo recovery key mới, bật/tắt "xoá sau 20 lần sai" và xoá toàn bộ dữ liệu (4.15), và mật khẩu nhập ở "Kiểm tra file backup" hoặc khi khôi phục, khi file mang salt của mật khẩu app hiện tại (7.4, 7.5; review 4b-3/4b-4 #13a). Không tính recovery key sai (256 bit, không dò được; lỗi gõ bị phát hiện trước khi dẫn xuất khoá), và recovery key vẫn dùng được khi đang bị khoá.
  - Kiểm tra khoá, tăng và ghi bộ đếm nằm trong một giao dịch DataStore duy nhất: hai lần thử song song (hai cửa sổ) đều bị tính. File bộ đếm hỏng được thay bằng trạng thái "đang bị khoá" (5 lần sai, mốc mới), không bao giờ về 0.
- Tuỳ chọn "Xoá toàn bộ dữ liệu sau 20 lần sai": mặc định TẮT, khi bật phải cảnh báo rõ.
  - **Hiện thực 3e-1 (2026-12-16).** Dùng chung bộ đếm ở trên. Chỉ **mật khẩu sai ở màn hình khoá** khi bộ đếm đã tới 20 mới gây
    xoá (cách xoá: 4.15). Mật khẩu sai ở các ô nhập lại trong app được đếm nhưng không bao giờ gây xoá; mật khẩu đúng, lần thử
    bị từ chối vì đang khoá, hay lần thử bị ngắt giữa chừng cũng không.
  - Bật và tắt đều phải nhập lại mật khẩu (tính vào bộ đếm).
  - Với thời gian khoá ở trên, gõ liên tục cũng mất ít nhất khoảng 9 giờ mới tới lần thứ 20.
- Không hiển thị bất kỳ thông tin nào về nhật ký (số bài, ngày viết gần nhất...).

### 4.3 Trang chính (Dòng thời gian)

- Danh sách bài, mới nhất trên cùng, nhóm theo tháng; dùng Paging 3.
- Thẻ bài: ngày, tiêu đề (hoặc dòng đầu nếu không có tiêu đề), 2 dòng trích, biểu tượng tâm trạng, tag, ảnh thu nhỏ đầu tiên, dấu "từ laptop" nếu `origin = desktop`. (Ảnh thu nhỏ và chip "Có ảnh": Giai đoạn 3a, mục 4.5 "Hiện thực 3a".)
- Nút nổi (FAB) viết bài mới; thanh lọc nhanh: Yêu thích, Có ảnh, theo tag.
- Thanh điều hướng dưới: Dòng thời gian · Lịch · Tìm kiếm · Thống kê · Cài đặt. Quyết định 2026-12-14 (`docs/design/android-ui.md` §0): thanh này chỉ
  có khi đã có Lịch, Tìm kiếm và Thống kê.
- **Hiện thực 3c (2026-12-16).** Thanh dưới có đủ 5 tab (từ 600 dp: dải bên trái), ẩn khi bàn phím mở. Dòng thời gian luôn ở
  đáy back stack, nên Back từ tab khác về "Nhật ký". Khi chưa khoá, tab giữ vị trí cuộn và ViewModel của nó. Khi khoá, mọi
  tab bị xoá, kể cả tab không hiện (mục 6.6). Thanh tiêu đề của dòng thời gian chỉ còn menu ⋮ (Quản lý tag, Thùng rác).

### 4.4 Trình soạn thảo

- Trường: tiêu đề, nội dung Markdown, ngày (cho phép chọn ngày trong quá khứ), tâm trạng 1–5, tag (gõ để tạo mới hoặc chọn tag có sẵn), ảnh, yêu thích.
- Thanh công cụ định dạng: đậm, nghiêng, tiêu đề, danh sách, checklist, trích dẫn, đường kẻ. Chuyển qua lại chế độ Sửa / Xem.
- **Tự lưu**: debounce 2 giây sau lần gõ cuối, gõ liên tục không nghỉ thì ít nhất mỗi 10 giây, và luôn lưu khi app vào nền (trước khi khoá). Không bao giờ mất chữ đã gõ.
  - **Khoá khi đang soạn (2026-12-16).** Khi khoá, màn soạn bị xoá ngay, trước bước lưu (mục 6.6). Chữ chưa lưu của nó (chỉ tiêu
    đề, nội dung, ngày, tâm trạng, yêu thích; không có ô nhập hay lịch sử hoàn tác) ở lại trong RAM tới khi bước lưu lúc khoá
    xong: lưu được thì bỏ khỏi RAM ngay; **lưu lỗi hoặc quá 2 giây thì không bỏ**, giữ trong ô chờ, thử lưu lại ngay sau khi mở
    khoá, và vẫn lỗi thì mở trình soạn với chữ đó kèm thông báo (giống desktop, mục 5.2). Ô chờ chỉ nằm trong RAM, không bao giờ
    ghi ra đĩa, nên app bị tắt hẳn trong lúc đó thì mất. Đây là sửa một lỗi mất dữ liệu có từ Giai đoạn 2b: màn soạn bị xoá kéo
    theo chữ gõ từ lần tự lưu gần nhất khi tắt màn hình lúc đang gõ.
  - **Chữ chờ không bao giờ ghi đè (chủ dự án quyết định 2026-12-16).** Nếu bài đã thay đổi (sửa, yêu thích, vào thùng rác, bị xoá)
    kể từ khi chữ vào ô chờ, chữ chờ được lưu thành **một bài mới cùng ngày**, tiêu đề "Bản khôi phục: <tiêu đề gốc>" (bài gốc
    không tiêu đề thì "Bản khôi phục"); bài gốc giữ nguyên, app báo **một lần** sau khi mở khoá, không hỏi. Nếu tiêu đề cũng vừa
    được gõ lại mà chưa lưu thì dùng tiêu đề đang gõ, để không mất nó. Bài mới giữ tâm trạng và dấu yêu thích của chữ chờ; tag ở
    lại bài gốc. Cách nhận biết: trình soạn nhớ nội dung bài mà nó đã đọc hay ghi (tiêu đề, chữ, ngày, tâm trạng, yêu thích) và so
    với CSDL, trong cùng transaction với lần ghi; không so `version`, vì thêm ảnh cũng làm nó tăng.
    Quy tắc này áp dụng cho mọi lần lưu của trình soạn, không chỉ lúc khoá.
    **Mẫu bài theo cùng quy tắc** (7b, 2026-12-17): mẫu đã đổi hay bị xoá kể từ lần trình soạn mẫu đọc hay ghi nó thì chữ thành **một mẫu mới**
    tên "Bản khôi phục: <tên gốc>"; mẫu gốc giữ nguyên, ô tên trong trình soạn chuyển sang tên mới. So tên và nội dung với CSDL trước mỗi lần ghi.
  - **Một bài mới chỉ có một id.** Id được gán ngay khi mở trình soạn cho bài mới (chưa ghi gì vào CSDL), nên mọi lần lưu, kể cả lần
    lưu lúc khoá bị ngắt sau 2 giây, đều vào cùng một bài. Mẫu bài cũng vậy.
  - Khoá đúng lúc trình soạn (hay màn xem bài, tag, thùng rác) đang hỏi CSDL thì lần hỏi đó bị bỏ, app không crash.
  - **CSDL lỗi (máy hết chỗ) không bao giờ làm app tắt hay mất chữ:** thêm/gỡ tag, yêu thích, thùng rác, quản lý tag không ghi được thì
    màn hình báo, chữ trong trình soạn giữ nguyên.
  - Rời trình soạn (bài hoặc mẫu) trước khi nội dung nạp xong thì không lưu gì; ô nhập chỉ hiện khi đã nạp.
  - Nửa emoji (surrogate lẻ, do app khác cắt khi chép) được lưu thành U+FFFD, đúng như SQLite trả lại, để lần lưu sau không tưởng là
    người khác sửa.
  - **Không lưu được** (máy hết chỗ, lỗi ghi): trình soạn báo rõ, giữ chữ và tự thử lại mỗi 10 giây, có nút "Thử lại"; rời đi thì
    phải xác nhận bỏ phần chữ đó.
  - Giới hạn đã biết: nếu app bị giết đột ngột (force-stop, hết pin, crash) khi chưa kịp vào nền, phần chữ gõ từ lần tự lưu gần nhất (tối đa 10 giây) có thể mất. App bị hệ thống giết khi đang ở nền thì không mất, vì đã lưu lúc `ON_STOP`. Khi khoá, việc lưu bị giới hạn 2 giây (mục 6.6); quá hạn thì chữ được giữ lại như trên.
  - Nội dung bài không bao giờ nằm trong `rememberSaveable`/SavedState: trình soạn thảo chỉ giữ id bài, Activity tạo lại thì nạp lại từ CSDL (bản tự lưu là nguồn sự thật).
- Hoàn tác / làm lại trong phiên sửa; đếm số từ (tiêu đề + nội dung, như cột `word_count`); chế độ tập trung (ẩn mọi thứ trừ văn bản).
- Chèn mẫu (template) khi tạo bài mới.
  - **Hiện thực 3d (2026-12-16).** Menu ⋮ của **bài mới** có "Chèn mẫu bài" khi đã có mẫu; nội dung mẫu vào chỗ con trỏ (thay
    phần đang chọn), hoàn tác được một lần. Bài đã có thì không có mục này.
  - App không kèm mẫu sẵn. Mẫu là tên và nội dung Markdown, soạn trong Cài đặt → Viết → Mẫu bài, xếp bằng nút lên/xuống.
  - Mẫu được bảo vệ như bài: chỉ nằm trong CSDL mã hoá (và trong backup), saved state chỉ giữ id, tự lưu và xử lý khoá khi đang
    soạn đúng như trên (cùng `Autosaver`), khoá app là mất khỏi RAM.
- Thêm ảnh bằng **Photo Picker** của hệ thống (không xin quyền đọc thư viện ảnh). Quy trình: đọc vào RAM → xoay theo EXIF → thu nhỏ cạnh dài tối đa 2560 px → nén lại JPEG/WebP (việc này tự loại bỏ toàn bộ EXIF, kể cả GPS) → mã hoá → ghi file. Tối đa 20 ảnh mỗi bài.
  - **Hiện thực 3a (2026-12-15).** Nút ảnh ở cuối thanh định dạng mở Photo Picker (`PickMultipleVisualMedia` với số chỗ
    còn lại, `PickVisualMedia` khi còn 1 chỗ; đủ 20 ảnh thì nút mờ) qua `PickerGate` loại OPEN: tự khoá không bao giờ
    được kéo dài khi hộp chọn đang mở, và kết quả trả về sau một lần khoá (kể cả khi đã mở khoá lại) bị bỏ, không thêm
    vào bài của phiên mới. Bài mới được tạo (lưu) trước ảnh đầu tiên. Mỗi ảnh, ngoài luồng chính (`AddPhotos`): đọc
    `content://` thẳng vào RAM, tối đa 64 MiB (kích thước nhà cung cấp báo chỉ là gợi ý để cấp đúng một mảng và từ chối
    sớm; mảng đệm bị xoá khi nới); ảnh không vừa bộ nhớ còn lại được báo là "quá lớn", app không crash; `ImageDecoder` kiểm header (mỗi cạnh ≤ 16384
    px, ≤ 100 megapixel, như desktop mục 5.2) rồi giải mã với kích thước đích (cạnh dài ≤ 2560, không phóng to),
    `ALLOCATOR_SOFTWARE`, tự xoay theo EXIF; nén lại JPEG chất lượng 85, hoặc WebP 85 (`WEBP_LOSSY` từ API 30, `WEBP` ở
    API 29) khi có điểm ảnh trong suốt; bộ nén không ghi EXIF, XMP hay GPS; gain map của ảnh Ultra HDR (Android 14 trở lên) bị bỏ trước khi nén, nếu không
    bộ nén sẽ ghi nó kèm một khối XMP. Mã hoá bằng `AttachmentFiles.write` trước
    khi chạm đĩa, rồi chèn dòng (`sha256` của bản đã nén lại, kích thước, rộng, cao). Không file tạm, không cache, không
    ảnh thu nhỏ nào trên đĩa; mảng bản rõ bị xoá ngay khi dùng xong, bitmap bị `eraseColor(0)` rồi `recycle()`.
  - **Khoá giữa chừng.** `SessionGuard` được kiểm trước mỗi lần đọc, giải mã, mã hoá, chèn và ngay trong transaction
    chèn. Khoá hoặc huỷ (rời trình soạn): dừng ngay, xoá bản rõ, xoá file đã ghi mà dòng chưa commit (`NonCancellable`);
    ảnh đã commit giữ nguyên. Lần chèn chạy `NonCancellable` để một dòng đã commit không bao giờ mất file. Dừng vì khoá
    thì để lại một thông báo chỉ trong RAM, hiện một lần ở dòng thời gian sau khi mở khoá ("Đã dừng thêm ảnh vì app
    khoá…"); rời trình soạn thì không báo. Mỗi ảnh đọc số ảnh của bài từ CSDL trước khi ghi file, nên CSDL của phiên
    (và bước dọn file mồ côi lúc mở) luôn đã chạy xong trước khi có file mới.
  - Dải ảnh trong trình soạn (dưới tag): "n/20 ảnh", ảnh thu nhỏ, nút "×" (hỏi lại bằng `SecureAlertDialog`, xoá vĩnh
    viễn), tiến trình "Đang thêm ảnh…", và lý do ảnh không thêm được (không đọc được, quá lớn, quá 20 ảnh, không lưu được,
    bài đã bị xoá) hay không bỏ được. Hộp hỏi nói rõ bỏ ảnh số mấy. Mỗi lúc chỉ mở một hộp chọn ảnh. Lỗi CSDL được báo,
    không làm app crash; không đọc được danh sách ảnh thì dải ảnh nói vậy kèm nút "Thử lại", không hiện "0/20 ảnh".
- Mọi ô nhập đặt cờ không cho bàn phím học nội dung (mục 9.1).

### 4.5 Xem bài

- Hiển thị Markdown đã render, lưới ảnh (bấm để xem to, vuốt để chuyển).
- Hành động: Sửa, Yêu thích, Xoá (vào thùng rác), Xuất bài này (Markdown, có cảnh báo "file xuất ra không được mã hoá"; cùng luồng
  với xuất cả nhật ký, mục 4.15). Không có PDF (chủ dự án, 2026-12-16).
- Không có nút "Chia sẻ" tới app khác ở bản 1.0.
- **Hiện thực 3a (2026-12-15).** Lưới ảnh 3 cột, ô vuông, sau nội dung bài. Bấm một ảnh mở route
  `PhotoViewer(entryId, index)` (chỉ mang id, không dữ liệu ảnh): `HorizontalPager` toàn màn hình, chụm hai ngón để
  phóng to (`transformable`), chỉ kéo được khi đã phóng to, chưa phóng to thì vuốt ngang chuyển ảnh. Ảnh chỉ được giải
  mã trong RAM (mục 6.6). Dòng thời gian (4.3): ảnh thu nhỏ 56 dp của ảnh đầu tiên (`position` nhỏ nhất, rồi `id`)
  trên thẻ bài, lấy bằng truy vấn con dùng `min()` để không sắp xếp gì (10.4); chip lọc "Có ảnh".
- **Ảnh hỏng (review phase-3a #1, N1).** File mất, bị sửa, bị cắt cụt hay không giải mã được thì ô ảnh hiện biểu tượng cảnh
  báo và "Không mở được ảnh này", khác với ô đang tải (6.4, 6.7); ảnh đó vẫn bỏ khỏi bài được. Lỗi tạm thời (hết bộ nhớ, lỗi
  đọc file hay CSDL) hiện "Chưa tải được ảnh" và nút "Thử lại", không nói ảnh hỏng, để không ai xoá nhầm ảnh còn tốt. Ô nhỏ
  chỉ có biểu tượng (ảnh hỏng) hoặc nút thử lại; TalkBack luôn đọc câu báo, đúng một lần. Mỗi lúc đọc và giải mã tối đa 2 ảnh, và chỉ nạp ảnh đang ở trên màn hình, để bài nhập vào có rất
  nhiều ảnh vẫn mở được; hết bộ nhớ khi giải mã một ảnh thì chỉ ảnh đó báo chưa tải được.

### 4.6 Lịch

- **Hiện thực 3c (2026-12-16).** Dấu dưới ngày: màu theo tâm trạng **trung bình làm tròn** của các bài có tâm trạng trong
  ngày; ngày chỉ có bài không tâm trạng thì dấu xám. Bấm ngày mở tấm dưới (`SecureBottomSheet`, cửa sổ riêng có FLAG_SECURE,
  mục 9.1) liệt kê bài và nút "Viết cho ngày này" (trình soạn mở bài mới mang ngày đó). Bài trong thùng rác không tính.
  Ngày đầu tuần chọn trong Cài đặt từ 3d (Thứ Hai, Thứ Bảy, Chủ Nhật); hộp chọn ngày của hệ thống vẫn theo ngôn ngữ máy.
- Lưới tháng, ngày có bài được đánh dấu (màu theo tâm trạng nếu có). Bấm ngày → danh sách bài của ngày đó, hoặc viết bài mới cho ngày đó.
- Ngày đầu tuần theo cài đặt (mặc định Thứ Hai).

### 4.7 Tìm kiếm

- Tìm toàn văn qua FTS5, bỏ dấu tiếng Việt; kết quả có đoạn trích, tô đậm từ khớp (`snippet()`).
- Bộ lọc: khoảng ngày, tag, tâm trạng, có ảnh, yêu thích.
- Không lưu lịch sử tìm kiếm.
- **Hiện thực 3b (2026-12-16).** Mở bằng tab "Tìm" (từ Giai đoạn 3c).
  - Tìm ngay khi gõ, sau khi ngừng gõ 200 ms; đổi bộ lọc thì tìm ngay; lần tìm mới huỷ lần cũ. Chỉ có bộ lọc, không có
    chữ, cũng tìm được. Quay lại từ một bài thì tìm lại, vì bài có thể vừa bị sửa hay xoá.
  - Bộ lọc, phải khớp tất cả: khoảng ngày (gồm cả hai đầu; chỉ chọn ngày đầu nghĩa là "từ ngày đó"), một tag, một mức
    tâm trạng, có ảnh, yêu thích.
  - Thứ tự: có chữ thì bài khớp nhất trước (`ORDER BY rank`, tức bm25, do chính FTS5 sắp xếp nên tiêu đề và đoạn trích
    chỉ được dựng cho các dòng trả về); chỉ có bộ lọc thì ngày mới nhất trước. Bài trong thùng rác không bao giờ ra.
  - Tối đa **200 bài** (quyết định 2026-12-16); còn nữa thì hiện "Chỉ hiện 200 bài đầu. Hãy lọc thêm."
  - Từ khớp được tô trong tiêu đề (`highlight()`) và trong đoạn trích khoảng 16 từ quanh chỗ khớp (`snippet()`), đã bỏ ký
    hiệu Markdown như thẻ ở dòng thời gian. Chữ gõ vào luôn là tham số, không bao giờ thành SQL hay cú pháp FTS5.
  - Chữ đang tìm và các bộ lọc (kể cả ngày đang chọn trong hộp chọn) được coi như nội dung bài: chỉ nằm trong ViewModel của
    màn này, không vào route, `rememberSaveable`, `SavedStateHandle`, đĩa hay log; khoá app là mất (6.6). Chỉ vị trí cuộn được lưu.
    Ô tìm dùng `ContentTextField` (bàn phím không học, 9.1); menu tâm trạng và hộp chọn ngày qua lớp bọc an toàn.

### 4.8 Ngày này năm xưa

Thẻ trên trang chính hiện các bài cùng ngày-tháng ở các năm trước; ẩn được trong Cài đặt.

Hiện thực 3c (2026-12-16): ở đầu dòng thời gian khi không có bộ lọc nào bật; mới nhất trước, 3 bài rồi "Xem thêm N bài". Bài
ngày 29/2 hiện vào 28/2 ở năm không nhuận. Không lấy bài trong thùng rác. Công tắc ẩn thẻ: Cài đặt → Viết (3d).

### 4.9 Thống kê

Tổng số bài, tổng số từ, chuỗi ngày viết liên tiếp (hiện tại và dài nhất), biểu đồ tâm trạng theo tuần/tháng, tag dùng nhiều nhất. Tính toàn bộ trên máy.

Hiện thực 3c (quyết định 2026-12-16):
- **Chuỗi ngày** tính theo ngày của bài (`entry_date`), không phải lúc gõ; "hôm nay" theo múi giờ của điện thoại. Hôm nay chưa
  viết thì chuỗi đến hôm qua vẫn còn. Bài đề ngày sau hôm nay và bài trong thùng rác không tính.
- **Biểu đồ tâm trạng:** mỗi cột là trung bình của mọi bài **có tâm trạng** trong kỳ (mỗi bài nặng như nhau), cho 12 tuần (từ
  ngày đầu tuần đã chọn trong Cài đặt) hoặc 12 tháng gần nhất; bài không có tâm trạng không tính; kỳ không có dữ liệu để trống, không phải số 0.
- Tối đa 8 tag dùng nhiều nhất. Mọi con số bỏ qua bài trong thùng rác.

### 4.10 Quản lý tag

Đổi tên, đổi màu, gộp hai tag, xoá tag (bài viết giữ nguyên). Tên tag gõ vào (tạo mới hay đổi tên) tối đa **64 ký tự** đếm sau NFC, như desktop (mục 5.4; chủ dự án, 2026-12-17): dài hơn thì báo ngay, chữ đang gõ còn nguyên. Tag dài hơn có từ trước vẫn gắn được vào bài (tìm theo cùng phép so tên của kho dữ liệu, mục 5.4); muốn đổi tên thì phải rút xuống 64 ký tự.

### 4.11 Thùng rác

Danh sách bài đã xoá kèm số ngày còn lại; Khôi phục / Xoá vĩnh viễn. Một worker hằng ngày xoá bài quá 30 ngày, nhưng chỉ chạy khi CSDL đang mở (ngay sau khi mở khoá).

Hiện thực (fix/trash-purge, 2026-12-15): bài quá 30 ngày biến khỏi danh sách thùng rác ngay khi qua hạn (truy vấn lọc
cùng mốc với việc dọn), không bao giờ hiện "Còn 0 ngày". Xoá hẳn chạy lúc mở CSDL (trước truy vấn đầu tiên) và mỗi giờ
khi CSDL đang mở, không bao giờ khi đã đóng (mục 3.1, 6.6); mỗi lượt, trong một transaction, lấy tên file ảnh của các bài
quá hạn rồi xoá dòng bài (kèm liên kết tag, dòng ảnh và dòng chỉ mục FTS5 qua cascade và trigger) và commit; sau đó mới
xoá đúng các file ảnh đó, không đụng file nào khác (lượt hằng giờ chạy giữa phiên). Lỗi giữa chừng chỉ để lại file mồ côi
cho bước dọn file mồ côi lúc mở CSDL (mục 7.5), bước này bị bỏ qua khi lượt xoá hẳn lúc mở báo bận, lần mở sau quét tiếp (Giai đoạn 3a). Bài có cờ đã xoá
mà không có ngày xoá (chỉ có thể đến từ bản sao lưu bị sửa tay) được coi là đã quá hạn. Khôi phục (Gộp hay Thay thế) bỏ
qua bài đã nằm thùng rác quá 30 ngày tính tới lúc khôi phục, cùng ảnh của chúng, và báo số bài bị bỏ qua; nút "Khôi phục"
trong thùng rác cũng không đưa về bài đã quá hạn. `PRAGMA secure_delete = ON` trên mọi kết nối (chủ dự án chọn, 7b, 2026-12-17; SQLCipher đóng gói cũng bật sẵn): trang bị
xoá được ghi đè bằng số 0. Chỉ mục FTS5 bật tuỳ chọn `secure-delete` của nó (đặt lúc mở CSDL, lưu trong chỉ mục; lần bật đầu chạy một `optimize`): xoá hay sửa bài
thì từ cũ ra khỏi chỉ mục ngay, không đợi gộp đoạn. Sau mỗi lần xoá hẳn (nút "Xoá vĩnh viễn" hay lượt dọn có xoá bài): `PRAGMA
wal_checkpoint(TRUNCATE)` để file WAL rỗng; bận hay CSDL vừa đóng vì khoá thì lần xoá sau thử lại (review 7b #1, #2).

### 4.12 Nhắc nhở

- Thông báo hằng ngày vào giờ chọn, dùng WorkManager (không cần quyền báo thức chính xác).
- Nội dung cố định, chung chung ("Đến giờ viết nhật ký"), `VISIBILITY_SECRET` trên màn hình khoá. Không chứa bất kỳ nội dung nhật ký nào, và không ngụ ý hôm nay đã viết hay chưa.
- **Hiện thực 3d (2026-12-16).**
  - Không dùng báo thức chính xác nên thông báo có thể trễ. Mỗi lần chỉ đặt lịch cho **một** lần nhắc kế tiếp; trễ quá **2 giờ**
    (ví dụ máy tắt) thì bỏ qua, chờ hôm sau. Có nhắc hay không tính theo giờ đã chọn của hôm nay (hoặc hôm qua, nếu vừa qua nửa
    đêm), không theo hạn ghi trong việc nền, nên lịch lỡ sai thì tự đúng lại ở lần chạy sau. Mở Cài đặt mà nhắc đang bật nhưng mất
    lịch thì đặt lại.
  - Vẫn nhắc cả khi hôm nay đã viết: muốn biết thì phải lưu điều đó ngoài CSDL mã hoá.
  - Bấm thông báo chỉ mở app như bấm icon (đang khoá thì ra màn hình khoá), không mang dữ liệu gì.
  - Quyền thông báo chỉ xin khi người dùng bật nhắc trong Cài đặt, không xin lúc thiết lập. Từ chối thì nhắc vẫn tắt, có nút mở
    cài đặt thông báo của Android.
  - `ReminderReceiver` (`BOOT_COMPLETED`, `TIME_SET`, `TIMEZONE_CHANGED`; không export) chỉ đặt lại lịch theo giờ đã chọn. Nó và
    `ReminderWorker` không chạm CSDL, keyfile, khoá hay phiên; có test quét mã nguồn và test chạy với chỉ phần nhắc nhở.

### 4.13 Backup & khôi phục

Tạo backup thủ công, bật backup tự động, kiểm tra một file backup, khôi phục. Chi tiết ở mục 7.

### 4.14 Thiết bị đã ghép đôi (chỉ flavor `full`)

Danh sách máy desktop (tên, ngày ghép, lần đồng bộ cuối), nút "Ghép đôi máy mới", "Nhận bài ngay", "Huỷ ghép đôi". Nút "Nhập file .pdpkg" có ở cả hai flavor: từ giai đoạn 5d nằm ở Cài đặt → Dữ liệu → "Nhập gói chuyển" (màn này chỉ có ở `full` và làm ở giai đoạn 6, khi đó thêm lối vào thứ hai). Chi tiết ở mục 8.

### 4.15 Cài đặt

| Nhóm | Mục |
| --- | --- |
| Bảo mật | Thời gian tự khoá (ngay lập tức / 30 giây / 1 phút / 5 phút, mặc định 30 giây); bật/tắt vân tay (bật phải nhập lại mật khẩu hiện tại, mục 6.3; tắt không cần); đổi mật khẩu; tạo recovery key mới; xoá dữ liệu sau N lần sai |
| Hiển thị | Giao diện sáng/tối/theo hệ thống (đã có từ đợt giao diện Android 2026-12: DataStore `ui_settings`, mục 3.5), cỡ chữ, ngày đầu tuần, ngôn ngữ (đã có: `LocaleManager`, API 33+; API 29–32 theo hệ thống, mục 1.4). Cỡ chữ và ngày đầu tuần: xem dưới bảng |
| Viết | Mẫu bài, tâm trạng bật/tắt, "Ngày này năm xưa" bật/tắt |
| Nhắc nhở | Bật/tắt, giờ nhắc |
| Dữ liệu | Backup & khôi phục, xuất Markdown (zip, không mã hoá, cảnh báo 2 bước), xoá toàn bộ dữ liệu (nhập mật khẩu để xác nhận) |
| Riêng tư | Cảnh báo khi phát hiện dịch vụ trợ năng (accessibility) bên thứ ba đang bật; mẹo dùng Private Space của Android để ẩn app |
| Giới thiệu | Phiên bản, giấy phép mã nguồn mở, mô tả ngắn cách app bảo vệ dữ liệu |

Hiện thực 3e-1 (2026-12-16), nhóm Bảo mật và "Xoá toàn bộ dữ liệu":
- **Thời gian tự khoá:** đúng 4 mức, dài nhất 5 phút, không có "Không bao giờ". "Ngay lập tức" khoá cả khi app vừa mở hộp chọn
  của Android (không gia hạn, mục 7.3), nên khi đó không thêm được ảnh, không sao lưu hay xuất ra file, không chọn được file để khôi
  phục hay nhập; app cảnh báo điều này trước khi nhận lựa chọn.
- **Xoá toàn bộ dữ liệu:** nhập lại mật khẩu (tính vào bộ đếm 4.2), rồi một câu hỏi cuối. Thứ tự:
  1. khoá app (lưu, đóng CSDL, xoá DEK), rồi ghi dấu `wipe_pending` (fsync; máy đầy thì dọn cache và thử lại một lần);
  2. xoá keyfile (`.tmp`, `.prev`, rồi `keyfile.json` sau cùng). Lỗi tới đây thì **không có gì bị xoá**: gỡ dấu, màn hình khoá báo;
  3. khoá lần nữa (một lần mở khoá đang chạy không được mở lại CSDL), bỏ chữ đang chờ lưu (4.4);
  4. huỷ mọi việc WorkManager (sao lưu tự động, nhắc nhở) và xoá bản ghi của chúng, xoá bản sao DEK của backup tự động, chờ backup
     đang chạy dừng (quá 10 giây thì coi là lỗi, để "Thử lại": backup cần quyền thư mục để dọn tài liệu dở);
  5. xoá CSDL, thư mục ảnh, KEK_bio;
  6. xoá mọi cài đặt ngoài CSDL (giao diện, giờ nhắc, tự khoá, bộ đếm lần sai, ngôn ngữ của app), cache, quyền giữ tới các thư mục
     đã chọn, thông báo và kênh thông báo;
  7. gỡ dấu, vào màn giới thiệu như mới cài.
  Lỗi từ bước 3 trở đi: giữ dấu, hiện "Thử lại"; app bị tắt thì lần mở sau làm nốt (4.1). Màn mà Android khôi phục sau khi giết app
  (màn khoá, màn đang xoá) không được thắng trạng thái trên đĩa: app chuyển tới đúng màn của bảng 4.1.
- Từ lúc tệp khoá bị xoá, một lượt sửa keyfile đang chạy dở không ghi lại được nó (chỉ thiết lập mới được tạo keyfile).
- Giới hạn đã biết: CSDL của WorkManager có thể còn mốc thời gian cũ trong trang trống (T1, như mục 3.5), không có nội dung.
- File backup ở thư mục người dùng chọn **không** bị xoá; app nói rõ trước khi xoá. Quyền hiện thông báo đã cấp thì app không tự
  trả lại được.

Hiện thực 3e-2 (2026-12-16), xuất Markdown, nhóm Riêng tư và Giới thiệu:
- **Xuất Markdown là nơi duy nhất bản rõ được ghi ra ngoài app** (ngoại lệ của quy tắc "không ghi bản rõ ra đĩa", chủ dự án duyệt
  2026-12-16). Phạm vi ngoại lệ: chỉ ghi **luồng thẳng** vào tài liệu người dùng vừa chọn bằng `ACTION_CREATE_DOCUMENT`, từng bài
  một, từng ảnh một (ảnh giải mã trong RAM, ghi xong thì xoá mảng). Không có tệp tạm, cache hay tệp nào trong thư mục app; có test
  so danh sách tệp của app trước và sau khi xuất.
- **Trước khi xuất:** cảnh báo, nhập lại mật khẩu (tính vào bộ đếm 4.2, dùng một lần), một câu hỏi cuối, rồi mới mở hộp chọn nơi lưu.
- **Nội dung:** một file ZIP; mỗi bài một file `<ngày>-<tiêu đề không dấu>.md` (trùng tên thì thêm `-2`, `-3`), đầu file là khối
  YAML `date`, `title`, `mood`, `favorite`, `tags` (trường chưa đặt thì bỏ), chuỗi luôn trong ngoặc kép và đã thoát ký tự để tiêu đề
  hay tag không thêm được trường. Ảnh ở `photos/`. Ảnh mất hoặc hỏng được đếm, ghi rõ trong bài và báo cho người dùng, phần còn lại
  vẫn xuất. Chữ do app thêm vào file (tên trường, `[photo 1: lost]`) là định dạng cố định bằng tiếng Anh, không theo ngôn ngữ của app.
  Không gồm thùng rác, mẫu bài, `id` và thời điểm sửa. Không khôi phục lại vào app được.
- **Xuất một bài** (4.5): một file `.md`; có ảnh thì là ZIP như trên. Tên file gợi ý chỉ có ngày xuất, không có tiêu đề.
- **App khoá, rời màn hình hay lỗi giữa chừng:** dừng ở lần ghi kế tiếp và xoá tài liệu dở. Trước khi ghi, app ghi dấu
  `export_pending` (URI, tên file, đã bắt đầu ghi hay chưa; trong `settings_secure`, không có nội dung); tiến trình bị giết thì lần mở
  khoá sau xoá tài liệu dở và báo một lần. File có sẵn mà người dùng chọn ghi đè không bị xoá khi chưa bắt đầu ghi. Không xoá được thì
  báo tên file để người dùng tự xoá, kể cả khi người dùng đã bấm Huỷ hay rời màn hình (review phase-3e-2 #1). Đã ghi mà lúc xoá không còn
  thấy file thì **không** nói là đã xoá: file có thể còn trên thẻ nhớ hay USB vừa rút ra (#2). Dấu được gỡ là điểm hoàn tất: từ đó tài
  liệu không bao giờ bị app xoá. Bấm Huỷ thì phải dọn xong mới bắt đầu lượt khác được.
- **Giới hạn đã biết của việc xuất:** (a) file được nhận theo URI: app bị giết khi đang xuất, người dùng tự xoá file dở rồi đặt một file khác
  cùng tên vào đúng chỗ đó trước lần mở khoá sau thì file mới bị xoá; (b) máy mất điện ngay sau "Đã xuất" có thể làm dấu cũ sống lại
  (WAL, `synchronous = normal`), lần mở khoá sau xoá bản vừa xuất; (c) file đã xuất không bị "Xoá toàn bộ dữ liệu" đụng tới: màn xoá
  nói rõ điều này; (d) lời báo về file dở nằm trong RAM: app bị giết trước khi người dùng đọc thì không báo lại.
- **Cảnh báo trợ năng:** Cài đặt liệt kê từng dịch vụ trợ năng của **app khác** đang bật, gồm tên và tên gói (không tính dịch vụ có sẵn trên máy, kể cả
  đã cập nhật), đọc lại mỗi lần app quay về. "Tôi tin app này" ẩn cảnh báo của đúng dịch vụ đó (`accessibility_trusted` trong
  `settings_secure`, không vào backup). Hai màn hiện khoá khôi phục (thiết lập lần đầu, tạo khoá mới) luôn nêu tên **mọi** dịch vụ như
  vậy, kể cả dịch vụ đã tin. Chỉ cảnh báo, không chặn. Giới hạn: Android 10–13 không trả về dịch vụ khai loại phản hồi bằng 0, nên
  một app cố tình làm vậy không bị nêu tên ở các bản đó.
- **Không gian riêng tư:** chỉ là hướng dẫn, hiện từ Android 15; nói rõ khi nó khoá thì nhắc viết và sao lưu tự động không chạy, và app
  cài trong đó là một nhật ký mới.
- **Giấy phép:** danh sách viết tay trong `ui/settings/OpenSource.kt`, văn bản trong `res/raw/`, không thêm thư viện. Test báo lỗi khi
  một thư viện khai trong `build.gradle.kts` chưa có trong danh sách; thư viện kéo theo (Okio, Stately, ...) test không thấy được, phải
  đối chiếu bằng `:androidApp:dependencies` khi đổi phiên bản.

Hiện thực 3d (2026-12-16), các nhóm Hiển thị, Viết, Nhắc nhở:
- **Cỡ chữ** 5 mức 85, 100, 115, 130, 150 %, **nhân** với cỡ chữ của máy, tối đa 200 %. Chỉ áp dụng sau khi mở khoá: cài đặt nằm
  trong CSDL mã hoá, nên màn hình khoá dùng cỡ chữ của máy.
- **Ngày đầu tuần** Thứ Hai (mặc định), Thứ Bảy hoặc Chủ Nhật, cho lịch và biểu đồ tuần.
- **Tắt tâm trạng** thì ẩn ở mọi nơi (trình soạn, thẻ, xem bài, bộ lọc, lịch, thống kê); tâm trạng đã ghi vẫn giữ nguyên, bật lại
  là thấy.
- Các cài đặt này nằm trong `settings_secure` với đúng khoá và giá trị của mục 7.1, đọc sau khi mở khoá, về mặc định khi khoá.
  Backup mang theo chúng từ 3e-2 (mục 7.1, 7.5).

### 4.16 Yêu cầu phi chức năng

- Mở app đến màn hình khoá: dưới 1 giây. Mở khoá bằng mật khẩu: tối đa 1,5 giây, với tham số của mục 6.1 (Argon2id).
- Cuộn mượt với 5.000 bài; tìm kiếm dưới 300 ms với 10.000 bài.
- Hoạt động đầy đủ khi bật chế độ máy bay.
- Hỗ trợ TalkBack, cỡ chữ hệ thống lớn, vùng bấm tối thiểu 48 dp.

## 5. App desktop (Windows .exe)

App desktop chỉ là "hộp thư đi": viết bài bằng bàn phím laptop, giữ bản nháp đã mã hoá, gửi sang điện thoại rồi huỷ. Laptop cố ý **không** giữ lịch sử nhật ký, để nếu laptop bị lộ thì chỉ mất các bản nháp chưa gửi.

### 5.1 Thiết lập lần đầu

1. Tạo mật khẩu desktop (riêng, không bắt buộc giống mật khẩu điện thoại), cùng quy tắc độ mạnh như mục 4.1.
2. Sinh **danh tính thiết bị**: cặp khoá X25519 tĩnh và `device_id` (UUIDv7). Khoá bí mật được mã hoá bằng DEK của desktop (mục 6.5).
3. Đặt tên máy (mặc định là tên máy tính), tên này hiện trên điện thoại khi ghép đôi.
4. Tuỳ chọn "Nhớ mật khẩu trên tài khoản Windows này" (bọc khoá bằng Windows DPAPI). Mặc định TẮT. Khi bật phải ghi rõ: ai đăng nhập được Windows của bạn thì mở được app.

**Không có recovery key trên desktop** (quyết định giai đoạn 5b): quên mật khẩu desktop là mất các bản nháp chưa gửi (nhật ký trên điện thoại không bị ảnh hưởng). Màn hình thiết lập hiện cảnh báo này ở đầu, trước ô mật khẩu.

**Luật mật khẩu (5c).** Tối thiểu 10 ký tự (đếm code point trên byte UTF-8 sau NFC của `Password`, không tạo thêm `String`, review 5b #7b) **và** điểm zxcvbn ≥ 3; tên máy và tên app ("nhật ký", "privatediary"…) được đưa vào zxcvbn như từ yếu. Luật này được kiểm ở **lõi** (`DesktopVault.setup`, `changePassword`, xuất gói), không chỉ ở giao diện: mật khẩu yếu bị từ chối trước khi đếm lần thử hay ghi gì. zxcvbn cần chuỗi đã gõ (giới hạn 6.6); kết quả của nó được xoá ngay sau khi đọc điểm.

**"Nhớ mật khẩu trên tài khoản Windows này" (5c).** Mặc định TẮT; khi bật, màn hình ghi: ai đăng nhập được tài khoản Windows này thì mở được app mà không cần mật khẩu. Định dạng ở mục 6.5.
- Mở bằng tài khoản Windows là một nút bấm riêng trên màn hình khoá, **không bao giờ tự động** (lúc khởi động hay sau khi tự khoá). Không chạy KDF, không tính vào bộ đếm sai, dùng được cả khi đang bị khoá do sai nhiều lần; thành công thì reset bộ đếm như mọi lần mở khoá.
- Bật lúc thiết lập: không hỏi lại mật khẩu (vừa gõ trong cùng màn hình). Bật sau này (Cài đặt): phải nhập mật khẩu hiện tại, có tính vào bộ đếm (như bật vân tay, mục 6.3). Tắt: không cần mật khẩu, làm được cả từ màn hình khoá.
- Windows từ chối (đổi máy, đổi tài khoản, mật khẩu Windows bị quản trị viên đặt lại): hiện mã lỗi Win32, giữ mục `dpapi`, mật khẩu vẫn dùng được, có nút tắt. Đổi mật khẩu desktop giữ nguyên mục `dpapi` (bọc cùng DEK).

### 5.2 Giao diện và trình soạn thảo

- Bố cục (5c, `docs/design/desktop-ui.md` mục 5): ba cột, thanh điều hướng (thu thành dải icon 64 dp khi cửa sổ hẹp hơn 1100 dp), danh sách outbox (lọc Tất cả / Sẵn sàng gửi, nhóm theo tháng của ngày viết, mới nhất trước) và trình soạn thảo. Cửa sổ nhỏ nhất 960×600 dp.
- Trình soạn thảo có đủ trường như mục 4.4: tiêu đề, Markdown, ngày, tâm trạng, tag (nhập tự do; điện thoại tự ghép với tag có sẵn theo tên, không phân biệt hoa thường), ảnh (kéo thả hoặc chọn file; xử lý xoay, thu nhỏ, bỏ EXIF như Android).
- Phím tắt: `Ctrl+N` bài mới, `Ctrl+S` lưu, `Ctrl+B/I` đậm/nghiêng, `Ctrl+Enter` đánh dấu Sẵn sàng gửi, `Ctrl+L` khoá app, `F11` chế độ tập trung toàn màn hình.
- Tự lưu (đã mã hoá) 2 giây sau lần gõ cuối và khi khoá app. Lưu lỗi lúc khoá thì giữ chữ và thử lại sau khi mở khoá; Android làm giống vậy từ 2026-12-16 (mục 4.4). Chữ giữ lại không bao giờ được ghi đè bản nháp đã thay đổi từ lúc đó: quy tắc "Bản khôi phục" của mục 4.4 áp dụng cho cả hai app. Trên desktop chữ giữ lại được đưa vào trình soạn ngay khi mở khoá, trước khi người dùng mở được bản nháp nào, nên bình thường không có xung đột; bản nháp của chữ đó không còn (outbox mới) thì chữ thành "Bản khôi phục: ..." và báo. Trường hợp bước lưu lúc khoá kéo dài tới sau lần mở khoá kế tiếp (kể cả khi nó xong lúc app đã khoá lại) thì chữ đó **không đi qua trình soạn** mà được ghi thẳng vào outbox: bản nháp của nó chưa đổi và không đang mở thì lưu vào chính nó; đã đổi, đang mở hay không còn thì thành một bản nháp mới "Bản khôi phục: ..." và báo (tag và ảnh ở lại bản gốc khi bản gốc còn); bản nháp mà người dùng đã huỷ từ lúc mở khoá thì bỏ chữ. Chưa ghi được thì giữ trong RAM, báo, thử lại ở lần khoá sau, và đóng cửa sổ thì hỏi. Chữ của nhiều lần khoá được giữ riêng từng phần, không phần nào thay chỗ phần khác.
- Bộ đếm từ, xem trước Markdown.

**Hiện thực (5c).**
- Phím tắt bắt ở cấp cửa sổ (chạy dù ô nào đang có focus). `Ctrl+Enter` lưu rồi chuyển Nháp ↔ Sẵn sàng. `F11` bật/tắt chế độ tập trung (toàn màn hình, chỉ còn tiêu đề và nội dung, focus vào ô nội dung); `Esc` thoát.
- Bản nháp mới chỉ được tạo trong outbox ở lần lưu đầu (một lần duy nhất, kể cả khi tự lưu và bước lưu lúc khoá chạy cùng lúc). Ngoài tự lưu 2 giây, bản nháp còn được lưu khi bấm `Ctrl+S`, trước khi mở bản nháp khác và trong bước lưu khi khoá (mục 5.5). Bản nháp mà điện thoại sẽ từ chối (ví dụ tag có ký tự ẩn) không được lưu: màn hình báo "Không lưu được" (cả trong chế độ tập trung) và giữ nguyên chữ. Khi đó app **không rời bài** (3f-1, review phase-3f-1 #2): bấm bài khác hay `Ctrl+N` thì ở lại và báo. Chữ gõ thêm trong lúc đang lưu hay đang nạp bài kia cũng được lưu trước khi rời. Đóng cửa sổ khi có chữ chỉ còn trong RAM (bài không lưu được, chữ mà lần khoá trước chưa lưu được, hay ổ đĩa không trả lời trong 3 giây) thì hỏi "Đóng và bỏ chữ chưa lưu?", ở màn hình chính lẫn màn hình khoá; bấm X lần nữa không phải là đồng ý. Bản nháp mới chưa lưu được lần nào vẫn huỷ được. Đóng cửa sổ khi còn việc xoá đã xác nhận mà chưa làm xong (huỷ bài, "Đánh dấu đã gửi", bỏ ảnh, xoá file gói; chúng chỉ nằm trong RAM) cũng hỏi: "Đóng khi việc xoá chưa xong?", nêu số việc còn lại (đóng thì chúng vẫn còn trong outbox, mở lại app và xoá lại) và đường dẫn các file gói cần tự xoá (review 7e-D, 2026-12-18).
- Xem trước Markdown giống Android (4.5): không tải gì từ mạng (ảnh từ Internet hiện khung "không tải"), liên kết chỉ mở khi bấm và chỉ với http(s).
- Ảnh: kéo thả từ Explorer hoặc chọn file → đọc vào RAM (tối đa 64 MiB) → Skia (có sẵn trong Compose Desktop, không thêm thư viện) giải mã và đọc hướng EXIF (`Codec.encodedOrigin`) → xoay thẳng → thu nhỏ cạnh dài còn 2560 px → nén lại JPEG chất lượng 85, hoặc WebP nếu ảnh có vùng trong suốt. Bộ mã hoá của Skia không ghi EXIF, XMP, GPS hay colour profile. Giới hạn nguồn: mỗi cạnh ≤ 16384 px, ≤ 100 megapixel. Bản rõ được xoá khỏi mảng ngay khi outbox đã mã hoá xong; ảnh thu nhỏ chỉ nằm trong RAM. **Bỏ ảnh và khoá app** (như "Huỷ và khoá app", mục 5.3): bấm "Bỏ" thì ảnh rời khung soạn thảo và ảnh thu nhỏ ngay; việc bỏ chờ dưới dạng (UUID bài, UUID ảnh), không có nội dung; ảnh đang chờ bỏ không hiện lại (mở bài, mở lại sau khi mở khoá, thêm ảnh khác). Bước lưu lúc khoá làm nốt việc bỏ trước khi lưu chữ; lỗi thì giữ qua lúc khoá và thử lại ngay sau khi mở khoá; vẫn lỗi thì ảnh hiện lại kèm thông báo "Chưa bỏ được ảnh" (không tự ẩn). File bản nháp đã ghi không còn ảnh là ảnh đã bị bỏ: xoá file ảnh lỗi thì outbox ghi vào danh sách dọn rác, xoá lại ở lần huỷ sau, khi đóng outbox và lần mở sau.
- Tag gõ tự do (Enter hoặc dấu phẩy để thêm), không trùng (không phân biệt hoa thường); tâm trạng 1–5; yêu thích; ngày chọn bằng date picker.
- Danh sách outbox (5c, `docs/design/desktop-ui.md` mục 5): mỗi dòng có ngày, tiêu đề, trích đoạn (đầu nội dung đã bỏ ký hiệu Markdown, tối đa 160 ký tự, `DraftExcerpt`), trạng thái, số ảnh, tag và số từ (tiêu đề + nội dung, cách đếm như trình soạn thảo). Các giá trị này tính từ nội dung vốn đã giải mã khi liệt kê, chỉ nằm trong RAM và bị bỏ khi khoá; `toString` của `DraftSummary` không in tiêu đề, trích đoạn hay tag. Định dạng outbox không đổi.
- Khi khoá (5c, review phase-5c-ui #1): màn hình chính bị bỏ ngay (danh sách bài với tiêu đề, trích đoạn, tag; hộp thoại xuất gói và "Đánh dấu đã gửi"; ảnh thu nhỏ; biên nhận xuất gói). Bài đang mở được lưu (mã hoá như mọi lần lưu) ở bước lưu của việc khoá, trước khi outbox đóng, rồi mới bị bỏ; app chỉ giữ `item_id` của nó (UUID, không có nội dung) để mở lại sau khi mở khoá, đọc lại từ outbox; bài không còn (đã huỷ, đã đánh dấu gửi) thì không mở bài nào. "Bỏ" nghĩa là bỏ mọi tham chiếu tới dữ liệu đó để bộ thu gom rác của JVM thu hồi: JVM không bảo đảm xoá trắng chuỗi (`String`) trong heap, nên bản sao có thể còn trong RAM cho tới khi bị ghi đè (T8, ngoài phạm vi). **Ngoại lệ:** nếu bước lưu lúc khoá thất bại (outbox từ chối, lỗi đĩa), chữ đang gõ **không** bị bỏ mà được giữ trong RAM (không bao giờ ghi bản rõ ra đĩa) cho tới lần mở khoá sau, khi app thử lưu lại; vẫn lỗi thì chữ ở lại trong khung soạn thảo, đánh dấu chưa lưu, kèm dải thông báo không tự ẩn. Không chữ nào đã gõ bị mất vì app tự khoá.
- Chuỗi giao diện ở `desktopApp/src/jvmMain/resources/i18n/strings_vi.properties` (mặc định) và `strings_en.properties` (`ResourceBundle` của JDK).

### 5.3 Outbox và vòng đời bản nháp

| Trạng thái | Ý nghĩa | Chuyển sang |
| --- | --- | --- |
| Nháp | Đang viết, sửa được | Sẵn sàng (người dùng bấm) |
| Sẵn sàng | Sẽ gửi ở lần đồng bộ tới, vẫn sửa được | Đã gửi (khi điện thoại xác nhận ACK) |
| Đã gửi | Điện thoại đã lưu vào CSDL | Bị huỷ ngay sau ACK (crypto-shredding) |

- Mỗi bản nháp là một file `outbox/<item_id>.bin` (nội dung) mã hoá bằng khoá riêng 32 B của bản nháp đó. Mỗi ảnh của bản nháp là một file riêng `outbox/<item_id>.<att_id>.bin`, mã hoá bằng **cùng khoá** đó (quyết định 5b: một bản nháp 20 ảnh không phải nằm trọn trong RAM). Mất khoá là mọi file của bản nháp đều không đọc được nữa. Định dạng ở mục 6.5.
- Khoá của từng bản nháp nằm trong `outbox/index.bin`, file này mã hoá bằng DEK desktop.
- Trên đĩa chỉ lưu hai trạng thái Nháp và Sẵn sàng (trong `index.bin`). "Đã gửi" không được lưu: đánh dấu đã gửi là huỷ ngay.
- **Huỷ bản nháp** = xoá khoá của nó khỏi `index.bin` (ghi `index.bin.tmp` → fsync → đổi tên đè lên `index.bin`, atomic) và xoá khoá khỏi RAM, sau đó xoá các file `.bin`. Trên ổ SSD không thể ghi đè đáng tin cậy, nên bảo đảm nhờ việc khoá đã mất. Vì vậy `index.bin` đã ghi xong là bài đã bị huỷ: xoá file lỗi (file đang bị khoá, lỗi đĩa) không phải là huỷ thất bại và không báo người dùng; outbox giữ id của bài (chỉ UUID, không đường dẫn, không ghi log) trong danh sách dọn rác, xoá lại ở lần huỷ sau, khi đóng outbox (khoá app) và lần mở sau. `index.bin` **không** có bản `.prev` (khác keyfile): một `.prev` sẽ giữ lại khoá của bản nháp vừa huỷ.
- **Huỷ và khoá app:** đã xác nhận huỷ thì bài bị huỷ hẳn, kể cả khi app khoá ngay sau đó: khung soạn thảo bỏ bài ngay khi người dùng xác nhận, và từ lúc đó tới khi outbox huỷ xong bài không hiện trong danh sách, không mở được (kể cả mở lại sau khi mở khoá); bước lưu lúc khoá (mục 5.2) làm nốt việc huỷ còn dở và không bao giờ ghi lại bài đã huỷ. Việc huỷ lỗi loại gì thì bước lưu cũng vẫn ghi chữ đang gõ của bài khác (bài lỗi được giữ id như lỗi đĩa). Nếu huỷ thất bại (lỗi ghi đĩa) thì giữ id của bài (chỉ UUID, không có nội dung) qua lúc khoá và thử lại ngay sau khi mở khoá; vẫn lỗi thì báo người dùng ("Chưa huỷ được bài") và bài hiện lại trong danh sách.
- **Giới hạn đã biết (review fix-discard-during-lock #4):** khi lệnh khoá app tới từ luồng khác (Win+L, hết giờ rảnh, máy ngủ) trùng với cú bấm "Huỷ" của hộp "Huỷ bản nháp?" trong khoảng vài micro giây, lần huỷ có thể không được làm mà không báo gì: bài còn trên đĩa với nội dung lần lưu trước (chữ gõ sau đó bị bỏ, vì người dùng đã chọn huỷ) và hiện lại trong danh sách sau khi mở khoá. Tương tự, một lần huỷ lỗi đĩa đúng lúc đó có thể không có thông báo "Chưa huỷ được bài", nhưng bài vẫn hiện lại trong danh sách. Không sửa: chặn hẳn cần một khoá chung giữa luồng giao diện và bước lưu lúc khoá; người dùng thấy bài còn trong danh sách và huỷ lại.
- Thứ tự ghi, để tắt máy đột ngột ở bất kỳ bước nào cũng không mất bản nháp đã lưu (mỗi lần ghi đều atomic): tạo bản nháp = file bản nháp rồi `index.bin`; huỷ = `index.bin` rồi các file; thêm ảnh = file ảnh rồi file bản nháp; bỏ ảnh = file bản nháp rồi file ảnh. Lần mở sau xoá file `.tmp`, file không còn khoá trong `index.bin` và file ảnh mà bản nháp không liệt kê. Bản nháp còn khoá nhưng file hỏng hoặc mất thì hiện là "bị hỏng" và chỉ huỷ được.
- Khi lưu, bản nháp được kiểm bằng đúng luật item của `.pdpkg` (`PackageWriter.checkItem`, mục 5.4), nên không lưu được bản nháp mà điện thoại sẽ từ chối. Giới hạn: 10 000 bản nháp; mỗi bản nháp 20 ảnh (JPEG/WebP, mỗi ảnh tối đa 32 MiB, cạnh 1–16384 px), 50 tag (mục 5.4) và JSON tối đa 16 MiB.
- `item_id` chính là `entries.id` trên điện thoại, nên gửi lại nhiều lần vẫn an toàn.
- **Giới hạn đã biết:** trên SSD, các bản cũ của `index.bin` (trước lần huỷ) có thể còn trong các khối chưa bị ghi đè. Chúng vẫn chứa khoá của bản nháp đã huỷ, mã hoá bằng DEK_desktop: người vừa khôi phục được dữ liệu cũ của SSD vừa biết mật khẩu desktop thì đọc được bản nháp đã huỷ. Giảm thiểu: BitLocker / Device Encryption (mục 9.2).
- **Đổi tên bền trên Windows (5c, review 5b #4):** Windows không fsync được thư mục, nên mọi lần đổi tên của outbox, `attempts.json` và `desktop_keyfile.json` đi qua `MoveFileExW(MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH)` (hàm chỉ trả về khi việc đổi tên đã xuống đĩa). Keyfile đi qua tham số `FileRename` tuỳ chọn của `GuardedFileStore` (mặc định giữ `Files.move` như cũ; Android không đổi).
- **Giới hạn đã biết:** file bản nháp không gắn với một số phiên bản trong `index.bin`, nên người **ghi** được thư mục dữ liệu có thể đặt lại một bản cũ của chính file đó (rollback không bị phát hiện). Người đó vốn cũng xoá được file. Chặn hẳn cần đổi định dạng (`revision` trong `index.bin` và trong AD), để phiên bản định dạng sau (review 5b #9).

### 5.4 Gửi bằng file (dự phòng, không cần mạng)

- Nút "Xuất gói .pdpkg": gom mọi bài ở trạng thái Sẵn sàng vào một file.
- **Chưa ghép đôi:** gói mã hoá bằng "mật khẩu chuyển giao" người dùng nhập mỗi lần (Argon2id, mục 6.1).
- **Đã ghép đôi:** gói mã hoá tới khoá công khai X25519 của điện thoại (`crypto_box_seal` bọc khoá của gói), nên chỉ đúng điện thoại đó mở được, không cần gõ mật khẩu.
- File chuyển qua kênh nào cũng được (USB, Google Drive, Telegram), vì đã mã hoá đầu-cuối.
- Điện thoại nhập gói → hiện danh sách bài để xác nhận → lưu. Danh sách xác nhận lấy từ lượt 1 (`verify`): mỗi item một dòng (`item_id`, `entry_date`, tiêu đề cắt còn 80 ký tự, số tag, số ảnh), giữ trong RAM và chỉ trả về sau `TAG_FINAL`, không byte thừa và mọi kiểm tra đạt; gói hỏng không lộ dòng nào. Lượt 2 (`read`, ghi vào CSDL) chỉ chạy sau khi người dùng bấm xác nhận, và phải đọc đúng nội dung lượt 1 đã thấy: lượt 1 giữ SHA-256 của `manifest.json` và của từng dòng `items.jsonl`, lượt 2 so từng cái, khác thì từ chối và `abort` (bên gửi biết PK nên tạo được luồng thứ hai dưới cùng header; file trên Drive có thể bị thay giữa hai lượt). Tối đa 10 000 item mỗi gói (cận bộ nhớ của danh sách), writer cũng từ chối gói lớn hơn. Khác với đồng bộ LAN, laptop không nhận được ACK, nên người dùng tự bấm "Đánh dấu đã gửi" trên laptop (có hỏi xác nhận).
- **Xuất trên desktop (giai đoạn 5b).** Chỉ kiểu mật khẩu chuyển giao; kiểu tới điện thoại đã ghép đôi làm ở giai đoạn 6. Gói gồm mọi bài Sẵn sàng, Argon2id với tham số desktop (256 MiB, ops 3). Mật khẩu chuyển giao theo **cùng luật với mật khẩu chính** (mục 4.1, 5.1): tối thiểu 10 ký tự đếm sau chuẩn hoá NFC và điểm zxcvbn ≥ 3 (từ 5c, kiểm cả ở lõi lẫn màn hình xuất gói; tên máy tính là từ yếu). Lý do: gói đi qua kênh không tin cậy (USB, Google Drive, Telegram), ai lấy được file đều dò mật khẩu ngoại tuyến không giới hạn, không có bộ đếm sai nào chặn được; Argon2id chỉ làm chậm mỗi lần thử, nên độ mạnh mật khẩu là hàng rào chính. Gói được ghi vào `<tên>.part` (tạo mới; đã có file `.part` thì từ chối như file đích đã có), fsync rồi đổi tên; không bao giờ ghi đè file đã có; lỗi giữa chừng thì xoá `.part`. Ảnh được giải mã từng cái một trong RAM và xoá ngay sau khi writer đọc xong. Mỗi lần xuất trả về một biên nhận (`item_id` và số phiên bản `revision` của từng bài; `revision` tăng mỗi lần sửa nội dung hoặc ảnh). "Đánh dấu đã gửi" có hai bước: bước hỏi liệt kê bài sẽ huỷ, bài đã sửa hoặc chuyển về Nháp sau khi xuất (được giữ lại) và bài không còn nữa; bước xác nhận chỉ dùng được một lần, chỉ trên đúng outbox đó, và chỉ huỷ bài vẫn Sẵn sàng với đúng `revision` đã xuất (kiểm lại ngay lúc huỷ), nên chữ viết thêm sau khi xuất không bao giờ mất. File gói vẫn chứa mọi bài đã huỷ, chỉ được bảo vệ bằng mật khẩu chuyển giao, nên bước hỏi cũng cho biết file vừa xuất còn nằm nguyên chỗ cũ và chưa đổi (cùng kích thước và thời điểm sửa) hay không; nếu còn, người dùng có thể chọn xoá luôn file đó khi xác nhận (kiểm lại ngay lúc xoá; file đã bị chuyển đi hay thay thế thì không bao giờ bị xoá). Bản đã chép sang USB, Drive hay máy khác thì người dùng tự xoá. **Đánh dấu đã gửi và khoá app** (như "Huỷ và khoá app", mục 5.3): xác nhận xong thì hộp hỏi và biên nhận xuất gói bỏ ngay; mỗi bài sẽ huỷ thành một việc huỷ chờ (UUID và `revision` đã xuất, vẫn chỉ huỷ khi còn Sẵn sàng đúng `revision` đó), file gói (nếu chọn xoá) thành một việc xoá chờ (đường dẫn và dấu kích thước/thời điểm, không có nội dung nhật ký); các bài đó rời danh sách ngay và không mở được. Bài đang mở trong khung soạn thảo mà có chữ chưa lưu thì được giữ (đã khác bản đã xuất); bài đang mở mà sẽ bị huỷ thì khung soạn thảo bỏ ngay. Bước lưu lúc khoá làm nốt các việc này trước khi outbox đóng; việc lỗi được giữ qua lúc khoá và thử lại ngay sau khi mở khoá; vẫn lỗi thì báo "Chưa huỷ được bài" (bài hiện lại trong danh sách) hoặc "Chưa xoá được file gói" (người dùng tự xoá), dải thông báo không tự ẩn.
- **Màn hình (5c).** Hộp thoại xuất (khung hộp thoại của `docs/design/desktop-ui.md` mục 7; Esc = Huỷ, Enter = nút chính khi được phép, chạy khi nhả phím và chỉ cho lần nhấn bắt đầu trong hộp thoại; phím lặp và phím giữ từ trước không bao giờ xác nhận): số bài Sẵn sàng, danh sách các bài sẽ gửi (ngày, tiêu đề, số từ, số ảnh), gợi ý lưu thẳng ra USB, mật khẩu chuyển giao gõ hai lần (nút xuất chỉ bật khi đạt luật), rồi chọn nơi lưu (tên mặc định `PrivateDiary-YYYYMMDD-HHmm.pdpkg`). Biên nhận của lần xuất chỉ nằm trong RAM của phiên đang mở. "Đánh dấu đã gửi" liệt kê tiêu đề các bài sẽ huỷ, số bài được giữ (đã sửa sau khi xuất) và số bài không còn; ô "Xoá luôn file gói trên máy này" mặc định **bật** khi file còn nguyên chỗ cũ. Khi ô này bật thì không còn gì để lấy lại các bài, nên Enter không xác nhận được hộp thoại và tiêu điểm mặc định ở "Huỷ"; hộp xác nhận "Huỷ bản nháp" cũng vậy.
- Định dạng `.pdpkg` giống `.pdbak` (mục 7.2), chỉ khác `magic` là `PDPK` và trường `wrap`.
- **Hiện thực 5d (nhập trên Android, 2026-12-15).** Cài đặt → Dữ liệu → "Nhập gói chuyển", cả hai flavor. Làm như
  khôi phục 4b (mục 7.5), dùng lại transaction, dấu thao tác dở và bước dọn file mồ côi:
  - Chọn file qua `PickerGate` (mục 7.3). Đọc header trước: gói `device` bị từ chối ngay, không chạy Argon2id, kèm
    hướng dẫn xuất lại bằng mật khẩu chuyển giao (cặp khoá X25519 của điện thoại có từ giai đoạn 6).
  - Mật khẩu chuyển giao gõ sai **không** tính vào bộ đếm của màn hình khoá (mục 4.2 không liệt kê ô này; file có thể
    bị dò ngoài app). Argon2id thiếu bộ nhớ (`CryptoException.KdfFailed`) được báo riêng.
  - Lượt 1 cho danh sách xem trước (chỉ trong RAM): mỗi dòng có ngày, tiêu đề, số tag, số ảnh; bài đã có trên máy được
    đánh dấu "đã có, bỏ qua" (kiểm lại trong transaction); `device_id` của gói không bao giờ được hiện. Khoá app lúc
    đang xem thì khoá gói (PK) và các hash bị xoá; phải chọn lại file.
  - Trước lượt 2: so dung lượng trống của thư mục dữ liệu app với kích thước gói khai báo (ảnh theo manifest cộng 1/32
    cho phần mã hoá, chữ của `items.jsonl` nhân 4 cho dòng, chỉ mục FTS và WAL, cộng biên 64 MiB); thiếu thì từ chối,
    báo số MB cần và còn, trước khi ghi bất cứ gì (kể cả dấu thao tác dở), và cho bấm lại sau khi giải phóng chỗ.
  - Lượt 2 trong **một** transaction, sau khi dấu `package_import_pending` đã commit; dấu được gỡ trong transaction.
    Mỗi bài: `origin = 'desktop'`, `origin_device` NULL, `version` 1, `word_count` tính trên máy, không ở thùng rác,
    giữ `created_at` của gói; giữ `updated_at` của gói nhưng không bao giờ muộn hơn giờ điện thoại lúc nhập (lớn hơn thì
    hạ bằng giờ điện thoại; review phase-5d #2: đồng hồ laptop chạy nhanh không được làm bản cũ thắng khi Gộp sau này). Chỉ thêm mới: `item_id` đã có (kể cả trong thùng rác) thì bỏ qua cả bài lẫn
    ảnh. Tag khớp bằng `TagNames.key`; tag mới lấy id mới và cách viết của gói. Ảnh lấy **id mới** (id do bên gửi chọn
    mà trùng một ảnh đã có thì không được làm hỏng cả lần nhập) và khoá file mới, ghi file trước khi chèn dòng.
  - Khoá app, rời màn hình hay lỗi ở lượt 2: rollback, xoá file ảnh vừa ghi; tiến trình bị giết: SQLite rollback, file
    sót lại được dọn ở lần mở CSDL sau. Sau khi mở khoá, Cài đặt báo một lần "Lần nhập gói chuyển trước bị dừng giữa
    chừng… Nhật ký giữ nguyên".
  - Sau khi nhập xong, app **hỏi** "Xoá file gói?" (file bị xoá ở đúng nơi người dùng đã chọn nó, kể cả USB hay Drive;
    gói chỉ được bảo vệ bằng mật khẩu chuyển giao; review phase-5d #4). Chỉ khi
    người dùng đồng ý mới xoá bằng `DocumentsContract.deleteDocument`; nơi lưu không cho xoá thì hiện hướng dẫn tự xoá
    kèm tên file (và các bản đã chép đi nơi khác). Không bao giờ tự xoá khi chưa được đồng ý.
  - Số ảnh mỗi bài: nhận đúng như gói (reader không chặn 20 ảnh/bài, chỉ chặn ở 1 000 ảnh mỗi bài; app desktop chặn khi lưu bản nháp). Đổi luật định
    dạng là việc của `shared`, cần review riêng.
  - **Giới hạn đã biết:** không ghi `received_items` (bảng này cần `peer_id` của máy đã ghép đôi), nên bài đã bị xoá
    hẳn khỏi thùng rác sẽ quay lại nếu người dùng nhập lại đúng gói cũ (có bước xem trước). Xoá file gói sau khi nhập
    (câu hỏi ở trên) làm giảm rủi ro này. Mỗi ảnh nằm trọn trong RAM khi nhập (tối đa 32 MiB), như khi khôi phục.

- **Mở gói từ app khác (3f-2, 2026-12-16).** Telegram, Drive, trình quản lý file: "Mở bằng" (`VIEW`) hoặc "Chia sẻ" (`SEND`) một file
  `.pdpkg` thì app đi thẳng tới bước mật khẩu của "Nhập gói chuyển". Cả hai flavor.
  - **Activity trung chuyển** `ReceivePackageActivity` (9.1) giữ địa chỉ file trong RAM (`IncomingPackage`), chuyển quyền đọc cho
    `MainActivity` (`ClipData` và `FLAG_GRANT_READ_URI_PERMISSION`, sống cùng Activity đó) rồi kết thúc. Chọn cách này thay cho `singleTask`:
    `MainActivity` giữ nguyên cách khởi chạy, nên bấm icon app khi đang ở hộp chọn file không làm mất hộp chọn; `MainActivity`
    không bao giờ đọc địa chỉ từ Intent (Android có thể giữ địa chỉ trong RAM của hệ thống, không ghi ra đĩa). Intent gửi đi giống hệt của
    launcher, để chỉ có một `MainActivity`; ngay sau đó gửi lại một Intent sạch, vì Gần đây mở lại app bằng Intent cuối cùng, mà Intent có file
    thì lúc đó đã mất quyền đọc (review phase-3f-2 #1). Nếu việc chuyển quyền đọc vướng trên máy thật thì chuyển sang `singleTask`.
  - **App đang khoá:** chỉ giữ địa chỉ, không đọc gì của file tới khi mở khoá, rồi mở màn nhập. Khoá lại (kể cả tắt màn hình) hay tiến trình
    chết thì bỏ; địa chỉ không bao giờ vào saved state hay đĩa. Riêng lần khoá xảy ra đúng lúc app quay lại vì file này (đã quá thời gian tự
    khoá) thì không bỏ. Giới hạn đã biết: mọi lần khoá trước khi app hiện ra hẳn đều được tính như vậy, kể cả tắt màn hình đúng lúc app đang
    khởi động; chỉ địa chỉ được giữ và vẫn phải mở khoá. Chữ mà lần khoá trước chưa lưu được hiện lại trước màn nhập (trừ khi xoay máy đúng lúc đó: chữ chờ tới lần khoá sau). Đang thiết lập lần đầu thì chờ tới khi có nhật ký; xoá toàn bộ dữ liệu thì bỏ.
  - **Loại file:** chỉ `application/octet-stream`, loại mà Android gán cho đuôi lạ, nên app cũng hiện trong "Mở bằng" của file khác; file không
    có magic `PDPK` bị từ chối ngay ở bước đọc header. Thứ không phải đúng một địa chỉ `content://` (nhiều file, chỉ có chữ) thì báo "Không nhận
    được file này".
  - **Đang nhập dở một gói** thì gói mới bị bỏ qua, có báo. Nhập xong **không** hỏi "Xoá file gói?": file nằm ở app khác, app chỉ nhắc tự xoá.

**Định dạng `.pdpkg` (giai đoạn 5a).** Cùng lớp vỏ với `.pdbak`: `magic "PDPK"` | `version` u16 = 1 | `hdr_len` u32 | header JSON (tối đa 64 KiB, kiểm trước khi đọc) | secretstream header | các chunk 64 KiB, chunk cuối `TAG_FINAL`, không byte thừa sau đó. Toàn bộ phần đầu (magic, version, hdr_len, header JSON, gồm cả `wrap`) là AD của chunk đầu tiên. Mỗi gói có một khoá ngẫu nhiên PK 32 B, bọc theo đúng một trong hai cách:

```json
{ "wrap": "pass", "kdf": { "alg": "argon2id13", "ops": 3, "mem": 268435456, "salt": "<b64>" },
  "wrap_pass": { "nonce": "<b64>", "ct": "<b64>" } }
{ "wrap": "device", "wrap_device": { "ct": "<b64>" } }
```

- `pass`: Argon2id trên mật khẩu chuyển giao (chuẩn hoá NFC, mục 6.1) với salt 16 B mới cho mỗi gói; bọc PK bằng AEAD, AD `"PDPK|1|pass"` (magic, version, cách bọc); `ct` 48 B, `nonce` 24 B. Tham số ngoài giới hạn mục 6.1 bị từ chối trước khi chạy Argon2id. Riêng `.pdpkg`, `mem` tối đa 256 MiB (bằng tham số desktop; gói được mở trên điện thoại, nên không nhận tới 1 GiB như mục 6.1): reader từ chối trước khi chạy Argon2id, writer từ chối trước khi ghi.
- `device`: `ct` = `crypto_box_seal(PK, khoá công khai X25519 của điện thoại)`, 80 B; mở bằng `crypto_box_seal_open` với cặp khoá của điện thoại. Sealed box không nhận AD: magic, version và cách bọc được ràng buộc qua AD của chunk đầu (đổi `wrap` hay header thì giải mã thất bại).
- Header chỉ có các trường của cách bọc đã chọn; trường lạ, trường của cách bọc kia hoặc thiếu trường đều bị từ chối. Header **không** chứa số bài, ngày tháng, tên thiết bị hay khoá công khai. Mở bằng loại bí mật khác cách bọc (mật khẩu cho gói `device` hoặc ngược lại) bị từ chối trước mọi phép dẫn xuất khoá.
- ZIP bên trong luồng: `manifest.json` (đứng đầu: `format`, `app_version`, `created_at`, `device_id` của máy desktop, `counts {items, attachments}`, danh sách ảnh `{id, item_id, kind, mime, size, sha256, width, height, position, created_at}`), `items.jsonl` (mỗi dòng một bài: `item_id`, `entry_date`, `tz_offset_min`, `created_at`, `updated_at`, `title`, `body`, `mood`, `is_favorite`, `tags` là danh sách TÊN, `attachment_ids`), và `attachments/<id>`. Không gửi `is_deleted`, `deleted_at`, `word_count`, `origin`, `origin_device`, `version`: điện thoại tự đặt khi nhập.
- Thứ tự bắt buộc: `manifest.json`, `items.jsonl`, rồi các `attachments/<id>`.
- Quy tắc tên file, đọc hai lượt và giới hạn chống zip bomb như mục 7.1–7.2 (mỗi ảnh 32 MiB, `items.jsonl` 2 GiB, mỗi dòng 16 MiB, tổng 32 GiB). Reader và writer dùng chung một bộ kiểm tra, nên desktop không tạo được gói mà điện thoại từ chối:
  - `item_id` là UUID chữ thường, không trùng; `entry_date` là ngày có thật (`YYYY-MM-DD`, parse bằng `LocalDate`, từ chối `2026-02-31`); `mood` rỗng hoặc 1–5; `tz_offset_min` trong khoảng ±1080 phút; `created_at`, `updated_at` ≥ 0.
  - Tên tag: cắt khoảng trắng hai đầu; từ chối nếu rỗng, dài hơn 64 ký tự (đếm sau NFC) hoặc có ký tự điều khiển hay ký tự vô hình (loại Unicode `Cc`, `Cf` như U+200B, U+202E, U+FEFF; `Zl`, `Zp`; surrogate lẻ), để không có tag trông giống hệt tag khác hay hiển thị đảo ngược; các tag trùng nhau không phân biệt hoa thường (và dạng Unicode) được gộp, giữ cách viết đầu tiên nguyên từng ký tự.
  - **Số tag (3f-1, chủ dự án, 2026-12-16):** tối đa **50 tag mỗi bài** (đếm sau khi gộp) và **10 000 tag khác nhau mỗi gói** (so bằng `TagNames.key`, dùng lại một tag không tính thêm). Lý do: lượt nhập giữ mọi tag khác nhau trong RAM và thêm vào bảng `tags`, nên không có giới hạn thì một gói cố ý tạo ra làm app hết bộ nhớ. Reader từ chối ngay ở lượt 1, trước khi ghi gì; writer từ chối như nhau. Phiên bản định dạng **không** tăng (luật hẹp hơn, gói hợp lệ cũ vẫn đọc được; golden file giữ nguyên). Desktop báo ngay ở tag thứ 51. Bản nháp lưu từ trước có hơn 50 tag vẫn mở được, nhưng phải bớt tag mới lưu và gửi được; gói cũ như vậy thì điện thoại báo file hỏng, xuất lại sau khi bớt tag. Tên tag dài hơn 256 điểm mã bị từ chối **trước khi** chuẩn hoá NFC (64 ký tự không bao giờ dài hơn thế ở bất kỳ cách viết nào): NFC của một chuỗi dấu rất dài mất hàng giờ. **Danh sách thô (chủ dự án, 2026-12-17):** mỗi bài tối đa **1 000 tag như đã ghi** (đếm trước khi gộp) và **1 000 ảnh**. Reader dừng ngay ở phần tử thứ 1 001 trong lúc đọc dòng, nên một dòng cố ý nhồi hàng triệu phần tử không bao giờ thành danh sách trong RAM; writer từ chối như nhau. Phiên bản định dạng không tăng. Độ lồng nhau và manifest: mục 7.1.
  - Khoá so sánh tag là `TagNames.key` trong `shared`: cắt khoảng trắng, NFC, rồi chuyển chữ thường (`Locale.ROOT`). Khi nhập gói (giai đoạn 5d), điện thoại khớp tag của gói với tag đã có bằng đúng khoá này, **không** dùng `COLLATE NOCASE` của SQL (chỉ gộp chữ hoa/thường ASCII, nên "Đà Lạt"/"đà lạt" và bản NFC/NFD sẽ thành tag trùng). Tên lưu vào CSDL vẫn giữ nguyên cách viết.
  - Ảnh: `kind = image`, `mime` là `image/jpeg` hoặc `image/webp`; `width`, `height` rỗng hoặc 1–16384; `position` ≥ 0; `created_at` ≥ 0; mọi `attachment_id` của một bài phải có trong manifest và thuộc đúng bài đó, mỗi ảnh chỉ thuộc một bài, không có ảnh nào thừa; kích thước và SHA-256 phải khớp.
- Golden file: `shared/src/jvmTest/resources/fixtures/pdpkg-v1-pass.pdpkg` và `pdpkg-v1-device.pdpkg` (tham số KDF tối thiểu; mật khẩu và cặp khoá X25519 là fixture công khai ghi trong test). Lệnh sinh lại không bao giờ ghi đè file đã có.
- **Giới hạn đã biết:** `crypto_box_seal` không xác thực bên gửi; ai có khoá công khai của điện thoại đều tạo được gói hợp lệ. Giảm thiểu: bắt buộc xem trước danh sách bài khi nhập. Xem xét chuyển sang `crypto_box` (xác thực khoá desktop) ở Giai đoạn 6. Cho tới khi đó:
  - `device_id` trong manifest chỉ là nhãn do bên gửi tự khai, chưa xác thực. Giao diện không được trình bày nó như bằng chứng về người gửi (không hiện "từ laptop của bạn" dựa trên `device_id`).
  - Nhập gói chỉ **thêm mới**: `item_id` đã có trên máy (trong `entries`, kể cả bài trong thùng rác) thì bỏ qua item đó, không bao giờ ghi đè. Như vậy gửi lại một gói vẫn an toàn (mục 5.3), còn người biết `id` của một bài không ghi đè được bài đó.

### 5.5 Lưu trữ và bảo vệ trên Windows

- Thư mục dữ liệu: `%LOCALAPPDATA%\PrivateDiary\` (không dùng Roaming, Documents hay Desktop). Nếu đường dẫn nằm trong thư mục OneDrive (do Known Folder Move), hiện cảnh báo và không chạy tiếp cho đến khi người dùng xác nhận. Phát hiện qua biến môi trường `OneDrive`, `OneDriveConsumer`, `OneDriveCommercial` (so không phân biệt hoa thường, cả theo đường dẫn thật qua liên kết). Câu trả lời không được lưu: mỗi lần mở app đều kiểm lại (trường hợp hiếm).
- Mỗi thư mục dữ liệu chỉ có một tiến trình app chạy: khoá độc quyền `instance.lock` bằng `FileChannel.tryLock`, hệ điều hành tự nhả khi app thoát hoặc crash. Hai cửa sổ app không bao giờ cùng ghi `index.bin`. Lõi bắt buộc điều này: `DesktopVault` (lối vào duy nhất tới keyfile và outbox) chỉ nhận một `InstanceLock` đang giữ, không nhận đường dẫn trần, và từ chối mọi thao tác khi khoá đã nhả.
- Tự khoá sau 5 phút không thao tác, khi khoá màn hình Windows (`Win+L`), và khi máy ngủ. Khi khoá: lưu bản nháp, xoá khoá khỏi RAM, xoá nội dung trên màn hình.
  - Thời gian rảnh đo bằng đồng hồ đơn điệu (`System.nanoTime`), tính từ lần thao tác cuối hoặc lúc mở khoá, không bao giờ bằng giờ hệ thống.
  - Thứ tự khoá như Android (mục 6.6): chuyển Locked ngay trên luồng gọi và chạy listener (giao diện xoá màn hình); trên luồng dọn dẹp: lưu bản nháp (tối đa 2 giây) → đóng outbox (xoá khoá của mọi bản nháp và khoá bí mật X25519) → xoá DEK. Bước lưu quá hạn vẫn chạy tiếp nhưng gặp outbox đã đóng; một bước lỗi không chặn việc xoá khoá. Mở khoá lại ngay: chờ việc dọn dẹp của lần khoá trước xong (outbox cũ đã đóng) rồi mới mở outbox, để không bao giờ có hai outbox cùng ghi một thư mục; mở khoá khi đang mở bị từ chối trước mọi bước đọc keyfile, đếm lần thử hay dẫn xuất khoá. Có bộ đếm "lần khoá" như Android: máy ngủ đúng lúc Argon2id đang chạy thì app vẫn ở trạng thái khoá.
  - Sự kiện đến qua interface `SystemEventSource`. Trên Windows (5c): một cửa sổ top-level ẩn, có vòng lặp message riêng, nhận `WM_WTSSESSION_CHANGE`/`WTS_SESSION_LOCK` (sau `WTSRegisterSessionNotification`; Win+L, gập máy khi bật đăng nhập lại), `WM_POWERBROADCAST`/`PBT_APMSUSPEND` (ngủ, ngủ đông), và `PBT_POWERSETTINGCHANGE` của `GUID_CONSOLE_DISPLAY_STATE` = 0 (tắt màn hình, sau `RegisterPowerSettingNotification`).
  - **Khoá khi tắt màn hình (5c, chủ dự án duyệt):** trên laptop Modern Standby, `PBT_APMSUSPEND` có thể đến muộn hoặc không đến, nên tắt màn hình cũng khoá ngay (`SystemEvent.DISPLAY_OFF`), như `ACTION_SCREEN_OFF` trên Android.
  - Thời gian rảnh: mọi sự kiện phím, chuột, cuộn trong app (AWT) được tính là thao tác.
  - Khi khoá, giao diện bỏ ngay toàn bộ màn hình chính (nội dung, ảnh thu nhỏ, hộp thoại) và xoá clipboard nếu nó vẫn giữ bản sao từ app.
  - **Ngủ và ngủ đông (review 7e-D L2, chủ dự án duyệt 2026-12-18, bắt buộc vì laptop không dùng BitLocker):** khi nhận
    `PBT_APMSUSPEND`, app khoá như Ctrl+L và **chờ** bước lưu, đóng outbox và xoá DEK xong rồi mới trả lời, để khoá không còn
    trong RAM khi Windows ghi `hiberfil.sys`. Chờ tối đa 1,5 giây tính từ lúc nhận thông báo (Windows chờ câu trả lời khoảng 2
    giây); bước lưu lần này chỉ được 0,8 giây (thường là 2 giây) để việc đóng và xoá kịp trong 1,5 giây. Việc xoá clipboard của
    lần khoá chạy trên luồng khác, không chặn luồng nhận thông báo. Gập máy làm máy ngủ hay tắt màn hình thì app tự khoá (đặt
    "Khi gập máy: Không làm gì" thì không có sự kiện nào). Test `AutoLockTest`.
  - **Giới hạn đã biết (2026-12-18):** (a) JVM có thể còn bản sao khoá hay mật khẩu trong heap chưa bị dọn (mảng đã xoá nhưng
    bản sao do GC hay `String` tạo ra, mục 6.6), và chúng có thể vào `hiberfil.sys`; (b) ngủ đông đột ngột (pin cạn, Windows không
    gửi `PBT_APMSUSPEND` hay không chờ) có thể xảy ra trước khi kịp khoá; bước lưu, đóng outbox chậm (tệp bị chương trình khác
    giữ) có thể vượt 1,5 giây, khi đó khoá còn trong RAM lúc máy ngủ; lần mở khoá đang dở lúc máy ngủ chỉ xoá khoá của nó khi
    máy thức dậy. Khi không có `PBT_APMSUSPEND`: Modern Standby tắt màn hình trước nên app khoá ngay (`DISPLAY_OFF`, không chờ
    xoá khoá, nhưng máy vẫn chạy nên việc dọn dẹp xong sau vài phần giây); gập máy khi có đăng nhập lại thì khoá theo
    `WTS_SESSION_LOCK`. Không có sự kiện nào (ngủ đông đột ngột) thì DEK, khoá bản nháp và chữ đang gõ còn trong RAM và vào
    `hiberfil.sys`; khi máy thức dậy, app chỉ khoá khi Windows báo khoá phiên, tắt màn hình hoặc sau 5 phút không thao tác.
    Chữ của một lần khoá khi ngủ mà chưa kịp lưu (bước lưu bị cắt ở 0,8 giây) được giữ trong RAM, lưu khi mở khoá lần sau
    (test `LockDropsContentTest`), và chỉ mất nếu tiến trình dừng trước lần mở khoá đó (ví dụ hết pin khi đang ngủ); (c) Windows có thể ghi RAM của app ra `pagefile.sys`
    bất cứ lúc nào: không sửa thêm. Giảm thiểu: BitLocker hoặc Device encryption (mã hoá cả `hiberfil.sys` và `pagefile.sys`)
    là **khuyến nghị**, không bắt buộc; không dùng BitLocker thì nên tắt "Nhớ mật khẩu trên tài khoản Windows" và có thể tắt
    ngủ đông (`powercfg /h off`). README và `docs/HUONG-DAN-SU-DUNG.md` ghi như vậy.
- Chặn chụp/quay màn hình bằng `SetWindowDisplayAffinity(WDA_EXCLUDEFROMCAPTURE)` qua JNA. Đặt cho **mọi** cửa sổ AWT của tiến trình ngay khi cửa sổ có handle (trước khi hiện) và lại lần nữa khi mở, qua một listener AWT toàn cục cài trước cửa sổ đầu tiên, nên cửa sổ do thư viện tạo cũng được che. Windows cũ hơn 10 bản 2004 không có cờ này: dùng `WDA_MONITOR` (hiện vùng đen). Cửa sổ của app dùng wrapper `SecureWindow`; detekt cấm import `Window`/`DialogWindow`/`singleWindowApplication` trực tiếp.
  - **Ngoại lệ duy nhất, chỉ khi phát triển** (2026-12-05): để kiểm thử giao diện bằng ảnh chụp màn hình, `gradlew.bat :desktopApp:run -Dprivatediary.dev.allowCapture=true` để cửa sổ ở `WDA_NONE`. Cờ chỉ có tác dụng khi có cả `privatediary.dev.run=true`, mà chỉ task `:desktopApp:run` đặt (`DevCapture`). Khi cờ có tác dụng, cửa sổ luôn hiện dòng "BẢN PHÁT TRIỂN — chặn chụp màn hình đang TẮT" phía trên mọi màn hình. Bản đóng gói không bao giờ mang thuộc tính `privatediary.dev.*`: `verifyPortableLauncher` (tham số shortcut và `jvm-options.txt`), `verifyMsiJvmOptions` (file `.cfg`) và `install.ps1` đều từ chối. Mọi bản phát triển (có `privatediary.dev.run=true`, tức mọi lần `gradlew run`, hoặc có `privatediary.dev.allowCapture=true`) dùng thư mục dữ liệu **riêng** `%LOCALAPPDATA%\PrivateDiary-dev`, không bao giờ mở hay sửa nhật ký của bản đã cài ở `%LOCALAPPDATA%\PrivateDiary`.
  - Hộp chọn file (thêm ảnh, chọn nơi lưu gói; 5c, `docs/design/desktop-ui.md` mục 8) là hộp thoại **Common Item Dialog** của Windows 11 (`IFileOpenDialog`, `IFileSaveDialog`) gọi qua COM bằng JNA trên một luồng STA riêng, modal với cửa sổ app (cửa sổ app bị vô hiệu khi hộp mở nhưng vẫn vẽ bình thường). Cờ: `FOS_FORCEFILESYSTEM`, `FOS_NOCHANGEDIR`, `FOS_DONTADDTORECENT`; hộp lưu tắt `FOS_OVERWRITEPROMPT` mà Windows tự bật (app tự từ chối ghi đè và báo "File đã tồn tại", 7d-D K12). Mỗi chỉ số vtable có chú thích dẫn tới `ShObjIdl_core.h`; mọi interface được `Release` trong `try/finally` (`use`); chuỗi từ `GetDisplayName`/`GetFileName` giải phóng bằng `CoTaskMemFree`. Bộ nhớ native app đưa cho hộp thoại (tiêu đề, tên file, đuôi file, bảng loại file, các tham số ra) do app tự cấp, được giữ sống tới khi hộp thoại đã `Release` (`Reference.reachabilityFence`) rồi giải phóng tường minh trong `finally`, không chờ GC (review phase-5c-ui #4). Tạo hoặc đặt cấu hình hộp thoại lỗi (HRESULT) thì quay về `FileDialog` của AWT như trước; chỉ ghi mã HRESULT ra stderr, không bao giờ ghi đường dẫn. Hộp này không phải cửa sổ AWT nên listener chặn chụp không bao giờ thấy nó và không bao giờ hỏi JAWT handle của nó: lỗi "Can't get drawing surface lock" (làm tắt app khi bấm "Thêm ảnh" trước bản sửa 2026-12-05) không thể tái xuất hiện; với `FileDialog` dự phòng, listener vẫn bỏ qua như bản sửa đó. Hộp chọn file **không** được chặn chụp. **Giới hạn đã biết** (review 7e-D): hộp chọn ảnh có thể hiện ảnh thu nhỏ của thư mục đang xem (ảnh sắp đưa vào nhật ký cũng vậy), và chụp màn hình được; không có chữ của nhật ký. App khoá khi hộp đang mở: hộp vẫn mở cho tới khi người dùng đóng, kết quả bị bỏ. Hộp lỗi sau khi đã mở: ảnh thì báo ở dải thông báo, xuất gói thì báo trong hộp thoại xuất.
  - **Giới hạn đã biết:** hộp chọn file của Windows (cả `FileDialog` cũ lẫn Common Item Dialog) có thể lưu tên file và thư mục vừa dùng vào lịch sử ComDlg32 trong registry (`HKCU\Software\Microsoft\Windows\CurrentVersion\Explorer\ComDlg32`, các khoá `OpenSavePidlMRU`, `LastVisitedPidlMRU`). Chỉ có tên file và đường dẫn, không có nội dung. `FOS_DONTADDTORECENT` chỉ giữ file khỏi mục Recent của Windows, không chặn được lịch sử này.
- Lỗi không mong muốn không bao giờ hiện hộp thoại lỗi Java rồi tắt app: lỗi của cửa sổ (thay `DefaultWindowExceptionHandlerFactory` của Compose, vốn hiện hộp thoại rồi đóng cửa sổ) và của mọi luồng khác (`Thread.setDefaultUncaughtExceptionHandler`) đều về `UnexpectedErrors`, cửa sổ hiện một dải thông báo (chỉ tên loại lỗi, không có message) ở đáy vùng viết, hoặc đáy cửa sổ ở màn hình khác, cho tới khi người dùng đóng, app chạy tiếp. Lỗi nhỏ (ảnh, hộp chọn file) dùng cùng dải nhưng tự ẩn sau 6 giây (dừng đếm khi rê chuột vào dải). Các thao tác gọi tới nền tảng (hộp chọn ảnh) bắt lỗi ngay tại ranh giới và báo trong màn hình đang dùng.
- Nội dung copy từ app được đánh dấu để không vào lịch sử clipboard (`Win+V`) và clipboard đám mây, và bị xoá khỏi clipboard sau 60 giây (chi tiết mục 9.2). Mọi lệnh copy/cut của ô nhập và vùng chọn đi qua `LocalClipboard` của app (`SecureClipboard`). Việc xoá chỉ xảy ra nếu số thứ tự clipboard (`GetClipboardSequenceNumber`) chưa đổi, tức là clipboard vẫn giữ đúng bản sao đó; thứ người dùng copy sau đó ở app khác không bao giờ bị xoá.
- Không ghi log nội dung; file log (nếu có) chỉ chứa mã lỗi và trạng thái.
- **Giao diện (5c, `docs/design/desktop-ui.md`).** Chủ đề sáng/tối: Theo Windows (mặc định), Sáng, Tối. "Theo Windows" đọc `AppsUseLightTheme` (HKCU) và đọc lại mỗi khi cửa sổ ẩn nhận `WM_SETTINGCHANGE`, nên đổi ngay khi người dùng đổi trong Windows; thanh tiêu đề đổi theo qua `DwmSetWindowAttribute(DWMWA_USE_IMMERSIVE_DARK_MODE)`. Lựa chọn lưu trong `ui_settings.json` ở thư mục dữ liệu, **bản rõ** vì màn hình khoá cần nó trước khi có khoá: đúng hai trường `{"version":1,"theme":"system|light|dark"}`, không gì khác, và đọc chặt đúng như vậy: đúng hai khoá đó, `version` là số nguyên JSON 1 (không nhận `"1"` hay `1.0`), `theme` là một trong ba chuỗi; file thiếu, hỏng, quá 4 KiB, thừa hay thiếu khoá, phiên bản hay giá trị lạ đều đọc thành `system`; ghi atomic (`.tmp` → `MoveFileEx`). File này không chứa gì về nhật ký. Font Be Vietnam Pro và Lora đóng gói trong app (mục 9.3), không tải qua mạng. Ngôn ngữ (đợt giao diện 2026-12, `docs/design/android-ui.md`, mục Ngôn ngữ D1): Tiếng Việt (mặc định) hoặc English, chọn trong Cài đặt, lưu ở file riêng `ui_language.json` (bản rõ, cùng thư mục, để `ui_settings.json` giữ nguyên định dạng hai trường): đúng `{"version":1,"language":"vi|en"}`, đọc chặt như trên, mọi trường hợp khác đọc thành `vi`; áp dụng ở lần mở app sau (mọi chuỗi được đọc lúc khởi động). Số nhiều tiếng Anh dùng khoá `<key>_one`.

### 5.6 Đóng gói

- Phân phối mặc định là **bản portable** (file zip): JRE thu gọn (chỉ các module cần) cùng app, cài bằng script, không có bộ cài `.msi` (quyết định của chủ dự án ngày 2026-12-04, xem bên dưới). Dung lượng khoảng 68 MB dạng zip, 131 MB sau khi giải nén.
- Không tự cập nhật qua mạng.
- Không ký số ở bản 1.0: không có file thực thi nào do dự án tự build; ghi trong README cách kiểm tra SHA-256 của file zip.
- **Bản 1.0 phát hành dạng portable cho cá nhân (chủ dự án, 2026-12-18).** Các DLL và launcher không có chữ ký số, nên máy
  chạy app phải **tắt Smart App Control** hoặc dùng bản có chữ ký; README khuyên giữ Microsoft Defender (bảo vệ thời gian thực,
  bảo vệ từ đám mây) và SmartScreen bật. Laptop của chủ dự án đã tắt SAC (bật lại được: nút On vẫn chọn được khi đang Off).
- **Microsoft Store (MSIX) là tuỳ chọn**, làm khi có tài khoản Partner Center (7c đã chuẩn bị, 2026-12-17). Tìm hiểu và nguồn:
  `docs/design/desktop-store.md`; các bước trên Partner Center: `docs/store/partner-center.md`.
  - Build trên CI (`.github/workflows/msix.yml`, chạy tay; laptop không có Windows SDK): tải JDK đóng gói ghim ở mục này,
    kiểm SHA-256, chạy `:desktopApp:verifyMsix`, đóng gói bằng `makeappx`; gói **chưa ký**, Store ký khi nộp. Artifact giữ 1 ngày.
  - Gói gồm bản app image của jpackage (launcher `NhatKy.exe`, JRE, jar), `libsodium.dll` và `jnidispatch.dll` trong `app\`
    như bản portable, `AppxManifest.xml` (`desktopApp/msix/`: chỉ quyền `runFullTrust`, Windows 10 1903 trở lên, phiên bản
    `<appVersion>.0`) và logo. Launcher đọc các cờ JVM của mục 9.2 và các cờ đường dẫn thư viện từ `app\NhatKy.cfg`.
    `verifyMsix` làm build thất bại nếu thiếu cờ, có cờ phát triển, DLL khác bản trong jar, manifest khác (phiên bản, quyền,
    file chạy, logo) hay có file `.exe` nào khác ngoài launcher.
  - Danh tính gói: của Partner Center (`desktopApp/msix/identity.properties`, `-PmsixStore=true`), hoặc danh tính thử chưa
    ký (Windows 11, `Add-AppxPackage -AllowUnsigned`).
  - **Dữ liệu:** giữ ảo hoá AppData mặc định của MSIX (chủ dự án, 2026-12-17). App vẫn thấy `%LOCALAPPDATA%\PrivateDiary\`,
    nhưng Windows lưu riêng cho gói; **gỡ app bản Store là xoá dữ liệu desktop**. README và hướng dẫn sử dụng cảnh báo xuất hết
    bản nháp trước khi gỡ.
  - Khi làm bản Store: kiểm trên bản do Store ký, cài từ liên kết Private audience (thư mục dữ liệu ảo hoá, DLL trong gói).

**Vì sao không dùng MSI.** Bản `.msi` của jpackage (đã build được ở 5c) không cài được trên laptop chính khi Smart App Control đang bật: lỗi 1723, vì `msiexec` bị chặn nạp DLL custom action chưa ký số của jpackage (`JpFindRelatedProducts`, file tạm `MSI*.tmp`; CodeIntegrity event 3077/3033/3118, policy `{0283ac0f-fff1-49ae-ada1-8a933130cad6}`). Launcher `NhatKy.exe` của jpackage cũng chưa ký và bị chặn khi chạy. Tắt Smart App Control thì giảm bảo vệ cho cả máy, nên lúc đó không chọn (từ các bản Windows gần đây có thể bật lại mà không cần cài lại; nguồn và các phương án: `docs/design/desktop-smart-app-control.md`). Từ 2026-12-18 laptop đã tắt SAC để chạy bản portable (ở trên); MSI vẫn không quay lại, vì bản portable đủ dùng. **MSI chỉ quay lại khi có chữ ký số** (ký `.exe`, DLL custom action và `.msi` bằng chứng chỉ được Windows tin, ví dụ Azure Trusted Signing). Cấu hình `packageMsi` vẫn giữ trong `desktopApp/build.gradle.kts` cho lúc đó (kiểm WiX bằng SHA-256, task `verifyMsiJvmOptions` đọc `.cfg`), nhưng không nằm trong quy trình build mặc định.

**Bản portable.**
- Build: `tool/build_portable.ps1` (task `:desktopApp:portableZip`), in đường dẫn và SHA-256 của `build\desktop\NhatKy-<phiên bản>-<thời điểm>.zip`. Trong zip là thư mục `NhatKy-<phiên bản>\`:
  - `runtime\`: JRE tạo bằng `jlink` từ JDK đóng gói, gồm `java.desktop`, `java.naming`, `jdk.unsupported`, `jdk.zipfs`, **giữ** `java.exe`/`javaw.exe` có chữ ký Authenticode của Eclipse Foundation;
  - `app\`: các file jar và `skiko-windows-x64.dll`, lấy từ `createDistributable` (không lấy `NhatKy.exe`), cùng `libsodium.dll` và `jnidispatch.dll` lấy nguyên từ jar của lazysodium và JNA (0.5.4, 2026-12-17). **App nạp cả ba từ đúng thư mục này**, không giải nén vào `%TEMP%` mỗi lần chạy và không bao giờ tìm trong hệ thống (mặc định của lazysodium là tìm `sodium.dll` của hệ thống trước): `-Dskiko.library.path`, `-Djna.boot.library.path`, `-Djna.nounpack=true`, `-Dprivatediary.sodium.library`. Thiếu hay bị chặn một file thì app không lấy file khác (test `NativeLibrariesTest`): trước mọi việc khác, `main()` nạp JNA và libsodium (`NativeLibraries`); thư viện nào thiếu, hỏng hay bị Windows chặn thì app hiện một hộp thoại nêu tên file rồi thoát (7b, 2026-12-17). Tiếp đó bản cài (có `privatediary.sodium.library`) từ chối chạy khi `_JAVA_OPTIONS`, `JAVA_TOOL_OPTIONS` hay `JDK_JAVA_OPTIONS` khác rỗng, vì chúng có thể gỡ các cờ JVM ở 9.2 hay thêm agent: hộp thoại nêu tên biến, không nêu giá trị (review 7e-D L9, test `JavaOptionsCheckTest`). Kiểm tra này chỉ phát hiện: tuỳ chọn đã có hiệu lực trước `main()`, nên một agent có chủ ý vẫn chạy được trước đó. Thiếu skiko thì Compose không vẽ được cửa sổ nào (chưa có hộp báo riêng). Bản MSI (đang tạm bỏ) chưa có các cờ này: thêm khi bật lại MSI. Việc này chưa giúp qua Smart App Control, vì các DLL vẫn chưa có chữ ký (`docs/design/desktop-smart-app-control.md`);
  - `NhatKy.ico`, `jvm-options.txt` (các cờ JVM của shortcut), `version.txt`, `install.ps1`, `uninstall.ps1`, `DOC-TOI.txt`.
- **Cài và cập nhật** (`install.ps1`, không cần quyền admin): chép vào thư mục riêng theo phiên bản `%LOCALAPPDATA%\Programs\NhatKy\<phiên bản>\` (chép vào `<phiên bản>.partial` rồi đổi tên, nên không có bản cài dở), kiểm chữ ký của `javaw.exe`, rồi tạo hoặc trỏ lại shortcut **"Nhật Ký"** trong Start Menu sang bản mới. Shortcut chạy `runtime\bin\javaw.exe` với đủ 6 cờ JVM (mục 9.2), `-Dcompose.application.configure.swing.globals=true`, bốn cờ đường dẫn thư viện ở trên (`<bản cài>\app`), `-cp "<bản cài>\app\*" app.privatediary.desktop.MainKt`; icon là `NhatKy.ico` của app. Script đọc lại shortcut và dừng nếu thiếu cờ nào. Chỉ giữ bản vừa cài và bản liền trước (để quay lại). Từ chối khi app đang chạy từ thư mục cài. `WScript.Shell` lưu tên file qua code page ANSI, nên shortcut được lưu dưới tên ASCII tạm rồi đổi tên thành "Nhật Ký.lnk".
- **Không bao giờ đụng vào `%LOCALAPPDATA%\PrivateDiary\`** khi cài hay cập nhật: thư mục cài đặt không được chứa hoặc nằm trong thư mục dữ liệu (script kiểm và dừng). Thêm (review 7e-D, 2026-12-18): `version.txt` phải là số phiên bản `x.y.z`; thư mục cài phải tên `NhatKy` (cả khi cài lẫn khi gỡ); mọi thư mục bị xoá đệ quy phải là một bản cài (`<x.y.z>` hoặc `<x.y.z>.partial` ngay trong thư mục cài, khi dọn bản cũ thì còn phải có `runtime\bin\javaw.exe`); gỡ chỉ xoá các bản cài, thư mục cài chỉ bị xoá khi đã trống; số phiên bản chỉ nhận chữ số ASCII; không xoá junction/symlink mang tên phiên bản.
- **Gỡ** (`uninstall.ps1` trong thư mục bản cài): từ chối khi app đang chạy; xoá shortcut và các bản cài trong `%LOCALAPPDATA%\Programs\NhatKy\` (thư mục `<x.y.z>`, `<x.y.z>.partial`; bỏ qua junction/symlink), rồi xoá thư mục đó nếu đã trống; rồi **hỏi riêng** có xoá dữ liệu không. Chỉ khi người dùng gõ `XOÁ`/`XÓA` (NFC, không phân biệt hoa thường) thì mới xoá thư mục dữ liệu; Enter là giữ lại.
- Cờ JVM **chỉ của bản phân phối** (mục 9.2); `gradlew run` khi phát triển giữ chẩn đoán bình thường. Task `verifyPortableLauncher` (chạy trước khi đóng zip) gọi `install.ps1 -PrintArguments` để lấy đúng tham số mà shortcut sẽ dùng và làm build thất bại nếu thiếu cờ nào, nếu `javaw.exe` không có chữ ký hợp lệ, hoặc nếu có file `.exe` nào khác ngoài `runtime\bin`.
- Tên hiển thị: shortcut và tiêu đề cửa sổ là "Nhật Ký". Thanh tác vụ hiện icon của cửa sổ app; Task Manager hiện tiến trình `javaw.exe` (OpenJDK Platform binary).
- JDK dùng để đóng gói phải có `jlink` (và `jpackage` cho `createDistributable`). JBR của Android Studio (JDK chạy Gradle) không có, nên đóng gói dùng **Eclipse Temurin 25.0.5.1+2** (release `jdk-25.0.5.1+2`, phát hành 2026-11-17; `java -version`: `OpenJDK Runtime Environment Temurin-25.0.5.1+2 (build 25.0.5.1+2-LTS)`; file `OpenJDK25U-jdk_x64_windows_hotspot_25.0.5.1_2.zip`, bản zip, không cài vào hệ thống) giải nén ở `D:\dev\jdk-temurin-25`, truyền qua `-PpackagingJdk` (mặc định của `tool/build_portable.ps1`); chủ dự án chọn 2026-12-04. JDK 25 link được từ chính runtime image, không cần `jmods`.
- **Kiểm chứng khi Smart App Control bật (2026-12-04, laptop chính):**
  - Cài bằng `install.ps1` vào thư mục tạm (shortcut cũng ở thư mục tạm), rồi chạy đúng lệnh trong shortcut với `LOCALAPPDATA` trỏ sang thư mục tạm.
  - Chạy 44 test end-to-end và Windows trên **JRE và DLL của bản cài**, với cùng các cờ (task `smokeTestInstalledApp`): thiết lập, mở khoá, viết, tự lưu, Ctrl+L, ảnh, xuất `.pdpkg` và đánh dấu đã gửi, DPAPI thật, clipboard, sự kiện Windows, `MoveFileEx`. Kết quả: `OK (44 tests)`.
  - Cửa sổ của app đang chạy có `WDA_EXCLUDEFROMCAPTURE`, đọc từ một tiến trình khác. Đối chứng: chạy với PID sai thì test fail.
  - Gỡ bằng `uninstall.ps1` (giữ dữ liệu): xoá thư mục app và shortcut, thư mục dữ liệu còn nguyên.
  - Log `Microsoft-Windows-CodeIntegrity/Operational` từ lúc cài tới lúc gỡ: **0 sự kiện**, không có 3077/3033/3118 nào, kể cả với `jnidispatch.dll`, `libsodium.dll`, `skiko-windows-x64.dll`.

## 6. Thiết kế mã hoá và quản lý khoá

Một khoá dữ liệu ngẫu nhiên (DEK) mã hoá mọi thứ. DEK được bọc riêng bằng ba khoá: từ mật khẩu, từ recovery key và từ Keystore (vân tay). Nhờ vậy đổi mật khẩu chỉ cần bọc lại DEK, không phải mã hoá lại dữ liệu. **Toàn bộ phần này chỉ được hiện thực bằng hàm có sẵn của libsodium; không tự ghép thuật toán.**

### 6.1 Primitive và tham số

| Mục đích | Primitive | Hàm libsodium | Tham số |
| --- | --- | --- | --- |
| Sinh khoá từ mật khẩu | Argon2id v1.3 | `crypto_pwhash` (`ALG_ARGON2ID13`) | Salt 16 B. Android: mem 64 MiB, ops 3. Desktop: mem 256 MiB, ops 3 |
| Mã hoá dữ liệu nhỏ (bọc khoá, bản ghi) | XChaCha20-Poly1305 (AEAD) | `crypto_aead_xchacha20poly1305_ietf_encrypt/decrypt` | Khoá 32 B, nonce 24 B ngẫu nhiên mỗi lần, có AD |
| Mã hoá file, backup | XChaCha20-Poly1305 dạng luồng | `crypto_secretstream_xchacha20poly1305_*` | Chunk 64 KiB, chunk cuối gắn `TAG_FINAL` |
| Gói .pdpkg tới điện thoại đã ghép đôi | X25519 sealed box | `crypto_box_seal` / `crypto_box_seal_open` | Bọc khoá của gói, không bọc toàn bộ dữ liệu |
| Khoá con từ một khoá gốc | BLAKE2b KDF | `crypto_kdf_derive_from_key` | Context 8 ký tự, liệt kê ở 6.2 |
| Số ngẫu nhiên | CSPRNG | `randombytes_buf` |  |
| So sánh bí mật | Thời gian hằng | `sodium_memcmp` | Token, MAC, mã xác nhận |
| Toàn vẹn ảnh | SHA-256 | `crypto_hash_sha256` |  |

**Chuẩn hoá mật khẩu:** MỌI mật khẩu đưa vào Argon2id (mở khoá app Android, app desktop, backup `.pdbak`, mật khẩu chuyển giao `.pdpkg`) được chuẩn hoá Unicode **NFC** rồi mới mã hoá UTF-8, để cùng một mật khẩu tiếng Việt gõ bằng bàn phím khác nhau (ký tự dựng sẵn hay tổ hợp) cho ra cùng byte. Không trim khoảng trắng: dấu cách ở đầu/cuối là một phần của mật khẩu.

**Giới hạn khi đọc tham số Argon2id từ file** (backup, keyfile): từ chối nếu mem < 32 MiB hoặc ops < 2 (chống hạ cấp bảo mật), và từ chối nếu mem > 1 GiB hoặc ops > 10 (chống file độc làm treo máy). Trên máy Android yếu, nếu đo lần đầu thấy quá 1,5 giây thì hạ xuống mem 32 MiB, ops 4 và ghi tham số vào keyfile.

### 6.2 Cây khoá trên Android

```text
Mật khẩu ──Argon2id(salt_pass)──► KEK_pass ──┐
Recovery key (32 B) ──kdf(id 1, "pdrecov_")──► KEK_rec ──┤  mỗi KEK bọc (AEAD) cùng một DEK
Keystore AES-256-GCM (cần vân tay) = KEK_bio ─┘
                    │
                    ▼
            DEK (32 B ngẫu nhiên, sinh 1 lần khi cài đặt)
                    ├─ kdf(id 1, "pdsqlcph") ─► khoá SQLCipher
                    └─ kdf(id 2, "pdbackup") ─► khoá bọc bản sao KEK_pass, KEK_rec trong settings_secure (mục 7.3)
            Trong CSDL (đã mã hoá):
                    ├─ attachments.file_key: khoá ngẫu nhiên riêng từng ảnh
                    └─ settings_secure: cặp khoá X25519 của điện thoại (dùng cho đồng bộ)
```

File `keyfile.json` ở `noBackupFilesDir`, không chứa bí mật nào ở dạng rõ:

```json
{
  "v": 1,
  "kdf": { "alg": "argon2id13", "ops": 3, "mem": 67108864 },
  "pass":     { "salt": "<b64>", "nonce": "<b64>", "ct": "<b64>" },
  "recovery": { "nonce": "<b64>", "ct": "<b64>" },
  "bio":      { "alias": "pd_bio_v1", "iv": "<b64>", "ct": "<b64>" }
}
```

- AD khi bọc: `"pd-keywrap-v1|pass"`, `"pd-keywrap-v1|recovery"`, `"pd-keywrap-v1|bio"` (chống đổi chỗ các trường với nhau). Với `bio`, AD đưa vào `Cipher.updateAAD` của Keystore GCM.
- Kích thước cố định, kiểm tra khi đọc: `salt` 16 B, `nonce` 24 B, `ct` của `pass`/`recovery` 48 B (DEK 32 B + tag 16 B), `iv` của `bio` 12 B, `ct` của `bio` 48 B. File lớn hơn 64 KiB, `v` khác 1 hoặc `alg` khác `argon2id13` bị từ chối.
- `bio` là `null` khi không bật vân tay.
- Ghi file kiểu atomic: ghi `keyfile.json.tmp` → `fsync` → đổi tên `keyfile.json` cũ thành `keyfile.json.prev` → đổi tên `.tmp` thành `keyfile.json` → `fsync` thư mục.
- `keyfile.json.prev` chỉ được dùng khi `keyfile.json` bị mất hoặc nội dung hỏng (quá lớn, không parse được, kể cả tham số KDF ngoài giới hạn). **Không bao giờ** thử `.prev` khi sai mật khẩu hay sai recovery key (nếu thử, mật khẩu cũ sẽ còn mở được app sau khi đã đổi). Cũng **không** dùng `.prev` khi `keyfile.json` còn đó mà tạm thời không đọc được (bị chương trình khác giữ, lỗi I/O): đọc lại khi tệp bị giữ (8 lần, khoảng 2 giây), rồi báo lỗi riêng `KeyfileUnavailable` (không phải "keyfile hỏng"; desktop báo "Một chương trình khác đang mở tệp…" ở màn khoá, không tính lần thử, không chạy KDF); xoá `.prev` và đọc lại sau khi ghi cũng thử lại như vậy. Desktop kiểm keyfile của bản mới hơn trên chính dữ liệu được giải mã (review 7e-D, 2026-12-18).
- Xoá `.prev` ngay sau lần mở khoá thành công bằng bản mới. Khi app tự ghi keyfile (đổi mật khẩu, tạo recovery key mới, bật/tắt vân tay), bản mới đã được mở thử bằng chính KEK mới trong RAM trước khi ghi; sau khi ghi, app đọc lại `keyfile.json`, so khớp từng byte với bản vừa ghi rồi xoá `.prev` ngay. Nếu tiến trình chết trước bước đó, `.prev` bị xoá ở lần mở khoá thành công kế tiếp bằng `keyfile.json`. Nếu phải dùng `.prev` và mở khoá thành công, `.prev` được đổi tên lại thành `keyfile.json`.
- **Recovery key** không bao giờ được lưu (kể cả dạng mã hoá); chỉ hiển thị một lần. Chỉ `KEK_rec` dẫn xuất từ nó
  được giữ, bọc bằng khoá con của DEK, để backup tự động bọc được khoá backup (mục 7.3; chủ dự án quyết định
  2026-12-06, review 4b-1 #3). Định dạng hiển thị: Base32 RFC 4648 (chữ `A–Z`, `2–7`, không padding) của 32 byte key = 52 ký tự = 13 nhóm × 4, cộng **1 nhóm kiểm tra** = 4 ký tự đầu của Base32(BLAKE2b-256(key)) (`crypto_generichash`, không khoá, 32 B); tổng 14 nhóm. Khi nhập: bỏ mọi khoảng trắng và dấu `-`, không phân biệt hoa thường, tự đổi `0→O`, `1→I`, `8→B`; sai độ dài, ký tự lạ, bit thừa cuối khác 0 hoặc sai nhóm kiểm tra thì báo "recovery key gõ sai" trước khi dẫn xuất khoá.
- **Keyfile và CSDL phải đi cùng nhau** (bảng ở mục 4.1). Mất keyfile (cả `keyfile.json` lẫn `.prev`) thì DEK mất theo: không mật khẩu hay recovery key nào mở được CSDL cũ, nên app không đi vào onboarding đè lên CSDL đó, mà hỏi người dùng (xoá sau khi gõ `XOÁ`/`XÓA`, hoặc khôi phục từ backup từ giai đoạn 4b). Mất CSDL mà còn keyfile: tầng dữ liệu không bao giờ tự tạo CSDL mới khi mở (`DatabaseMissingException`); chỉ onboarding (ngay sau khi ghi keyfile) và lựa chọn "Tạo nhật ký trống" của người dùng mới tạo CSDL.
- SQLCipher: truyền khoá thô dạng chuỗi `x'<64 ký tự hex>'` để bỏ bước PBKDF2 nội bộ (khoá đã đủ ngẫu nhiên). Giữ cấu hình mặc định của SQLCipher 4, bật `PRAGMA cipher_memory_security = ON`.

### 6.3 Các luồng mở khoá

- **Mật khẩu:** đọc keyfile → Argon2id → mở bọc DEK (sai mật khẩu thì AEAD báo lỗi) → mở CSDL → kiểm tra `SELECT count(*) FROM sqlite_master`.
- **Vân tay:** đây là **ngoại lệ duy nhất** cho quy tắc chỉ dùng libsodium: KEK_bio là khoá `AES/GCM/NoPadding` 256 bit của Android Keystore, IV 12 B do Keystore tự sinh (không truyền IV khi mã hoá), AD `"pd-keywrap-v1|bio"`. Khoá Keystore tạo với `setUserAuthenticationRequired(true)`, `setUserAuthenticationParameters(0, AUTH_BIOMETRIC_STRONG)`, `setInvalidatedByBiometricEnrollment(true)`, `setIsStrongBoxBacked(true)` (bắt `StrongBoxUnavailableException` thì tạo lại không dùng StrongBox). Mở khoá bằng `BiometricPrompt` kèm `CryptoObject(Cipher ở chế độ DECRYPT)`: vân tay thật sự giải mã DEK, không phải chỉ trả về đúng/sai. Khoá đối xứng đòi xác thực cho cả mã hoá, nên bật vân tay cũng phải qua `BiometricPrompt` với `Cipher` ở chế độ ENCRYPT. Android 10 (API 29) không có `setUserAuthenticationParameters`: dùng `setUserAuthenticationValidityDurationSeconds(-1)` (xác thực mỗi lần dùng, chỉ sinh trắc học).
- **Khoá vân tay bị vô hiệu** (`KeyPermanentlyInvalidatedException`, ví dụ sau khi thêm vân tay mới): xoá mục `bio`, bắt nhập mật khẩu, mời bật lại vân tay.
- **Lỗi Keystore khác** (khoá hỏng, `ProviderException`, `KeyStoreException`, alias lạ...): giữ mục `bio`, chuyển sang mật khẩu, hiện mã lỗi, không tự mở prompt vân tay lại trong phiên chạy đó; người dùng có thể tắt vân tay ngay từ màn hình khoá (4.2).
- **Bật vân tay** (Cài đặt): phải nhập lại mật khẩu hiện tại, qua cùng bộ đếm sai của 4.2, rồi mới tạo khoá Keystore và mở `BiometricPrompt`. Lý do: phiên đang mở cộng với một vân tay vừa thêm trong Cài đặt Android (người mượn máy biết PIN) không được phép tạo thêm một cách mở nhật ký lâu dài. Ngoại lệ duy nhất: bước 5 của onboarding (4.1).
- **Recovery key:** nhập key → mở bọc DEK → bắt buộc đặt mật khẩu mới ngay.
- **Đổi mật khẩu:** cần đang mở khoá và nhập lại mật khẩu cũ; salt mới; bọc lại DEK; CSDL giữ nguyên.
- **Tạo recovery key mới:** key cũ hết tác dụng với app, nhưng vẫn mở được các backup cũ đã tạo trước đó. Phải hiện cảnh báo này.
  - **Hiện thực 3e-1 (2026-12-16).** Nhập lại mật khẩu (tính vào bộ đếm 4.2) → hiện 14 nhóm như 4.1 → gõ lại 2 nhóm → mới ghi
    keyfile (chỉ thay mục `recovery`) và bản sao `KEK_rec` cho backup (7.3). Trước lúc ghi, key cũ vẫn dùng được.
  - App vào nền thì key mới bị ẩn (kể cả khi Argon2id còn đang chạy), nhập mật khẩu để xem lại; app khoá hoặc rời màn thì key mới
    bị bỏ, key cũ giữ nguyên, và app báo một lần rằng tờ vừa chép không dùng được. Màn hình giữ sáng tới khi gõ lại xong.
  - Xong thì mời "Sao lưu ngay".

### 6.4 Định dạng file ảnh mã hoá

```text
"PDAT" (4 B) | version u8 = 1 | secretstream header (24 B) | chunk_1 ... chunk_n
mỗi chunk: tối đa 64 KiB bản rõ + 17 B (ABYTES); chunk cuối có TAG_FINAL
AD của chunk đầu tiên = attachment id (UTF-8)
```

Đọc file mà không gặp `TAG_FINAL` = file bị cắt cụt → báo lỗi, không hiển thị phần đã giải mã.

**Hiện thực (4b-1, `shared/.../attachment/AttachmentCipher`).** `file_key` 32 B. Đọc: file lớn hơn kích thước của một
ảnh 32 MiB (mục 7.1), `magic` khác `PDAT` hoặc `version` khác 1 bị từ chối trước khi giải mã; `magic` và `version`
không nằm trong AD (chỉ `id` ảnh), đổi chúng chỉ làm file bị từ chối. Ảnh chỉ được trả về sau `TAG_FINAL`, khi không
còn byte nào phía sau; sai khoá, sai `id` (file của ảnh khác), sửa bất kỳ byte nào, cắt cụt hay thêm byte đều báo lỗi.
Ghi: ảnh tối đa 32 MiB; header secretstream mới, ngẫu nhiên mỗi lần. Golden file bất biến
`shared/src/jvmTest/resources/fixtures/attachment-v1.pdat` (SHA-256 ghim trong test): mọi phiên bản app sau phải đọc
được.

**Luật cho các phiên bản sau và cho `file_key` (review 4b-1 #7).** Version 1 không xác thực byte `version`. Mọi phiên
bản sau (2 trở đi) dùng AD chunk đầu `"PDAT|<version>|<id>"`, để không hạ hay nâng phiên bản được bằng cách sửa một
byte. `file_key` luôn là khoá mới, ngẫu nhiên, riêng cho mỗi file ghi ra (kể cả khi khôi phục từ backup và khi nhận
ảnh qua đồng bộ), không bao giờ dùng lại hay dùng cho việc khác.

### 6.5 Khoá trên desktop

```text
Mật khẩu desktop ──Argon2id(256 MiB)──► KEK_pass ──┐
(tuỳ chọn) Windows DPAPI ──► KEK_dpapi ──────────┴─► bọc DEK_desktop
DEK_desktop mã hoá outbox/index.bin, chứa:
   ├─ khoá riêng của từng bản nháp
   ├─ khoá bí mật X25519 của máy desktop
   └─ danh sách điện thoại đã ghép đôi (tên, khoá công khai)
```

**Định dạng và quy tắc (giai đoạn 5b).**

- `desktop_keyfile.json` (v1), ở gốc thư mục dữ liệu:

  ```json
  { "v": 1, "kdf": { "alg": "argon2id13", "ops": 3, "mem": 268435456 },
    "pass": { "salt": "<b64>", "nonce": "<b64>", "ct": "<b64>" },
    "dpapi": null }
  ```

  AD khi bọc: `"pd-desktop-keywrap-v1|pass"` (khác AD của Android, nên mục bọc của app này không mở được ở app kia). Kích thước, giới hạn tham số và cách kiểm như mục 6.1/6.2; trường lạ hoặc thiếu bị từ chối. Ghi atomic và quy tắc `.prev` như `keyfile.json` (mục 6.2), dùng chung code `GuardedFileStore` trong `shared`, trừ một điểm bên dưới. Đổi mật khẩu: nhập mật khẩu cũ (tính vào bộ đếm), salt mới, DEK, outbox và mục `dpapi` giữ nguyên.
- **Mục `dpapi` (5c, vẫn `v` = 1 theo quyết định của chủ dự án):** `null`, hoặc

  ```json
  "dpapi": { "blob": "<b64>", "nonce": "<b64>", "ct": "<b64>" }
  ```

  `blob` = `CryptProtectData(KEK_dpapi)` của Windows cho tài khoản hiện tại (`CRYPTPROTECT_UI_FORBIDDEN`, không entropy phụ, không mô tả vì mô tả nằm ở dạng rõ trong blob); KEK_dpapi là 32 B ngẫu nhiên mới cho mỗi lần bật. `nonce`/`ct`: DEK_desktop bọc bằng KEK_dpapi (XChaCha20-Poly1305, AD `"pd-desktop-keywrap-v1|dpapi"`, nên không mở mục này như mục `pass` hay ngược lại được). Kiểm khi đọc: `blob` 1–4096 B, `nonce` 24 B, `ct` 48 B, đủ đúng ba trường. Bản bọc được mở thử bằng chính KEK_dpapi trước khi ghi; KEK_dpapi bị xoá ngay sau khi dùng; bộ đệm native chứa KEK được ghi 0 trước `LocalFree`. Bản 5b (chưa phát hành) coi `dpapi` khác `null` là file hỏng. Golden file: `desktopApp/src/jvmTest/resources/fixtures/desktop-v1-dpapi/` (blob từ DPAPI giả của test, vì blob thật chỉ mở được trên máy tạo ra nó); golden `desktop-v1/` (`dpapi: null`) giữ nguyên.
- **Keyfile từ bản app mới hơn (5c, review 5b #6):** khác `keyfile.json` trên Android, nếu `desktop_keyfile.json` khai báo `v` lớn hơn 1 thì app báo "file khoá do phiên bản mới hơn tạo ra", **không** đọc `.prev` và không bao giờ đổi tên `.prev` đè lên nó (không tính lần thử, không chạy KDF). Như vậy chạy lại một bản app cũ không làm sống lại keyfile cũ (có thể mở bằng mật khẩu cũ) và không xoá keyfile mới. Mọi lỗi đọc khác vẫn theo quy tắc `.prev` của mục 6.2. Kiểm ở tầng desktop (`DesktopKeyfileStore`), `GuardedFileStore` không đổi.
- **Không có recovery key trên desktop** (mục 5.1).
- Bộ đếm sai mật khẩu `attempts.json` (`{"failures":N}`, không chứa bí mật): cùng số với mục 4.2 (5 lần → 30 giây, gấp đôi, tối đa 1 giờ); tăng và ghi atomic xuống đĩa **trước** khi chạy Argon2id; chỉ reset khi mở khoá thành công. Tính vào bộ đếm: mật khẩu ở màn hình khoá, mật khẩu cũ khi đổi mật khẩu, mật khẩu nhập lại khi tạo outbox trống. Desktop không có đồng hồ vừa đơn điệu vừa sống qua lần khởi động lại, nên mỗi lần mở app thời gian khoá được tính lại đủ từ đầu (chỉ làm khoá lâu hơn). File hỏng được coi là đang bị khoá (5 lần sai), không bao giờ về 0. Thiết lập lần đầu ghi `{"failures":0}` **trước** keyfile, nên khi đã có keyfile mà thiếu file bộ đếm (bị xoá) cũng coi là đang bị khoá. Bộ đếm chỉ làm chậm việc dò qua giao diện; người sửa được thư mục dữ liệu vẫn chép được keyfile ra dò ngoại tuyến.
- **File bộ đếm bị chương trình khác giữ (`fix/attempts-file-busy`, 2026-12-08):** Windows không cho thay một file đang mở (phần mềm diệt virus, bộ lập chỉ mục, OneDrive). Ghi `attempts.json` lỗi `FileSystemException` (trừ `NoSuchFileException`) thì thử lại 8 lần, chờ 50, 100, 200, 400, 400, 400, 400 ms (1,95 giây); trong lúc đó màn hình vẫn "Đang mở…". Hết lượt: không đếm được thì **không chạy Argon2id**; đúng mật khẩu (hoặc tài khoản Windows) mà không đặt lại được về 0 thì xoá DEK và **vẫn khoá**; đổi mật khẩu hay bật tài khoản Windows thì không ghi gì. Màn hình báo "Một chương trình khác đang mở tệp của Nhật Ký…" và dùng được ngay. Lần thử đó vẫn có thể đã được tính (fail-closed). Windows trả cùng `AccessDeniedException` cho file bị giữ và cho quyền ACL bị từ chối, nên lỗi quyền cũng được thử lại rồi báo cùng câu. Bước thay file dùng `MoveFileExW` (`WindowsFileOps`), nên mã lỗi Win32 được đổi sang đúng loại: 5, 32, 33 (từ chối truy cập, vi phạm chia sẻ, vi phạm khoá) thành `AccessDeniedException`, 2, 3 thành `NoSuchFileException` (review 7e-D, 2026-12-18; test giữ file thật trong `WindowsFileOpsTest`). Mọi lỗi bất ngờ khác ở màn khoá kết thúc bằng một câu báo chung, không có đường dẫn hay loại lỗi. Chỉ bộ đếm thử lại; keyfile và outbox theo dõi ở `docs/BACKLOG.md`.
- `outbox/index.bin` (v1): `"PDIX"` | version u16 big-endian = 1 | nonce 24 B | XChaCha20-Poly1305 với DEK_desktop, AD = 6 byte đầu + `"|pd-outbox-index-v1"`. Bản rõ: u32 big-endian độ dài JSON | JSON không chứa bí mật (`device_id`, `device_name`, `public_key`, `items [{item_id, state}]`, `peers []`) | khoá bí mật X25519 32 B | khoá 32 B của từng bản nháp theo thứ tự trong JSON. Khoá luôn nằm trong mảng byte, không bao giờ trong `String`; bộ đệm bản rõ được xoá trên mọi đường. `peers` thuộc v1 nhưng luôn rỗng cho tới giai đoạn 6. Tối đa 16 MiB.
- `outbox/<item_id>.bin` (v1): `"PDOI"` | version u8 = 1 | secretstream (chunk 64 KiB, `TAG_FINAL`, không byte thừa) của JSON bản nháp; AD chunk đầu `"PDOI|1|<item_id>"`.
- `outbox/<item_id>.<att_id>.bin` (v1): `"PDOA"` | version u8 = 1 | secretstream của ảnh; AD chunk đầu `"PDOA|1|<item_id>|<att_id>"`. ID trong AD ngăn mở một file như của bản nháp khác hay ảnh khác.
- Danh tính thiết bị: `device_id` UUIDv7, tên máy (mặc định `COMPUTERNAME`; cắt khoảng trắng hai đầu, 1–64 ký tự sau NFC, không có ký tự vô hình, như tên tag), cặp khoá X25519 sinh bằng `crypto_box_keypair`.
- Golden file: `desktopApp/src/jvmTest/resources/fixtures/desktop-v1/` (keyfile, `index.bin`, một bản nháp, một ảnh; tham số KDF tối thiểu; mật khẩu là fixture công khai ghi trong test). Lệnh sinh lại không bao giờ ghi đè.
- Thiết lập lần đầu: ghi keyfile rồi tạo outbox (như mục 4.1 bước 7). Bảng kiểm tra lúc khởi động (keyfile, kể cả `.prev` × outbox):

| Keyfile | Outbox | Hành vi |
|---|---|---|
| Có | Có | Màn hình khoá. |
| Không | Không | Thiết lập lần đầu. |
| Không | Có | "Không tìm thấy tệp khoá": outbox không bao giờ mở được nữa; chỉ xoá khi người dùng xác nhận. Hàm xoá từ chối chạy nếu còn keyfile. |
| Có | Không | Màn hình khoá; sau khi mở khoá hỏi "Tạo outbox trống" (danh tính mới, phải ghép đôi lại). Outbox đọc được, hoặc từ bản app mới hơn, không bao giờ bị thay. |

### 6.6 Phiên làm việc và vệ sinh bộ nhớ

- Khoá luôn nằm trong `ByteArray`, không bao giờ là `String`. Xoá bằng `sodium_memzero` (hoặc `fill(0)`) ngay khi không dùng.
- Mật khẩu từ `TextField` của Compose là `String` (không xoá được). Chấp nhận giới hạn này nhưng: chuyển sang `ByteArray` ngay, xóa state của ô nhập sau khi dùng, không giữ trong ViewModel. Ngoại lệ (chủ dự án, 2026-12-19): chữ đang gõ trong ô bí mật được giữ trong ViewModel của màn (`SecretFieldStates`) chỉ để qua thay đổi cấu hình (xoay, Sáng/Tối, chia đôi); bị xoá khi app rời màn, khi ô rời màn, khi app vào nền và khi màn đóng; không bao giờ vào Bundle (chỉ tên ngẫu nhiên của ô được lưu). Giới hạn đã biết của Compose 1.13 (review fix-password-a11y-exposure #8): mỗi lần semantics của ô được tính lại (mỗi phím gõ), Compose tự tạo thêm hai `String` của chữ trong ô (`InputText`, `EditableText` trước khi bị che cho trợ năng, mục 9.1), nên số bản sao trong RAM tăng theo số phím gõ chứ không chỉ một; không xoá được (T8, ngoài phạm vi).
- **Khoá app khi:** app vào nền quá thời gian cài đặt (`ProcessLifecycleOwner` `ON_STOP` + hẹn giờ), tắt màn hình (`ACTION_SCREEN_OFF`, khoá ngay), bấm nút khoá.
- **Khi khoá:** lưu bản đang soạn → đóng Room → xoá DEK → xoá cache ảnh trong RAM → xoá back stack, về màn hình khoá → huỷ phiên đồng bộ đang chạy.
  - Cache ảnh trong RAM (Giai đoạn 3a, thay cho Coil): `PhotoCache`, LRU tối đa 1/8 heap và 64 MiB, chỉ trong RAM.
    Mỗi ảnh gắn với "lần khoá" (`lockGeneration`) lúc bắt đầu giải mã: ảnh giải mã xong sau một lần khoá bị bỏ ngay,
    không bao giờ được hiện hay giữ lại. Cache bị xoá ở listener khoá và lần nữa ở bước đóng của việc khoá; bitmap bị
    xoá điểm ảnh và thu hồi trên luồng chính (kể cả ảnh đã bị đẩy khỏi cache mà chưa được dọn khỏi RAM), và màn hình không bao giờ vẽ một bitmap đã thu hồi. ViewModel của màn
    ảnh bị bỏ cùng back stack, chỉ giữ id.
  - Thứ tự thực hiện (giai đoạn 2a): `lock()` chuyển sang Locked **ngay** trên luồng gọi (main), chạy các listener khoá (màn hình khoá hiện ra, back stack bị xoá); từ lúc đó mọi truy vấn CSDL mới bị từ chối (`SessionLockedException`). Sau đó, trên **một luồng riêng**, tuần tự: lưu (flush tự lưu) → đóng CSDL → xoá DEK. Bước lưu bị giới hạn 2 giây; quá hạn thì vẫn đóng CSDL và xoá DEK (chữ chưa kịp lưu được giữ trong RAM tới lần mở khoá sau, mục 4.4). Chỉ chính các bước dọn dẹp này được dùng CSDL sau khi đã Locked. Mở khoá lại ngay: truy vấn đầu tiên chờ việc dọn dẹp lần trước xong rồi mới mở lại CSDL.
  - Bước đóng CSDL chờ các truy vấn đang chạy dở (ghi, nạp một trang của timeline, dọn thùng rác) xong rồi mới đóng thật, tối đa 2 giây; quá hạn thì vẫn đóng để luôn xoá được DEK. Lý do: đóng khi một transaction ghi còn đang chạy thì kết nối của nó không bao giờ được trả lại (Room thử mở lại CSDL bằng khoá đã xoá) và giữ khoá ghi, lần mở khoá sau gặp `database is locked` (thấy trên điện thoại ngày 2026-12-05). Mọi kết nối đặt `PRAGMA busy_timeout = 5000` (chờ tối đa 5 giây khi kết nối khác đang giữ khoá ghi) làm lưới an toàn.
  - CSDL mở lười ở truy vấn đầu tiên sau khi mở khoá, trên luồng IO: khoá SQLCipher = `kdf(DEK, id 1, "pdsqlcph")`, truyền dạng `x'<hex>'`, `PRAGMA cipher_memory_security = ON`; ngay khi mở thì xoá thật bài quá 30 ngày trong thùng rác, sau đó mỗi giờ khi CSDL còn mở. Việc dọn thùng rác lỗi (ví dụ CSDL vẫn bận sau `busy_timeout`) không bao giờ làm thất bại việc mở khoá: bỏ qua và thử lại sau 1 phút.
  - Việc xoá back stack chạy từ listener khoá của `SessionManager`, không qua recomposition, vì Compose dừng recompose khi Activity đã `onStop`. Mọi màn hình đều cần mở khoá, trừ onboarding, màn hình khoá và màn hình recovery key. Các entry bị pop bị huỷ (DESTROYED) và ViewModel của chúng bị xoá ngay cả khi app đang ở nền, kể cả màn vừa bấm Back mà hiệu ứng chuyển màn chưa xong; phần composable còn lại được giải phóng ngay khi app quay lại, trước khung hình đầu tiên.
  - **Các tab không hiện (Giai đoạn 3c, 2026-12-16; review cùng 3e-1).** Navigation giữ trạng thái và ViewModel của các tab đã
    rời **ngoài** back stack, nên pop back stack không chạm tới chúng (chữ đang tìm và danh sách bài sẽ sống qua lần khoá);
    `clearBackStack` của thư viện chỉ nhả ViewModel khi Compose vẽ lại, tức là không chạy khi app ở nền. Vì vậy
    `leaveProtectedScreens` đưa các tab đó trở lại back stack (`restoreHiddenTabs`) rồi pop tất cả trong cùng một lượt. Test:
    `MainTabsTest` (Navigation thật, không chờ vẽ lại), `NavLockInstrumentedTest` (khoá khi app ở trước và ở nền).
  - Khoá trong lúc đang mở khoá (ví dụ tắt màn hình khi Argon2id đang chạy): mỗi lần khoá tăng một bộ đếm "lần khoá"; lần mở khoá nào bắt đầu trước lần khoá đó thì khi KDF xong sẽ xoá DEK và giữ app ở trạng thái khoá.
- Ô nhập mật khẩu và recovery key: sau khi dùng, xoá cả nội dung lẫn lịch sử hoàn tác (Ctrl+Z không khôi phục được). Ô recovery key không cho cắt/sao chép (dán vẫn được).
  - App desktop (2026-12-05): mọi ô mật khẩu (khoá, thiết lập, đổi mật khẩu, bật DPAPI, xuất gói) tắt hẳn hoàn tác/làm lại: `Ctrl+Z`, `Ctrl+Y`, `Ctrl+Shift+Z` không làm gì, và lịch sử hoàn tác bị xoá ngay khi xuất hiện, nên nội dung đã xoá (do người dùng hay do app) không bao giờ quay lại.
  - Lần sai mật khẩu nào vừa bắt đầu thời gian khoá (lần thứ 5, SPEC 4.2) thì báo "bị khoá" ngay, kèm đếm ngược và vô hiệu ô/nút, không đợi tới lần thử sau; áp dụng cho mở khoá, đổi mật khẩu và bật DPAPI.

### 6.7 Danh sách cấm (review phải tìm và loại bỏ)

- AES/ECB, AES/CBC không có MAC, `java.util.Random` cho mục đích mật mã, `MessageDigest` để băm mật khẩu, PBKDF2 với số vòng thấp.
- Nonce cố định, nonce đếm tay, dùng lại nonce.
- Khoá, salt, mật khẩu mẫu viết cứng trong code (kể cả trong test, trừ fixture có ghi chú rõ).
- So sánh bí mật bằng `==` hoặc `contentEquals`.
- Tự thiết kế handshake, tự ghép "encrypt-then-MAC".
- Bắt lỗi giải mã rồi âm thầm bỏ qua, hoặc dùng dữ liệu chưa xác thực xong.

## 7. Backup và khôi phục

Backup là một file `.pdbak` duy nhất, mã hoá xác thực, mở được bằng mật khẩu **hoặc** recovery key trên bất kỳ máy Android nào cài app. Nội dung là dữ liệu xuất theo logic (JSON + ảnh), không phải bản sao file CSDL, nên không phụ thuộc phiên bản schema hay SQLCipher.

### 7.1 Nội dung trước khi mã hoá

Một file ZIP (chỉ tồn tại trong luồng, không ghi ra đĩa):

```text
manifest.json      # { format: 1, schema_version, app_version, created_at, counts, attachments: [{id, sha256, size}] }
entries.jsonl      # mỗi dòng một bài, kèm danh sách tag_id và attachment_id
tags.json
templates.json
settings.json      # chỉ các cài đặt hiển thị/viết; KHÔNG có khoá, KHÔNG có thiết bị đã ghép đôi
attachments/<id>   # ảnh ở dạng rõ, nằm bên trong luồng đã mã hoá
```

Ảnh được ghi không nén (ZIP `STORED`, 2026-12-17), vì JPEG và WebP đã nén: nén lại chỉ giảm khoảng 1 % mà tốn hơn nửa thời gian sao lưu (`docs/design/backup-speed.md`). Các file JSON vẫn nén. Định dạng không đổi: reader nhận cả hai cách, nên bản sao lưu cũ và bản app cũ vẫn đọc được. `.pdpkg` (mục 5.4) và file ZIP xuất Markdown (mục 4.15) làm như vậy.

Không đưa vào backup: khoá thiết bị X25519, danh sách máy đã ghép đôi, `received_items`, keyfile. Sau khi khôi phục sang máy mới phải ghép đôi lại laptop.

`settings.json` chỉ được chứa các khoá dưới đây (danh sách cho phép `BackupSettingKeys` trong `shared`). Writer gặp khoá hoặc giá trị khác thì ném lỗi, nên khoá trong `settings_secure` (`KEK_pass`, `KEK_rec`, khoá X25519) hay cài đặt bảo mật không thể lọt vào backup. Reader bỏ qua (và đếm, `ignoredSettings` trong bản tóm tắt) khoá lạ hoặc giá trị sai thay vì từ chối cả file: backup của người khác không ghi được cài đặt tuỳ ý vào máy (ví dụ `biometric_enabled`, `failed_attempts`), còn backup tạo từ bản app mới hơn có thêm cài đặt vẫn khôi phục được. Thêm khoá mới là thay đổi SPEC.

| Khoá | Giá trị |
| --- | --- |
| `theme` | `light`, `dark`, `system` |
| `font_scale` | số thập phân `0.5`–`2.0` (dạng `1.0`, `1.25`) |
| `week_start` | `monday`, `saturday`, `sunday` |
| `language` | `vi`, `en` |
| `mood_enabled`, `on_this_day_enabled` | `true`, `false` |

**Đúng sáu cài đặt hiển thị này được mang theo (chủ dự án, 2026-12-16; hiện thực 3e-2).** `BackupSettingsSource` đọc từng khoá theo tên,
không duyệt `settings_secure`: `theme` và `language` lấy từ ngoài CSDL (3.5, `LocaleManager` từ API 33), bốn khoá còn lại từ
`settings_secure`. Khoá chưa từng chọn thì bỏ qua. **Không** mang theo cài đặt bảo mật (thời gian tự khoá, xoá sau 20 lần sai) và cài
đặt gắn với máy (vân tay, thư mục sao lưu tự động, giờ nhắc, dịch vụ trợ năng đã tin). Định dạng `.pdbak` không đổi.

**Quy tắc khi đọc ZIP** (file backup có thể bị sửa hoặc do người khác tạo):

- `manifest.json` bắt buộc là mục đầu tiên; mỗi tên chỉ xuất hiện một lần; phải có đủ 5 file JSON.
- Thứ tự bắt buộc (đúng thứ tự writer ghi): `manifest.json`, `tags.json`, `templates.json`, `settings.json`, `entries.jsonl`, rồi mới tới các `attachments/<id>`. Nhờ vậy khi khôi phục, tag có trước bài dùng nó và bài có trước ảnh của nó (khoá ngoại mục 3.2 luôn thoả theo thứ tự đến).
- Chỉ chấp nhận đúng các tên ở trên; `attachments/<id>` với `id` là UUID chữ thường dạng 8-4-4-4-12 và phải có trong manifest. Từ chối `..`, `.`, đường dẫn tuyệt đối, `\`, `:`.
- Mỗi ảnh phải đúng kích thước và SHA-256 ghi trong manifest; số bài, tag, mẫu bài phải khớp `counts`.
- Nội dung phải ghi được vào schema mục 3.2. Reader và writer dùng chung một bộ kiểm tra (`BackupRules`), nên "Kiểm tra file backup" không bao giờ báo hợp lệ một file mà lúc khôi phục bị từ chối, và điện thoại không tạo ra file như vậy:
  - `id` của bài, tag, mẫu bài, ảnh và `entry_id` của ảnh là UUID chữ thường, không trùng; `entry_date` là ngày có thật (`LocalDate`); `mood` rỗng hoặc 1–5; `origin` là `android`, `desktop` hoặc `import`; `tz_offset_min` trong khoảng ±1080 phút (±18 giờ, mọi múi giờ thật đều nằm trong đó); `created_at`, `updated_at` ≥ 0.
  - Tag: tên không rỗng, không trùng theo `TagNames.key` (mục 5.4, đúng cách điện thoại so tên tag). Tên dài hơn **256 ký tự như đã ghi** bị từ chối trước khi chuẩn hoá NFC, ở cả writer lẫn reader (2026-12-17; lỗi riêng `TagTooLong` mang id của tag, không mang tên); không dùng mức 64 của `.pdpkg` để tag dài gõ từ trước khi có giới hạn (mục 4.10) vẫn sao lưu và khôi phục được. Ngoại lệ: tag dài hơn 256 ký tự gõ từ trước làm sao lưu thất bại cho tới khi người dùng đổi tên nó (bản sao lưu cũ chứa tag như vậy cũng không khôi phục được). **Sao lưu báo đúng lý do** (7b, 2026-12-17): giới hạn, tag và mẫu được kiểm **trước khi mở file đích** (file chọn để ghi đè giữ nguyên); khi thất bại, màn Sao lưu nói nhật ký vượt giới hạn, hoặc nêu tên tag cần đổi, hoặc ngày và tiêu đề bài có ảnh mất hay hỏng (chỉ trên màn hình, không log); sao lưu tự động gặp các lỗi này thì ghi lỗi `CONTENT` và chờ 24 giờ như các lỗi chỉ người dùng sửa được (mục 7.3). Luật ký tự vô hình của `.pdpkg` **không** áp dụng cho backup, vì điện thoại không chặn chúng khi gõ: backup phải luôn khôi phục được dữ liệu thật.
  - Mọi `tag_ids` của bài có trong `tags.json`, không lặp.
  - Ảnh: `kind = image`, `mime` là `image/jpeg` hoặc `image/webp`, `sha256` là 64 ký tự hex chữ thường, `size` từ 0 tới 32 MiB; `width`, `height` rỗng hoặc 1–16384 (tránh chia cho 0 hay bố cục khổng lồ khi hiển thị); `position` ≥ 0; `created_at` ≥ 0; mọi `attachment_ids` của bài có trong manifest và thuộc đúng bài đó, mỗi ảnh thuộc đúng một bài, không có ảnh thừa.

**Giới hạn chống zip bomb** (đếm trên số byte thật sự đọc được trong lúc giải nén, dừng ngay khi vượt, không bao giờ tin kích thước khai báo trong ZIP hay manifest, không cấp phát trước theo kích thước đó):

| Giới hạn | Giá trị |
| --- | --- |
| **Mỗi ảnh** (`attachments/<id>`) | **32 MiB** (ảnh đã nén lại ở cạnh dài 2560 px thường dưới 10 MB). Writer cũng từ chối ảnh lớn hơn, nên không tạo ra backup không đọc lại được |
| Số ảnh | 100 000 (số mục trong ZIP ≤ 100 005) |
| Số bài | 1 000 000 (riêng `.pdbak`) |
| Tổng kích thước ảnh **khai báo** trong manifest | 32 GiB, từ chối trước khi đọc ảnh nào |
| `manifest.json` | 32 MiB (đủ cho 100 000 ảnh với mọi giá trị; có test) |
| Số tag, số mẫu bài | 100 000; 10 000 |
| Tag và ảnh của một bài | 10 000 mỗi loại |
| Độ lồng nhau của JSON | 16 cấp (định dạng hiện tại cần 3) |
| `tags.json`, `templates.json` | 16 MiB mỗi file |
| `settings.json` | 1 MiB |
| `entries.jsonl` | 2 GiB; mỗi dòng (một bài) 16 MiB |
| Tổng giải nén | 32 GiB |
| Header (mục 7.2) | 64 KiB, kiểm trước khi đọc |

**Siết ngày 2026-12-17 (chủ dự án duyệt):** số bài, tổng khai báo, `manifest.json` (trước là 64 MiB), `settings.json` (trước là 16 MiB), số tag và mẫu bài, tag và ảnh của một bài, độ lồng nhau. `.pdpkg` dùng chung các giới hạn về ảnh, manifest, tổng khai báo và độ lồng nhau; bài và tag của gói có giới hạn riêng (mục 5.4). Độ lồng nhau được đếm trên byte trước khi giải mã, cho mọi JSON bên trong luồng (header đã có giới hạn 64 KiB); số phần tử được đếm trong lúc đọc danh sách. Writer từ chối như reader ở các giới hạn về số lượng và tổng khai báo; giới hạn về byte được phát hiện ở bước đọc lại sau khi ghi. Phiên bản định dạng không tăng, và không giới hạn nào dưới mức app tạo ra được khi dùng thật.

SHA-256 của ảnh được tính một lần trên cả ảnh (`crypto_hash_sha256`), nên mỗi ảnh nằm trọn trong RAM khi kiểm tra; giới hạn 32 MiB làm cận bộ nhớ đó. Còn lại mọi thứ chạy theo luồng (test: 300 MB ảnh với heap 128 MiB).

### 7.2 Định dạng file .pdbak

```text
magic      "PDBK"                  4 B
version    u16 big-endian = 1     2 B
hdr_len    u32 big-endian         4 B
header     JSON UTF-8, hdr_len B  (toàn bộ magic+version+hdr_len+header là AD của chunk đầu tiên)
ss_header  24 B                   (secretstream header)
chunks     mỗi chunk ≤ 64 KiB bản rõ + 17 B; chunk cuối TAG_FINAL
```

```json
{
  "created_at": 1764480000000,
  "kdf": { "alg": "argon2id13", "ops": 3, "mem": 67108864, "salt": "<b64>" },
  "wrap_pass":     { "nonce": "<b64>", "ct": "<b64>" },
  "wrap_recovery": { "nonce": "<b64>", "ct": "<b64>" }
}
```

- Mỗi backup có một khoá ngẫu nhiên riêng BK (32 B), bọc hai lần: bằng khoá sinh từ mật khẩu (salt mới) và bằng khoá sinh từ recovery key. AD khi bọc: `"pd-backup-v1|pass"` và `"pd-backup-v1|recovery"`; `ct` 48 B, `nonce` 24 B, `salt` 16 B. Header JSON có đúng 4 trường trên; trường lạ, `alg` khác `argon2id13` hoặc tham số ngoài giới hạn mục 6.1 bị từ chối trước khi chạy Argon2id. `version` lớn hơn 1: báo "file từ phiên bản app mới hơn"; `version` nhỏ hơn 1 (chưa từng có): báo file hỏng.
- Đọc hai lượt, không cần file tạm: lượt 1 (kiểm tra) giải mã toàn bộ và đối chiếu mọi thứ; lượt 2 (khôi phục) dùng lại BK, so khớp lại header với lượt 1, đẩy dữ liệu vào đích và chỉ `commit` sau `TAG_FINAL`, không có byte thừa, mọi SHA-256 khớp; lỗi bất kỳ thì `abort` (CSDL rollback).
- Header **không** chứa số lượng bài, khoảng ngày hay tên thiết bị (tránh lộ siêu dữ liệu). Những thông tin này nằm trong `manifest.json` đã mã hoá.
- Tên file: `PrivateDiary-YYYYMMDD-HHmm.pdbak`. Ngày giờ trong tên file là siêu dữ liệu duy nhất bị lộ; có tuỳ chọn đặt tên ngẫu nhiên.
- Phải có **test file mẫu cố định** (golden file) trong repo: mỗi phiên bản app sau này vẫn phải đọc được backup của phiên bản trước.

### 7.3 Tạo backup

- **Thủ công:** người dùng chọn nơi lưu qua Storage Access Framework (`ACTION_CREATE_DOCUMENT`): bộ nhớ máy, thẻ nhớ, USB OTG, hoặc app Google Drive/Dropbox (app của họ xử lý việc tải lên; app nhật ký không cần quyền Internet).
- Mặc định dùng mật khẩu app; có tuỳ chọn đặt mật khẩu backup riêng.
- **Tự động:** người dùng cấp quyền một thư mục (`ACTION_OPEN_DOCUMENT_TREE`, giữ quyền lâu dài). Vì khi app đang khoá thì không có DEK để đọc CSDL, backup tự động chạy **ngay trước khi khoá app** nếu lần backup gần nhất đã quá chu kỳ (hằng ngày hoặc hằng tuần), chạy bằng WorkManager expedited với một bản DEK tạm, xoá ngay khi xong.
- Backup tự động không hỏi lại mật khẩu, nên cần sẵn `KEK_pass` và `KEK_rec`. Mỗi khi đặt/đổi mật khẩu hoặc tạo recovery key, lưu vào `settings_secure` bản `KEK_pass` (kèm `salt_pass` và tham số KDF) và bản `KEK_rec`, cả hai được bọc bằng DEK. Backup tự động dùng chúng để bọc BK và ghi `salt_pass` vào header, nên vẫn mở được bằng mật khẩu hoặc recovery key, dù phiên được mở bằng vân tay. Đổi mật khẩu không ảnh hưởng backup cũ: chúng vẫn mở bằng mật khẩu cũ (phải hiện thông báo này khi đổi mật khẩu).
- **Định dạng bản sao KEK (4b-1, `shared/.../crypto/KekCopies`).** Mỗi bản sao là một chuỗi JSON (giá trị trong
  `settings_secure`): `KEK_pass` = `{"v":1,"kdf":{"alg":"argon2id13","ops":…,"mem":…},"salt":"<b64>","nonce":"<b64>","ct":"<b64>"}`,
  `KEK_rec` = `{"v":1,"nonce":"<b64>","ct":"<b64>"}`. `ct` là XChaCha20-Poly1305 của KEK 32 B (48 B) với nonce ngẫu
  nhiên mới mỗi lần ghi, khoá `kdf(DEK, id 2, "pdbackup")` (mục 6.2), không bao giờ dùng thẳng DEK. AD:
  `"pd-kekcopy-v1|recovery"` cho `KEK_rec`; `"pd-kekcopy-v1|pass|argon2id13|<ops>|<mem>|"` nối với 16 byte `salt` cho
  `KEK_pass`, nên không đổi chỗ được hai bản sao, không sửa được `salt` hay tham số Argon2id. Đọc: tối đa 4 KiB, `v`
  kiểm trước, trường lạ bị từ chối, kiểm từng độ dài (`salt` 16 B, `nonce` 24 B, `ct` 48 B) và tham số Argon2id theo
  mục 6.1 trước khi giải mã. Chỉ nhận đúng dạng chuẩn mà app ghi ra (thứ tự trường như trên, không khoảng trắng, số
  thập phân ASCII không có số 0 đứng đầu, Base64 chuẩn có padding; không khoá trùng): `<ops>`, `<mem>` trong AD cũng ở
  dạng số thập phân đó. Golden file bất biến `fixtures/kekcopy-v1-pass.json`, `fixtures/kekcopy-v1-recovery.json`
  (SHA-256 ghim trong test).
- **Hệ quả đã chấp nhận của bản sao KEK (review 4b-1 #3, #5; chủ dự án quyết định 2026-12-06).** Bản sao `KEK_rec` có
  đúng quyền của recovery key, bản sao `KEK_pass` có quyền ngang mật khẩu đối với keyfile và mọi backup tự động. Vì vậy
  lộ DEK kéo theo lộ mọi backup bọc bằng `KEK_rec` hiện tại (kể cả bài đã xoá khỏi máy nhưng còn trong backup cũ, và
  backup thủ công đặt mật khẩu riêng), không chỉ dữ liệu đang có trên máy. Chỉ T8 (ngoài phạm vi) lấy được DEK mà không
  có mật khẩu hay vân tay; đổi lại, backup tự động chạy được mà không hỏi mật khẩu. Có một vòng khoá (DEK → khoá con
  `pdbackup` bọc `KEK_pass`/`KEK_rec`, còn `KEK_pass`/`KEK_rec` bọc DEK trong keyfile), nằm ngoài các chứng minh an toàn
  thông thường của AEAD (mã hoá phụ thuộc khoá); được chấp nhận vì khoá bọc là khoá con qua KDF chứ không phải DEK, bản
  sao còn nằm trong trang SQLCipher (khoá cũng từ DEK), và chưa có tấn công đã biết với XChaCha20-Poly1305.
- **Bản sao phải khớp keyfile hiện tại (review 4b-1 #1, làm ở 4b-2).** Keyfile và CSDL không cập nhật cùng lúc được,
  nên bản sao có thể cũ (app chết giữa lúc đổi mật khẩu/recovery key, hạ phiên bản app). Trước mỗi lần dùng bản sao để
  bọc khoá backup: mở thử slot `pass` và `recovery` của keyfile hiện tại bằng KEK trong bản sao (mỗi slot một phép AEAD,
  không chạy Argon2id) và so `salt`, tham số Argon2id của bản sao với keyfile. Không khớp thì không backup bằng bản sao
  đó, báo người dùng, và làm mới bản sao ở lần nhập mật khẩu hoặc recovery key kế tiếp.
- **Hiện thực 4b-2 (bản sao KEK, backup thủ công).**
  - Bản sao nằm trong `settings_secure` (`kek_pass_copy`, `kek_rec_copy`) và được ghi ở những lúc app vốn có KEK, không
    chạy thêm Argon2id: onboarding (cả hai, ngay khi có CSDL mới), mỗi lần mở khoá bằng mật khẩu (`KEK_pass`, chỉ ghi khi
    bản đang giữ thiếu hoặc không khớp keyfile), đổi mật khẩu (`KEK_pass` mới), mở bằng recovery key (cả hai). Mở bằng
    vân tay không có KEK nên không cập nhật. Việc ghi chạy nền; app khoá hay CSDL lỗi thì bỏ qua: `KEK_pass` được ghi
    lại ở lần mở khoá bằng mật khẩu kế tiếp, `KEK_rec` được hỏi ở lần backup kế tiếp. Bản sao luôn được kiểm với keyfile
    trước khi dùng (review 4b-1 #1), nên một lần ghi bị mất không bao giờ khiến backup bọc bằng thông tin cũ.
  - Trước MỖI backup thủ công: nhập lại mật khẩu app (tính vào bộ đếm, mục 4.2; review 4b-2 #6: nếu không, người cầm
    máy đang mở khoá xuất được, không cần mật khẩu, một file bọc bằng `KEK_pass` để dò mật khẩu ngoài app). Đúng thì
    bản sao `KEK_pass` được ghi mới. Bản sao `KEK_rec` thiếu hoặc cũ thì hỏi thêm recovery key một lần (máy cài trước
    4b; chỉ giữ `KEK_rec` nếu recovery key mở được keyfile hiện tại). Backup tự động (4b-4) không hỏi.
  - Backup thủ công: chọn nơi lưu bằng `ACTION_CREATE_DOCUMENT`, tên `PrivateDiary-YYYYMMDD-HHmm.pdbak` hoặc tên ngẫu
    nhiên không lộ ngày giờ. Mặc định bọc bằng bản sao (mở bằng mật khẩu app hoặc recovery key). Mật khẩu backup riêng:
    mật khẩu app đã được nhập lại như trên (người cầm máy đang mở khoá không xuất được nhật ký dưới mật khẩu của họ),
    mật khẩu riêng theo cùng luật với mật khẩu chính, Argon2id với salt mới và tham số của máy; `KEK_rec` vẫn bọc
    khoá backup.
  - Không bao giờ để lại file backup dở mà không báo: ngay khi chọn xong, `settings_secure` giữ dấu
    `manual_backup_pending` (URI của tài liệu, không có nội dung) kèm tên hiển thị của nó (`manual_backup_pending_name`),
    và app giữ quyền bền (`takePersistableUriPermission`) trên tài liệu để còn xoá được sau khi tiến trình chết; quyền
    được trả lại khi backup xong hoặc tài liệu đã xoá (review 4b-2 #2). Ghi xong thì giải mã lại toàn bộ ngay từ tài
    liệu đó (header phải mang đúng salt và tham số của `KEK_pass`, hai lớp bọc phải ra cùng một khoá, rồi kiểm cả file
    như mục 7.4), đạt mới xoá dấu. Ghi hay kiểm lỗi, huỷ (rời màn hình), thiếu bản sao: xoá tài liệu và gỡ dấu, báo kèm
    tên file (không xoá được thì bảo người dùng tự xoá đúng file đó; tài liệu đã mất tính là đã xoá, review 4b-2 #1).
    App khoá giữa chừng: luồng ghi/đọc kiểm thế hệ khoá ở mỗi lần đọc/ghi nên dừng ngay, không xử lý thêm khoá hay bản
    rõ nào (review 4b-2 #3); tài liệu bị xoá; dấu không gỡ được lúc khoá nên lần mở khoá sau báo lại. Tiến trình bị
    giết: dấu còn, lần sau báo và xoá tài liệu. Dấu chỉ được gỡ khi vẫn là của đúng tài liệu đó, và nút "Tạo backup" chỉ
    bật sau khi dấu cũ đã được xử lý (review 4b-2 #9). Báo ở trang Cài đặt và màn
    "Backup & khôi phục". Với backup thủ công, tài liệu do hộp chọn tạo là file chính thức (SAF không bảo đảm đổi tên
    được, quyết định H); việc kiểm sau khi ghi và dấu thay cho bước "ghi tạm rồi đổi tên".
  - `settings.json` mang sáu cài đặt hiển thị từ 3e-2 (mục 7.1); backup tạo trước đó có `settings.json` rỗng.
  - **Giới hạn đã biết:** nguồn backup đọc CSDL bằng nhiều truy vấn ngắn (để lệnh khoá không phải chờ cả lần backup),
    không có ảnh chụp nhất quán; vòng dọn thùng rác chạy đúng lúc có thể xoá bài hoặc ảnh giữa chừng. Khi đó writer hoặc
    bước kiểm phát hiện lệch (số bài so với manifest, ảnh thiếu), backup báo lỗi và tài liệu bị xoá; người dùng chỉ cần
    thử lại (review 4b-2 #10).
  - **Giới hạn đã biết:** provider không cấp quyền bền thì sau khi tiến trình chết app chỉ báo (kèm tên file) mà không
    xoá được tài liệu dở.
  - "Tạo recovery key mới" (6.3) ghi mới luôn bản sao `KEK_rec`; không ghi được thì lần backup sau hỏi recovery key một lần (an
    toàn nhờ phép kiểm với keyfile).
  - **App tự khoá khi người dùng còn ở hộp chọn** (fix/autolock-during-picker, 2026-12-15): app vẫn khoá đúng thời gian
    tự khoá (mục 6.6), không gia hạn, nên DEK không ở trong RAM lâu hơn. Hộp "Chọn nơi lưu" (tạo tài liệu rỗng ngay khi
    người dùng chọn) được đăng ký ở cấp Activity, nên kết quả luôn về `PickerGate` kể cả khi màn Sao lưu đã bị bỏ, và
    cả khi Android đã giết tiến trình lúc app ở nền (bộ đăng ký kết quả của Activity được khôi phục). Kết quả của một
    phiên đã khoá kể từ lúc mở hộp chọn (hoặc không ai chờ) được dọn ngay, không cần khoá, ở luồng IO: tài liệu chỉ bị
    xoá khi provider báo đúng 0 byte; tài liệu có dữ liệu hoặc không rõ kích thước là file có sẵn người dùng chọn để ghi
    đè (hộp chọn hỏi "Ghi đè?" rồi trả về đúng file đó), được **giữ nguyên** (review fix-trash-purge-and-picker #1).
    Cùng quy tắc ở sao lưu thủ công: file có sẵn được chọn chỉ có thể bị xoá sau khi app đã bắt đầu ghi đè lên nó (khi
    đó nội dung cũ đã mất); huỷ, thiếu khoá, khoá app hay tiến trình bị giết trước lúc đó đều giữ nguyên file và báo
    "vẫn giữ nguyên". "Đã bắt đầu ghi" tính từ lúc **mở được** file để ghi (2026-12-16): không mở được thì file cũ còn nguyên; tiến
    trình bị giết ngay sau khi mở thì file còn lại rỗng, lần mở khoá sau xoá nó và báo bản sao lưu chưa xong; nơi lưu không báo kích thước thì app không xoá gì và nói rõ là không chắc file còn nguyên. Android không có hộp
    chọn file (ứng dụng Tệp bị tắt) thì app báo, coi như người dùng bấm huỷ. Mỗi lúc chỉ mở một hộp "Chọn nơi lưu" (bấm hai lần không mở hộp thứ hai). Hộp chọn không tạo gì
    (kiểm tra file, khôi phục, chọn thư mục sao lưu tự động) bị bỏ dở thì không có gì để xoá. Mọi trường hợp để lại một
    thông báo **chỉ trong RAM** (có tên file, không có nội dung nhật ký), hiện một lần ở màn đầu tiên hỏi tới sau khi
    mở khoá (từ Giai đoạn 3a: dòng thời gian, màn đầu tiên sau khi mở khoá; và Cài đặt, Sao lưu, Khôi phục). Hộp chọn
    không tạo gì báo kết quả cho `PickerGate.delivered()`, hàm này cho biết kết quả có dùng được không: chỉ khi hộp
    chọn được mở trong chính phiên đang mở khoá (Giai đoạn 3a: ảnh chọn qua một lần khoá bị bỏ). **Giới hạn còn lại:** tiến trình bị giết trong vài mili giây giữa lúc hộp
    chọn trả kết quả và lúc app ghi dấu sao lưu dở thì tài liệu rỗng có thể còn ("Kiểm tra file backup" báo nó không
    phải backup).
- Giữ N bản gần nhất trong thư mục (mặc định 7), xoá bản cũ hơn.
- Ghi ra file tạm trước, kiểm tra lại bằng cách giải mã toàn bộ, rồi mới đổi tên thành file chính thức.
- Hiển thị "Lần backup gần nhất: …" trên trang Cài đặt; nhắc nếu đã quá 14 ngày chưa backup.
- **Hiện thực 4b-4 (backup tự động, xoay vòng, lần backup gần nhất).**
  - Bật trong "Backup & khôi phục": chọn hằng ngày/hằng tuần và số bản giữ lại (3, 7, 14, 30; mặc định 7), nhập lại
    mật khẩu app (tính vào bộ đếm 4.2, như backup thủ công, review 4b-2 #6; nhập thêm recovery key một lần nếu bản sao
    `KEK_rec` thiếu), rồi chọn thư mục (`ACTION_OPEN_DOCUMENT_TREE`, giữ quyền bền; tắt thì trả quyền, các backup đã
    tạo vẫn ở đó). Cấu hình, danh sách tài liệu app đã tạo, dấu đang ghi, thời điểm và lỗi lần chạy gần nhất nằm trong
    `settings_secure` (quyết định K).
  - **Lúc khoá:** một bước save (CSDL còn mở) đọc xem đã đến hạn chưa: đang bật và lần backup tự động gần nhất cũ hơn
    một chu kỳ (hoặc chưa có, hoặc đồng hồ đã lùi về trước nó). Sau một lần lỗi chỉ người dùng sửa được (bản sao khoá
    cũ, thư mục không dùng được, nhật ký có chỗ bản sao lưu từ chối: vượt giới hạn, tag dài hơn 256 ký tự, ảnh mất hay hỏng) thì không tính là đến hạn trong 24 giờ kể từ lỗi đó (review 4b-3/4b-4 #4), để DEK
    không bị chép ra ngoài phiên ở mỗi lần khoá cho một lần chạy chắc chắn lỗi; bật lại backup tự động thì xoá lỗi và
    thử ngay, còn sau khi nhập lại mật khẩu thì có thể chờ tới hết 24 giờ. Chỉ khi đến hạn, bước giao DEK (`addHandOffStep` của
    `SessionManager`, chạy sau save, trước khi đóng CSDL và xoá DEK) mới chép DEK vào bộ nhớ của tiến trình
    (`TempDekVault`) và xếp việc WorkManager (expedited từ Android 12; dưới đó là việc thường). Bản chép không bao giờ
    nằm trong dữ liệu của WorkManager hay trên đĩa.
  - **Hạn chót cứng 60 giây (bổ sung an toàn 1):** hạn chót đo bằng `SystemClock.elapsedRealtime()`, đồng hồ vẫn chạy
    khi máy ngủ sâu (review 4b-3/4b-4 #2). Bản chép bị xoá khi bị thay, khi lấy ra mà đã quá hạn, và bởi bộ canh hạn
    chót nếu chưa ai lấy. Bộ canh không dùng một bộ hẹn giờ một lần (bộ hẹn giờ của Java chỉ đếm lúc CPU thức, nên máy
    ngủ hàng giờ thì DEK nằm trong RAM hàng giờ): nó so `elapsedRealtime` với hạn chót mỗi 1 giây thời gian thức, và
    một lần ngay khi đặt. Lần chạy mở CSDL bằng phiên riêng của nó; mỗi bước và mỗi lần đọc/ghi tài liệu đều kiểm hạn
    chót, và bộ canh khoá phiên đó khi hết hạn (đóng CSDL, xoá DEK) và xoá luôn `KEK_pass`, `KEK_rec` đang dùng (review
    #5), kể cả khi một lời gọi bị treo. Hết giờ thì backup dừng, tài liệu dở bị xoá. Xong việc hay lỗi, DEK luôn bị xoá
    trong `finally`.
  - **Ghi:** tạo `<tên>.pdbak.tmp`, ghi, giải mã lại toàn bộ từ chính tài liệu, rồi đổi tên thành
    `PrivateDiary-YYYYMMDD-HHmm.pdbak` (quyết định H). Provider không hỗ trợ đổi tên thì ghi thẳng tên chính, vẫn kiểm
    trước khi tính là xong. Chỉ sau đó mới xoay vòng: xoá các bản cũ nhất **trong danh sách tài liệu do backup tự động
    tạo** vượt quá số bản giữ lại (quyết định I); không bao giờ đụng file khác trong thư mục; bản nào không xoá được thì
    vẫn ở trong danh sách nhưng không tính vào số bản giữ lại, và xoay vòng xét tiếp bản sau nó (review 4b-3/4b-4 #3).
    Danh sách được ghi lại sau mỗi lần xoá. Bật backup tự động với một thư mục: các tài liệu trong danh sách không thuộc
    thư mục đó bị bỏ khỏi danh sách (file vẫn ở chỗ cũ, app không đụng tới nữa).
  - **Lỗi:** tài liệu dở bị xoá, lỗi được ghi (thiếu bản sao khoá, thư mục không dùng được, ghi/kiểm lỗi, bị dừng giữa
    chừng) và hiện trong "Backup & khôi phục" kèm cách khắc phục; lần chạy thành công sau xoá thông báo. Lần chạy bị cắt
    ngang (hết giờ, tiến trình chết) để lại dấu: lần chạy sau xoá tài liệu đó và báo.
  - Mọi backup (thủ công hay tự động) ghi "lần backup gần nhất"; trang Cài đặt hiện nó, và nhắc khi chưa có backup nào
    hoặc đã hơn 14 ngày.
  - **Giới hạn đã biết:** DEK nằm ngoài phiên đã khoá tối đa 60 giây sau mỗi lần khoá đến hạn backup (chỉ trong RAM
    của tiến trình); chỉ T8 đọc được. **Trong lúc máy ngủ sâu không có mã nào chạy**, kể cả bộ canh: nếu máy ngủ trước
    hạn chót (việc chưa chạy, app không giữ `WAKE_LOCK`), DEK (và KEK nếu lần chạy đang dở) vẫn nằm trong RAM cho tới
    lần kiểm kế tiếp sau khi máy thức, tối đa 1 giây thời gian thức sau khi thức dậy, rồi bị xoá; việc backup khi đó
    thấy đã quá hạn và không làm gì. Android dưới 12 không có việc expedited: việc có thể bắt đầu sau hạn chót và khi đó
    không làm gì (lần khoá sau thử lại). Nhật ký lớn không kịp backup trong 60 giây thì backup tự động luôn bị dừng; khi
    đó dùng backup thủ công. Hai kết nối CSDL (phiên của app và của backup) có thể mở cùng lúc nếu người dùng mở khoá
    ngay; SQLite xử lý việc khoá, backup chỉ đọc nhật ký.
  - **Ghi sổ sau khi kiểm (review 4b-3/4b-4 #1):** điểm chốt là một lần ghi dấu "đã kiểm" (`checked|<URI tên chính
    thức>`) ngay sau khi kiểm đạt và đổi tên. Trước điểm chốt, mọi lỗi (kể cả khoá đúng lúc ghi dấu này) xoá tài liệu và
    không ghi gì là thành công. Sau điểm chốt tài liệu không bao giờ bị xoá: thêm vào danh sách tài liệu, gỡ dấu, thời
    điểm backup, rồi mới xoay vòng. App khoá, hết hạn hay bị huỷ giữa lúc ghi sổ thì lần chạy dừng mà không ghi thành
    công dở dang; lần chạy sau thấy dấu "đã kiểm" thì đưa tài liệu vào danh sách (nếu chưa có) và gỡ dấu, không xoá,
    không báo lỗi (dòng "lần backup gần nhất" khi đó giữ giá trị cũ). Backup thủ công: gỡ dấu là điểm chốt; ghi "lần
    backup gần nhất" và trả quyền nằm sau đó, lỗi ở đây không xoá bản backup.
  - **Giới hạn đã biết (review 4b-3/4b-4 #10, #11):** tài liệu `.tmp` được tạo trước khi ghi dấu, nên tiến trình chết
    đúng giữa hai bước để lại một file rỗng app không biết; provider không đổi tên được mà cũng không xoá được `.tmp`
    rỗng vừa tạo thì file đó ở lại. Xoay vòng xoá theo URI đã lưu: với provider dùng đường dẫn làm định danh, nếu người
    dùng tự xoá một bản tự động rồi đặt vào thư mục một file khác **cùng tên**, xoay vòng có thể xoá file đó. Cả ba
    hiếm, không lộ dữ liệu; chưa sửa.
  - WorkManager tự thêm `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`: cả bốn bị
    gỡ khỏi manifest (chủ dự án quyết định 2026-12-07), vì app chỉ xếp một việc chạy ngay qua JobScheduler, không ràng buộc
    mạng, không chạy lại sau khi khởi động máy, không dịch vụ nền. Từ 3d app tự khai báo lại `RECEIVE_BOOT_COMPLETED` **chỉ cho
    nhắc nhở** (mục 2.4, 4.12); `RescheduleReceiver` của WorkManager bị gỡ, nên backup tự động vẫn không tự chạy khi khởi động.

### 7.4 Kiểm tra backup

Nút "Kiểm tra file backup": giải mã toàn bộ, xác minh `TAG_FINAL`, đối chiếu SHA-256 của từng ảnh với manifest, báo số bài/ảnh/khoảng ngày. Không ghi gì vào CSDL. Hiện thực (4b-2): chọn file bằng `ACTION_OPEN_DOCUMENT`, nhập mật khẩu hoặc recovery key của file. Mật khẩu được tính vào bộ đếm của mục 4.2 khi salt trong header của file trùng salt của slot `pass` trong keyfile (file bọc bằng mật khẩu app hiện tại; review 4b-2 #6): khi đang bị khoá thì từ chối, đúng thì reset bộ đếm như mở khoá. Nếu mật khẩu đúng nhưng file hỏng, lần thử vẫn bị tính (nghiêng về an toàn). Các file khác (mật khẩu backup riêng, mật khẩu cũ) và recovery key không tính: đó không phải khoá hiện tại của app, và ai có file cũng thử được ngoài app; báo riêng sai mật khẩu/recovery key, file từ phiên bản app mới hơn, file hỏng (không phải backup, bị cắt cụt hoặc bị sửa) và không đọc được file.

### 7.5 Khôi phục

1. Chọn file (`ACTION_OPEN_DOCUMENT`).
2. Nhập mật khẩu hoặc recovery key.
3. Giải mã và xác thực **toàn bộ** vào một vùng tạm đã mã hoá (hoặc đọc hai lượt: lượt đầu chỉ xác thực). Chưa chạm vào dữ liệu hiện có cho đến khi xác thực xong.
4. Hiện tóm tắt (số bài, số ảnh, khoảng ngày) và cho chọn:
   - **Gộp:** theo `entries.id`; nếu trùng thì bản có `updated_at` mới hơn thắng.
   - **Thay thế toàn bộ:** bắt nhập chữ "THAY THẾ" để xác nhận.
5. Ghi trong một transaction duy nhất; lỗi giữa chừng thì rollback và xoá các file ảnh vừa ghi.
6. Khôi phục trên máy mới chưa cài đặt: màn hình đầu tiên của onboarding có nút "Khôi phục từ backup"; sau khi khôi phục thì tạo mật khẩu và recovery key cho máy mới (DEK mới).

**Hiện thực 4b-3.**

- **Thứ tự trên máy mới (quyết định E, thay cho thứ tự ở bước 6):** bấm "Khôi phục từ backup" ở màn hình đầu thì app
  tạo mật khẩu và recovery key mới trước (keyfile và CSDL trống như onboarding), rồi mở màn khôi phục. Màn này ghi rõ:
  recovery key mới thay cho recovery key cũ trên máy này; các file backup cũ vẫn chỉ mở được bằng mật khẩu hoặc
  recovery key cũ của chúng. Có nút "Bỏ qua, dùng nhật ký trống". Lựa chọn khôi phục chỉ nằm trong bộ nhớ: tiến trình
  chết giữa onboarding thì người dùng khôi phục từ Cài đặt → "Backup & khôi phục".
- **Màn mất khoá (quyết định F):** "Khôi phục từ backup" chỉ bật sau khi gõ `XOÁ`, xoá dữ liệu cũ y như nút xoá, rồi đi
  tiếp như máy mới.
- **Các bước:** chọn file, nhập mật khẩu hoặc recovery key của file (tính vào bộ đếm 4.2 như mục 7.4 khi file mang
  salt của mật khẩu app hiện tại), lượt 1 kiểm toàn bộ, hiện tóm tắt. Backup đã kiểm và khoá BK của nó nằm trong lớp
  domain, không nằm trong ViewModel (6.6); app khoá hay rời màn hình thì BK bị xoá, phải chọn lại file. Lượt 1 đọc
  tài liệu qua cùng lớp kiểm thế hệ khoá như lượt 2: app khoá giữa lúc kiểm thì dừng ở lần đọc kế tiếp, không giải mã
  thêm gì (review 4b-3/4b-4 #6). Nhật ký trống
  (không bài, tag, mẫu bài) thì chỉ có nút "Khôi phục"; còn lại chọn Gộp hoặc Thay thế (gõ `THAY THẾ`, so sau NFC,
  không phân biệt hoa thường, khoảng trắng thừa bỏ qua). "Nhật ký trống" được tính lúc lượt 1 và không kiểm lại trong
  transaction; hiện không có gì ghi vào nhật ký giữa hai lúc đó. **Giai đoạn 6 (đồng bộ) phải kiểm lại trong
  transaction** và từ chối nếu nhật ký không còn trống (review 4b-3/4b-4 #13f).
- **Gộp (quyết định G):** bài theo `id`; bài trong backup thay bài trên máy (kèm tag và ảnh của nó) chỉ khi
  `updated_at` mới hơn hẳn; bằng nhau thì giữ bản trên máy; bài chỉ có trên máy giữ nguyên. Tag trong backup trùng `id`
  hoặc trùng tên theo `TagNames.key` với tag trên máy thì dùng tag trên máy (giữ tên trên máy). Mẫu bài trùng `id` giữ
  bản trên máy. Màn hình ghi rõ: "Gộp có thể đưa lại bài đã xoá hẳn sau thời điểm backup".
- **Thay thế:** xoá mọi bài (kèm liên kết tag, dòng ảnh, chỉ mục FTS), tag, mẫu bài rồi ghi nội dung backup. Không đụng
  `settings_secure` (bản sao KEK, khoá X25519 sau này) trừ bốn khoá hiển thị ở gạch đầu dòng dưới, `sync_peers`, `received_items`.
- **Cài đặt hiển thị (chủ dự án, 2026-12-16; hiện thực 3e-2):** **Gộp** giữ cài đặt của máy; **Thay thế** (và khôi phục vào nhật ký
  trống) lấy của backup, mục nào backup không có thì giữ của máy. Bốn khoá trong `settings_secure` được ghi ngay trong transaction;
  chỉ bốn khoá đó, với giá trị hợp lệ, được ghi (kiểm lại ở chính chỗ ghi). Giao diện và ngôn ngữ nằm ngoài CSDL nên được áp dụng
  **sau khi commit**: lỗi ở bước này, hay tiến trình bị giết đúng lúc đó, không làm hỏng lần khôi phục, chỉ là hai mục này giữ như cũ.
  Màn kết quả nói các cài đặt hiển thị có trong backup cũng được lấy theo.
- **Một transaction:** lượt 2 chạy trên một luồng IO, trong một transaction SQLCipher, bằng SQL thường. Trước khi bắt
  đầu, dấu `restore_pending` được commit vào `settings_secure`; dấu được xoá ngay trong transaction khôi phục. Lỗi bất
  kỳ (file hỏng hay đổi giữa hai lượt, không đọc được, CSDL lỗi): rollback, báo, gỡ dấu. App khoá hoặc rời màn hình:
  luồng đọc và mỗi lần ghi kiểm thế hệ khoá nên dừng ngay, rollback; dấu còn lại và lần mở khoá sau trang Cài đặt báo
  một lần "Lần khôi phục trước bị dừng giữa chừng… Nhật ký giữ nguyên". Tiến trình bị giết: SQLite tự rollback, dấu còn,
  báo như trên.
- **File ảnh:** mỗi ảnh khôi phục có khoá mới và tên ngẫu nhiên mới (6.4), được mã hoá trước khi chạm đĩa. Ảnh của lần
  khôi phục không commit bị xoá ngay; file của các ảnh bị thay (Thay thế, hoặc bài thắng khi Gộp) chỉ bị xoá sau khi
  commit.
- **Dọn file ảnh mồ côi (bổ sung an toàn 2):** mỗi lần mở CSDL, sau vòng dọn thùng rác và trước khi phiên ghi gì, app
  xoá các file `<tên>.bin` trong `noBackupFilesDir/att/` không có dòng `attachments` nào trỏ tới (sót lại sau khi tiến
  trình bị giết, sau khi khôi phục thay ảnh, hoặc sau khi dọn thùng rác). Chỉ xét file tên đúng dạng app tạo, chỉ trong
  thư mục đó, và bỏ qua file sửa trong 10 phút gần nhất (một ảnh vừa ghi mà chưa kịp có dòng). Lỗi khi dọn không bao giờ
  làm hỏng việc mở khoá; lần mở sau dọn tiếp. Bước này chỉ chạy lúc mở CSDL, và chỉ khi vòng dọn thùng rác lúc mở
  không báo bận (Giai đoạn 3a, `BACKLOG`: CSDL bận nghĩa là có kết nối khác đang ghi, có thể đang có file ảnh nằm trên
  đĩa trước dòng của nó; khi đó để lần mở sau quét, không chỉ trông vào 10 phút ân hạn);
  vòng dọn thùng rác hằng giờ giữa phiên chỉ xoá đúng file của các bài nó vừa xoá hẳn, không quét cả thư mục (mục 4.11,
  review fix-trash-purge-and-picker #5).
- **Backup schema 1 khôi phục vào schema 2 (bổ sung an toàn 3):** schema 2 chỉ thêm chỉ mục, nội dung giống nhau;
  `schema_version` trong manifest chỉ để tham khảo, định dạng do `format` quyết định. Có test trên điện thoại.

### 7.6 Lời khuyên hiển thị cho người dùng

Quy tắc 3-2-1: 3 bản sao, trên 2 loại thiết bị, 1 bản ở nơi khác. File backup an toàn để đưa lên cloud vì đã mã hoá, miễn là mật khẩu đủ mạnh.

## 8. Ghép đôi bằng QR và đồng bộ qua LAN

Laptop mở cổng TCP trong 120 giây và hiện mã QR; điện thoại quét mã, chủ động kết nối, hai bên bắt tay Noise XX và chỉ nói chuyện nếu khoá của bên kia đã được ghim. Điện thoại không bao giờ mở cổng lắng nghe. Bản 1.0 chỉ đồng bộ một chiều: laptop gửi bài mới sang điện thoại.

### 8.1 Tầng vận chuyển

- TCP thuần, không HTTP. Laptop bind vào địa chỉ IP LAN cụ thể (không bind `0.0.0.0`), cổng ngẫu nhiên 40000–60000, chỉ một kết nối đồng thời.
- Nếu máy có nhiều card mạng, cho người dùng chọn; ưu tiên địa chỉ private (`10.x`, `172.16–31.x`, `192.168.x`). Từ chối địa chỉ public.
- Noise: `Noise_XX_25519_ChaChaPoly_BLAKE2b` qua thư viện `noise-java`. Prologue = `"PrivateDiary-sync-v1"`.
- Khung tin: `u32 big-endian độ dài` + bản mã Noise. Mỗi tin Noise tối đa 65535 byte, nên tin ứng dụng lớn hơn phải chia nhỏ. Tin ứng dụng tối đa 16 MiB; mỗi bài (kèm ảnh) tối đa 64 MiB, gửi theo nhiều tin.
- Timeout: 10 giây cho bắt tay, 30 giây không có dữ liệu thì ngắt.
- Tin ứng dụng mã hoá bằng JSON (kotlinx.serialization), có trường `type`. Thiết kế state machine trong `shared/sync` và dùng chung cho cả hai bên.

### 8.2 Nội dung mã QR

```text
Ghép đôi:  pdsync:1?m=pair&h=192.168.1.20&p=47123&k=<fp>&t=<token>&e=<expiry>
Đồng bộ:  pdsync:1?m=sync&h=192.168.1.20&p=47123&k=<fp>

fp     = base64url(BLAKE2b-256(khoá công khai X25519 tĩnh của laptop))
token  = base64url(16 byte ngẫu nhiên), dùng một lần
expiry = epoch giây, bằng thời điểm tạo + 120
```

Mã QR chỉ hiện trên màn hình laptop, không lưu ra file. Không dùng mDNS/broadcast để không phát tín hiệu "có app nhật ký ở đây" ra mạng.

### 8.3 Luồng ghép đôi (làm một lần cho mỗi laptop)

1. Laptop: người dùng bấm "Ghép đôi điện thoại" → sinh `token`, mở cổng, hiện QR và đồng hồ đếm ngược 120 giây.
2. Điện thoại: "Ghép đôi máy mới" → xin quyền CAMERA và ACCESS\_LOCAL\_NETWORK nếu chưa có → quét QR → kết nối.
3. Bắt tay Noise XX. Điện thoại so BLAKE2b-256 của khoá tĩnh laptop với `fp` trong QR. Khác nhau → ngắt ngay, hiện cảnh báo "Có thể đang bị tấn công, không ghép đôi".
4. Điện thoại gửi `PAIR_REQUEST { token, device_id, device_name }`. Laptop kiểm tra token bằng `sodium_memcmp`, chưa dùng, chưa hết hạn. Sai → ngắt. Đúng → đánh dấu token đã dùng.
5. **Mã xác nhận (SAS):** hai bên cùng hiện 6 chữ số sinh từ handshake hash của Noise: `BLAKE2b(handshake_hash, personal="pd-sas")`, lấy 4 byte đầu mod 1.000.000. Người dùng bấm "Khớp" trên cả hai máy.
6. Laptop gửi `PAIR_OK { peer_id, peer_name }`. Hai bên lưu khoá công khai tĩnh của nhau (điện thoại vào `sync_peers`, laptop vào `index.bin`). Đóng kết nối, đóng cổng.

### 8.4 Luồng đồng bộ

1. Laptop: bấm "Gửi sang điện thoại" → mở cổng 120 giây, hiện QR dạng `m=sync`.
2. Điện thoại: bấm "Nhận bài ngay" → thử kết nối địa chỉ lần trước (`last_host:last_port`) trong 3 giây; không được thì mở camera quét QR.
3. Bắt tay Noise XX. Mỗi bên kiểm tra khoá tĩnh của bên kia có trong danh sách đã ghép đôi; không có → ngắt.
4. Trao đổi tin:

| Thứ tự | Chiều | Tin | Nội dung |
| --- | --- | --- | --- |
| 1 | ĐT → LT | `HELLO` | `protocol_version`, `device_id` |
| 2 | LT → ĐT | `OFFER` | Danh sách `{item_id, size, sha256}` của bài ở trạng thái Sẵn sàng |
| 3 | ĐT → LT | `REQUEST` | Các `item_id` chưa có trong `received_items` |
| 4 | LT → ĐT | `ITEM` (nhiều tin) | JSON của bài, sau đó từng ảnh theo chunk; tin cuối có `sha256` toàn bài |
| 5 | ĐT → LT | `ACK` | `item_id`, chỉ gửi sau khi transaction lưu bài đã commit |
| 6 | LT → ĐT | `BYE` | Số bài đã gửi |

5. Laptop nhận `ACK` → huỷ bản nháp (mục 5.3). Điện thoại hiện "Đã nhận N bài từ \<tên laptop>".
6. Mất kết nối giữa chừng: bài chưa ACK vẫn nằm ở laptop, lần sau gửi lại. `item_id` trùng thì điện thoại bỏ qua và vẫn trả `ACK`.
7. Khác `protocol_version` → gửi `ERROR {code: "version"}`, hiện "Hãy cập nhật app".

### 8.5 Yêu cầu riêng trên Android

- Khai báo `INTERNET` (bắt buộc để mở socket) và `ACCESS_LOCAL_NETWORK` chỉ trong flavor `full`.
- Quyền mạng LAN khác nhau theo phiên bản ([nguồn](https://developer.android.com/privacy-and-security/local-network-permission)). **Android 16 (API 36):** truy cập LAN vẫn mở chỉ với quyền `INTERNET`; cơ chế chặn chỉ áp dụng cho app tự đăng ký (opt-in), nên app KHÔNG đăng ký và KHÔNG xin `NEARBY_WIFI_DEVICES`. **Android 17 trở lên:** app nhắm SDK 37 bị chặn LAN theo mặc định, phải xin quyền runtime `ACCESS_LOCAL_NETWORK` (thuộc nhóm `NEARBY_DEVICES`). Trong code: `if (Build.VERSION.SDK_INT >= 37)` thì kiểm tra và xin quyền, ngược lại kết nối luôn. Khai báo quyền trong manifest không gây lỗi trên Android 16 (hệ thống bỏ qua quyền chưa biết). Chỉ xin quyền khi người dùng bấm ghép đôi/nhận bài, kèm màn giải thích trước. Nếu bị từ chối, chỉ đường sang cách gửi bằng file `.pdpkg`.
- Kết nối chạy trong foreground (màn hình đồng bộ đang mở), không chạy nền, không cần foreground service.
- Quét QR bằng `zxing-android-embedded`, không lưu ảnh camera.

### 8.6 Yêu cầu riêng trên Windows

- Lần đầu mở cổng, Windows Firewall sẽ hỏi: hướng dẫn người dùng chỉ tick **Private networks**. Nếu mạng hiện tại được Windows xếp là Public, hiện cảnh báo và gợi ý dùng hotspot của điện thoại.
- Đóng cổng ngay khi: xong đồng bộ, hết 120 giây, khoá app, hoặc có kết nối bắt tay thất bại 3 lần.

### 8.7 Xử lý sự cố mạng (hiện trong app)

| Triệu chứng | Nguyên nhân thường gặp | Gợi ý hiển thị |
| --- | --- | --- |
| Không kết nối được, hết thời gian | WiFi khách/công cộng bật cách ly thiết bị (AP isolation) | Bật hotspot trên điện thoại, cho laptop kết nối vào |
| Không kết nối được ngay lập tức | Firewall chặn, hoặc mạng bị xếp Public | Kiểm tra quy tắc firewall của app |
| Điện thoại báo thiếu quyền | Chưa cấp ACCESS\_LOCAL\_NETWORK | Mở cài đặt quyền của app |
| Cảnh báo sai khoá | QR cũ, hoặc có thiết bị giả mạo | Không tiếp tục; ghép đôi lại khi chắc chắn mạng an toàn |

### 8.8 Để dành cho bản sau

Đồng bộ hai chiều (sửa bài cũ trên laptop) cần giải quyết xung đột: dùng `version` + `updated_at`, bản mới hơn thắng, bản thua được giữ lại thành bài "Xung đột". Không làm ở 1.0.

## 9. Checklist bảo mật nền tảng

Mọi mục dưới đây phải được đánh dấu trước khi phát hành 1.0 (giai đoạn 7). Trong ngoặc là mối đe doạ ở mục 1.3 mà nó chống lại.

### 9.1 Android

- [x] `android:allowBackup="false"`, `android:fullBackupContent="false"`, và `dataExtractionRules` loại trừ mọi thứ cho cả `cloud-backup` lẫn `device-transfer` (T4). Kiểm tự động (7a): task `verify<Variant>Permissions` đọc merged manifest của mọi biến thể, `DataExtractionRulesTest` đọc tệp luật. Từ Android 16 QPR2 còn có chuyển sang iPhone (`cross-platform-transfer`): theo tài liệu cần tham số của một app iOS nhận dữ liệu (app này không có), nên không có gì được chuyển; tệp luật vẫn loại trừ mọi domain cho mục đó (7b, 2026-12-17), và dữ liệu nào lọt ra cũng mã hoá bằng khoá không rời máy
- [ ] `FLAG_SECURE` trên mọi Activity, Dialog, menu và tấm dưới (chỉ mở qua `security/SecureUi.kt`: detekt cấm import,
  `WindowsOnlyThroughWrappersTest` quét cả import đổi tên và gọi bằng tên đầy đủ); `setRecentsScreenshotEnabled(false)` trên API 33+ (T2)
  Ngoại lệ duy nhất, CHỈ ở bản debug (khảo sát giao diện, `docs/design/android-ui.md`): khi có file cờ
  `no_backup/debug-allow-screencapture` (tạo bằng `tool\adb_guard.ps1 shell run-as app.privatediary.debug touch no_backup/debug-allow-screencapture`,
  `run-as` chỉ chạy với app debuggable; xoá file để tắt; app đọc cờ trong `onCreate`) thì cửa sổ và hộp thoại không đặt
  `FLAG_SECURE` để chụp được bằng `adb exec-out screencap`, và mọi màn hình có dải đỏ "BẢN DEBUG — chặn chụp màn hình
  đang TẮT". Ảnh trong danh sách app gần đây vẫn bị tắt. Code của cờ chỉ nằm trong source set `src/debug` (bản
  release/benchmark có bản thay thế không có tên file, luôn trả `false`) và còn phải qua `BuildConfig.DEBUG`;
  `ReleaseAlwaysSecureTest` (unit test của build type release) khẳng định bản release luôn có `FLAG_SECURE` kể cả khi có
  file cờ.
- [ ] Mọi ô nhập nội dung có `IME_FLAG_NO_PERSONALIZED_LEARNING`. Compose không có tham số trực tiếp: dùng `InterceptPlatformTextInput` để thêm cờ vào `EditorInfo.imeOptions`. Kiểm tra thực tế bằng Gboard: biểu tượng ẩn danh phải hiện khi gõ trong app (T4)
- [x] Ô mật khẩu dùng `KeyboardType.Password`, tắt gợi ý và tự sửa (T4)
- [ ] Ô bí mật không đưa chữ cho trợ năng hay autofill (T3, T4): mọi ô mật khẩu và ô nhập khoá khôi phục của Android
  gửi cho trợ năng một dấu "•" cho mỗi ký tự thay cho nguyên văn, vẫn đánh dấu là mật khẩu và vẫn gõ/xoá được qua trợ
  năng; đánh dấu `isSensitiveData` (Android 14+: dịch vụ không phải công cụ trợ năng nhận nút rỗng, TalkBack vẫn dùng
  được) và `ContentDataType.None` (autofill của Compose bỏ qua ô, không phụ thuộc cờ autofill của cửa sổ). Lý do:
  Compose 1.13 chép nguyên văn chữ của ô bí mật vào nút trợ năng (buổi chạy máy 2026-12-14, `uiautomator dump`). Mọi
  ô bí mật chỉ được dựng qua `PasswordField`/`RecoveryKeyField`: test quét mọi source set của `androidApp` chặn ô bảo
  mật, bàn phím mật khẩu, phép che mật khẩu hay `password()` ở chỗ khác (một ô thường không dùng những thứ đó thì test
  không nhận ra được: review vẫn phải để ý). Giới hạn đã biết: người dùng trình đọc màn hình không nghe lại được nội
  dung đã gõ (kể cả khoá khôi phục); trợ năng vẫn biết độ dài (số đơn vị UTF-16, emoji tính là 2), như ô mật khẩu của
  Android. Màn **hiển thị** khoá khôi phục vẫn đọc được bằng trình đọc màn hình; có dịch vụ trợ năng của app khác đang
  bật thì màn này cảnh báo (3e-2, mục 4.15)
- [ ] Tắt autofill cho toàn bộ app, **kể cả ô mật khẩu**: `importantForAutofill = NO_EXCLUDE_DESCENDANTS` trên view gốc, để trình quản lý mật khẩu của bên thứ ba không lưu được mật khẩu nhật ký. Thêm một lớp ở từng ô (2026-12-17): mọi ô mật khẩu, ô khoá khôi phục và ô viết bài, kể cả trong hộp thoại, không có giá trị nào cho autofill (`noValueForAutofill` trong `ui/components/Inputs.kt`; test `AutofillStructureTest`) (T3)
- [ ] Khi copy từ app: gắn `ClipDescription.EXTRA_IS_SENSITIVE` (API 33+) và xoá clipboard sau 60 giây nếu nội dung chưa đổi (T3). Hiện thực (7a, `security/SensitiveClipboard.kt`): bọc `LocalClipboard` ở gốc giao diện, nên mọi ô nhập và chữ chọn được đều đi qua; clip mang một dấu ngẫu nhiên (không giữ bản sao chữ) để biết còn là của app. Xoá sau 60 giây hoặc khi khoá, cái nào đến trước. Android 10+ chỉ cho đọc clipboard khi app có focus: lúc đến hạn mà app ở nền thì không xoá mù, mà xoá khi app có focus lại (nếu clip vẫn là của app). Hộp thoại, menu, tấm dưới là cửa sổ riêng mà Compose gắn lại clipboard gốc: mọi wrapper của `security/SecureUi.kt` bọc lại nội dung (`KeepSensitiveClipboard`); detekt cấm import `LocalClipboardManager` và `ClipboardManager` ở chỗ khác. Giới hạn đã biết: (a) app ở nền tới khi hệ thống tự xoá clipboard thì clip ở lại tới lúc đó (Android 10–12 có thể giữ lâu); (b) khoá do tắt màn hình xảy ra khi app không có focus, nên thực chất là xoá khi app có focus lại; (c) process bị giết trước khi xoá thì clip được xoá ở lần app có focus kế tiếp (nhận ra bằng khoá dấu của clip)
- [ ] Thông báo không chứa nội dung, `VISIBILITY_SECRET` (T2, T3)
- [x] Chỉ Activity launcher được `exported="true"`; không có ContentProvider, Service, Receiver nào được export (T3).
  Ngoại lệ (3f-2, chủ dự án duyệt 2026-12-16): `ReceivePackageActivity` nhận `VIEW`/`SEND` cho `.pdpkg` (mục 5.4). Activity này không vẽ gì
  (`Theme.NoDisplay`, nên không cần `FLAG_SECURE`), không đọc file, không mở extra của app khác, chỉ nhận một địa chỉ `content://` không
  phải của chính app, rồi kết thúc ngay. `MainActivity` không đọc Intent của app khác. Có test khẳng định chỉ hai Activity này được export.
  Ngoại lệ (review 4b-3/4b-4 #12): `SystemJobService` của WorkManager phải `exported="true"` để JobScheduler gọi được,
  và được bảo vệ bằng quyền `BIND_JOB_SERVICE` mà chỉ hệ thống có. `DiagnosticsReceiver` của WorkManager bị gỡ khỏi
  manifest (`tools:node="remove"`). `ProfileInstallReceiver` của `androidx.profileinstaller` (export, quyền `DUMP`, chỉ phục vụ adb và
  công cụ benchmark) cũng bị gỡ (7a, chủ dự án duyệt 2026-12-17). Kiểm tự động: task `verify<Variant>Permissions` chỉ cho export đúng ba
  component trên (kèm quyền của `SystemJobService`); bản debug có thêm `androidx.activity.ComponentActivity` của `ui-test-manifest` cho test Compose.
- [x] Quyền trong manifest sau khi merge khớp ĐÚNG bảng ở mục 2.4; có test CI đọc `merged manifest` và fail nếu xuất hiện quyền lạ (thư viện hay tự thêm quyền) (T3)
- [ ] Thêm ảnh chỉ qua Photo Picker; không có `READ_MEDIA_IMAGES`; EXIF bị loại bỏ (T6)
- [ ] Ảnh chỉ giải mã trong RAM (`ImageDecoder`, `PhotoCache`; không dùng Coil, quyết định 2026-12-15): không có
  cache đĩa, cache RAM xoá khi khoá app; không có file ảnh rõ trong `cacheDir` hay bất kỳ thư mục nào của app (T1)
- [x] Không dùng WebView ở bất kỳ đâu (render Markdown bằng Compose). detekt cấm import `android.webkit.*` và `androidx.webkit.*` (7a)
- [x] Bản release: `minifyEnabled true`, `debuggable false`, R8 xoá mọi lời gọi `Log.*` (`-assumenosideeffects`), không có Timber tree nào được cài (T3). Kiểm trên APK thật (7a): `tool/verify_release_apk.ps1` (aapt2: manifest không `debuggable`, không `testOnly`, `allowBackup=false`; dexdump: không lời gọi `android.util.Log` nào), chạy trong `tool/build_apk.ps1` và job `apk` của CI
- [x] Không có SDK bên thứ ba gửi dữ liệu (analytics, crash, ads, Firebase); kiểm tra bằng `./gradlew :androidApp:dependencies` (T3). Kiểm tự động (7a): task `verify<Variant>Dependencies` của mọi biến thể release (trong `check`) duyệt toàn bộ dependency lúc chạy, kể cả bắc cầu, và báo lỗi nếu có group của Firebase, Play services, Crashlytics, Sentry, quảng cáo hay analytics; danh sách ở `androidApp/build/reports/dependencies/`
- [x] Flavor `offline` không có quyền `INTERNET` trong manifest cuối (T5)
- [ ] Phát hiện dịch vụ accessibility bên thứ ba đang bật → hiện cảnh báo trong Cài đặt tới khi người dùng nói tin dịch vụ đó, và ở các
  màn hiện khoá khôi phục; không chặn app (T3). Hiện thực 3e-2 (mục 4.15): `security/AccessibilityServices.kt` là nơi duy nhất phát
  hiện. Manifest khai `<queries>` cho đúng intent `android.accessibilityservice.AccessibilityService` để đọc được tên các dịch vụ này;
  đó không phải quyền và app không nhìn thấy app nào khác.
- [ ] Phát hiện máy đã root (heuristic đơn giản) → chỉ cảnh báo, ghi rõ đây không phải ranh giới bảo mật (T8). Hiện thực (7a, `security/RootCheck.kt`): hệ thống ký bằng `test-keys` hoặc có tệp `su` ở các chỗ thường gặp; cảnh báo nằm trong nhóm Riêng tư của Cài đặt (mục 4.15), app vẫn chạy như thường

### 9.2 Windows (app desktop)

- [ ] Dữ liệu ở `%LOCALAPPDATA%\PrivateDiary\`, cảnh báo nếu nằm trong OneDrive (T7). Bản Store: AppData ảo hoá theo gói, gỡ app là xoá dữ liệu (mục 5.6)
- [ ] Không ghi nội dung rõ ra đĩa, kể cả file tạm, file log, file crash (T7)
- [ ] `SetWindowDisplayAffinity(hwnd, WDA_EXCLUDEFROMCAPTURE)` qua JNA cho mọi cửa sổ (chặn chụp và quay màn hình) (T7)
- [ ] Ô mật khẩu không đưa chữ cho trợ năng (T3, T7): mọi ô mật khẩu desktop (khoá, thiết lập, đổi mật khẩu, bật DPAPI,
  mật khẩu chuyển giao) đi qua `PasswordInput` và gửi cho cầu nối trợ năng Java (Java Access Bridge) một dấu "•" cho mỗi
  ký tự, kể cả khi bấm con mắt để hiện mật khẩu; test quét `desktopApp` chặn ô bí mật ở chỗ khác. Cùng giới hạn như
  mục 9.1
- [ ] Khi copy: thêm clipboard format `ExcludeClipboardContentFromMonitorProcessing` (và `CanIncludeInClipboardHistory` = 0, `CanUploadToCloudClipboard` = 0) qua JNA để không vào lịch sử clipboard và clipboard đám mây; xoá clipboard sau 60 giây (T7)
- [x] Tự khoá khi rảnh 5 phút, khi khoá phiên Windows (`WTSRegisterSessionNotification`), khi máy ngủ (T7). Đạt: `AutoLockTest`, `WindowsSystemEventSourceTest` (7d-D A1, 2026-12-18); kiểm tay rảnh 5 phút (2026-12-05), Win+L, ngủ, tắt màn hình trên bản portable (2026-12-06)
- [x] **Không áp dụng cho 1.0 — chuyển sang 1.1** (bản 1.0 không có đồng bộ LAN, Giai đoạn 6 làm sau Giai đoạn 7, mục 11): Cổng đồng bộ chỉ mở trong cửa sổ 120 giây, bind IP LAN cụ thể (T5)
- [x] README khuyên bật BitLocker / Device Encryption và, nếu máy có Windows Recall, thêm app vào danh sách loại trừ của Recall (T7). Đã viết ở 7c (README "For users", `docs/HUONG-DAN-SU-DUNG.md` mục 6); kèm khuyên giữ Defender và SmartScreen khi tắt Smart App Control (2026-12-18)
- [x] Bản phân phối (shortcut "Nhật Ký" của bản portable, mục 5.6) chạy JVM với `-XX:+DisableAttachMechanism` (không công cụ nào gắn vào đọc RAM), `-XX:-HeapDumpOnOutOfMemoryError`, `-XX:+SuppressFatalErrorMessage` và `-XX:ErrorFile=NUL` (không file `hs_err`), `-XX:-CreateCoredumpOnCrash` (không core dump/minidump), `-XX:-UsePerfData` (không file `hsperfdata` trong `%TEMP%`); `verifyPortableLauncher` kiểm tham số của shortcut (qua `install.ps1 -PrintArguments`), `install.ps1` đọc lại shortcut sau khi tạo. Đổi lại, crash không để lại chẩn đoán nào (T7, T8). Đạt trên bản 1.0.0 đã cài (7d-D A3, 2026-12-18): đủ cờ trong dòng lệnh của tiến trình, `jcmd -l` không thấy app, không có `hsperfdata`

Ghi chú hiện thực (5c): các mục trên đã có code và test trên JVM/Windows (mục 5.5); chỉ tick sau khi chạy hết phần desktop của `docs/PENDING-DEVICE.md` trên laptop thật.

### 9.3 Mã nguồn và chuỗi cung ứng

- [x] Version catalog + Gradle dependency verification (`verification-metadata.xml` có checksum) (T3)
- [x] Công cụ tải ngoài `verification-metadata.xml`: các task đóng gói của plugin Compose (`createDistributable`, `packageMsi`) tải WiX 3.11.2 (`wix311-binaries.zip`, release `wix3112rtm` của `github.com/wixtoolset/wix3`). Task `verifyWixDownload` kiểm SHA-256 `2c1888d5d1dba377fc7fa14444cf556963747ff9a0a289a3599cf09da03b9e2e` trước khi giải nén; sai thì xoá file và build thất bại. Nguồn gốc của giá trị này: tải qua HTTPS từ release chính thức ngày 2026-12-04; GitHub không công bố checksum cho file này và các file thực thi bên trong không được ký Authenticode, nên giá trị được ghim lúc tải lần đầu (trust on first use) (T3)
- [x] JDK đóng gói (mục 5.6): Eclipse Temurin **25.0.5.1+2** (release `jdk-25.0.5.1+2`, 2026-11-17, build `25.0.5.1+2-LTS`), Windows x64 zip `OpenJDK25U-jdk_x64_windows_hotspot_25.0.5.1_2.zip`, SHA-256 `849d380ab0a64d9098e7d3a2de28beb73841c3b255c8284f019ccd8748c5eb5b`, khớp ở ba nguồn (API Adoptium, file `.sha256.txt` của release, digest GitHub của asset); `tool/build_portable.ps1` từ chối JDK có file `release` không ghi đúng `IMPLEMENTOR="Eclipse Adoptium"` và `JAVA_RUNTIME_VERSION="25.0.5.1+2-LTS"` (7a; đổi cùng lúc với mục này khi cập nhật JDK); `java.exe` và `jpackage.exe` có chữ ký Authenticode hợp lệ của Eclipse Foundation. Không nằm trong `verification-metadata.xml` (không phải dependency Gradle). Workflow `msix.yml` (7c) tải đúng file này từ release chính thức trên GitHub, kiểm cùng SHA-256 và file `release` trước khi đóng gói (T3)
- [x] **Cập nhật JRE theo quý:** JRE nằm trong bản phân phối (thư mục `runtime\\` của bản portable, mục 5.6), nên app đã cài giữ nguyên JRE cũ cho tới khi cài bản mới. Mỗi khi Oracle/Adoptium phát hành bản vá bảo mật theo quý (Critical Patch Update, tháng 1, 4, 7, 10), phải: tải bản Temurin 25 mới nhất, kiểm SHA-256 ở cả ba nguồn và chữ ký Authenticode như trên, thay `D:\dev\jdk-temurin-25`, ghi phiên bản chính xác và SHA-256 mới vào mục 5.6 và mục này, tăng `appVersion` trong `desktopApp/build.gradle.kts`, build lại bản portable (`tool/build_portable.ps1`) và cài bằng `install.ps1` (bản mới nằm trong thư mục riêng, shortcut trỏ sang) (T8: lỗ hổng của JVM)
- [x] (Giai đoạn 7) Robolectric chạy offline với file `android-all` khai báo qua Gradle để được kiểm tra checksum (T3). Đã làm (7a, 2026-12-17): mỗi SDK test dùng (32, 33, 34, 36) là một mục `robolectricSdk*` trong `libs.versions.toml`, Gradle tải và kiểm checksum (`verification-metadata.xml`; bốn checksum khớp bản Robolectric tự tải trước đó), task `robolectricJars` chép vào `androidApp/build/robolectric`, test chạy với `robolectric.offline=true`. Test dùng SDK khác thì thất bại rõ ràng: thêm mục vào catalog
- [x] App Android đóng gói đúng các file font dưới đây (cùng SHA-256), đổi tên sang chữ thường vì `res/font` bắt buộc
  (`androidApp/src/main/res/font/`, giấy phép ở `res/raw/ofl_bevietnampro.txt`, `res/raw/ofl_lora.txt`, giữ lại qua
  `shrinkResources` bằng `res/raw/keep.xml`); `BundledFontsTest` của Android kiểm SHA-256 (T3)
- [x] Font đóng gói trong app desktop (`desktopApp/src/jvmMain/resources/fonts/`, giấy phép SIL OFL 1.1, file giấy phép `OFL-BeVietnamPro.txt` và `OFL-Lora.txt` nằm cạnh font; dùng nguyên file, không cắt bớt hay sửa, vì "Lora" là tên font dành riêng theo OFL). Tải qua HTTPS ngày 2026-12-05; `BundledFontsTest` kiểm SHA-256 dưới đây và kiểm mỗi file có glyph riêng cho "ặ ỡ ự Đ" (T3):
  - Be Vietnam Pro, repo `github.com/google/fonts` commit `4662aa00aa3cbe69de11428b65ead922c2ab9683`, thư mục `ofl/bevietnampro/` (bản gốc: `github.com/bettergui/BeVietnamPro` commit `804e62d81abb`, theo `upstream_info.md` của thư mục đó):
    - `BeVietnamPro-Regular.ttf` `cd1ef6e9d7db28ad5cdb88a65ccbe693870e60d340b791f349d248342b4fe4c3`
    - `BeVietnamPro-Medium.ttf` `b60832bfa0fcd015158112c64d7e3fdad3b0c6287d1823f85a3103636e845268`
    - `BeVietnamPro-SemiBold.ttf` `bd8e27eb02720b9d91e59e4f10a90878643219f25ce6a8d9a4f06a8a88d3bb71`
    - `BeVietnamPro-Bold.ttf` `7f738fe5c43c8872807b20e2d30d42163618de8a4daf7f48a939adac32c16847`
    - `OFL.txt` (lưu thành `OFL-BeVietnamPro.txt`) `6b7f8f73609a25ea78c891e34cf37b06f8a676b7ea986e941e43b009110f2a85`
  - Lora, repo gốc `github.com/cyrealtype/Lora-Cyrillic` tag `v3.021` (phát hành 2025-10-22), thư mục `fonts/ttf/`:
    - `Lora-Regular.ttf` `c72a925082ba55885e7b4ead25d34a3c91fa44edda72a16a3a2983fc7fa7cef3`
    - `Lora-Italic.ttf` `1985f2fa49d675c3d88ca6a0b9161be38f955bec7efb025d2a5b68bc03e471fe`
    - `Lora-SemiBold.ttf` `a9f5bbcebb6b53d53b6d7d571b2076f3db4931026693397200f69801b6701a81`
    - `Lora-Bold.ttf` `32baf740eac1bf3f257904a6cf89e4e067ca1566b375bf22f743a26fc88b3791`
    - `Lora-BoldItalic.ttf` `f448e41ab0bf529ec7bd4f8aef843eb4d33b5608c7ed0a53128ead588e6ea9e5`
    - `OFL.txt` ở gốc repo cùng tag (lưu thành `OFL-Lora.txt`) `1d9a970809ac804b582a6ce7f0ebc4e7fefcbfd7ff6299cad35ee656a21be716`
- [x] Không dùng thư viện ngoài bảng mục 2.2
- [x] detekt + Android Lint (nhóm Security) chạy trong `./gradlew check`, không có cảnh báo bị bỏ qua không lý do
- [x] Tìm bằng grep toàn repo: không còn `Log.`, `println`, `printStackTrace` ở code nội dung; không còn các mục trong danh sách cấm 6.7. Kiểm tự động (7a): detekt cấm `android.util.Log`; `NoConsoleOutputTest` (chạy cùng unit test của androidApp) quét mã chính của cả ba module tìm `println`, `print`, `printStackTrace`, `System.out`, `System.err`. **Ngoại lệ duy nhất** (chủ dự án duyệt 2026-12-17): `DevCapture.printLine` của desktop in ra stderr **chỉ ở bản phát triển** (`gradlew run`) tên lớp lỗi, stack frame và mã HRESULT, không bao giờ in message, đường dẫn hay chữ của nhật ký. Ô nhập lại mật khẩu (desktop và Android) so bằng `sodium_memcmp` qua `sameSecret` của `shared`, không dùng `==` hay `contentEquals`; các `contentEquals` còn lại chỉ so dữ liệu công khai (review 7a)
- [x] (2026-12-19: ba mục High của lần quét 2026-12-17 đã sửa hoặc chấp nhận có lý do; chứng chỉ debug đóng khi 1.0.0 ký khoá release) Quét APK bản release bằng MobSF, xử lý mọi mục High. Không cài MobSF trên laptop (chủ dự án, 2026-12-17): workflow `.github/workflows/mobsf.yml` chạy tay, image Docker khoá theo digest, khoá API ngẫu nhiên cho mỗi lần chạy, không dùng secret, `permissions: contents: read`; log không in phát hiện nào (repo công khai), báo cáo là artifact giữ 1 ngày; chỉ đưa tóm tắt vào `docs/` sau khi đã sửa. Kết hợp kiểm bằng công cụ SDK (`tool/verify_release_apk.ps1`)
- [x] Khoá ký APK lưu ngoài repo, không commit `keystore.jks`, `local.properties`, `.env`. `.gitignore` chặn thêm `*.p12`, `*.pfx`, `keystore.properties`, `.env.*`; CI có bước báo lỗi nếu `git ls-files` có tệp như vậy (7a). Khoá ký bản release (chủ dự án chọn 2026-12-17): **khoá release riêng**, PKCS12 (RSA 4096 hoặc EC P-256, hạn ≥ 25 năm), chủ dự án tự tạo bằng keytool và giữ mật khẩu; `keystore.properties` (đã gitignore) chỉ ghi đường dẫn và alias; mật khẩu chỉ đi qua biến môi trường `PD_RELEASE_KEY_PASSWORD` do `tool/build_apk.ps1` hỏi bằng `Read-Host -AsSecureString` cho một lần chạy Gradle; thiếu khoá hay mật khẩu thì build release thất bại (`checkReleaseKey`), không bao giờ lùi về debug key; CI build release **không ký**, có chủ ý (`-PunsignedRelease=true`, chỉ có hiệu lực khi `CI=true`), không phát hành; `tool/verify_release_apk.ps1 -Signed` từ chối chứng chỉ debug và mọi chứng chỉ khác SHA-256 ghi trong `keystore.properties` (`certSha256`, công khai). Sao lưu khoá ở 2 nơi ngoài laptop (README, "Release key"); chủ dự án xác nhận 2026-12-17: đã sao lưu, mật khẩu lưu trong trình quản lý mật khẩu. APK phát hành là bản `offline`, tên `privatediary-<phiên bản>-<thời điểm>.apk`, kèm file `.sha256` (dạng `sha256sum`) để người dùng kiểm trước khi cài (7c). Bản `benchmark` (chỉ đo trên máy, không phát hành) vẫn ký debug key
- [ ] Một phiên AI riêng (chưa thấy quá trình viết code) review `shared/crypto`, `shared/backup`, `shared/sync` theo mục 6–8 (prompt ở mục 11). Bản 1.0: review C ở bước 7e (7e-D xong 2026-12-18: 0 Cao, M1 và ba mục Thấp đã sửa, review `phase-7e-desktop` (lịch sử git, `623a99b`); 7e-A xong 2026-12-19: 0 Cao, P1 đã sửa, review `phase-7e-android` (lịch sử git, `623a99b`)); phần `shared/sync` không áp dụng cho 1.0 — chuyển sang 1.1 (chưa có code đồng bộ)

## 10. Kiểm thử và tiêu chí chấp nhận

Code mã hoá chạy được chưa chắc đã an toàn, nên phần lớn test dưới đây kiểm tra điều **không được xảy ra** (sai khoá, file bị sửa, file bị cắt, thiết bị lạ).

### 10.1 Unit test bắt buộc (module `shared`)

| Nhóm | Trường hợp | Kết quả mong đợi |
| --- | --- | --- |
| AEAD / bọc khoá | Mã hoá rồi giải mã | Ra đúng dữ liệu gốc |
| AEAD / bọc khoá | Sai khoá; đổi 1 bit bản mã; đổi AD | Ném lỗi xác thực, không trả dữ liệu |
| AEAD | Mã hoá cùng dữ liệu 1.000 lần | 1.000 nonce khác nhau |
| Argon2id | Tham số dưới ngưỡng hoặc quá lớn trong header | Từ chối trước khi chạy KDF |
| Secretstream | Bỏ chunk cuối; đảo thứ tự chunk; nhân đôi chunk | Báo lỗi (thiếu `TAG_FINAL` / sai xác thực) |
| Backup | Tạo → mở bằng mật khẩu; tạo → mở bằng recovery key | Cả hai ra đúng dữ liệu, đúng SHA-256 ảnh |
| Backup | Golden file `fixtures/backup-v1.pdbak` (mật khẩu ghi trong test) | Đọc được ở mọi phiên bản app sau này |
| Backup | Sửa 1 byte trong header JSON | Từ chối (header là AD) |
| Sync | Khoá tĩnh laptop không khớp `fp` trong QR | Ngắt trước khi gửi `PAIR_REQUEST` |
| Sync | Token sai / hết hạn / dùng lần hai | Laptop từ chối |
| Sync | Thiết bị chưa ghép đôi kết nối ở chế độ sync | Ngắt sau bắt tay |
| Sync | Gửi lại cùng `item_id` | Điện thoại không tạo bài trùng, vẫn ACK |
| Sync | Ngắt kết nối giữa lúc gửi ảnh | Không có bài dở dang trong CSDL; laptop vẫn giữ bản nháp |
| Sync | Tin vượt 16 MiB; khung độ dài âm/bất thường | Từ chối, không cấp phát bộ nhớ lớn |

Hai bên của giao thức sync được test bằng cặp socket trong bộ nhớ (không cần mạng thật).

### 10.2 Test trên Android (instrumented / Robolectric)

- File CSDL trên đĩa không bắt đầu bằng chuỗi `SQLite format 3` và không mở được bằng SQLite thường.
- Sau khi khoá: DAO ném lỗi nếu bị gọi; `SessionManager` không còn giữ DEK.
- Migration Room: mỗi phiên bản schema có test chuyển đổi.
- Tìm "nhat ky" ra bài chứa "nhật ký"; tìm "duong" và "DUONG" ra bài chứa "đường" hoặc "ĐƯỜNG".
- Test tìm kiếm (FTS) chỉ tính là đạt khi đã chạy trên điện thoại thật, với SQLCipher đóng gói trong app: SQLite trên JVM có thể khác phiên bản, khác cách tách từ và khác cú pháp FTS5 chấp nhận. Unit test JVM chỉ kiểm phần dựng chuỗi truy vấn.
- Khôi phục chế độ Gộp và Thay thế cho đúng số bài; lỗi giữa chừng thì CSDL giữ nguyên.
- Compose UI test: các luồng onboarding, mở khoá, viết bài, tự lưu khi app vào nền.

### 10.3 Kiểm tra thủ công trước khi phát hành

- [ ] Chế độ máy bay: mọi tính năng trừ đồng bộ hoạt động
- [ ] PCAPdroid (hoặc tương tự) ghi lưu lượng 1 ngày dùng app: không có kết nối nào ngoài địa chỉ LAN của laptop khi đồng bộ. Bản 1.0 không có đồng bộ: không được có kết nối nào (phần "khi đồng bộ" chuyển sang 1.1)
- [ ] Chụp màn hình trong app bị chặn; danh sách app gần đây hiện màn hình trống
- [ ] `adb shell bmgr backupnow <package>` không sao lưu được dữ liệu nào
- [ ] Gboard hiện biểu tượng ẩn danh khi gõ trong app
- [ ] `adb logcat` trong lúc viết bài, backup, đồng bộ: không xuất hiện nội dung, tiêu đề, tag nào (phần đồng bộ: 1.1)
- [ ] Chạy `strings` trên APK và trên thư mục dữ liệu của app (máy test đã root): không thấy nội dung bài. Không cần máy đã root (chủ dự án, 2026-12-17): bản debug, `tool\adb_guard.ps1 shell run-as app.privatediary.debug`, dữ liệu thử
- [ ] Thêm vân tay mới vào máy → app bắt nhập mật khẩu
- [ ] Khôi phục backup trên một máy Android khác (hoặc sau khi gỡ cài app)
- [ ] Laptop: sau khi gửi xong, thư mục `outbox` không còn file của bài đã gửi; chụp màn hình bằng Snipping Tool ra vùng đen
- [x] **Không áp dụng cho 1.0 — chuyển sang 1.1** (bản 1.0 không có đồng bộ LAN, mục 11): Đồng bộ qua hotspot của điện thoại thành công; thử qua WiFi khách có AP isolation thì app hiện đúng gợi ý
- [ ] Chạy lại toàn bộ checklist này trên máy Android 16 thật và trên emulator Android 17 (API 37) của runner GitHub (workflow `.github/workflows/emulator.yml`, chạy tay; không chạy emulator trên laptop). Mục nào cần thao tác tay trên emulator thì ghi "chưa đạt — kiểm khi máy lên 17"
- [ ] Chạy app trên emulator Android 16 chế độ trang 16 KB: mở CSDL, mã hoá, backup đều không crash (đồng bộ: 1.1). Workflow `.github/workflows/emulator.yml` chạy instrumented test trên image `android-36;google_apis_ps16k` của runner GitHub; cộng với `tool/verify_16kb.ps1` và máy Android 16 thật
- [x] **Không áp dụng cho 1.0 — chuyển sang 1.1** (bản 1.0 không có đồng bộ LAN, mục 11): Android 16: đồng bộ LAN chạy mà không hiện hộp thoại xin quyền mạng LAN. Android 17: hộp thoại xin `ACCESS_LOCAL_NETWORK` hiện đúng lúc, và từ chối thì app chỉ đường sang `.pdpkg`

### 10.4 Tiêu chí hiệu năng

| Chỉ số | Ngưỡng | Đo trên |
| --- | --- | --- |
| Mở app đến màn hình khoá | < 1 giây | Máy tầm trung 3 năm tuổi |
| Mở khoá bằng mật khẩu | Tối đa 1,5 giây, với tham số của mục 6.1 | Như trên |
| Tìm kiếm 10.000 bài | < 300 ms | Dữ liệu sinh tự động |
| Một trang danh sách 50 bài trong CSDL 5.000 bài | < 100 ms (trung vị) | Dữ liệu sinh tự động, máy thật |
| Backup 1.000 bài + 500 ảnh | < 60 giây | Như trên |
| Đồng bộ 10 bài kèm 20 ảnh qua WiFi | < 15 giây | WiFi 5 GHz trong nhà |

## 11. Lộ trình theo giai đoạn và prompt mẫu

Dự án chia thành 8 giai đoạn (0–7). Mỗi giai đoạn có sản phẩm dùng được ngay. Phần khó và rủi ro nhất (mạng) để sau cùng.

| Giai đoạn | Nội dung | Mục SPEC liên quan | Sau giai đoạn này bạn có |
| --- | --- | --- | --- |
| 0 | Khởi tạo repo KMP, CI cục bộ, CLAUDE.md | 0, 2 | Repo build được, `./gradlew check` xanh |
| 1 | Lõi mã hoá + keyfile + onboarding + màn hình khoá | 6, 4.1, 4.2 | App mở/khoá được, chưa có nhật ký |
| 2 | Nhật ký cơ bản: CSDL SQLCipher, viết/sửa/xoá, tag, tâm trạng, thùng rác | 3, 4.3–4.5, 4.10, 4.11 | **App dùng hằng ngày được** |
| 3 | Tính năng mở rộng: ảnh, tìm kiếm, lịch, ngày này năm xưa, thống kê, nhắc nhở, mẫu bài, cài đặt | 3.3, 3.4, 4.4, 4.6–4.9, 4.12, 4.15 | App đầy đủ tính năng |
| 4 | Backup & khôi phục | 7 | Dữ liệu an toàn khi mất máy |
| 5 | App desktop + gửi bằng file `.pdpkg` | 5, 6.5 | Viết trên laptop, chuyển bằng file |
| 6 | Ghép đôi QR + đồng bộ LAN | 8 | Chuyển bài một chạm qua WiFi |
| 7 | Gia cố bảo mật và phát hành | 9, 10 | Android 1.0 phát hành trước; desktop 1.0 theo sau (11.1) |

**Thứ tự (chủ dự án, 2026-12-17): Giai đoạn 7 làm trước Giai đoạn 6.** Bản 1.0 không có đồng bộ: điện thoại và laptop
chuyển bài bằng file `.pdpkg` (mục 5). Ghép đôi QR và đồng bộ LAN (Giai đoạn 6, mục 8) vào bản 1.1.

### 11.1 Tiêu chí "Hoàn thành khi" của từng giai đoạn

**Giai đoạn 0**

- Cấu trúc repo đúng mục 2.1; `libs.versions.toml` có đủ thư viện mục 2.2 với phiên bản mới nhất đã kiểm tra.
- Hai flavor `full` / `offline` build được; app desktop chạy ra cửa sổ trống.
- `./gradlew check` chạy detekt, Lint, unit test và xanh. Có test kiểm tra quyền trong merged manifest (mục 9.1).
- Chứng minh được: Lazysodium chạy trên Android và JVM; noise-java bắt tay XX thành công giữa 2 instance trong test; SQLCipher có `ENABLE_FTS5`.
- App chạy được trên máy Android 16 thật (`NativeLibsInstrumentedTest` qua adb xanh). Mọi file `.so` trong APK căn 16 KB: `lintVitalRelease` + `lintFullDebug` với `warningsAsErrors` không cảnh báo, `zipalign -c -P 16 -v 4 app.apk` đạt và mọi segment `PT_LOAD` có `p_align` ≥ 16 KB (`tool/verify_16kb.ps1`).

**Giai đoạn 1**

- `shared/crypto` có đủ primitive mục 6.1 và qua mọi test nhóm AEAD/Argon2id/Secretstream ở mục 10.1.
- Onboarding tạo được keyfile đúng định dạng 6.2; mở khoá bằng mật khẩu, vân tay, recovery key đều chạy; đổi mật khẩu chạy.
- Tự khoá theo mục 6.6; FLAG\_SECURE và cờ bàn phím đã bật.
- Dời sang Giai đoạn 3 (cùng trang Cài đặt 4.15): tuỳ chọn xoá dữ liệu sau N lần sai (mục 4.2), chọn thời gian tự khoá (Giai đoạn 1 dùng cố định mặc định 30 giây), tạo recovery key mới, xin quyền thông báo (bước 6 mục 4.1, chỉ cần khi bật nhắc nhở).

**Giai đoạn 2**

- CSDL đúng schema 3.2, mã hoá bằng khoá dẫn xuất từ DEK; test "không phải SQLite format 3" xanh.
- Viết, sửa, xoá, khôi phục từ thùng rác, tag, tâm trạng, yêu thích; tự lưu không mất chữ khi tắt app đột ngột.

**Giai đoạn 3**

- Ảnh đúng quy trình 4.4 và định dạng 6.4; không còn EXIF; không có file ảnh rõ trên đĩa.
- Tìm kiếm bỏ dấu, lọc; lịch; ngày này năm xưa; thống kê; nhắc nhở không chứa nội dung; mẫu bài; trang Cài đặt đủ mục 4.15.
- Đạt ngưỡng hiệu năng mục 10.4 với dữ liệu sinh tự động.
- **Quyết định khi duyệt kế hoạch Giai đoạn 3 (2026-12-15).**
  - Chia nhỏ và mức review (CONVENTION §5): 3a ảnh trong bài (review đầy đủ); 3b tìm kiếm (không review); 3c lịch,
    ngày này năm xưa, thống kê, thanh điều hướng dưới (không review; việc xoá back stack của các tab khi khoá được review
    cùng 3e-1); 3d nhắc nhở, mẫu bài, cài đặt hiển thị và viết (review gộp); 3e-1 cài đặt bảo mật (review đầy đủ); 3e-2
    xuất Markdown, giới thiệu, quyền riêng tư, `settings.json` (review đầy đủ); 3f-1 giới hạn số tag trong `.pdpkg`
    (review đầy đủ); 3f-2 mở `.pdpkg` từ app khác (review gộp). Thứ tự 3a → 3b → 3c → 3d → 3e-1 → 3e-2, 3f xen vào giữa.
  - Không dùng Coil: giải mã bằng `ImageDecoder`, ảnh đã giải mã chỉ ở LRU cache trong RAM, xoá khi khoá (mục 2.2,
    6.6, 9.1).
  - Tự khoá không bao giờ được kéo dài khi hộp chọn đang mở (giữ nguyên `fix/autolock-during-picker`). Khi chọn thời
    gian tự khoá "Ngay lập tức" (giao diện ở 3e-1), app hiện cảnh báo: ở chế độ này không thêm được ảnh và không lưu
    được bản sao lưu ra file (hộp chọn mở ra là app khoá).
  - `RECEIVE_BOOT_COMPLETED` được thêm lại (ở 3d) CHỈ để đặt lại lịch nhắc nhở; receiver của nó không bao giờ đụng tới
    CSDL, tệp khoá hay khoá nào, có test bắt buộc điều đó; cập nhật SPEC, danh sách quyền cho phép và test của nó.
  - Nhập lại mật khẩu, tính vào bộ đếm sai của màn khoá (4.2), cho: tạo khoá khôi phục mới, xoá toàn bộ dữ liệu, xuất
    toàn bộ ra Markdown. "Xuất bài này" không cần mật khẩu, chỉ cảnh báo file xuất ra là bản rõ. **(Đổi ngày 2026-12-16, chủ dự
    án: "Xuất bài này" cũng đòi mật khẩu, mục 4.15.)**
  - "Xoá dữ liệu sau 20 lần sai": mặc định TẮT, bật thì cảnh báo nên sao lưu trước; cố định 20 lần.
  - Khôi phục Thay thế áp dụng cài đặt trong bản sao lưu TRỪ những cài đặt gắn với máy (vân tay/khoá Keystore, thư mục
    sao lưu tự động và quyền URI của nó); Gộp giữ cài đặt trên máy.
  - Mặc định khác: "Xuất bài này" chỉ Markdown (không PDF); `font_scale` nằm trong `settings_secure`; bài nhập vào có
    hơn 20 ảnh thì xem và bỏ ảnh được nhưng không thêm được; đạt mọi ngưỡng 10.4 trừ đồng bộ; thống kê không tính bài
    trong thùng rác; màu tâm trạng trên lịch = trung bình làm tròn; ngày này năm xưa: 29/2 hiện vào 28/2 năm không
    nhuận, không lấy bài trong thùng rác; thứ tự kết quả tìm: bm25 khi có chữ, ngày mới nhất trước khi chỉ có bộ lọc;
    `.pdpkg` nhận từ app khác: MIME `application/octet-stream` rồi kiểm magic `PDPK`; giới hạn số tag không tăng phiên
    bản định dạng; không có bước xin quyền thông báo trong onboarding (hỏi khi bật nhắc nhở); mẫu bài chèn tại con trỏ,
    chỉ cho bài mới.
- **Đã làm code 3a (2026-12-15), nhánh `phase-3a`:** ảnh trong bài (4.3, 4.4, 4.5 "Hiện thực 3a", 3.4, 6.6), bước dọn
  file mồ côi chỉ chạy khi lượt dọn thùng rác lúc mở không bận (7.5, `BACKLOG`). Còn kiểm trên điện thoại:
  `docs/PENDING-DEVICE.md`, mục "Giai đoạn 3a".
- **Đã làm code 3c (2026-12-16), nhánh `phase-3c`:** thanh 5 tab (4.3), lịch (4.6), ngày này năm xưa (4.8), thống kê (4.9), xoá
  mọi tab khi khoá (6.6; **review cùng 3e-1**). Còn kiểm trên điện thoại: `docs/PENDING-DEVICE.md`, mục "Giai đoạn 3c". Để
  sang 3d: công tắc "Ngày này năm xưa", ngày đầu tuần.
- **Đã làm code 3b (2026-12-16), nhánh `phase-3b`:** tìm kiếm (4.7 "Hiện thực 3b", 3.3 "Từ đang gõ dở"). Còn kiểm trên
  điện thoại: `docs/PENDING-DEVICE.md`, mục "Giai đoạn 3b". Thẻ kết quả có ảnh thu nhỏ như
  dòng thời gian.
- **Đã làm code 3e-2 (2026-12-16), nhánh `phase-3e-2`:** xuất Markdown (4.5, 4.15), cài đặt hiển thị trong backup (7.1, 7.5), nhóm
  Riêng tư và Giới thiệu (4.15, 9.1). Trang Cài đặt đủ mục 4.15. Còn kiểm trên điện thoại: `docs/PENDING-DEVICE.md`, mục "Giai đoạn 3e-2".
- **Đã làm code 3f-2 (2026-12-16), nhánh `phase-3f-2`:** mở `.pdpkg` từ app khác (5.4, 9.1). Còn kiểm trên điện thoại:
  `docs/PENDING-DEVICE.md`, mục "Giai đoạn 3f-2".

**Giai đoạn 4**

- Tạo, kiểm tra, khôi phục (Gộp / Thay thế) theo mục 7; backup tự động trước khi khoá; xoay vòng N bản.
- Golden file `backup-v1.pdbak` nằm trong repo và test đọc nó xanh. Mọi test nhóm Backup ở 10.1 xanh.
- **Đã làm sớm (4a, 2026-12-03):** định dạng `.pdbak` trong module `shared` (JVM thuần, test được trên máy tính): mô hình dữ liệu `shared/model`, writer/reader theo luồng, header và bọc khoá, kiểm tra ZIP và giới hạn zip bomb (mục 7.1), golden file `shared/src/jvmTest/resources/fixtures/backup-v1.pdbak`. Lớp vỏ mã hoá (magic, version, header, secretstream) tách riêng để `.pdpkg` (mục 5.4) dùng lại. **Còn lại cho 4b:** đọc/ghi CSDL Room (nguồn và đích), Storage Access Framework, WorkManager, giao diện, backup tự động và xoay vòng.
- **Kế hoạch 4b (chủ dự án duyệt 2026-12-06).** Bốn PR tuần tự, mỗi phần một nhánh từ `main` sau khi phần trước merge:
  4b-1 file ảnh `PDAT` (6.4) và bản sao KEK (7.3), có golden file (review đầy đủ); 4b-2 `SecureSettings`, lưu/cập nhật
  bản sao KEK (onboarding, mở khoá, đổi mật khẩu; máy cài trước 4b nhập recovery key một lần), backup thủ công và kiểm
  tra file (review đầy đủ); 4b-3 khôi phục Gộp/Thay thế, từ onboarding và từ màn mất khoá (review gộp); 4b-4 backup tự
  động, xoay vòng, "lần backup gần nhất" và nhắc 14 ngày (review gộp). **Ngoại lệ thứ tự** (so với dòng "Thứ tự" ở
  Giai đoạn 5): code 4b viết trước; các mục điện thoại còn mở trong `docs/PENDING-DEVICE.md` chạy ở buổi cắm máy, trước
  khi kiểm 4b trên máy. Giai đoạn 3 chưa làm trên Android: 4b chỉ làm phần mã hoá/giải mã file ảnh (không chụp, không
  chọn ảnh); `settings.json` ghi rỗng cho tới khi có cài đặt hiển thị, khi khôi phục thì bỏ qua và đếm. Các quyết định
  chi tiết (Gộp/Thay thế, thứ tự khôi phục trên máy mới, SAF, xoay vòng, dấu thao tác dở, DEK tạm của backup tự động có
  hạn chót cứng, dọn file ảnh mồ côi, backup schema 1 khôi phục vào schema 2) ghi vào mục 7 cùng PR làm chúng.

**Giai đoạn 5**

- App desktop: thiết lập, soạn thảo, outbox mã hoá, tự khoá, chặn chụp màn hình, clipboard theo mục 5 và 9.2.
- Xuất `.pdpkg` bằng mật khẩu chuyển giao; điện thoại nhập được (cả hai flavor).
- Đóng gói ra file `.msi` cài được trên Windows 11. *(Đổi ở 5c: Smart App Control chặn MSI chưa ký; phân phối bằng bản portable, mục 5.6; MSI quay lại khi có chữ ký số.)*
- Thử tên hiển thị "Nhật Ký" (có dấu) cho bộ cài và shortcut; nếu WiX lỗi thì dùng `NhatKy`.
- **Đã làm (5b, 2026-12-04): lõi app desktop, chưa có giao diện**, test hết trên JVM: thư mục dữ liệu và cảnh báo OneDrive (logic), khoá một tiến trình, `desktop_keyfile.json` và bộ đếm sai mật khẩu, danh tính thiết bị, `OutboxStore` mã hoá (crypto-shredding, chịu được tắt đột ngột), `DesktopSession` và tự khoá (rảnh 5 phút, interface sự kiện Win+L và ngủ), xuất `.pdpkg` bằng mật khẩu chuyển giao và "Đánh dấu đã gửi" hai bước (mục 5.3–5.5, 6.5).
- **Đã làm (5c, 2026-12-04):** giao diện Compose Desktop (thiết lập kèm cảnh báo không có recovery key, màn hình khoá, cảnh báo OneDrive, các màn hình của bảng khởi động, soạn thảo hai cột, phím tắt, tự lưu, xem trước Markdown, ảnh, xuất gói và "Đánh dấu đã gửi", cài đặt), zxcvbn ≥ 3 ở lõi cho mật khẩu chính và mật khẩu chuyển giao, DPAPI (mục `dpapi`, mục 5.1, 6.5), phần nối Windows qua JNA (chặn chụp màn hình, Win+L, ngủ, tắt màn hình, clipboard, đổi tên bền), xử lý ảnh, bản portable (thay cho MSI, mục 5.6) và cờ JVM của bản phân phối, review 5b #4, #6, #7b. Chi tiết ở mục 5.1–5.6, 6.5, 9.2, 9.3. Việc cần người ngồi trước laptop: `docs/PENDING-DEVICE.md`, mục "Desktop — cần ngồi trước laptop".
- **Còn lại sau 5c:** người dùng tự cài bản portable trên laptop chính (`tool/build_portable.ps1`, rồi `install.ps1`) và chạy mọi mục desktop của `docs/PENDING-DEVICE.md`, sau đó tick các mục 9.2. Ký số để quay lại MSI (cách A, mục 5.6) khi chủ dự án quyết định. Review 5b #9 (rollback một bản nháp) vẫn để cho phiên bản định dạng sau.
- **5d (giai đoạn con riêng): nhập `.pdpkg` trên Android** (chọn file, xem trước danh sách, ghi Room trong một transaction, `origin = 'desktop'`, chỉ thêm mới, khớp tag bằng `TagNames.key`; mục 5.4). Cần điện thoại thật. Thứ tự: chạy hết `docs/PENDING-DEVICE.md` trên điện thoại → giai đoạn 4b → 5d. **Đã làm code (2026-12-15)**, như 4b: viết code trước, kiểm trên máy ở buổi cắm máy (mục 5.4 "Hiện thực 5d"; PENDING-DEVICE "Giai đoạn 5d").
- **Đã làm sớm (5a, 2026-12-04):** định dạng `.pdpkg` trong module `shared` (JVM thuần): mô hình `OutboxItem` trong `shared/model`, writer/reader hai lượt dùng chung lớp vỏ với `.pdbak` (tách ra `shared/container`; định dạng `.pdbak` không đổi, golden `backup-v1.pdbak` vẫn đọc được), hai cách bọc khoá (mật khẩu chuyển giao và `crypto_box_seal` tới điện thoại đã ghép đôi), kiểm tra bài và tag, golden file `pdpkg-v1-pass.pdpkg` và `pdpkg-v1-device.pdpkg` (mục 5.4). **Còn lại cho 5b:** app desktop (thiết lập, soạn thảo, outbox mã hoá, xuất gói), phần nhập trên Android (chọn file, xem trước danh sách, ghi Room trong một transaction, `origin = 'desktop'`; chuyển sang 5d), giao diện, đóng gói `.msi`.

**Giai đoạn 6** (làm sau Giai đoạn 7, cho bản 1.1)

- Ghép đôi và đồng bộ đúng mục 8; mọi test nhóm Sync ở 10.1 xanh; xin quyền `ACCESS_LOCAL_NETWORK` đúng cách.
- Khi đã ghép đôi, `.pdpkg` mã hoá tới khoá công khai của điện thoại (mục 5.4).
- Thử thành công qua WiFi nhà và qua hotspot.
- Chạy được trên emulator Android 17 (API 37): xin quyền `ACCESS_LOCAL_NETWORK` và đồng bộ LAN đều chạy. Người dùng tự mở emulator trong Android Studio; Claude Code không mở Android Studio hay emulator, chỉ chạy test qua adb khi emulator đã chạy.

**Giai đoạn 7** (bản 1.0; kế hoạch và các quyết định của chủ dự án, 2026-12-17)

**Hai bản phát hành (chủ dự án, 2026-12-17): Android 1.0 phát hành trước, desktop 1.0 theo sau.** Desktop chờ hai việc ngoài
dự án: tài khoản Microsoft Store và kết quả Smart App Control trên bản Store. **(Đổi ngày 2026-12-18, chủ dự án:** desktop 1.0 là
bản portable trên laptop đã tắt SAC; Store là tuỳ chọn, mục 5.6.) Định dạng `.pdbak` và `.pdpkg` chốt cùng
Android 1.0; nếu review desktop buộc đổi định dạng thì Android ra bản cập nhật (hai định dạng đều có số phiên bản). Bảng
mục 9 theo bản: ghi ngay ở từng mục của mục 9 (bảng trạng thái của Giai đoạn 7 đã gộp vào đây sau 1.0).

**Android 1.0 hoàn thành khi:**

- Mọi mục của 9.1 và 9.3 (phần thuộc Android hoặc cả hai) đã tick; các mục điện thoại của 10.3 và 10.4 đã tick. Mục về đồng
  bộ không để trống: ghi "không áp dụng cho 1.0 — chuyển sang 1.1" kèm lý do (bản 1.0 không có đồng bộ, xem thứ tự ở trên).
- Android 17 (API 37) và trang 16 KB: **không chạy emulator trên laptop.** Một job CI chạy tay (`workflow_dispatch`) chạy
  instrumented test trên emulator Android 17 và emulator Android trang 16 KB của runner GitHub: luồng chính (mở khoá,
  viết, backup) không crash. Vẫn giữ `tool/verify_16kb.ps1` và kiểm trên máy Android 16 thật. Không có system image phù
  hợp thì ghi "chưa đạt — kiểm khi máy lên 17". Thay cho câu "người dùng tự mở emulator trong Android Studio".
- MobSF: không cài trên laptop. Một job CI chạy tay chạy MobSF bản Docker quét APK release (`offline`); artifact báo cáo giữ 1
  ngày (repo công khai); chỉ đưa tóm tắt vào `docs/` sau khi đã sửa; không còn mục High chưa xử lý. Kết hợp kiểm APK bằng
  công cụ của Android SDK (mục 9.3).
- Tìm nội dung bài trong thư mục dữ liệu (mục 10.3): bản debug, `run-as`, dữ liệu thử; không cần máy đã root.
- Phiên review độc lập **7e-A** (prompt C, mục 11.2) chạy trên đúng commit đã kiểm ở 7d-A và không còn vấn đề mức Cao.
- README phần Android: cách backup, cảnh báo quên mật khẩu, kiểm tra SHA-256 file cài đặt. Cách ghép đôi: bản 1.1.
- APK phát hành là bản `offline`, ký khoá release riêng, kèm file `.sha256` (mục 2.4, 9.3).

**Desktop 1.0 hoàn thành khi:**

- Mọi mục của 9.2 và các mục laptop của 10.3 (outbox không còn file của bài đã gửi, Snipping Tool ra vùng đen) đã tick.
- Desktop dùng hằng ngày bằng **bản portable 1.0.0** cài bằng `install.ps1` (chủ dự án, 2026-12-18, thay quyết định dùng
  Microsoft Store của 2026-12-17): laptop đã tắt Smart App Control, giữ Defender và SmartScreen bật. Kiểm desktop ở **7d-D**
  trên bản portable đã cài. README nói rõ: máy cần tắt SAC hoặc có bản ký; khuyên giữ Defender (thời gian thực, đám mây) và
  SmartScreen; cách kiểm SHA-256 file zip.
- **Microsoft Store là tuỳ chọn**, không chặn desktop 1.0: MSIX và hồ sơ nộp đã chuẩn bị ở 7c; khi có tài khoản thì nộp bản
  Private audience, kiểm phần MSIX (dữ liệu ảo hoá, DLL trong gói), đạt thì chuyển công khai. Gói MSIX giữ ảo hoá AppData mặc
  định: gỡ app bản Store là xoá dữ liệu desktop; README và hướng dẫn cảnh báo xuất hết bản nháp trước.
- Phiên review độc lập **7e-D** (prompt C, phần desktop) chạy sau 7d-D và không còn vấn đề mức Cao.

**Các bước**, mỗi bước liệt kê file và chờ duyệt trước khi code:

- **7a** rà mục 9 có bằng chứng (code, test), làm mục còn thiếu (xong 2026-12-17).
- **7b** các mục gia cố trong `docs/BACKLOG.md` (xong 2026-12-17).
- **7c** phát hành (hướng dẫn người dùng, README, phiên bản 1.0.0, SHA-256 file cài, MSIX và hồ sơ Store; **đã làm
  2026-12-17**: chỉ phát hành bản `offline` với file `.sha256`, 1.0.0, `docs/PRIVACY.md`, `docs/store/`,
  `docs/HUONG-DAN-SU-DUNG.md`, MSIX trên CI, mục 5.6; nộp Store là việc của chủ dự án theo `docs/store/partner-center.md`).
- **7d-A** buổi kiểm trên điện thoại (mục 10.3, 10.4 phần điện thoại, các mục BẮT BUỘC của `docs/PENDING-DEVICE.md`);
  phần đầu đã làm 2026-12-17. **Bản tối thiểu (chủ dự án, 2026-12-18):** Claude tự chạy qua adb theo "Kịch bản 7d-A tối
  thiểu" của `docs/PENDING-DEVICE.md`; mục cần mắt hay tai người (TalkBack, đăng ký vân tay, PCAPdroid một ngày, soi giao
  diện) ghi "dời sau 1.0" kèm lý do và không chặn Android 1.0, kể cả khi thuộc 9.1 hay 10.3. **Xong 2026-12-19**, code đã kiểm
  `c5d65a9` (`docs/PENDING-DEVICE.md`, "Kết quả 7d-A tối thiểu").
- **7e-A** review C cho Android 1.0, trên commit đã kiểm ở 7d-A (review `7e-android-brief` (lịch sử git, `623a99b`)). **Xong 2026-12-19**
  (review `phase-7e-android` (lịch sử git, `623a99b`)); Android 1.0.0 phát hành cùng ngày (`android-1.0.0`). Claude tự khởi chạy
  agent review không mang ngữ cảnh (chủ dự án, 2026-12-18; brief mục 7). Rồi phát hành Android 1.0.
- **7d-D** buổi kiểm desktop trên bản portable 1.0.0 đã cài (kịch bản 7d-D của `docs/PENDING-DEVICE.md`).
- **7e-D** review C cho desktop 1.0 (review `7e-desktop-brief` (lịch sử git, `623a99b`); Claude tự khởi chạy agent review, chủ dự án
  2026-12-18). Rồi phát hành bản portable desktop 1.0 (zip kèm SHA-256). Bản Store: tuỳ chọn, khi có tài khoản.

### 11.2 Prompt mẫu

**Prompt A: bắt đầu một giai đoạn** (thay `N`):

```text
Đọc docs/SPEC.md (toàn bộ, kỹ các mục liên quan của Giai đoạn N trong bảng mục 11) và CLAUDE.md.
Nhiệm vụ: thực hiện Giai đoạn N, không làm việc của giai đoạn khác.
Trước khi viết code:
1. Tóm tắt lại yêu cầu của giai đoạn bằng lời của bạn.
2. Liệt kê các file sẽ tạo/sửa và các test sẽ viết.
3. Nêu mọi điểm SPEC còn mơ hồ hoặc mâu thuẫn.
Dừng lại chờ tôi duyệt. Sau khi tôi duyệt: viết test trước cho phần mã hoá/định dạng file/giao thức, rồi mới viết code.
Kết thúc: chạy ./gradlew check, báo cáo từng tiêu chí "Hoàn thành khi" của Giai đoạn N (đạt / chưa đạt + lý do), và liệt kê mọi chỗ bạn đã làm khác SPEC.
```

**Prompt B: sửa lỗi trong giai đoạn đang làm:**

```text
Lỗi: <mô tả + log/ảnh chụp>. Bước tái hiện: <...>.
Trước tiên viết một test tái hiện lỗi và cho thấy nó fail. Sau đó sửa đến khi test xanh.
Không được nới lỏng bất kỳ kiểm tra bảo mật nào để làm lỗi biến mất; nếu nghi SPEC sai, dừng lại và hỏi tôi.
```

**Prompt C: review bảo mật độc lập** (mở phiên Claude Code MỚI, sau giai đoạn 1, 4, 6 và 7). Giai đoạn 7 chạy theo từng bản
phát hành (mục 11.1): **7e-A** cho Android 1.0, dùng prompt và phạm vi trong review `7e-android-brief` (lịch sử git, `623a99b`) (thêm phía
ghi gói `.pdpkg` trong `shared`, bỏ `desktopApp` và `sync`), trên đúng commit đã kiểm ở 7d-A; **7e-D** cho desktop 1.0,
sau 7d-D. Báo cáo ghi ngoài repo cho tới khi các lỗi đã sửa xong.

```text
Bạn là chuyên gia review bảo mật ứng dụng di động và mật mã học ứng dụng. Đọc docs/SPEC.md mục 1.3, 6, 7, 8, 9.
Review code trong shared/crypto, shared/backup, shared/sync, androidApp/security, desktopApp/security, desktopApp/outbox.
Tìm: sai lệch so với SPEC; dùng lại nonce; khoá/mật khẩu bị log, ghi ra đĩa hoặc nằm trong String lâu; dữ liệu được dùng trước khi xác thực xong;
so sánh bí mật không hằng thời gian; kiểm tra khoá tĩnh/token bị thiếu hoặc có thể bỏ qua; parser đọc độ dài không giới hạn;
mọi mục trong danh sách cấm 6.7. Không sửa code. Xuất bảng: mức độ (Cao/Trung bình/Thấp), file:dòng, mô tả, kịch bản tấn công, cách sửa đề xuất.
```

### 11.3 Mẹo khi vibe-coding dự án này

- Commit sau mỗi giai đoạn đạt; tạo tag git `phase-N` để quay lại khi cần.
- Khi Claude Code đề xuất "đơn giản hoá" một biện pháp bảo mật (bỏ AD, dùng String cho khoá, tắt kiểm tra khoá tĩnh...), mặc định là từ chối.
- Sau giai đoạn 2, dùng app thật vài ngày với dữ liệu không quan trọng trước khi viết nhật ký thật. Chỉ bắt đầu viết nhật ký thật sau khi giai đoạn 4 (backup) xong.
- Cập nhật SPEC khi thay đổi thiết kế, đừng để code và SPEC lệch nhau.

## Nguồn tham khảo

- [Local network permission – Android Developers](https://developer.android.com/privacy-and-security/local-network-permission)
- [androidx.security.crypto (đã ngừng phát triển) – Android Developers](https://developer.android.com/reference/androidx/security/crypto/package-summary)
- [sqlcipher-android – GitHub](https://github.com/sqlcipher/sqlcipher-android)
- [android-database-sqlcipher (đã ngừng phát triển) – GitHub](https://github.com/sqlcipher/android-database-sqlcipher)
- [SQLCipher 4.18.0 Release (hỗ trợ Room 3)](https://www.zetetic.net/blog/2026/08/18/sqlcipher-4.18.0-release/)
