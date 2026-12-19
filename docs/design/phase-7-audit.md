# Giai đoạn 7a: rà checklist bảo mật (SPEC mục 9)

Ngày 2026-12-17. Ba agent đọc code (không chạy gì) lập bằng chứng cho từng mục của SPEC 9.1, 9.2, 9.3; sau đó 7a-1,
7a-2, 7a-3 làm các mục còn thiếu (PR #96, #97, #98; review gộp `docs/reviews/phase-7a.md`). Bảng dưới là trạng thái
**sau 7a**. Quy tắc tick: chỉ tick khi có kiểm tự động (test JVM, task Gradle, bước CI) hoặc kiểm trên máy đã đạt; mục còn
kiểm trên máy chờ buổi 7d (`docs/PENDING-DEVICE.md`). Mục 9.2 chỉ tick sau khi chạy phần desktop của PENDING-DEVICE
(SPEC 9.2). Mục về đồng bộ ghi "không áp dụng cho 1.0 — chuyển sang 1.1" (bản 1.0 không có đồng bộ, SPEC 11).

Trạng thái: **Tick** (đã tick trong SPEC), **Chờ 7d-A**/**Chờ 7d-D** (code và test JVM có, còn kiểm trên điện thoại / laptop), **Chờ 7b**/**Chờ 7c**/**Chờ 7e**
(bước sau của Giai đoạn 7), **1.1** (không áp dụng cho 1.0).

## 9.1 Android

| # | Mục | Bản | Trạng thái | Bằng chứng | Còn lại |
|---|---|---|---|---|---|
| 1 | Không sao lưu qua Android | Android | Tick | `verify<Variant>Permissions` đọc merged manifest; `DataExtractionRulesTest`; `verify_release_apk.ps1` | BACKLOG: `cross-platform-transfer` (Android 16) |
| 2 | FLAG_SECURE mọi cửa sổ, ảnh recents trống | Android | Đạt 7d-A (2026-12-18) | `WindowsOnlyThroughWrappersTest`, `ReleaseAlwaysSecureTest`, `WindowProtectionTest`, `SecureWindowInstrumentedTest` (đạt) | Chụp màn hình khi mở hộp chọn ngày |
| 3 | IME không học từ | Android | Đạt 7d-A (cờ IME, 2026-12-18) | `EditorScreenTest`, `ImeFlagsInstrumentedTest` (đạt) | Biểu tượng ẩn danh của Gboard |
| 4 | Ô mật khẩu: bàn phím mật khẩu, không gợi ý | Android | Tick | `ImeFlagsInstrumentedTest.passwordFieldUsesAPasswordKeyboardWithoutLearning` (đạt trên máy) | |
| 5 | Ô bí mật không đưa chữ cho trợ năng, autofill | Android | Đạt 7d-A trừ TalkBack (dời sau 1.0) | `SecretFieldsAccessibilityTest`, `SecureFieldsOnlyThroughWrappersTest` | `uiautomator dump` các ô còn lại, TalkBack |
| 6 | Tắt autofill toàn app | Android | Một phần 7d-A (`AutofillExposure` 4/4; menu chạm giữ chưa kiểm) | `AutofillStructureTest`; `AutofillExposureInstrumentedTest` (đạt trên máy 2026-12-17) | Chạm giữ ô: menu không có "Tự động điền"; `device_config list autofill` |
| 7 | Clipboard: nhạy cảm, xoá sau 60 giây | Android | Chưa kiểm trên máy ở 7d-A (dời sau 1.0) | `SensitiveClipboardTest` (cả trong hộp thoại) | Gboard, lịch sử clipboard |
| 8 | Thông báo không nội dung, `VISIBILITY_SECRET` | Android | Đạt 7d-A (2026-12-19, màn khoá không hiện) | `ReminderAndroidTest`, `ReminderInstrumentedTest` (đạt) | Màn hình khoá của máy |
| 9 | Chỉ component được phép export | Android | Tick | `verify<Variant>Permissions` (danh sách export, quyền đi kèm, `grantUriPermissions`); `ReceivePackageActivityTest` | |
| 10 | Quyền khớp bảng 2.4 | Android | Tick | `verify<Variant>Permissions` | |
| 11 | Ảnh qua Photo Picker, bỏ EXIF | Android | Đạt 7d-A (ảnh camera thật, 2026-12-18) | `PhotoPipelineInstrumentedTest` (đạt, ảnh tạo trong code) | BẮT BUỘC: ảnh chụp thật |
| 12 | Ảnh chỉ giải mã trong RAM | Android | Đạt 7d-A (`run-as`, 2026-12-18) | `PhotoCacheTest`, `NoPlaintextImageOnDiskInstrumentedTest` (đạt) | BẮT BUỘC: `run-as` sau khi dùng ảnh thật |
| 13 | Không WebView | Android | Tick | detekt cấm `android.webkit.*`, `androidx.webkit.*` | |
| 14 | Release: minify, không debuggable, không `Log` | Android | Tick | `verify_release_apk.ps1` (aapt2, dexdump) trong `build_apk.ps1` và CI; `ReleaseAlwaysSecureTest` | |
| 15 | Không SDK gửi dữ liệu | Android | Tick | `verify<Variant>Dependencies` (mọi biến thể release, trong `check`) | |
| 16 | Flavor offline không có INTERNET | Android | Tick | `verifyOffline*Permissions` | |
| 17 | Cảnh báo dịch vụ trợ năng | Android | Chưa kiểm trên máy ở 7d-A (dời sau 1.0) | `PrivacyRowsTest` | Bật một dịch vụ thật trên máy |
| 18 | Cảnh báo máy root | Android | Đạt 7d-A (2026-12-18) | `RootCheckTest`, `PrivacyRowsTest` | Máy thường không có cảnh báo |

## 9.2 Windows

| # | Mục | Bản | Trạng thái | Bằng chứng | Còn lại |
|---|---|---|---|---|---|
| 1 | Dữ liệu ở `%LOCALAPPDATA%`, cảnh báo OneDrive | Desktop | Chờ 7d-D | `DataDirectoryTest`, `StartupFlowTest` | K20 trên bản portable; bản Store (tuỳ chọn) giữ ảo hoá AppData, gỡ là xoá dữ liệu (README) |
| 2 | Không ghi bản rõ ra đĩa | Desktop | Chờ 7d-D | `DesktopEndToEndTest`, `OutboxPlaintextTest`, `NativeLibrariesTest` | `%TEMP%` khi chạy app thật |
| 3 | Chặn chụp màn hình | Desktop | Chờ 7d-D | `WindowsDisplayAffinityTest`, `InstalledAppWindowTest` | K21, K22, K23 |
| 4 | Ô mật khẩu không đưa chữ cho trợ năng | Desktop | Chờ 7d-D | `PasswordAccessibilityTest` | `jaccessinspector` hoặc NVDA |
| 5 | Clipboard Windows | Desktop | Chờ 7d-D | `WindowsClipboardTest` | K25, chờ 60 giây |
| 6 | Tự khoá | Desktop | Tick | `AutoLockTest`, `WindowsSystemEventSourceTest` (7d-D A1); kiểm tay đã đạt 2026-12-05, 2026-12-06 | |
| 7 | Cổng đồng bộ 120 giây | Desktop | 1.1 | | Giai đoạn 6 |
| 8 | README: BitLocker, Recall | Desktop | Tick | README "For users", `docs/HUONG-DAN-SU-DUNG.md` mục 6 (7c; Defender và SmartScreen 2026-12-18) | |
| 9 | Cờ JVM của bản phân phối | Desktop | Tick | `verifyPortableLauncher`, `InstallScriptTest`; bản 1.0.0 đã cài: 7d-D A3 (2026-12-18) | |

## 9.3 Mã nguồn và chuỗi cung ứng

| # | Mục | Bản | Trạng thái | Bằng chứng | Còn lại |
|---|---|---|---|---|---|
| 1 | Version catalog, dependency verification | Cả hai | Tick | `verification-metadata.xml`, `check` trên CI | |
| 2 | WiX kiểm SHA-256 | Desktop | Tick | `verifyWixDownload` | |
| 3 | JDK đóng gói | Desktop | Tick | SHA-256 ba nguồn; `build_portable.ps1` kiểm file `release` | |
| 4 | Cập nhật JRE theo quý | Desktop | Tick | Quy trình SPEC 9.3; việc định kỳ ở BACKLOG "Bảo trì build" | Đợt tháng 1/2027 |
| 5 | Robolectric offline | Android | Tick | `robolectricSdk*` trong catalog, `robolectricJars`, `robolectric.offline=true` | |
| 6 | Font Android | Android | Tick | `BundledFontsTest` (Android) | |
| 7 | Font desktop | Desktop | Tick | `BundledFontsTest` (desktop) | |
| 8 | Chỉ thư viện trong bảng 2.2 | Cả hai | Tick | Bảng 2.2 bổ sung thư viện phụ trợ; catalog bỏ mục không dùng | |
| 9 | detekt, Lint, suppress có lý do | Cả hai | Tick | `check`; mọi `@Suppress` có lý do; `lint.xml` | |
| 10 | Không console, không mục cấm 6.7 | Cả hai | Tick (7b) | `NoConsoleOutputTest`, detekt; `sameSecret` của `shared` cho cả desktop và Android | |
| 11 | MobSF | Android | Chờ 7d-A | `.github/workflows/mobsf.yml` (quét bản `offline` không ký của CI); tóm tắt `docs/reviews/mobsf-2026-12-17.md` (2 mục High: một ngoại lệ có lý do; mục chứng chỉ debug đóng khi bản phát hành mang khoá release) | `apksigner verify --print-certs` trên APK do `build_apk.ps1` ký, ghi ở 7d-A |
| 12 | Khoá ký ngoài repo | Android | Tick | `.gitignore`, bước CI chặn file bí mật; khoá release riêng đã tạo (2026-12-17), chứng chỉ ghim trong `keystore.properties`; `checkReleaseKey`, `verify_release_apk.ps1 -Signed -CertSha256`; chủ dự án xác nhận 2026-12-17: khoá đã sao lưu ra 2 nơi ngoài laptop, mật khẩu lưu trong trình quản lý mật khẩu | |
| 13 | Review AI độc lập | Cả hai (7e-A, 7e-D) | Tick (7e-D 2026-12-18, 7e-A 2026-12-19) | Các review của từng giai đoạn trong `docs/reviews/`; brief của 7e-A: `docs/reviews/7e-android-brief.md` | 7e-A sau 7d-A; 7e-D: 0 Cao, `docs/reviews/phase-7e-desktop.md`; phần sync: 1.1 |

## Emulator trên runner GitHub (SPEC 10.3, 11.1)

Lần chạy đầu `.github/workflows/emulator.yml` (2026-12-17): cả hai image có trên runner và khởi động được (`android-37.0;google_apis`,
`android-36;google_apis_ps16k`), nhưng tiến trình test dừng ngay khi bắt đầu ("Process crashed"). Sửa ở #102 và #106 (RAM,
ổ đĩa, hồ sơ máy): **đạt** trên Android 17 và Android 16 trang 16 KB (2026-12-17), và đạt lại trên bản `offline` (#124).
Ghi tick hai mục emulator của SPEC 10.3 ở 7d-A, cùng các mục điện thoại.

## Phát hành bản 1.0 (chủ dự án, 2026-12-17)

Bản 1.0 chỉ phát hành flavor **offline**. Flavor **full** (`INTERNET`, `ACCESS_LOCAL_NETWORK`, `CAMERA`) để dành cho 1.1 (đồng bộ
LAN, quét QR) và không phát hành ở 1.0. Việc cần làm ở 7c: README, SPEC 9.3 và `tool/build_apk.ps1` nói rõ APK phát hành là bản
offline.

## Hai bản phát hành (chủ dự án, 2026-12-17)

**Android 1.0 phát hành trước**, khi 7d-A (buổi kiểm điện thoại) và 7e-A (review độc lập phần Android) đạt. **Desktop 1.0 theo
sau**, khi 7d-D và 7e-D đạt (bản portable; Store là tuỳ chọn từ 2026-12-18). Cột "Bản" ở trên cho biết mỗi mục chặn
bản nào (SPEC 11.1). Định dạng `.pdpkg` (đọc và ghi, trong `shared`) được review trọn ở 7e-A, cùng bản Android.

## 7d-A tối thiểu (chủ dự án, 2026-12-18)

Buổi 7d-A chỉ làm bản tối thiểu, Claude tự chạy qua adb (`docs/PENDING-DEVICE.md`, "Kịch bản 7d-A tối thiểu"). Mục cần mắt
hay tai người (TalkBack, đăng ký vân tay, PCAPdroid một ngày, soi giao diện) ghi "dời sau 1.0" kèm lý do và không chặn
Android 1.0; danh sách và lý do ở kịch bản đó.

## Desktop 1.0 là bản portable (chủ dự án, 2026-12-18)

Thay mục dưới. Chủ dự án đã **tắt Smart App Control** trên laptop (kiểm: khi Off, nút On vẫn chọn được, nên bật lại được).
Desktop 1.0 phát hành dạng **portable cho cá nhân**; Microsoft Store là tuỳ chọn, làm khi có tài khoản. 7d-D chạy trên bản
portable 1.0.0 cài bằng `install.ps1`; các mục 9.2 tick khi phần đó đạt. Laptop giữ Defender (thời gian thực, đám mây) và
SmartScreen bật. Nguồn: `docs/design/desktop-store.md` mục 8.

## Kiểm desktop ở 7d-D (chủ dự án, 2026-12-17; thay ngày 2026-12-18 bằng mục trên)

**Không tắt Smart App Control**, thay quyết định C cũ. Phần desktop (7d-D) chạy trên bản 1.0.0 do Microsoft Store ký, cài từ
liên kết Private audience (nhóm chỉ có tài khoản của chủ dự án), laptop giữ SAC bật. Các mục 9.2 tick khi phần đó đạt trên
bản Store. Nếu bản Store vẫn bị SAC chặn: quyết khi đó (`docs/design/desktop-store.md` mục 9). Nguồn và lý do:
`docs/design/desktop-store.md`.
