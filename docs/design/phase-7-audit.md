# Giai đoạn 7a: rà checklist bảo mật (SPEC mục 9)

Ngày 2026-12-17. Ba agent đọc code (không chạy gì) lập bằng chứng cho từng mục của SPEC 9.1, 9.2, 9.3; sau đó 7a-1,
7a-2, 7a-3 làm các mục còn thiếu (PR #96, #97, #98; review gộp `docs/reviews/phase-7a.md`). Bảng dưới là trạng thái
**sau 7a**. Quy tắc tick: chỉ tick khi có kiểm tự động (test JVM, task Gradle, bước CI) hoặc kiểm trên máy đã đạt; mục còn
kiểm trên máy chờ buổi 7d (`docs/PENDING-DEVICE.md`). Mục 9.2 chỉ tick sau khi chạy phần desktop của PENDING-DEVICE
(SPEC 9.2). Mục về đồng bộ ghi "không áp dụng cho 1.0 — chuyển sang 1.1" (bản 1.0 không có đồng bộ, SPEC 11).

Trạng thái: **Tick** (đã tick trong SPEC), **Chờ 7d** (code và test JVM có, còn kiểm trên máy), **Chờ 7b**/**Chờ 7c**/**Chờ 7e**
(bước sau của Giai đoạn 7), **1.1** (không áp dụng cho 1.0).

## 9.1 Android

| # | Mục | Trạng thái | Bằng chứng | Còn lại |
|---|---|---|---|---|
| 1 | Không sao lưu qua Android | Tick | `verify<Variant>Permissions` đọc merged manifest; `DataExtractionRulesTest`; `verify_release_apk.ps1` | BACKLOG: `cross-platform-transfer` (Android 16) |
| 2 | FLAG_SECURE mọi cửa sổ, ảnh recents trống | Chờ 7d | `WindowsOnlyThroughWrappersTest`, `ReleaseAlwaysSecureTest`, `WindowProtectionTest`, `SecureWindowInstrumentedTest` (đạt) | Chụp màn hình khi mở hộp chọn ngày |
| 3 | IME không học từ | Chờ 7d | `EditorScreenTest`, `ImeFlagsInstrumentedTest` (đạt) | Biểu tượng ẩn danh của Gboard |
| 4 | Ô mật khẩu: bàn phím mật khẩu, không gợi ý | Tick | `ImeFlagsInstrumentedTest.passwordFieldUsesAPasswordKeyboardWithoutLearning` (đạt trên máy) | |
| 5 | Ô bí mật không đưa chữ cho trợ năng, autofill | Chờ 7d | `SecretFieldsAccessibilityTest`, `SecureFieldsOnlyThroughWrappersTest` | `uiautomator dump` các ô còn lại, TalkBack |
| 6 | Tắt autofill toàn app | Chờ 7d | `AutofillStructureTest`; `AutofillExposureInstrumentedTest` chưa chạy | Chạy test dò autofill trên máy |
| 7 | Clipboard: nhạy cảm, xoá sau 60 giây | Chờ 7d | `SensitiveClipboardTest` (cả trong hộp thoại) | Gboard, lịch sử clipboard |
| 8 | Thông báo không nội dung, `VISIBILITY_SECRET` | Chờ 7d | `ReminderAndroidTest`, `ReminderInstrumentedTest` (đạt) | Màn hình khoá của máy |
| 9 | Chỉ component được phép export | Tick | `verify<Variant>Permissions` (danh sách export, quyền đi kèm, `grantUriPermissions`); `ReceivePackageActivityTest` | |
| 10 | Quyền khớp bảng 2.4 | Tick | `verify<Variant>Permissions` | |
| 11 | Ảnh qua Photo Picker, bỏ EXIF | Chờ 7d | `PhotoPipelineInstrumentedTest` (đạt, ảnh tạo trong code) | BẮT BUỘC: ảnh chụp thật |
| 12 | Ảnh chỉ giải mã trong RAM | Chờ 7d | `PhotoCacheTest`, `NoPlaintextImageOnDiskInstrumentedTest` (đạt) | BẮT BUỘC: `run-as` sau khi dùng ảnh thật |
| 13 | Không WebView | Tick | detekt cấm `android.webkit.*`, `androidx.webkit.*` | |
| 14 | Release: minify, không debuggable, không `Log` | Tick | `verify_release_apk.ps1` (aapt2, dexdump) trong `build_apk.ps1` và CI; `ReleaseAlwaysSecureTest` | |
| 15 | Không SDK gửi dữ liệu | Tick | `verify<Variant>Dependencies` (mọi biến thể release, trong `check`) | |
| 16 | Flavor offline không có INTERNET | Tick | `verifyOffline*Permissions` | |
| 17 | Cảnh báo dịch vụ trợ năng | Chờ 7d | `PrivacyRowsTest` | Bật một dịch vụ thật trên máy |
| 18 | Cảnh báo máy root | Chờ 7d | `RootCheckTest`, `PrivacyRowsTest` | Máy thường không có cảnh báo |

## 9.2 Windows

| # | Mục | Trạng thái | Bằng chứng | Còn lại |
|---|---|---|---|---|
| 1 | Dữ liệu ở `%LOCALAPPDATA%`, cảnh báo OneDrive | Chờ 7c, 7d | `DataDirectoryTest`, `StartupFlowTest` | MSIX giữ ảo hoá AppData mặc định: gỡ bản Store xoá dữ liệu, cảnh báo trong README (7c); K20 trên bản Store |
| 2 | Không ghi bản rõ ra đĩa | Chờ 7d | `DesktopEndToEndTest`, `OutboxPlaintextTest`, `NativeLibrariesTest` | `%TEMP%` khi chạy app thật |
| 3 | Chặn chụp màn hình | Chờ 7d | `WindowsDisplayAffinityTest`, `InstalledAppWindowTest` | K21, K22, K23 |
| 4 | Ô mật khẩu không đưa chữ cho trợ năng | Chờ 7d | `PasswordAccessibilityTest` | `jaccessinspector` hoặc NVDA |
| 5 | Clipboard Windows | Chờ 7d | `WindowsClipboardTest` | K25, chờ 60 giây |
| 6 | Tự khoá | Chờ 7d | `AutoLockTest`, `WindowsSystemEventSourceTest`; kiểm tay đã đạt 2026-12-06 | Tick cùng phần desktop |
| 7 | Cổng đồng bộ 120 giây | 1.1 | | Giai đoạn 6 |
| 8 | README: BitLocker, Recall | Chờ 7d | README "For users", `docs/HUONG-DAN-SU-DUNG.md` mục 6 (7c) | Tick cùng phần desktop |
| 9 | Cờ JVM của bản phân phối | Chờ 7d | `verifyPortableLauncher`, `InstallScriptTest`; MSIX: `verifyMsix` (7c) | Kiểm trên bản Store đã cài |

## 9.3 Mã nguồn và chuỗi cung ứng

| # | Mục | Trạng thái | Bằng chứng | Còn lại |
|---|---|---|---|---|
| 1 | Version catalog, dependency verification | Tick | `verification-metadata.xml`, `check` trên CI | |
| 2 | WiX kiểm SHA-256 | Tick | `verifyWixDownload` | |
| 3 | JDK đóng gói | Tick | SHA-256 ba nguồn; `build_portable.ps1` kiểm file `release` | |
| 4 | Cập nhật JRE theo quý | Tick | Quy trình SPEC 9.3; việc định kỳ ở BACKLOG "Bảo trì build" | Đợt tháng 1/2027 |
| 5 | Robolectric offline | Tick | `robolectricSdk*` trong catalog, `robolectricJars`, `robolectric.offline=true` | |
| 6 | Font Android | Tick | `BundledFontsTest` (Android) | |
| 7 | Font desktop | Tick | `BundledFontsTest` (desktop) | |
| 8 | Chỉ thư viện trong bảng 2.2 | Tick | Bảng 2.2 bổ sung thư viện phụ trợ; catalog bỏ mục không dùng | |
| 9 | detekt, Lint, suppress có lý do | Tick | `check`; mọi `@Suppress` có lý do; `lint.xml` | |
| 10 | Không console, không mục cấm 6.7 | Tick (7b) | `NoConsoleOutputTest`, detekt; `sameSecret` của `shared` cho cả desktop và Android | |
| 11 | MobSF | Chờ bản ký khoá release | `.github/workflows/mobsf.yml`; tóm tắt `docs/reviews/mobsf-2026-12-17.md` (2 mục High: một ngoại lệ có lý do, một đóng khi có bản ký khoá release) | Chủ dự án build bản đầu tiên bằng khoá release |
| 12 | Khoá ký ngoài repo | Chờ chủ dự án tạo khoá | `.gitignore`, bước CI chặn file bí mật; khoá release riêng (README "Release key"), `checkReleaseKey`, `verify_release_apk.ps1 -Signed -CertSha256` | Chủ dự án chạy keytool, sao lưu khoá |
| 13 | Review AI độc lập | Chờ 7e | Các review của từng giai đoạn trong `docs/reviews/` | Review C cho 1.0; phần sync: 1.1 |

## Emulator trên runner GitHub (SPEC 10.3, 11.1)

Lần chạy đầu `.github/workflows/emulator.yml` (2026-12-17): cả hai image có trên runner và khởi động được (`android-37.0;google_apis`,
`android-36;google_apis_ps16k`), nhưng tiến trình test dừng ngay khi bắt đầu ("Process crashed"). Đang tìm nguyên nhân;
hai mục emulator của SPEC 10.3 chưa đạt.

## Phát hành bản 1.0 (chủ dự án, 2026-12-17)

Bản 1.0 chỉ phát hành flavor **offline**. Flavor **full** (`INTERNET`, `ACCESS_LOCAL_NETWORK`, `CAMERA`) để dành cho 1.1 (đồng bộ
LAN, quét QR) và không phát hành ở 1.0. Việc cần làm ở 7c: README, SPEC 9.3 và `tool/build_apk.ps1` nói rõ APK phát hành là bản
offline.

## Kiểm desktop ở 7d (chủ dự án, 2026-12-17)

**Không tắt Smart App Control**, thay quyết định C cũ. Phần desktop của 7d chạy trên bản 1.0.0 do Microsoft Store ký, cài từ
liên kết Private audience (nhóm chỉ có tài khoản của chủ dự án), laptop giữ SAC bật. Các mục 9.2 tick khi phần đó đạt trên
bản Store. Nếu bản Store vẫn bị SAC chặn: quyết khi đó (`docs/design/desktop-store.md` mục 9). Nguồn và lý do:
`docs/design/desktop-store.md`.
