# Checks pending a real phone

Everything here needs the Android 16 phone over adb (no emulator: CLAUDE.md). `gradlew.bat check` does not run
instrumented tests. Tick an item only after it ran on the phone; record the date and the result. Add new items at
the end of their phase (2b: UI checks that Robolectric/Compose JVM tests cannot cover).

**Gói và rào chắn (chủ dự án, 2026-12-18; SPEC 2.4).** Bản release là `app.privatediary` (nhật ký thật). Bản debug là
`app.privatediary.debug` ("Nhật Ký (thử)", icon nền đỏ cam), bản benchmark là `app.privatediary.benchmark` ("Nhật Ký
(benchmark)", icon nền xanh lá); APK test thêm `.test`, runner `app.privatediary.GuardedTestRunner` (dừng nếu app được test
không phải bản debug/benchmark). Ví dụ chạy tay: `adb shell am instrument -w -e class <lớp>
app.privatediary.debug.test/app.privatediary.GuardedTestRunner` (bản benchmark: `app.privatediary.benchmark.test/...`). Mọi lệnh
gỡ app, `pm clear`, `run-as` chạy qua `tool\adb_guard.ps1` (từ chối gói release), ví dụ
`powershell -NoProfile -ExecutionPolicy Bypass -File tool\adb_guard.ps1 shell run-as app.privatediary.debug ls no_backup`. Lệnh
`run-as app.privatediary`, `am force-stop app.privatediary` trong các mục cũ dưới đây nay đổi sang `app.privatediary.debug`; mọi chữ
"gỡ app", "gỡ cài", "xoá dữ liệu app" trong các mục cũ là gỡ hay xoá **bản debug**, qua `tool\adb_guard.ps1` (ví dụ
`tool\adb_guard.ps1 uninstall app.privatediary.debug`), không bao giờ là bản release. Gradle từ chối `uninstall*Release` và
`uninstallAll`; `-PtestBuildType` chỉ nhận `debug` hoặc `benchmark` (review `fix/separate-debug-packages`, 2026-12-18).

**Mở đầu mỗi buổi cắm máy, từ khi có nhật ký thật** (chủ dự án, 2026-12-18): chủ dự án tạo **một bản sao lưu thủ công mới** trong
app release (Cài đặt → Sao lưu và khôi phục), rồi xác nhận có file `.pdbak` mới (đúng ngày giờ, kích thước khác 0) ở nơi đã
lưu, trước khi chạy bất cứ test hay lệnh adb nào. Chưa có file mới thì không bắt đầu buổi.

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

Timing (SPEC 10.4) on a non-debuggable build: add `-PtestBuildType=benchmark` and use the `Benchmark` task, e.g.
`cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullBenchmarkAndroidTest -PtestBuildType=benchmark -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.DatabaseInstrumentedTest#fiveThousandEntriesListQuickly"`.
The `benchmark` build type is release without R8, signed with the debug key; it is never shipped.

Reports: `androidApp\build\reports\androidTests\connected\`. The performance line is printed to logcat:
`adb logcat -d -s System.out | findstr PERF`.

The tests use their own test database (`test-<uuid>.db`) and delete it; `TestApp.reset()` deletes the app's
keyfile, so do not run them on a phone that holds a real diary.

## Kịch bản buổi kiểm 7d-A: điện thoại (Giai đoạn 7, soạn 2026-12-17)

Hai bản phát hành (chủ dự án, 2026-12-17; SPEC 11.1): Android 1.0 trước, desktop 1.0 sau. Kịch bản này là phần điện thoại
(7d-A); phần laptop là kịch bản 7d-D ngay sau. Mục tiêu: làm hết phần cần điện thoại trong một buổi (SPEC 11.1, bước 7d-A). Không dùng máy đang
giữ nhật ký thật (`TestApp.reset()` xoá keyfile). Mục tắt màn hình dồn cuối và **báo trước** cho chủ dự án.
Bảng trạng thái từng mục SPEC 9: `docs/design/phase-7-audit.md`.

### Cách kiểm NHANH (chủ dự án, 2026-12-17; áp dụng từ 7d)

1. **Tự động hoá trước, kiểm tay sau.** Mục nào tự động hoá được thì viết thành instrumented test: Compose test cho màn
   hình của app; UI Automator cho những gì ngoài app (hộp chọn file hệ thống, thông báo, xoay máy, màn hình khoá,
   autofill). Chỉ để kiểm tay những gì cần mắt người: bố cục, nghe TalkBack, cảm giác dùng. Viết các test này dần trong
   lúc làm 7a–7c (không cần máy); mục nào đã có test thì ghi tên test cạnh mục đó.
2. **Tắt hiệu ứng đầu buổi, trả lại cuối buổi.** Ghi lại giá trị cũ rồi đặt 0:
   `adb shell settings get global window_animation_scale` (tương tự `transition_animation_scale`,
   `animator_duration_scale`), rồi `adb shell settings put global <tên> 0` cho cả ba. Cuối buổi đặt lại đúng giá trị
   đã ghi (giá trị trống, `null`, thì `adb shell settings delete global <tên>`).
3. **Điều khiển máy bằng adb theo script.** Gom thao tác thành script chạy liền một mạch; chờ theo điều kiện (phần tử
   xuất hiện trong cây giao diện, `sys.boot_completed`, tiến trình chạy) thay cho `sleep` cố định; chỉ chụp màn hình ở
   điểm kiểm; ưu tiên đọc cây giao diện (`uiautomator dump`) hơn đọc ảnh.
4. **Giữ ảnh chụp ở các điểm kiểm giao diện**, ở giao diện sáng và tối, và ở cỡ chữ lớn nhất, để so lại về sau (dữ liệu
   thử, chỉ bản debug có cờ cho phép chụp: SPEC 9.1).

1. **Chuẩn bị (5 phút).** Cài bản `fullDebug` và APK test; dữ liệu thử và mật khẩu thử ở `build/phone-session/`.
2. **Instrumented test tự động, trừ test tắt màn hình (khoảng 20 phút, không cần thao tác).** Lệnh ở "How to run",
   gồm cả `AutofillExposureInstrumentedTest`.
3. **BẮT BUỘC trước khi dùng ảnh thật** (mục cùng tên bên dưới): ảnh chụp thật, `run-as`.
4. **Đo hiệu năng (SPEC 10.4)** trên bản `benchmark`: sao lưu 1.000 bài + 500 ảnh, trang danh sách, tìm kiếm.
5. **Kiểm tay, không tắt màn hình**, theo cụm màn hình để đỡ chuyển qua lại:
   - Cài đặt, Riêng tư: Giai đoạn 7a-1 (root), 3e-1, 3e-2, "Ô bí mật và trợ năng".
   - Viết bài, clipboard, ảnh: Giai đoạn 7a-1 (clipboard), 3a, "Không mất chữ khi khoá" (phần không tắt màn hình).
   - Tìm, lịch, thống kê: 3b, 3c. Nhắc nhở, mẫu bài: 3d, "Sửa review gộp 3d".
   - Sao lưu, khôi phục: 4b-2, 4b-3, 4b-4, "Sửa review 4b-3/4b-4". Gói chuyển: 5d, 3f-2. Autofill: "Autofill và tốc độ sao lưu".
6. **SPEC 10.3 thủ công:** chế độ máy bay; `adb logcat` khi viết và sao lưu; `adb shell bmgr backupnow app.privatediary`;
   `strings` trên APK và trên thư mục dữ liệu qua `run-as` (bản debug, dữ liệu thử); thêm vân tay mới; khôi phục sau khi
   gỡ bản debug (`tool\adb_guard.ps1 uninstall app.privatediary.debug`); PCAPdroid một ngày (chủ dự án cài app PCAPdroid).
7. **Cuối cùng, báo trước khi bắt đầu: các mục tắt màn hình.** `ScreenOffInstrumentedTest`, `EditorScreenOffInstrumentedTest`
   (khoảng 10 lần), khoá giữa chừng ở 5d, 3a, 3b, 3c, nhắc nhở khi máy khoá (3d), khoá khi đang hiện 14 nhóm (3e-2).
## Kịch bản 7d-A tối thiểu (chủ dự án, 2026-12-18)

Thay kịch bản 7d-A đầy đủ ở trên cho bản Android 1.0. Claude tự chạy hết qua adb; chủ dự án chỉ cắm máy, bật Gỡ lỗi USB và
bấm "Cho phép" khi máy hỏi cài APK (Claude báo một dòng trước mỗi lần cài). Máy chỉ có dữ liệu thử. Mục cần mắt hay tai người
ghi **"dời sau 1.0"** kèm lý do và không chặn Android 1.0 (SPEC 11.1). Phần kiểm tay theo cụm màn hình (bước 5 của kịch bản
đầy đủ) dời sau 1.0, trừ những gì nêu dưới. Ước lượng: khoảng 2,5 giờ cắm máy, gần như không cần người.

**Rào chắn khi điều khiển máy bằng adb** (chủ dự án, 2026-12-18; CLAUDE.md): bật Không làm phiền suốt buổi; trước mỗi chuỗi
`input text` hay chạm theo toạ độ, kiểm `adb shell dumpsys window | grep mCurrentFocus` là app Nhật Ký bản debug/benchmark
hoặc đúng màn hệ thống dự kiến (camera, Photo Picker, hộp chọn file), sai thì dừng, không gõ. Bước nào viết được thành test
UI Automator trong APK test thì viết thành test trước buổi.

1. **Chuẩn bị (10 phút).** Ghi trạng thái Không làm phiền (`adb shell settings get global zen_mode`) rồi bật
   (`adb shell cmd notification set_dnd on`). Ghi và đặt 0 ba thông số hiệu ứng; ghi `autofill_service`, `location_mode`,
   `enabled_accessibility_services`. **Cài bản debug cạnh bản release, dữ liệu release không đổi:** trước khi cài, ghi
   `adb shell dumpsys package app.privatediary` (`versionCode`, `firstInstallTime`, `lastUpdateTime`, chữ ký) và kích thước
   dữ liệu của `app.privatediary` trong `adb shell dumpsys diskstats`; cài `offlineDebug` và APK test (gói
   `app.privatediary.debug`, `.debug.test`; 2 lần bấm "Cho phép"); đọc lại: bản release vẫn cài, mọi giá trị trên không đổi,
   màn hình chính có hai icon riêng. `adb shell pm list instrumentation`: nếu còn APK test cũ `app.privatediary.test`
   (đích là gói release) thì gỡ (`tool\adb_guard.ps1 uninstall app.privatediary.test`). Sai thì dừng buổi.
2. **Không mất dữ liệu (25 phút).** `tool/process_death.ps1` (12 lượt); `DatabaseInstrumentedTest`,
   `RestoreInstrumentedTest`, `PackageImportInstrumentedTest` chạy lại ở chế độ máy bay (10.3 "Chế độ máy bay"; đồng bộ:
   1.1).
3. **Ảnh thật qua các màn thật (20 phút, 9.1 #11, #12).** Chụp một ảnh bằng camera (`am start` camera, phím chụp), thêm vào
   bài thử qua Photo Picker (điều khiển bằng `uiautomator`), xem lớn, sao lưu, khôi phục, khoá; rồi quét mọi tệp bằng `tool\adb_guard.ps1 shell run-as app.privatediary.debug`
   (không tệp nào bắt đầu bằng chữ ký JPEG, PNG, WEBP, HEIC; `no_backup/att` đều bắt đầu bằng `PDAT`). "Xuất bài này" ra
   ZIP, đọc ảnh trong ZIP: không EXIF, GPS, XMP.
4. **Nền tảng (30 phút, 9.1).** Chụp màn hình khi app ở trước và khi hộp chọn ngày đang mở: ảnh đen; ảnh trong danh sách app
   gần đây trống (#2). `dumpsys input_method` khi gõ trong ô viết bài và ô mật khẩu: `imeOptions` có cờ không học từ (#3;
   biểu tượng ẩn danh của Gboard: Claude xem ảnh chụp bàn phím ở bản debug có cờ cho phép chụp). `uiautomator dump` mọi ô
   bí mật còn lại (#5). Chạm giữ ô mật khẩu và ô viết bài: menu không có "Tự động điền"; `device_config list autofill`
   (#6). Clipboard: chép, chờ 60 giây, chép rồi khoá, chép trong hộp thoại (#7, đọc lại bằng test). Thông báo nhắc nhở trên
   màn hình khoá của máy (#8, ảnh chụp). Bật một dịch vụ trợ năng có sẵn trên máy qua `settings`: Cài đặt có cảnh báo; trả
   lại (#17). Máy thường không có cảnh báo root (#18).
5. **SPEC 10.3 bằng lệnh (20 phút).** `bmgr backupnow app.privatediary`; `logcat` trong lúc viết bài và sao lưu với chữ thử
   có dấu riêng (không thấy chữ đó); `strings` trên APK và trên thư mục dữ liệu qua `tool\adb_guard.ps1 shell run-as app.privatediary.debug`;
   gỡ bản debug (`tool\adb_guard.ps1 uninstall app.privatediary.debug`), cài lại rồi khôi phục bản sao lưu (chọn file bằng
   `uiautomator`).
6. **Hiệu năng (40 phút, bản `benchmark`, máy mát, SPEC 10.4).** Mở app tới màn khoá (`am start -W`), mở khoá bằng mật
   khẩu, trang 50 bài, tìm kiếm (đo trước khi sửa: hiện tại; tắt `secure-delete`; bỏ đoạn trích; `cache_size`),
   `LargeAutoBackupInstrumentedTest` (khoảng 2 GB trống). Chưa có test cho mở app và mở khoá thì viết trước buổi.
7. **Tắt màn hình (15 phút, cuối buổi).** `EditorScreenOffInstrumentedTest` 20 lần liền, rồi `ScreenOffInstrumentedTest`.
8. **Cài bản 1.0.0 ký khoá release** (APK do chủ dự án build) đè lên bản release đang có: dữ liệu còn;
   `apksigner verify --print-certs` (đóng mục chứng chỉ debug của MobSF, 9.3 #11). 1 lần bấm "Cho phép".
9. **Kết thúc.** Gỡ bản debug, benchmark và các APK test qua `tool\adb_guard.ps1 uninstall …`; đọc lại `dumpsys package
   app.privatediary` như bước 1. Trả mọi thông số đã ghi, kể cả Không làm phiền (`cmd notification set_dnd off` nếu trước buổi đang tắt); ghi kết quả, **commit đã kiểm** và SHA-256 của APK vào đây; nhắc tắt Gỡ lỗi USB.

**Điều kiện trước khi dùng nhật ký thật** (chủ dự án, 2026-12-18): review gộp của `fix/separate-debug-packages` (tách gói
debug/benchmark, `GuardedTestRunner`, `tool/adb_guard.ps1`; CONVENTION §5, nhóm xoá dữ liệu) đã xong và không còn mục
Cao/Trung bình chưa sửa (**đạt 2026-12-18**: 0 Cao, 3 Trung bình đã sửa ở #144; `docs/reviews/fix-separate-debug-packages.md`);
bước 1 ở trên đã đạt trên máy (**đạt 2026-12-18**, kết quả bên dưới).

**Dời sau 1.0** (cần người, không chặn Android 1.0):

| Mục | Lý do |
| --- | --- |
| 10.3 "Thêm vân tay mới → app bắt nhập mật khẩu" | Phải đặt ngón tay thật để đăng ký; adb không làm được. Đã có `KeystoreKeysInstrumentedTest` (khoá thật có `isInvalidatedByBiometricEnrollment`; lỗi khoá bị vô hiệu được nhận đúng) và `BiometricFailureInstrumentedTest` (khoá vân tay hỏng: mật khẩu vẫn mở, không crash) |
| 9.1 #5 phần TalkBack | Phải nghe trình đọc màn hình; phần máy đọc được (`uiautomator dump`) vẫn làm ở bước 4 |
| 10.3 PCAPdroid một ngày | Cần người dùng app một ngày và bấm đồng ý VPN; bản `offline` không có quyền `INTERNET` (`verifyOffline*Permissions`) |
| Kiểm tay theo cụm màn hình (bố cục, cảm giác dùng, cỡ chữ 200 %) | Đánh giá giao diện cần mắt người; không phải điều kiện bảo mật của 1.0 |

### Kết quả 7d-A tối thiểu (2026-12-18 tối và 2026-12-19, Claude qua adb)

Máy: Xiaomi 23078PND5G, Android 16 (API 36), chỉ có dữ liệu thử. **Code đã kiểm: `main` `c5d65a9`** (APK debug và
benchmark build từ commit này; tới `e6eb539` chỉ đổi tài liệu và một test, code app giống hệt). **APK phát hành đã cài:**
`privatediary-1.0.0-20261218-2203.apk`, SHA-256 `869e0d02497d3543e0d1a5694833448d029be8e0edaf05da032fa06e83df217d`.
Rào chắn giữ suốt buổi: Không làm phiền bật; kiểm `mCurrentFocus` trước mỗi chuỗi gõ hay chạm (một lần sai cửa sổ: dừng, không
gõ); không lệnh nào gỡ, xoá hay `run-as` gói release.

| Bước | Kết quả |
| --- | --- |
| 1. Bản debug cạnh bản release | **Đạt** (2026-12-18): bản release 0.0.1 không đổi (cài 2026-12-17 21:44, chữ ký `6795ba75`, dữ liệu 258048 B); hai icon riêng; bản thử có dải "BẢN THỬ" (ảnh chụp 2026-12-19 ở màn giới thiệu của bản debug, cùng dải đỏ của chế độ cho phép chụp; chế độ này tắt lại ngay sau đó) |
| 2. Không mất dữ liệu | **Đạt**: `process_death.ps1` 12/12 (sau bản sửa test #158; 4/12 trước đó); `DatabaseInstrumentedTest`, `RestoreInstrumentedTest`, `PackageImportInstrumentedTest` 34/34 ở chế độ máy bay |
| 3. Ảnh thật | **Đạt**: ảnh camera có GPS → Photo Picker → xem lớn → "Xuất bài này" (ZIP không EXIF, GPS, XMP) → sao lưu → xoá hẳn → khôi phục (1 bài, 1 ảnh) → khoá; quét 10 tệp bằng `run-as`: không tệp nào có chữ ký JPEG, PNG, WEBP, HEIC; `no_backup/att` đều bắt đầu bằng `PDAT`; `diary.db` mã hoá |
| 4. Nền tảng (9.1) | **Đạt**: chụp màn hình ra đen (cửa sổ chính và hộp chọn ngày); cờ không học từ ở ô viết bài và ô mật khẩu; ô mật khẩu chỉ lộ dấu chấm; `SecretInputs` 8/8, `AutofillExposure` 4/4; không cảnh báo root. **#8** (2026-12-19): thông báo nhắc thật hiện với `vis=SECRET`; chủ dự án khoá máy và nhìn màn khoá: **không thấy** thông báo của app. Chưa kiểm: menu chạm giữ (thanh công cụ nổi không có trong `uiautomator dump`), cảnh báo dịch vụ trợ năng của app khác (không bật dịch vụ lạ trên máy của chủ dự án), clipboard với Gboard |
| 5. SPEC 10.3 bằng lệnh | **Đạt**: chữ thử không có trong logcat (6604 dòng), thư mục dữ liệu (`run-as` grep) và `.pdbak`; gỡ bản debug, cài lại, khôi phục qua màn giới thiệu: 2 bài, 1 ảnh. `bmgr`: Backup Manager tắt trên máy này (kiểm manifest đã phủ) |
| 6. Hiệu năng (bản `benchmark`, 2026-12-19, pin 99–100 %, 35–37 °C, đang sạc) | **Đạt** (xem các dòng `PERF` dưới) |
| 7. Tắt màn hình | **Đạt**: `EditorScreenOffInstrumentedTest` 20/20, `ScreenOffInstrumentedTest` 2/2 |
| 8. Cài 1.0.0 ký khoá release đè lên 0.0.1 | **Đạt** (2026-12-19): `verify_release_apk.ps1 -Signed` PASS (khoá release, không debuggable, không `Log`); `apksigner` v2, một chữ ký; sau khi cài: versionName 1.0.0, versionCode 2, cùng chữ ký, `firstInstallTime` 2026-12-17 21:44 giữ nguyên (cập nhật, không cài mới). Đóng mục chứng chỉ debug của MobSF (9.3 #11) |
| Nhập gói thật từ desktop 1.0.0 | **Đạt** (2026-12-19): `PrivateDiary-20261218-2147.pdpkg` (xuất ở buổi rc1, SHA-256 `2eb9d50b…`) đẩy vào Tải xuống, nhập vào bản debug qua Cài đặt → Nhập gói chuyển; chủ dự án gõ mật khẩu chuyển giao; danh sách 1 bài 1 ảnh; "Đã nhập: thêm 1 bài, bỏ qua 0 bài đã có, 1 ảnh"; "Xoá file gói" xoá đúng file; tệp ảnh bắt đầu bằng `PDAT`. Lần chọn file **đầu tiên** báo "không phải gói chuyển… hỏng hay bị sửa" dù file đúng từng byte; chọn lại thì mở được; không tái hiện (BACKLOG Android 1.0.1) |
| 9. Kết thúc | **Đạt** (2026-12-19): gỡ `.debug`, `.debug.test`, `.benchmark`, `.benchmark.test` qua `adb_guard.ps1`; chỉ còn `app.privatediary`, không còn instrumentation; xoá các tệp đã đẩy vào Tải xuống. Đã trả: ba thông số hiệu ứng về 1.0. Không đổi trong buổi (đọc lại đúng giá trị đầu buổi): Không làm phiền (`zen_mode` 1, chủ dự án đã bật trước buổi), `autofill_service`, `location_mode` 0, dịch vụ trợ năng (trống, 0), chế độ máy bay 0, `stay_on_while_plugged_in` 15, `screen_off_timeout`. Nhắc chủ dự án tắt Gỡ lỗi USB |

Các dòng `PERF` (bước 6):

- Mở app tới màn đầu (`am start -W`, mở nguội, 6 lần; bản benchmark chưa có kho nên là màn giới thiệu): 418, 280, 303, 305, 293, 318 ms.
- `PERF unlock with password, opsLimit 3, memory 64 MB: median 272 ms, all [249, 264, 272, 289, 317]` (lần hai: median 254 ms).
  Nhanh hơn ngưỡng dưới 0,5 giây cũ; tham số đúng SPEC 6.1. Chủ dự án quyết 2026-12-19: SPEC 10.4 thành "tối đa 1,5 giây, với
  tham số của mục 6.1", test chỉ kiểm ngưỡng trên; cân nhắc tăng tham số cho máy nhanh ở 1.1 (BACKLOG).
- `PERF list page of 50 among 5000: median 5 ms, all [3, 4, 5, 6, 6]`.
- `PERF search` #0–#6 among 10000, median: 130, 197, 161, 21, 238, 79, 18 ms (`tenThousandEntriesAreSearchedQuickly` đạt).
- `PERF autobackup 1000 entries, 500 photos of 1750 KB, backup 854 MB: 33883 ms, DONE` (dữ liệu chuẩn bị 55 s).

Đo thử các cách sửa tìm kiếm (test tạm, không commit; cùng 10.000 bài, chỉ truy vấn SQL trên một kết nối, trung vị ms, câu #0–#6):

| Cách | #0 | #1 | #2 | #3 | #4 | #5 | #6 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Hiện tại | 126 | 219 | 133 | 4 | 215 | 51 | 2 |
| Tắt `secure_delete` | 136 | 200 | 126 | 5 | 190 | 51 | 2 |
| B (bỏ `highlight`/`snippet`) | 110 | 188 | 111 | 5 | 191 | 51 | 3 |
| C (`cache_size` 16 MB) | 134 | 194 | 126 | 4 | 140 | 2 | 4 |
| B+C | 113 | 179 | 113 | 4 | 112 | 2 | 4 |

Vì bản hiện tại đã dưới 300 ms, không sửa tìm kiếm cho 1.0; B, C ghi ở BACKLOG Android 1.0.1 (tuỳ chọn).

Emulator của runner GitHub (`emulator.yml` trên `main` `e6eb539`, 2026-12-19, run 50456276984): 156 test; không crash;
Android 16 trang 16 KB trượt 2, Android 17 trượt 3, đều là test: `UnlockTimingInstrumentedTest` (147 và 228 ms, sửa ở PR
này), `TestBuildBannerInstrumentedTest.setupShowsTheTestBuildBanner` (cả hai; không thấy màn giới thiệu trong 15 giây; trên
máy thật dải hiện đúng), `FlowsInstrumentedTest.changePasswordReWrapsTheSameDek` (chỉ Android 17, quá 30 giây; đạt ở lần
chạy 2026-12-17). Xem BACKLOG Android 1.0.1.

Phát hiện: nút tạo bài (FAB) ở dòng thời gian không có mô tả cho trình đọc màn hình (Thấp, BACKLOG Android 1.0.1).

### Ô bí mật chỉ sống khi màn đang hiện (`fix/clear-secret-fields`, 2026-12-19; trước khi phát hành 1.0.0)

Bản debug và APK test build từ nhánh; rồi APK release 1.0.0 mới. Mọi bước trên bản debug, dữ liệu thử.

- [x] (2026-12-19, Xiaomi 23078PND5G, `main` `e7f3b3d`) `SecretFieldsInstrumentedTest` đạt (màn khoá: tạo lại activity giữ chữ, rời app thì mất).
- [x] (2026-12-19, qua adb, độ dài chữ đọc bằng `uiautomator`) Màn khoá và màn "Dùng khoá khôi phục": gõ vài ký tự, xoay máy,
  đổi Sáng/Tối: chữ còn. Bấm Home rồi mở lại; tắt rồi bật màn hình: ô trống, nút con mắt về che. Màn khoá: 6 → 6 → 6 → 0
  (Home), 0 (tắt màn hình); màn khoá khôi phục: 4 → 4 → 4 → 0 (Home, vẫn ở đúng màn). Trạng thái nút con mắt không đọc lại.
- [ ] Chia đôi màn hình với app khác khi đang gõ: chữ còn (vào chia đôi từ màn Gần đây là rời màn thật: ô trống là đúng).
- [ ] Vân tay ở màn khoá khi ô mật khẩu đang có chữ: mở khoá được; huỷ vân tay thì gõ lại mật khẩu được.
- [ ] Sao lưu, khôi phục, nhập gói, chọn thư mục sao lưu tự động: chọn file hay thư mục xong quay lại, luồng chạy tiếp; ô nào
  trống thì gõ lại được.
- [x] (2026-12-19) APK release 1.0.0 mới (`privatediary-1.0.0-20261219-1601.apk`, SHA-256 `50dbaf8f…51e4`) cài đè: cùng chữ ký,
  `firstInstallTime` giữ nguyên; chủ dự án mở app: màn khoá bình thường, không crash, không có dải BẢN THỬ.
- [ ] (dời sau 1.0, cần tai người) TalkBack đọc nút tạo bài là "Viết bài, nút", một lần.

## Kịch bản buổi kiểm 7d-D: laptop, bản portable (Giai đoạn 7; soạn lại 2026-12-18)

**Chưa chạy, chờ chủ dự án cho phép; làm sau 7d-A.** Chủ dự án quyết 2026-12-18: laptop đã tắt Smart App Control (bật lại
được), desktop 1.0 là bản portable; Store là tuỳ chọn (SPEC 5.6, 11.1). Bản kiểm: **portable 1.0.0** cài bằng `install.ps1`
(`build\desktop\NhatKy-1.0.0-<thời điểm>.zip`, đã cài 2026-12-18 vào `%LOCALAPPDATA%\Programs\NhatKy\1.0.0`). Không đụng
`%LOCALAPPDATA%\PrivateDiary` (dữ liệu thật của chủ dự án): bản cài chạy với `LOCALAPPDATA` (và `APPDATA` khi cài thử) trỏ
sang thư mục tạm trong `build\desktop\`; bản phát triển dùng `%LOCALAPPDATA%\PrivateDiary-dev`. **Màn hình laptop phải đang
mở khoá**: khi khoá, Windows từ chối clipboard với mọi chương trình (2026-12-18) và không cửa sổ nào nhận phím.

**Đã làm 2026-12-18 (Claude, trước buổi):** test `shared` và `desktopApp` chạy trên laptop: 372 và 498 test (1 bỏ qua), 0 lỗi.
Cài 1.0.0 bằng `install.ps1`: đạt (giữ 0.5.3 làm bản liền trước). Mở bản cài với dữ liệu tạm: cửa sổ "Nhật Ký" hiện, màn
thiết lập tạo được `desktop_keyfile.json`, một lần sai mật khẩu ghi `{"failures":1}` (gõ bằng phím ảo, cách nay đã cấm); `%LOCALAPPDATA%\PrivateDiary` không đổi,
`%TEMP%` không có tệp mới. `smokeTestInstalledApp` trên JRE và DLL của bản cài: 64/68 đạt; 4 test clipboard trượt vì màn hình
đang khoá (`OpenClipboard`: access denied), chạy lại ở A2. Hai lần thử mở khoá bằng phím ảo
(`SendKeys`) sau đó không vào được app vì màn hình đã khoá; phím có thể đã rơi vào cửa sổ khác. **Từ đó cấm hẳn** (CLAUDE.md,
CONVENTION §3.5, chủ dự án 2026-12-18): không gửi phím hay chuột ảo vào Windows trên laptop. Mọi kiểm giao diện desktop dưới
đây chỉ dùng Compose UI test trong tiến trình app (Phần A) hoặc Claude cố vấn điều khiển máy khi chủ dự án cho phép (Phần B).

### Phần A: Claude tự chạy bằng lệnh (khoảng 30 phút, không cần mắt người)

| # | Việc | Mục | Cách |
| --- | --- | --- | --- |
| A1 | Test desktop đầy đủ khi màn hình mở | 9.2 #3, #5, #6 | `gradlew :desktopApp:jvmTest --rerun`: gồm `WindowsClipboardTest` (không bị bỏ qua), `WindowsDisplayAffinityTest`, `WindowsFileDialogTest`, `AutoLockTest`, `WindowsSystemEventSourceTest` |
| A2 | Test trên bản cài | 9.2 #2, #3, #9 | Mở bản cài với dữ liệu tạm, rồi `gradlew :desktopApp:smokeTestInstalledApp -PinstalledApp=<thư mục 1.0.0> -PinstalledPid=<pid>`: 68/68 |
| A3 | Cờ JVM của bản phân phối | 9.2 #9 | `install.ps1 -PrintArguments` và `jvm-options.txt` của bản cài có đủ 6 cờ `-XX:` và 4 cờ thư viện; khi app chạy, `jcmd -l` không thấy app và `hsperfdata_<user>` không có tệp của app |
| A4 | Chặn chụp màn hình bằng lệnh | 9.2 #3, 10.3 | Bản cài đang chạy (mở bằng lệnh, không gửi phím hay chuột): chụp **riêng vùng cửa sổ app** bằng `CopyFromScreen`, vùng đó phải một màu đen; đọc `GetWindowDisplayAffinity` của mọi cửa sổ của tiến trình (cả cửa sổ bật lên như lịch chọn ngày, nếu là cửa sổ riêng) |
| A5 | Cài, cập nhật, gỡ (K26, K27) | 5.6 | `LOCALAPPDATA`, `APPDATA` trỏ thư mục tạm: cài 0.5.3 (`desktopApp\build\portable\NhatKy-0.5.3.zip`), rồi 1.0.0 đè lên: có hai thư mục, shortcut trỏ 1.0.0; `install.ps1` khi app đang chạy thì từ chối; `uninstall.ps1` với Enter: app và shortcut mất, dữ liệu còn |
| A6 | Không bản rõ trên đĩa, `%TEMP%` | 9.2 #2 | Sau Phần B (bản cài, dữ liệu tạm): tìm chữ mẫu có dấu riêng của buổi trong mọi tệp của thư mục dữ liệu tạm và `%TEMP%` (UTF-8 và UTF-16): không thấy; `%TEMP%` không có thư mục `resource-loader*`, `jna*` mới |
| A7 | Outbox sau khi gửi | 10.3 (laptop) | Sau bước "Đánh dấu đã gửi" ở Phần B: thư mục `outbox` không còn tệp của các bài đã gửi; `index.bin` không còn id của chúng (đọc qua test, không giải mã bằng tay) |
| A8 | Nhật ký hệ thống | 5.6 | `Microsoft-Windows-CodeIntegrity/Operational` và `Get-MpThreatDetection` từ lúc cài: không có sự kiện nào nêu tệp của app |
| A9 | Bộ đếm bị giữ (K28) | 6.5 | Claude mở `attempts.json` chỉ cho đọc chung bằng PowerShell; **người cố vấn** (Phần B, có cho phép) bấm mở khoá, Claude không gửi phím; sau đó so nội dung tệp |

### Kết quả phần A (2026-12-18, Claude, laptop SAMUELCRUZ, Windows 11, SAC tắt, màn hình mở khoá; bản 1.0.0 cài từ `NhatKy-1.0.0-20261218-0808.zip`, `main` `51b2bf3`)

- **A1 đạt:** `:desktopApp:jvmTest --rerun` 498 test, 0 lỗi, 1 bỏ qua (`InstalledAppWindowTest`, cần app đang chạy: chạy ở A2);
  `WindowsClipboardTest` chạy thật (không bị bỏ qua).
- **A2 đạt:** `smokeTestInstalledApp` trên JRE và DLL của bản cài, app đang chạy với dữ liệu tạm: `OK (68 tests)`.
- **A3 đạt:** dòng lệnh của tiến trình có đủ 6 cờ `-XX:` và `-Djna.nounpack=true`, không có cờ `privatediary.dev.*`; `jcmd -l`
  không thấy app; `hsperfdata_<user>` không có tệp của app.
- **A4 đạt (bằng affinity):** cửa sổ duy nhất của app có `WDA_EXCLUDEFROMCAPTURE` (0x11). Ghi chú: với cờ này Windows chụp ra
  phần nằm sau cửa sổ (không phải màu đen), nên phép đếm màu điểm ảnh không dùng làm tiêu chí; chụp đen của Snipping Tool là K22.
- **A5 đạt:** thư mục tạm: cài 0.5.3 rồi 1.0.0 (giữ hai thư mục, shortcut trỏ 1.0.0); cài và gỡ khi app đang chạy đều bị từ
  chối; `uninstall.ps1 -KeepData`: thư mục app và shortcut mất, thư mục dữ liệu còn.
- **A8 đạt:** từ lúc cài 1.0.0: 0 sự kiện CodeIntegrity, 0 phát hiện của Defender.
- **Chưa làm:** A6, A7, A9 (cần luồng thật ở phần B).

### Kết quả phần B, nhóm 1 (2026-12-18, 12:06–12:18, Claude cố vấn điều khiển máy, bản phát triển, SAMUELCRUZ)

Kho thử `PrivateDiary-dev` tạo bằng `DevDataSeeder`, mật khẩu thử. Lỗi tìm thấy đưa vào `docs/BACKLOG.md` mục "Sửa trước desktop 1.0".

| Mục | Kết quả |
| --- | --- |
| K3 màn khoá | Đạt (con mắt, câu "Sai mật khẩu.", nút tài khoản Windows chỉ khi bật nhớ mật khẩu). **Lỗi:** sau một lần sai, ô mật khẩu mất tiêu điểm |
| K5 màn viết | Đạt. Cửa sổ hẹp: nhãn ngày chỉ còn "T…" |
| K6 thanh trên | Đạt. **Lỗi:** hộp chọn ngày tiếng Anh ("Select date", "December 2026", tuần bắt đầu Chủ nhật), chỉ nút Huỷ/OK tiếng Việt |
| K7 pha trăng | Đạt |
| K8 thanh định dạng | Đạt |
| K9 ảnh và tag | Đạt. **Lỗi trợ năng:** Tab trong ô nội dung chèn ký tự tab, không ra khỏi ô bằng bàn phím được |
| K12 xuất trùng tên | Đạt (không ghi đè: "File đã tồn tại. Chọn tên khác."). **Góp ý:** Windows hỏi "Replace?" trước rồi app lại từ chối; hai ô mật khẩu bị xoá phải gõ lại. Hộp chọn ở góc trên-trái: đúng quyết định 2026-12-06 (không canh giữa) |
| K14 dải thông báo | Một phần (qua nút "Thêm ảnh", không kéo thả): tự ẩn sau khoảng 6 giây, × đóng được. **Lỗi:** dải che hàng tag. Rê chuột vẫn tự ẩn (chuột ảo): **chủ dự án thử lại bằng chuột thật** |
| K15 Esc/Enter, hộp thoại | Đạt (Esc đóng Xuất gói, Huỷ bản nháp, Cài đặt; giữ Enter 3 giây ở hộp "Đã xuất" và "Điện thoại đã nhập gói?" không xác nhận). **Lỗi:** Esc không đóng hộp "Đã xuất …pdpkg". Ô biểu tượng là hình vuông bo góc (thiết kế ghi tròn) |
| K16b | Đạt |
| K16c | Đạt (2 bài huỷ, huy hiệu về 0, file `.pdpkg` bị xoá: Claude kiểm `%TEMP%` sau đó, file không còn). Nhỏ: nút Xuất gói mờ mà vẫn hiện huy hiệu "0" |
| K16d | Đạt |
| K17 giữ Enter | Đạt (Enter chính); giữ Enter với mật khẩu sai chỉ tính 1 lần. Enter bàn phím số: chưa thử (công cụ không có phím này) |
| K19 đổi mật khẩu, mật khẩu cũ sai | Đạt. Nhỏ: lỗi hiện ở cuối hộp, không dưới ô "Mật khẩu cũ"; cả 3 ô bị xoá |
| K24 sai 5 lần | Đạt (đếm lùi ngay ở lần 5, ô và nút mờ, hết giờ mở được; Ctrl+Z/Y/Shift+Z không làm gì). Nhỏ: "0 phút 29 giây" nên là "29 giây". Nút "Mở bằng tài khoản Windows" bấm được khi đang đếm lùi: **đúng SPEC 5.1** (không chạy KDF, không tính vào bộ đếm, dùng được cả khi đang bị khoá) |
| K1(b) giao diện tối | Đạt bằng nút Tối trong app (thanh tiêu đề cũng tối); chưa đổi cài đặt Windows, chưa xem màn khoá ở chế độ tối |
| Mọi lần khoá/mở khoá | **Lỗi:** cửa sổ mất trạng thái phóng to (4 lần) |

Chưa làm: K11 (kéo thả bị chặn với chuột ảo), K13, K18, K25 (không đọc được clipboard), Narrator, tỉ lệ 150/200 %,
`jaccessinspector`, nhóm 2, nhóm 3; K28 và K10 bỏ qua. Trạng thái cuối: nhớ mật khẩu tắt, giao diện "Theo Windows", mật khẩu
thử không đổi; kho thử còn 2 bài (16/12, 28/11).

### Kết quả phần B, nhóm 2 + K28 (2026-12-18, 14:59–15:11, Claude cố vấn điều khiển máy, bản phát triển `main` `feff16c`, SAMUELCRUZ)

Kho thử `PrivateDiary-dev` tạo lại bằng `DevDataSeeder` (4 bài: 15/12, 16/12, 17/12, 28/11), mật khẩu thử. Lệnh (giữ tệp,
mở lại app, đổi thư mục) do phiên làm code chạy; cố vấn chỉ nhìn và thao tác trong app.

| Mục | Kết quả |
| --- | --- |
| K28 bộ đếm khi tệp bị giữ | Đạt. Giữ `attempts.json` (chỉ cho đọc): mật khẩu đúng cho "Đang mở…" khoảng 2 giây rồi "Một chương trình khác đang mở tệp…", ô và nút dùng lại được ngay, app vẫn khoá, không treo; mật khẩu sai ra cùng câu báo (không phải "Sai mật khẩu"); bộ đếm `{"failures":0}` trước và sau; nhả tệp thì mở khoá được |
| K1(a) chủ đề khi mở lại | Đạt: Tối rồi Sáng, màn khoá, thanh tiêu đề và màn chính đúng chủ đề. Công cụ chỉ chụp sau khi app vẽ xong: **chủ dự án xem tay một lần việc không chớp lúc khởi động** |
| K20 cảnh báo OneDrive | Đạt: hiện ở cả 3 lần mở (không nhớ lựa chọn); "Thoát" đóng app; "Tôi hiểu, tiếp tục" tới màn khoá. Câu báo ghi thư mục OneDrive (đúng thiết kế, `DataDirectory.oneDriveRoot`). **Lỗi nhỏ:** đường dẫn ngắt dòng sau "C:" (BACKLOG) |
| K23 chạy không cờ | Đạt: không có dải đỏ; ảnh chụp chỉ thấy màn hình nền phía sau, kể cả khi đưa cửa sổ lên trước |
| K4 màn thiết lập | **Không kiểm được** bằng computer use (cửa sổ bị chặn chụp, đúng K23). Không bấm gì; phiên làm code đóng app, xoá thư mục trống và trả kho thử. **Chủ dự án xem tay** |
| Trả lại (4.7) | Đạt: dải đỏ, mở khoá được, vẫn 4 bài |

Còn cho chủ dự án làm tay (khoảng 15 phút, kịch bản `D:\dev\reviews-private\7d-d-owner-15min.txt`): K4, K1(a) chớp lúc
khởi động, dải thông báo khi rê chuột thật (K14), K11 kéo thả, K13 Win+L khi hộp chọn file đang mở, K25 clipboard,
Narrator, tỉ lệ 150/200 %.

### Kết quả buổi kiểm rc1 (2026-12-18, 21:33–21:48, chủ dự án, laptop SAMUELCRUZ, bản portable đã cài)

Bản: rc1 = `main` `22bb664`, `NhatKy-1.0.0-20261218-1604.zip`, SHA-256
`1eab563c67755caadff78898548fc395325410f1a9ae4757e532b01ee23b7e5e` (Claude kiểm lại sau buổi: khớp file `.sha256`). Dữ liệu
tạm trong thư mục riêng của buổi, không đụng `%LOCALAPPDATA%\PrivateDiary`. Kịch bản rút gọn, chỉ dữ liệu và bảo mật (khoảng 22
phút); các mục giao diện dời sang 1.0.1 (`docs/BACKLOG.md`, mục "Desktop 1.0.1").

| Bước | Kết quả |
| --- | --- |
| 1. K4 + K23 thiết lập lần đầu, không dải đỏ, chặn chụp | Đạt |
| 2. Bài thử: chữ mẫu A6, tag, ảnh | Đạt |
| 3. K22 Snipping Tool, K21 Xbox Game Bar | Đạt (K21: chủ dự án xem lại video Game Bar sau buổi, vùng app đen, không thấy nội dung) |
| 4. K25 clipboard: không vào lịch sử Win+V, xoá khi khoá, ô mật khẩu không copy được | Đạt |
| 5. Ngủ khi đang gõ: app ở màn khoá, chữ còn | Đạt |
| 6. Xuất gói, "Đánh dấu đã gửi", clipboard xoá sau 60 giây | Đạt. Chủ dự án cố ý **không** bật ô xoá file gói để Claude kiểm gói, nên phần xoá file gói chưa chạy trên bản cài (K16c đạt trên bản phát triển, nhóm 1; BACKLOG 1.0.1). Nhập gói trên điện thoại: 7d-A |
| 7. Đổi mật khẩu (cũ sai, rồi đúng), chữ của app khác trong clipboard còn nguyên | Đạt |
| Dải "Một số lớp bảo vệ của Windows chưa bật…" | Không hiện lần nào |
| A6 không bản rõ trên đĩa (Claude, sau buổi) | Đạt: quét 4 452 tệp trong thư mục dữ liệu tạm, `%TEMP%` và file gói (UTF-8, UTF-16, NFC, NFD): không thấy chữ mẫu, tiêu đề, tên máy hay mật khẩu thử; không có thư mục `resource-loader*`, `jna*` mới; gói bắt đầu bằng header `PDPK` |
| A7 outbox sau khi gửi (Claude, sau buổi) | Đạt: `outbox` chỉ còn `index.bin`, không còn tệp của bài đã gửi (kiểm bằng danh sách tệp) |

Bước 6 (xuất gói) và 7 làm bổ sung lúc 21:45–21:48, sau khi Claude thấy keyfile chưa được ghi lại; sau đó keyfile ghi lúc 21:45:36
và có gói mới. Thư mục dữ liệu tạm đã xoá sau khi kiểm. **Kết luận:** rc1 là desktop 1.0.0, không build lại.

### Phần B: cần mắt người, Claude cố vấn điều khiển máy (khoảng 2 giờ)

Chạy trên **bản phát triển** `gradlew.bat :desktopApp:run -Dprivatediary.dev.allowCapture=true` (dải đỏ "BẢN PHÁT TRIỂN",
chụp được màn hình, dữ liệu `PrivateDiary-dev`), trừ cột "Bản" ghi khác. Giao diện Compose là cùng code ở hai bản; phần đi qua
AWT/native (hộp chọn file, kéo thả, clipboard, thanh tiêu đề) đã có test tự động trên JRE của bản cài (A2).

| Mục | Bản | Ghi chú |
| --- | --- | --- |
| K1 (b), K3, K4, K5, K6, K7, K8, K9, K11, K14, K15 | phát triển | Bảng "Bảng kiểm tay còn lại cho phase 5c"; K4 làm cùng K23 |
| K10 ảnh dọc chụp bằng điện thoại | phát triển | Chủ dự án chép 2–3 ảnh dọc có GPS sang laptop trước buổi |
| K12, K13 hộp chọn file | phát triển | Bản cài: `WindowsFileDialogTest` trong A2 |
| K16, K16b, K16c, K16d, K17, K18, K19, K24 | phát triển | K17 cần bàn phím thật: giữ Enter |
| K20 cảnh báo OneDrive | phát triển | `set OneDrive=%LOCALAPPDATA%` trước `gradlew run` |
| K23 chạy không cờ: không có dải đỏ, ảnh chụp đen | phát triển | |
| K25 clipboard (phần chữ Notepad) | phát triển | Bản cài: `WindowsClipboardTest` trong A2 |
| Narrator đọc 5 pha trăng; `jaccessinspector` hoặc NVDA với ô mật khẩu | phát triển | 9.2 #4; BACKLOG "Narrator đọc tên 5 pha trăng" |
| Tỉ lệ màn hình 150 % (K2) và 200 % | phát triển | Trả tỉ lệ về như cũ sau khi kiểm |
| Luồng thật trên bản cài: thiết lập, viết bài có chữ mẫu của A6, thêm ảnh, xuất gói, nhập trên điện thoại, đánh dấu đã gửi | **bản cài, dữ liệu tạm** | Cửa sổ bản cài bị chặn chụp: người cố vấn chỉ thấy vùng đen, nên chủ dự án làm tay (khoảng 10 phút) hoặc bỏ nếu A2 đã đạt; phần nhập trên điện thoại làm cùng 7d-A hay buổi cắm máy sau |
| K21 Xbox Game Bar, K22 Snipping Tool từng màn | **bản cài** | Người cố vấn chụp/quay và xem: vùng app phải đen; A4 là phần tự động |

### Phần C: ghi kết quả

Ghi ngày, máy, bản (1.0.0, SHA-256 zip), commit vào đây; đánh dấu từng ô K và các mục 9.2 trong SPEC (bảng
`docs/design/phase-7-audit.md`); rồi 7e-D.

## Buổi kiểm 7d, phần điện thoại (2026-12-17)

Máy: Xiaomi 23078PND5G, Android 16 (API 36). Code: `main` b908b89 (APK release build từ `main` 7e53c74, cùng mã app).
Bản: **offline** (bản dùng hằng ngày; bản full chỉ thêm `INTERNET`, `ACCESS_LOCAL_NETWORK`, `CAMERA` cho đồng bộ và QR của
1.1). Hiệu ứng đặt 0 trong buổi, đã trả về 1.0; `autofill_service` và `location_mode` trả về giá trị cũ.

| Mục | Kết quả |
| --- | --- |
| Toàn bộ instrumented test `offlineDebug` (trừ 2 lớp tắt màn hình) | 143 test: 141 đạt, 1 bỏ qua (`RealPhotoInstrumentedTest`, cần tham số), 2 lỗi (dưới) |
| `DatabaseInstrumentedTest#softDeleteRestoreAndDeleteForever` | Lỗi phía test: còn chờ `deleteForever` ném lỗi với bài ngoài thùng rác, #110 đổi thành không làm gì. Đã sửa test; cả lớp chạy lại 22/22 đạt |
| Tìm kiếm 10.000 bài (SPEC 10.4), bản `offlineBenchmark` | **Chưa đạt**, xem dưới |
| Ảnh thật: không còn EXIF/GPS | Đạt: 2 ảnh camera có GPS ở ảnh gốc; sau `AndroidPhotoCodec` không còn EXIF, XMP, GPS; ảnh đứng đúng chiều (`RealPhotoInstrumentedTest`) |
| Không có tệp ảnh bản rõ | Đạt phần tự động: 24 test ảnh, sao lưu, khôi phục, nhập gói, xuất; quét `run-as` không thấy ảnh rõ. Chưa làm lại bằng các màn thật với ảnh thật |
| AutofillService giả không nhận gì | Đạt (`AutofillExposureInstrumentedTest`, 4 test) |
| `secure_delete` | Đạt: `secureDeleteIsOn`, `deletingForGoodMergesTheIndexAndEmptiesTheWal` |
| Tắt màn hình khi đang gõ | 25/28 lần chạy `EditorScreenOffInstrumentedTest` đạt; chữ gõ ngay trước khi tắt màn hình luôn được lưu. 3 lần lỗi ở dòng 62 lúc khởi động ("No compose hierarchies found": máy còn tắt màn hình hoặc còn khoá từ lần trước), chưa tới bước kiểm. `ScreenOffInstrumentedTest` 2/2 |
| Khoá giữa lúc sao lưu, ghi bài, ghi ảnh | Đạt (các test có sẵn trong bộ chạy) |
| Force-stop giữa lúc sao lưu, khôi phục, thêm ảnh, nhập gói | **Chưa làm**: chưa có test; cần test kiểu giết tiến trình rồi mở lại |
| Sao lưu tự động với nhật ký lớn (đo thời gian) | **Chưa làm** |
| Đổi sang khoá release | Đạt: APK `privatediary-offline-0.0.1-20261217-2038.apk`, chứng chỉ SHA-256 `5a413d7a…f59a` (khớp chứng chỉ đã ghim). Cài, tạo mật khẩu thử, viết một bài, cài đè chính APK đó: bài còn, mật khẩu thử mở được. Sau đó xoá dữ liệu app (`pm clear`); bản release vẫn cài trên máy |

**Tìm kiếm 10.000 bài, chưa đạt.** Bản `offlineBenchmark`, 4 lần chạy đủ (thêm một lần chỉ còn log #3–#6: #4 = 345 ms); trung vị từng truy vấn (ms):

| Truy vấn | #0 "nhat ky" | #1 "n" | #2 "duong bien" | #3 "Bài 9999" | #4 "nhat" + tâm trạng | #5 tâm trạng | #6 "không có" |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Lần 1 | 203 | 209 | 184 | 26 | 367 | 117 | 19 |
| Lần 2 | 194 | 319 | 210 | 22 | 383 | 117 | 21 |
| Lần 3 | 220 | 360 | 242 | 26 | 369 | 131 | 19 |
| Lần 4 | 218 | 360 | 234 | 26 | 393 | 122 | 20 |

Nguyên nhân dự đoán, chưa sửa: lần đạt trước đo trước #110; #110 bật tuỳ chọn `secure-delete` của FTS5 và `PRAGMA secure_delete`.
Máy cũng đang nóng (cảm biến CPU 81 °C, mức nhiệt 0). Cách kiểm: chạy lại test trên commit ngay trước #110, máy nguội.

## Viết sẵn sau buổi 7d, chạy ở buổi cắm máy sau (2026-12-17)

Chưa chạy trên máy: mới biên dịch và qua `quickCheck`.

- [x] (2026-12-18, 12/12 sau #158; "Kết quả 7d-A tối thiểu") **Force-stop giữa chừng** (`data/ProcessDeathInstrumentedTest`, 6 kịch bản × 2 cách giết: `am force-stop` và SIGKILL):
  sao lưu thủ công, sao lưu tự động, khôi phục Thay thế, thêm ảnh (sau khi ghi tệp; trong giao dịch), nhập gói. Mỗi kịch bản
  chạy hai lần `am instrument`: lần "kill" kết thúc bằng "Process crashed" (đúng ý), lần "check" mở lại CSDL thử và kiểm:
  `integrity_check`, không mất hay ghi dở bài nào, mọi ảnh còn tệp và giải mã được, thư mục ảnh chỉ có tệp mã hoá, tệp mồ
  côi được dọn khi hết thời gian chờ, việc dở được báo một lần, làm lại thì được. Cài `installOfflineDebug` và
  `installOfflineDebugAndroidTest`, rồi chạy `powershell -NoProfile -ExecutionPolicy Bypass -File tool\process_death.ps1`
  (khoảng 10 phút).
- [x] (2026-12-19, 33,9 giây) **Sao lưu tự động với nhật ký lớn, đo thời gian** (`data/LargeAutoBackupInstrumentedTest`, bản `benchmark`): 1.000 bài,
  500 ảnh 1.750 KB; phải xong trong hạn 60 giây của bản sao DEK tạm. Cần khoảng 2 GB trống. Cài APK benchmark và APK test
  benchmark, rồi `adb shell am instrument -w -e bigBackup 1 -e class app.privatediary.data.LargeAutoBackupInstrumentedTest
  app.privatediary.benchmark.test/app.privatediary.GuardedTestRunner`; ghi dòng `PERF autobackup` (khoảng 15 phút).
- [x] (2026-12-19, câu chậm nhất 238 ms, không cần sửa) **Tìm kiếm chậm: đo trước khi sửa** (khoảng 10 phút, bản `benchmark`, máy mát; BACKLOG "Tìm 10.000 bài dưới 300 ms").
  Phân tích trên laptop (SQLite 3.45, cùng bảng FTS5 và dữ liệu thử): bật hay tắt `secure-delete` chênh dưới 7 %; lần đạt
  trước (trước #110) câu #4 đã là 297 ms, sát ngưỡng; buổi 7d mọi câu chậm đi 20–35 %, kể cả câu chỉ lọc tâm trạng không
  đụng FTS. Đo ba thứ, ghi dòng `PERF search` của từng lần: (1) test như hiện tại rồi với `secure-delete` tắt (sửa tạm
  trong test, không commit); (2) bỏ `highlight`/`snippet` khỏi truy vấn; (3) `PRAGMA cache_size = -16384`.
- [x] (2026-12-19, 254–272 ms; SPEC 10.4 nay chỉ có ngưỡng trên) **Mở khoá bằng mật khẩu tối đa 1,5 giây (SPEC 10.4)** (`security/UnlockTimingInstrumentedTest`, bản `benchmark`): keyfile dùng
  tham số do máy tự hiệu chỉnh; đo đọc keyfile, đếm lần thử, Argon2id, mở phiên và truy vấn đầu tiên; ghi dòng `PERF unlock`.
  `adb shell am instrument -w -e class app.privatediary.security.UnlockTimingInstrumentedTest app.privatediary.benchmark.test/app.privatediary.GuardedTestRunner`
  (APK benchmark và APK test benchmark).
- [x] (2026-12-18, 20/20 và 2/2) **Tắt màn hình khi đang gõ, 20/20 lần sạch**: `TestApp.shell` nay chờ lệnh chạy xong, `TestApp.wakeUp()` chờ màn hình
  sáng và hết màn khoá trước khi mở app, `waitForTag` chờ khi chưa có giao diện Compose. Chạy
  `EditorScreenOffInstrumentedTest` 20 lần liền (không đánh thức máy từ ngoài), rồi `ScreenOffInstrumentedTest`.

## Phase 2a: data layer (`data/DatabaseInstrumentedTest`, 18 tests)

- [x] `fileOnDiskIsNotPlainSqliteAndOpensWithNoOtherKey`: header is not `SQLite format 3`; plain SQLite and another DEK cannot open it; the right DEK can (SPEC 10.2). — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `sqlcipherSettingsAndFts5`: `PRAGMA cipher_memory_security` = 1; `compile_options` has `ENABLE_FTS5` (SPEC 3.3, 6.2). If FTS5 is missing: stop and report (SPEC 3.3 says FTS4 + tell the owner). — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `createReadUpdateKeepsVersionWordCountAndTimes` — đạt 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36) (sau khi `word_count` = tiêu đề + nội dung).
- [x] `tagsAreCaseInsensitiveAndFollowTheirEntry` (Vietnamese case folding, `entry_tags` cascade) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `softDeleteRestoreAndDeleteForever` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `trashIsPurgedAfterThirtyDaysWhenTheDatabaseOpens` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `ftsFollowsInsertUpdateDeleteAndIgnoresDiacritics` ("nhat ky" finds "nhật ký"; the 3 triggers) — fail 2026-12-05 ở "di bien" → "Đi biển" (chữ đ); sau khi sửa (nhánh `fix/fts-diacritics`) đạt 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `searchWithoutTheStrokeFindsTheLetterD` ("duong" và "DUONG" ra "đường"/"ĐƯỜNG", SPEC 3.3, 10.2) — fail trước khi sửa, đạt 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `searchInputIsNotFtsSyntax` — đạt 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `searchInputIsNotFtsSyntax` again: it now also searches the largest query the app builds (10 words of 50 characters, 8 strings each, SPEC 3.3) and FTS5 must accept it. Written 2026-12-05, not yet run on the phone (unplugged). — đạt 2026-12-05 (main `f93fcc5`), Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `afterLockEveryQueryIsRefused` (SPEC 10.2: DAO fails after the lock) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `textTypedJustBeforeTheLockIsSaved` (autosave flushed by the lock before the database closes) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `lockWhileWritingLeavesConsistentData` — đạt 2026-12-04; fail 2/2 lần sáng 2026-12-05 (`database is locked`); sau khi sửa (nhánh `fix/db-locked-on-reopen`) đạt 10/10 lần liên tiếp 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `lockThenUnlockAtOnceWaitsForTheCleanupAndWorks` — đạt 2026-12-04; sau khi sửa `fix/db-locked-on-reopen` đạt 10/10 lần liên tiếp 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `lockDuringAWriteWaitsForItAndTheNextUnlockWorks` (SPEC 6.6: bước đóng chờ transaction ghi đang chạy; tái hiện chắc chắn lỗi `database is locked`): fail trước khi sửa, đạt 10/10 lần liên tiếp sau khi sửa, 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `aWriteThatOutlivesTheLockDoesNotHoldTheLockBack` (chờ có giới hạn: khoá vẫn đóng CSDL và xoá DEK) — đạt 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `aTrashPurgeThatCannotRunDoesNotFailTheUnlock` (dọn thùng rác lỗi không làm hỏng mở khoá) — fail trước khi sửa, đạt 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `everyConnectionWaitsForABusyDatabase` (`PRAGMA busy_timeout` = 5000) — fail trước khi sửa (2500), đạt 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `fiveThousandEntriesListQuickly`: median of a 50-entry page among 5,000 entries < 100 ms (SPEC 10.4). Record the `PERF` line here: `PERF list page of 50 among 5000: median 287 ms, all [257, 269, 287, 289, 291]` (bản debug, 2026-12-04); `median 189 ms, all [186, 187, 189, 195, 198]` và `median 261 ms, all [253, 256, 261, 263, 287]` (bản debug, 2026-12-05) — **FAIL** trên debug; đo lại trên bản không debuggable ở nhánh `chore/benchmark-build-type`: `PERF list page of 50 among 5000: median 110 ms, all [108, 108, 110, 119, 134]` (bản `benchmark`, 2026-12-05, Xiaomi 23078PND5G, Android 16) — **vẫn FAIL** (> 100 ms). EXPLAIN QUERY PLAN của `page` và `pageAfter`: `SEARCH entries USING INDEX idx_entries_deleted (is_deleted=?)` rồi `USE TEMP B-TREE FOR ORDER BY`, tức là đọc và sắp xếp cả 5.000 bài cho mỗi trang. Chờ chủ dự án quyết cách sửa. Sau index `idx_entries_timeline` (schema 2): `PERF list page of 50 among 5000: median 4 ms, all [2, 3, 4, 4, 5]` (bản `benchmark`), và đạt trên bản debug — **đạt** 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).

Also changed in 2a: `security/ScreenOffInstrumentedTest.screenOffLocksAtOnceAndWipesTheDek` now waits for the lock
cleanup before checking the DEK wipe (it is wiped after save → close).

## Phase 1b: carried over (written, compiled, never run on a phone)

- [x] `ui/FlowsInstrumentedTest` (onboarding, unlock, lockout, recovery key, change password, fingerprint re-auth) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `ui/NavLockInstrumentedTest` (back stack cleared by the lock button and the background timeout) — đạt 2/2 2026-12-04 sau khi sửa test (`61f1a8a`), Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `ui/SecretInputsInstrumentedTest` (no undo after submit, no cut/copy on recovery fields, no secret in saved state) — đạt 8/8 2026-12-04 sau khi sửa test (`070bb2d`), Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `ui/OnboardingKeyInstrumentedTest` (recovery key hidden in the background, shown again with the password) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `ui/ImeFlagsInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/BiometricFailureInstrumentedTest` — đạt 2/2 2026-12-04 sau khi sửa test (`745a52a`), Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/RecoveryInputInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/LockInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/KeystoreKeysInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/SecureWindowInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `crypto/SodiumAndroidInstrumentedTest` — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `security/ScreenOffInstrumentedTest` (alone, last) — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).

## Manual checks on the phone

- [ ] Review 1b finding 11: no password manager (Google, and one third-party such as Bitwarden) offers to save or fill on the 4 password screens.
- [x] Release APK installs over the previous one and the lock / unlock flows behave as in phase 1b. — đạt 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754`: release `e914409` (schema 1) có 3 bài thử, cài đè release `166c754`: cùng ngày cài đầu (cài đè, không cài mới), mở khoá được, sai mật khẩu báo "Sai mật khẩu.", đủ 3 bài, lọc Yêu thích và tag đúng, Cài đặt có "Chưa có backup nào".

## Phase 2b: UI

Covered on the JVM already (Robolectric + Compose, `gradlew.bat check`): editor logic and screen (autosave, back
saves, focus mode, toolbar, undo, no saveable content, IME flag), timeline data and screen, trash, tags, bottom bar.
What still needs the phone:

- [x] `ui/DiaryFlowInstrumentedTest.writeLockUnlockAndTheEntryIsStillThere`: write through the UI on the real
  SQLCipher database, lock, unlock, the entry is in the timeline and opens (SPEC 11.1 phase 2). — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `ui/DiaryFlowInstrumentedTest.goingToTheBackgroundSavesTheTextWithoutLeavingTheEditor`: HOME key while typing
  flushes the autosave (SPEC 4.4). — đạt 2026-12-04, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] The 1b UI tests were updated for the new main screen (Settings tab): run `ui/FlowsInstrumentedTest`,
  `ui/NavLockInstrumentedTest`, `security/BiometricFailureInstrumentedTest` again. — cả ba đạt 2026-12-04 (NavLock và BiometricFailure sau khi sửa test), Xiaomi 23078PND5G, Android 16 (API 36).
- [ ] Timeline with Paging on the phone: scroll a long list (e.g. after `fiveThousandEntriesListQuickly`, or 100+
  entries written by hand), month headers in place, filters Favourites / tag update the list. paging-compose's
  presenter is not reliable under Robolectric, so the JVM test renders a plain list.
- [ ] Manual, keyboard (SPEC 1.5, 4.4): in the editor, type past the bottom of the screen with Gboard open; the line
  being typed stays visible above the keyboard (imePadding), also in focus mode and in landscape.
  **2026-12-17, một phần:** đạt khi cầm dọc. Còn lại: chế độ tập trung, màn hình ngang.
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

- [x] `NavLockInstrumentedTest` (cả 2 test): `IllegalStateException: You cannot access the NavBackStackEntry's
  ViewModels after the NavBackStackEntry is destroyed` ở `NavLockInstrumentedTest.kt:91` (`entry.viewModelStore`).
  Navigation Compose 2.10.2 cấm đọc `viewModelStore` của entry đã huỷ. Các kiểm tra trước đó đạt (chỉ còn màn hình
  khoá, entry cũ `DESTROYED`). Sửa: coi lỗi này là bằng chứng ViewModel đã bị xoá, hoặc kiểm `onCleared()`.
- [x] `SecretInputsInstrumentedTest.typedPasswordAndRecoveryKeyAreNotInTheSavedState` (dòng 175) và
  `displayedRecoveryKeyIsNotInTheSavedState` (dòng 197): `No compose hierarchies found in the app`, ngay sau lần gọi
  đầu của `savedStateBytes()` (`callActivityOnSaveInstanceState` trên Activity đang chạy). Khả năng cao:
  `ComponentActivity.onSaveInstanceState` hạ lifecycle xuống `CREATED`, Compose test không còn thấy cây UI. Kiểm tra đầu
  tiên của mỗi test đạt (mật khẩu không có trong saved state); phần recovery key và cut/copy ở ô xác nhận **chưa được
  kiểm**. Sửa: lấy saved state ở cuối test, hoặc `scenario.moveToState(RESUMED)` sau khi lấy.
- [x] `BiometricFailureInstrumentedTest.brokenFingerprintSlotNeverCrashesAndCanBeTurnedOffFromTheLockScreen`:
  `ComposeTimeoutException` chờ `LOCK_ERROR` (dòng 68). Test tự gọi `bio.prepareUnlock()` ở dòng 62, việc này bật
  `failedThisProcess` (`BiometricInteractor.kt:156`), nên màn hình khoá đúng SPEC 4.2 không tự mở vân tay và không có lỗi
  để hiện. Phần "bấm Tắt thì xoá mục `bio`" **chưa được kiểm**. Sửa: đặt lại cờ sau lời gọi kiểm tra, hoặc dùng một
  `BiometricInteractor` riêng.
  **Đã sửa** (cả ba mục trên): `61f1a8a`, `745a52a`, `070bb2d`; đạt trên điện thoại 2026-12-04.

### Lỗi phía app hoặc test/app lệch nhau (cần xem)

- [x] `DatabaseInstrumentedTest.ftsFollowsInsertUpdateDeleteAndIgnoresDiacritics` và `searchInputIsNotFtsSyntax`:
  `IllegalStateException: Missing column 'origin' for a NON-NULL value, column not found in result` ở
  `SearchDao_Impl.summaries`. **Lỗi app:** câu `EntryQueries.SEARCH` (`data/db/Daos.kt`) không chọn cột `origin`, trong
  khi `EntrySummary` có trường `origin` (thêm ở 2b). Tìm kiếm FTS hiện hỏng trên máy thật; Robolectric không bắt được.
  **Đã sửa** (`3909be0`): hết crash, `searchInputIsNotFtsSyntax` đạt 2026-12-05. Phần bỏ dấu vẫn fail: xem "Lần chạy 2026-12-05".
- [x] `DatabaseInstrumentedTest.createReadUpdateKeepsVersionWordCountAndTimes`: `Expected <4>, actual <6>` (dòng 126)
  với tiêu đề "Ngày đầu" và nội dung "Hôm nay trời đẹp". Code đếm cả tiêu đề (2 + 4 = 6), test (viết ở 2a) chỉ đếm nội
  dung. Cần quyết định `word_count` gồm tiêu đề hay không (SPEC 3.2/4.4 chưa nói rõ), rồi sửa bên sai. Desktop
  (`EditorState.wordCount`, 5c) đang đếm tiêu đề + nội dung.
  **Đã sửa** (`f347f6f`): chủ dự án chọn tiêu đề + nội dung (SPEC 3.2, 4.4); đạt 2026-12-05.
- [x] `DatabaseInstrumentedTest.fiveThousandEntriesListQuickly`: median 287 ms (257–291), ngưỡng SPEC 10.4 là 100 ms.
  Đo trên bản **debug** (chưa R8, có debug của SQLCipher/Room). Cần đo lại trên bản release trước khi kết luận; nếu vẫn
  vượt thì xem truy vấn trang (index, `LIMIT/OFFSET` so với keyset). **Đã sửa** bằng schema 2 (`idx_entries_timeline`): 4 ms trên bản `benchmark`, 2026-12-05.

## Lần chạy 2026-12-05 trên điện thoại: lỗi đã biết

Thiết bị: Xiaomi 23078PND5G, Android 16 (API 36), bản `fullDebug`, nhánh `fix/device-test-failures` (HEAD `1b08007`). Lệnh:
`connectedFullDebugAndroidTest` với `class=app.privatediary.data.DatabaseInstrumentedTest`, chạy 2 lần: cả hai lần
10/13 đạt, 3 fail giống nhau.

- [x] `ftsFollowsInsertUpdateDeleteAndIgnoresDiacritics`: hết crash cột `origin`, nhưng `Expected <[<id>]>, actual <[]>`
  ở `DatabaseInstrumentedTest.kt:202`. *Đính chính:* dòng 202 là `search("di bien")` không ra "Đi biển"; "nhat ky" và
  "binh thuong" ở hai dòng trước đều đạt. Không có test JVM nào chạy FTS (ghi "Robolectric vẫn đạt" trước đây là sai).
  Chẩn đoán trên điện thoại (SQLite 3.54.1, SQLCipher 4.21.0, có `ENABLE_FTS5`; `fts5vocab`): index lưu `nhat`, `ky`,
  `binh`, `thuong` (bỏ dấu đúng) nhưng `đuong` cho "đường": `unicode61 remove_diacritics 2` không đổi `đ` thành `d`.
  **Đã sửa** ở nhánh `fix/fts-diacritics`, phía truy vấn, không đổi schema (SPEC 3.3).
- [x] `lockWhileWritingLeavesConsistentData`: `SQLiteDatabaseLockedException: database is locked (code 5)` ở
  `DatabaseHolder.open` (`DatabaseHolder.kt:117`, câu dọn thùng rác lúc mở) khi mở lại sau khi khoá. Đạt ngày 2026-12-04,
  fail cả 2 lần ngày 2026-12-05. **Đã sửa** ở nhánh `fix/db-locked-on-reopen`: nguyên nhân là CSDL bị đóng khi một
  transaction ghi còn chạy, kết nối của nó giữ khoá ghi mãi (logcat: "connection pool ... has been closed but there are
  still 1 connections in use", rồi Room mở lại bằng khoá đã xoá: "hmac check failed"). Bước đóng nay chờ truy vấn
  đang chạy (tối đa 2 giây), `busy_timeout` 5 giây, dọn thùng rác lỗi không làm hỏng mở khoá (SPEC 6.6).
- [x] `fiveThousandEntriesListQuickly`: median 189 ms và 261 ms trên bản debug (ngưỡng 100 ms). Đo lại trên bản không
  debuggable ở nhánh `chore/benchmark-build-type`. **Đã sửa** bằng schema 2: 4 ms trên bản `benchmark`, 2026-12-05.

## Schema 2: timeline index (`fix/timeline-index`, 2026-12-05)

Written and compiled (`quickCheck` compiles the instrumented tests); not yet run: the phone was unplugged. On the JVM
(Robolectric's SQLite) `DiaryMigrationsTest` passes: Room migrates a version 1 file and validates it, and the plans of
the timeline queries use `idx_entries_timeline` with no temp B-tree. The phone must confirm it on SQLCipher with FTS5.

- [x] `data/DiaryMigrationInstrumentedTest` (2 tests): `MigrationTestHelper` builds version 1 (with the FTS5 table and
  triggers), migrates to 2 and validates; entries and FTS index kept; the app's `DatabaseHolder` then opens the file and
  "nhat ky", "duong" and the first page still work; the app migrates a version 1 file by itself.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.DiaryMigrationInstrumentedTest"` — 2026-12-05 (main `f93fcc5`): `theAppOpensAVersion1FileAndMigratesItItself` đạt; `version1To2KeepsEntriesAndTheFullTextIndexAndSearchStillWorks` fail 2/2 lần (`Unexpected table entries_fts`: lỗi của test, `validateDroppedTables = true` coi bảng FTS5 ngoài Room là thừa), sửa ở nhánh `fix/migration-test-fts` (`validateDroppedTables = false`) → 2/2 đạt, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] `DatabaseInstrumentedTest.timelineQueriesReadTheIndexInOrderAndSortNothing`: EXPLAIN QUERY PLAN of `TIMELINE`,
  `PAGE`, `PAGE_AFTER` on SQLCipher has no `USE TEMP B-TREE FOR ORDER BY` and uses `idx_entries_timeline` (the plans
  are printed to logcat: `adb logcat -d -s System.out | findstr PLAN`). — đạt 2026-12-05 (main `f93fcc5`), Xiaomi 23078PND5G, Android 16 (API 36) (dòng `PLAN` không còn trong logcat vì bộ đệm tràn; assertion đạt).
- [x] `DatabaseInstrumentedTest.fiveThousandEntriesListQuickly` on the `benchmark` build (command under "How to run"),
  after the index: must be < 100 ms (was 110 ms before it). Record the `PERF` line here: ______ `PERF list page of 50 among 5000: median 4 ms, all [2, 3, 4, 4, 5]` — đạt 2026-12-05, Xiaomi 23078PND5G, Android 16 (API 36).
- [x] Once more on a phone that holds a version 1 diary (a debug install from before this change, test data only):
  install the new APK over it, unlock, the timeline and search work (Room runs the migration on the first unlock). — đạt 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754` (cùng lần cài đè ở mục "Manual checks"): Room chạy migration ở lần mở khoá đầu, dòng thời gian và bộ lọc đúng. Tìm kiếm qua giao diện: không áp dụng (màn Tìm kiếm trên Android còn "Sắp có", Giai đoạn 3); tìm kiếm ở tầng CSDL đạt trong `DatabaseInstrumentedTest` (20/20) và `DiaryMigrationInstrumentedTest` (2/2) cùng ngày. Ảnh: không áp dụng (bản schema 1 chưa có ảnh).

## Lần chạy toàn bộ 2026-12-05 trên điện thoại

Thiết bị: Xiaomi 23078PND5G, Android 16 (API 36). Code: `main` `f93fcc5` (sau #19–#24). Lệnh: như mục "How to run" (mọi class trừ ScreenOff; rồi
ScreenOff riêng; rồi `fiveThousandEntriesListQuickly` trên bản `benchmark`).

- Mọi class trừ ScreenOff: 78 test, 77 đạt. `SodiumAndroidInstrumentedTest` 7/7, `DatabaseInstrumentedTest` 19/19,
  `BiometricFailureInstrumentedTest` 2/2, `KeystoreKeysInstrumentedTest` 8/8, `LockInstrumentedTest` 4/4,
  `RecoveryInputInstrumentedTest` 4/4, `SecureWindowInstrumentedTest` 3/3, `DiaryFlowInstrumentedTest` 2/2,
  `FlowsInstrumentedTest` 6/6, `ImeFlagsInstrumentedTest` 2/2, `NavLockInstrumentedTest` 2/2,
  `OnboardingKeyInstrumentedTest` 1/1, `SecretInputsInstrumentedTest` 8/8, `StartupCasesInstrumentedTest` 8/8,
  `DiaryMigrationInstrumentedTest` 1/2 (lỗi của test, xem mục "Schema 2"; sau khi sửa 2/2).
- `ScreenOffInstrumentedTest`: 2/2.
- `fiveThousandEntriesListQuickly` (bản `benchmark`): median 4 ms.
- Lần chạy đầu cùng ngày báo 0 test ở cả ba bước: lúc cài APK có hộp thoại bảo mật của MIUI (`com.miui.securitycenter`),
  nhiều khả năng chưa được bấm cho phép. Gặp lại "0 test" thì nhìn điện thoại khi Gradle cài APK.

## Lần kiểm trên điện thoại 2026-12-14 (dừng giữa chừng)

Thiết bị: Xiaomi 23078PND5G, Android 16 (API 36), máy thật. Code: `main` `166c754` (sau PR #56). Chỉ dữ liệu thử.
Dừng giữa buổi theo yêu cầu của chủ dự án; các mục chưa tick ở trên vẫn còn.

**Instrumented test** (mọi class trừ ScreenOff, rồi ScreenOff riêng): **89/91**. Sodium 7/7, Database 20/20,
DiaryMigration 2/2, BackupSource 2/2, Restore 6/6, AutoBackupEnvironment 2/2, KeystoreKeys 8/8, SecretInputs 8/8,
Lock 4/4, RecoveryInput 4/4, SecureWindow 3/3, BiometricFailure 2/2, DiaryFlow 2/2, ImeFlags 2/2, NavLock 2/2,
OnboardingKey 1/1, ScreenOff 2/2, **Flows 5/6**, **StartupCases 7/8**. Hai test fail, đều do test (chưa sửa):

- [x] `FlowsInstrumentedTest.fiveWrongPasswordsLockTheScreenWithACountdown`: "Failed to perform text input… (is
  enabled)" ở lần gõ sai kế tiếp. Dự đoán: test chỉ chờ bộ đếm tăng, mà bộ đếm tăng **trước** Argon2id (review 1b
  #3) trong khi ô nhập bị tắt suốt lúc Argon2id chạy; test gõ quá sớm (phụ thuộc tốc độ máy; 2026-12-05 đạt). Sửa: chờ
  ô mật khẩu bật lại trước khi gõ. **Đã sửa test** (`fix/instrumented-tests`, 2026-12-15): sau mỗi lần sai, chờ ô
  `LOCK_PASSWORD` bật lại rồi mới gõ. Chạy lại ở buổi cắm máy sau. — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] `StartupCasesInstrumentedTest.databaseWithoutKeyfileExplainsAndDeletesOnlyAfterTheWordIsTyped`: test còn khẳng
  định "backup restore is hidden until phase 4b", nhưng 4b-3 đã thêm nút "Khôi phục từ backup" ở màn mất khoá (quyết
  định F). Sửa: test kiểm nút có mặt và chỉ bật sau khi gõ `XOÁ`. **Đã sửa test** (`fix/instrumented-tests`,
  2026-12-15): nút "Khôi phục từ backup" tắt trước khi gõ, vẫn tắt với `XOA`, bật với `XOÁ`. Chạy lại ở buổi cắm máy sau. — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".

**Kiểm bằng lệnh, đạt:**

- Không có bản rõ trên đĩa (bản debug, `run-as`), sau khi khôi phục backup thử 400 bài, 30 ảnh: `grep -r` mọi file của
  app (CSDL, `-wal`, `no_backup/att/*.bin`, DataStore, `workdb`) không thấy tiêu đề, nội dung, tag hay mật khẩu; đầu
  `diary.db` là byte ngẫu nhiên (không phải `SQLite format 3`); mỗi file ảnh mở đầu bằng `PDAT`.
- FLAG_SECURE: `adb exec-out screencap` khi app mở dòng thời gian: vùng của app đen hoàn toàn (chỉ thanh trạng thái và
  thanh điều hướng của hệ thống có điểm sáng); ảnh đã xoá.
- Khôi phục backup thử 60 MB (400 bài, 30 ảnh 2 MB) vào nhật ký trống: "Đã khôi phục: thêm 400 bài…, 30 ảnh" trong 15
  giây; nhật ký trống thì chỉ có nút "Khôi phục" (không cần gõ `THAY THẾ`), đúng SPEC 7.5.

**Phát hiện (chưa sửa, cần xem ở nhánh riêng):**

- `uiautomator dump` đọc được **nguyên văn mật khẩu** trong ô mật khẩu của màn hình khoá và ô mật khẩu file backup, dù
  semantics của ô là `Password`, `IsPasswordObfuscated = true` (theo `FlowsInstrumentedTest`). Nếu đúng là Compose đưa
  chữ rõ ra cây accessibility thì một dịch vụ accessibility của app khác (T3) đọc được mật khẩu. Cần xác minh (xem
  `AccessibilityNodeInfo.isPassword`/`text` trên máy) và so với SPEC 9.1.
- App tự khoá sau 30 giây khi người dùng còn ở hộp chọn nơi lưu (tạo một thư mục mới là đủ lâu): kết quả bị bỏ và còn
  lại file 0 byte. Đúng giới hạn đã ghi ở SPEC 7.3, nhưng người dùng thật dễ gặp; cân nhắc tạm hoãn tự khoá khi app tự
  mở hộp chọn của hệ thống.
- Bấm vào chữ "Dùng recovery key thay cho mật khẩu" không bật ô tick (phải bấm đúng ô vuông). **Đã sửa** trong đợt
  giao diện Android (`CheckRow`, PR #59); kiểm lại trên máy.

**Lần sau, để đỡ tốn thời gian:**

1. Trước khi bắt đầu: bật "Không làm phiền" (thông báo hiện đè lên màn hình làm thao tác tự động bấm nhầm sang app
   khác), mở khoá màn hình điện thoại, đứng cạnh máy để bấm cho phép hộp "Cài đặt qua USB" của MIUI mỗi lần Gradle hoặc
   `adb install` cài APK (bỏ lỡ hộp này thì Gradle báo `INSTALL_FAILED_USER_RESTRICTED` mà vẫn thoát mã 0).
2. Chạy instrumented test trước (xoá dữ liệu app), rồi cài bản **debug** (cần `run-as` cho màn mất khoá và kiểm file)
   cho các mục kiểm tay; các mục "cài đè" (1b, schema 2) đã xong.
3. Cần nhật ký lớn (vài trăm bài, có ảnh) cho các mục khoá/tắt app giữa lúc backup, khôi phục, backup quá 60 giây:
   tạo một `.pdbak` thử bằng `BackupWriter` của `shared` trong một test JVM tạm (không commit), đẩy vào
   `Download/PDTest` rồi khôi phục. Khôi phục 60 MB mất khoảng 15 giây.
4. Điều khiển giao diện từ ngoài bằng `adb shell input` + `uiautomator dump` chậm (2–3 giây mỗi lần đọc màn hình) và
   `adbd` ghi mọi chữ `input text` vào logcat (chỉ dùng mật khẩu thử). Nhanh hơn: các mục bấm tay để chủ dự án tự làm
   theo nhóm; hoặc viết các luồng lặp lại bằng UI Automator (thư viện chưa có trong SPEC 2.2, cần duyệt).
5. Thời gian tự khoá cố định 30 giây: thao tác trong hộp chọn của hệ thống phải nhanh, hoặc mở khoá lại rồi làm lại.

Trạng thái máy khi dừng: bản debug `166c754`, nhật ký thử 400 bài, 30 ảnh (mật khẩu thử không ghi lại; lần sau
instrumented test sẽ xoá). `Download/PDTest` trên máy có các file backup thử (một file 0 byte, một backup 3 bài, một
backup 60 MB): xoá cả thư mục khi xong. "Không làm phiền" đang bật.

**Còn lại theo nhóm (ước lượng):**

- Chủ dự án tự bấm (~20 phút): trình quản lý mật khẩu ở 4 màn mật khẩu (1b) và ô soạn thảo; Gboard ẩn danh ở mọi ô
  soạn thảo; bàn phím không che dòng đang gõ (dọc, ngang, tập trung); vuốt back lưu bài; hộp chọn ngày bị chặn chụp;
  xoay máy và giết app khi ở nền; cỡ chữ lớn và chia đôi màn hình; cuộn dòng thời gian dài (đã có 400 bài) và bộ lọc;
  bộ đếm dùng chung với màn hình khoá (sai 4 lần ở "Kiểm tra file", sai lần 5 ở màn hình khoá, phải trong 30 giây).
- Tự động bằng adb (~30 phút): phần còn lại của 4b-2 (mật khẩu backup riêng, tên ngẫu nhiên, khoá/tắt/rời màn hình giữa
  lúc backup, quyền bền, đổi mật khẩu); 4b-3 (Gộp, Thay thế với `THAY THẾ`, khoá/tắt giữa lúc khôi phục, máy mới, màn
  mất khoá); 4b-4 (bật, khoá đến hạn, đổi giờ máy, xoay vòng, thu hồi quyền, vân tay cần người); các mục "Sửa review
  4b-3/4b-4" (Doze, đổi thư mục, chờ 24 giờ, khoá giữa lúc kiểm, thời gian đóng CSDL #7).

## Giai đoạn 4b-2: bản sao KEK, backup thủ công, kiểm tra file (`phase-4b-2`, 2026-12-06)

Đã viết và biên dịch (`quickCheck` biên dịch test instrumented), chưa chạy trên máy. Chạy ở buổi cắm máy, sau các mục
điện thoại còn mở ở trên (ngoại lệ thứ tự, SPEC 11.1). Chỉ dùng dữ liệu thử: `TestApp.reset()` xoá keyfile của app.

- [x] `data/BackupSourceInstrumentedTest` (2 test): nhật ký trong SQLCipher thật, có một ảnh mã hoá `PDAT`, ghi ra
  `.pdbak` từ bản sao KEK, kiểm bằng chính các KEK đó và đọc lại đúng từng bài, tag, ảnh; app khoá thì backup dừng.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.BackupSourceInstrumentedTest"` — đạt 2/2 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754`.
- [x] Kiểm tay, máy cài từ trước 4b (cài APK mới đè lên): Cài đặt → "Backup & khôi phục" → "Tạo backup": app hỏi mật
  khẩu app (nhập sai một lần: báo sai và bộ đếm tăng), rồi hỏi recovery key một lần; chọn nơi lưu (Tải xuống hoặc app
  Google Drive); kết quả "Đã tạo và kiểm tra backup: N bài…". Tạo backup lần hai: chỉ hỏi lại mật khẩu app (review
  4b-2 #6), không hỏi recovery key nữa. Nút "Huỷ" ở bước nhập mật khẩu và bước chọn nơi lưu đưa về đầu. — đạt 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754` (máy ở mục "Manual checks"): sai mật khẩu báo sai; đúng thì hỏi recovery key một lần; lưu vào Tải xuống/PDTest; "Đã tạo và kiểm tra backup: 3 bài, 0 ảnh…"; lần hai chỉ hỏi mật khẩu; "Huỷ" ở bước mật khẩu và bước chọn nơi lưu đưa về đầu. Chưa thử nơi lưu Google Drive.
- [ ] "Kiểm tra file backup" với file vừa tạo: đúng mật khẩu app → báo số bài/ảnh/khoảng ngày; recovery key → như
  trên; mật khẩu sai → "Sai mật khẩu…" và bộ đếm của màn hình khoá tăng (sai 5 lần → "Nhập sai nhiều lần"; màn hình
  khoá cũng đang bị khoá); chọn một file khác (ảnh, PDF) → "không phải backup…". Nút "Huỷ" ở bước nhập. — MỘT PHẦN 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754`: mật khẩu app và recovery key đều báo "File backup dùng được: 3 bài, 0 ảnh…"; sai mật khẩu báo "Sai mật khẩu hoặc recovery key…"; lần sai thứ 5 (tính cả lần sai trước đó) báo "Nhập sai nhiều lần. Thử lại sau ít phút.". Còn lại: màn hình khoá cũng bị khoá trong 30 giây đó (hai lần thử hỏng do hết 30 giây), file không phải backup (dùng file 0 byte trong Tải xuống/PDTest), nút "Huỷ".
- [ ] Mật khẩu backup riêng: tick ô, "Tạo backup", nhập mật khẩu app sai → báo sai (bộ đếm tăng); đúng → chọn nơi lưu,
  nhập mật khẩu mới → backup xong; "Kiểm tra file": mật khẩu riêng mở được (sai mật khẩu riêng thì bộ đếm KHÔNG tăng),
  mật khẩu app không mở được, recovery key mở được. Bấm "Huỷ" ở bước nhập mật khẩu riêng: file rỗng vừa tạo biến mất
  khỏi nơi lưu.
- [ ] Khoá giữa lúc backup (cần nhật ký thử vài trăm bài để backup chạy vài giây): bấm nút nguồn khi đang "Tạo
  backup". Mở khoá, vào lại "Backup & khôi phục": báo backup bị dừng và file dở (đúng tên) "đã được xoá", không phải
  "hãy tự xoá"; file không còn ở nơi lưu (review 4b-2 #1).
- [ ] Tắt app giữa lúc backup: `adb shell am force-stop app.privatediary` khi đang tạo backup (thử cả nơi lưu Tải xuống
  và app Google Drive). Mở app, mở khoá: trang Cài đặt báo "Một lần backup trước chưa xong"; vào "Backup & khôi phục":
  báo file dở (đúng tên) đã được xoá; file không còn (quyền bền, review 4b-2 #2). Provider nào không xoá được thì ghi
  lại tên provider: thông báo phải nêu đúng tên file để tự xoá.
- [ ] Sau một backup xong: `adb shell dumpsys activity permissions` (hoặc Cài đặt → app) không còn quyền bền nào của
  app trên tài liệu backup.
- [ ] Rời màn "Backup & khôi phục" (nút Back) khi đang tạo backup: file dở bị xoá, không có thông báo sai ở lần sau.
- [ ] Đổi mật khẩu: màn "Đã đổi mật khẩu" có dòng "Các backup cũ vẫn mở bằng mật khẩu cũ…". Backup mới sau đó (nhập
  mật khẩu mới) mở được bằng mật khẩu mới; backup cũ vẫn mở bằng mật khẩu cũ.
- [ ] Tên file ngẫu nhiên: tick ô, tên gợi ý dạng `PrivateDiary-<12 ký tự>.pdbak`, không có ngày giờ.
- [x] `adb logcat` trong lúc tạo và kiểm tra backup: không có nội dung, tiêu đề, tag, mật khẩu hay recovery key nào
  (SPEC 10.3). — đạt 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754`: logcat ghi suốt buổi (cài đè, backup, kiểm tra file, khôi phục): không dòng nào của app chứa mật khẩu, recovery key, tiêu đề, nội dung hay tag; các chỗ trùng chỉ là dòng `adbd` ghi lại lệnh `adb shell input text`/`grep` của người kiểm.

## Giai đoạn 4b-3: khôi phục Gộp/Thay thế (`phase-4b-3`, 2026-12-07)

Đã viết và biên dịch (`quickCheck` biên dịch test instrumented), chưa chạy trên máy. Chạy ở buổi cắm máy, sau các mục
4b-2 ở trên. Chỉ dùng dữ liệu thử.

- [x] `data/RestoreInstrumentedTest` (6 test): Thay thế khôi phục đúng bài và ảnh (so từng byte), giữ `settings_secure`;
  Gộp thêm bài thiếu; file bị cắt cụt ở lượt 2 và khoá giữa chừng không đổi CSDL lẫn thư mục ảnh, khoá thì lần mở khoá
  sau báo; backup schema 1 khôi phục vào schema 2; file ảnh mồ côi bị dọn khi mở CSDL.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.RestoreInstrumentedTest"` — đạt 6/6 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754`.
- [ ] Kiểm tay, Cài đặt → "Backup & khôi phục" → "Khôi phục từ backup…": chọn file backup tạo ở 4b-2, nhập sai mật
  khẩu (báo sai, bộ đếm tăng nếu là mật khẩu app hiện tại), nhập đúng → tóm tắt đúng số bài/ảnh/khoảng ngày. "Gộp":
  báo số bài thêm/thay/giữ; dòng thời gian, tìm kiếm và tag hiện đúng ngay, không cần khoá lại.
- [ ] "Thay thế": nút chỉ bật khi gõ `THAY THẾ` (thử bàn phím Telex/Gboard có dấu); sau đó nhật ký đúng như backup.
- [ ] Khoá máy (nút nguồn) giữa lúc khôi phục một backup vài trăm bài có ảnh: mở khoá, trang Cài đặt báo "Lần khôi phục
  trước bị dừng giữa chừng… Nhật ký giữ nguyên" một lần; nhật ký đúng như trước.
- [ ] `adb shell am force-stop app.privatediary` giữa lúc khôi phục: mở app, mở khoá: báo như trên, nhật ký như trước.
- [ ] Máy mới (gỡ **bản debug** bằng `tool\adb_guard.ps1 uninstall app.privatediary.debug`, cài lại): màn hình đầu → "Khôi phục từ backup" → tạo mật khẩu, recovery key, xác nhận (và vân
  tay nếu có) → màn khôi phục có dòng "recovery key mới thay cho recovery key cũ…" → chọn file, khôi phục → vào nhật ký
  đủ bài và ảnh. Thử cả "Bỏ qua, dùng nhật ký trống".
  **2026-12-17, một phần:** đạt với mật khẩu, khoá khôi phục mới, rồi khôi phục 1.000 bài và 500 ảnh. Còn lại: vân tay, "Bỏ qua, dùng nhật ký trống".
- [ ] Màn mất khoá (xoá `keyfile.json` và `.prev` bằng `tool\adb_guard.ps1 shell run-as app.privatediary.debug rm …`, giữ CSDL): nút "Khôi phục
  từ backup" chỉ bật sau khi gõ `XOÁ`; bấm → dữ liệu cũ bị xoá → tạo mật khẩu mới → khôi phục được.
- [x] `adb logcat` trong lúc khôi phục: không có nội dung, tiêu đề, tag, mật khẩu hay recovery key nào (SPEC 10.3). — đạt 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754` (cùng lần ghi logcat ở 4b-2).

## Giai đoạn 4b-4: backup tự động, xoay vòng, lần backup gần nhất (`phase-4b-4`, 2026-12-07)

Đã viết và biên dịch, chưa chạy trên máy. Chạy ở buổi cắm máy, sau các mục 4b-3 ở trên. Chỉ dùng dữ liệu thử.

- [x] `data/AutoBackupEnvironmentInstrumentedTest` (2 test): sau khi phiên của app khoá, phiên tạm mở cùng file
  SQLCipher bằng DEK tạm, ghi được backup mở bằng các KEK; đóng hoặc hết hạn thì DEK bị xoá, CSDL đóng.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.AutoBackupEnvironmentInstrumentedTest"` — đạt 2/2 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754`.
- [ ] Bật backup tự động: nhập sai mật khẩu app (báo sai, bộ đếm tăng), nhập đúng → chọn thư mục (Tải xuống/một thư
  mục riêng) → "Đang bật. Thư mục: …". Khoá máy (nút nguồn), chờ ~1 phút, mở khoá: trong thư mục có
  `PrivateDiary-YYYYMMDD-HHmm.pdbak` (không còn `.tmp`), "Lần backup tự động gần nhất" đúng giờ; "Kiểm tra file
  backup" mở được bằng mật khẩu app và recovery key. **Không crash** khi khoá (WorkManager chạy thiếu 4 quyền đã gỡ).
- [ ] Khoá lại ngay: không có backup mới (chưa đến hạn). Đổi giờ máy sang ngày hôm sau, khoá: có backup mới.
- [ ] Xoay vòng: chọn giữ 3, tạo đủ 4 bản (đổi giờ máy): bản cũ nhất do app tạo bị xoá; một file khác đặt sẵn trong thư
  mục (ví dụ một `.pdbak` tạo thủ công) vẫn còn.
- [ ] Thu hồi quyền thư mục (Cài đặt Android → app → quyền truy cập tệp, hoặc xoá thư mục) rồi khoá: lần sau màn Backup
  báo "không dùng được thư mục".
- [ ] Mở khoá bằng vân tay rồi khoá khi đến hạn: backup tự động vẫn chạy (dùng bản sao KEK, không hỏi mật khẩu). Đổi
  mật khẩu rồi khoá khi đến hạn: backup mới mở được bằng mật khẩu mới.
- [ ] Nhật ký thử lớn (vài trăm bài, nhiều ảnh) để backup quá 60 giây: backup bị dừng, không còn file dở, màn Backup báo
  "bị dừng giữa chừng".
- [ ] Trang Cài đặt: "Lần backup gần nhất: …"; trên máy chưa có backup thì nhắc "Chưa có backup nào"; đổi giờ máy thêm
  15 ngày thì nhắc "Đã hơn 14 ngày chưa backup".
- [ ] `adb logcat` lúc khoá và lúc backup tự động chạy: không có nội dung, tiêu đề, tag, khoá hay mật khẩu nào.

## Sửa review 4b-3/4b-4 (`fix/review-4b-3-4b-4`, 2026-12-14)

Đã viết, có unit test trên JVM, biên dịch; chưa chạy trên máy. Chạy cùng buổi với các mục 4b ở trên, chỉ dữ liệu thử.
Thời điểm DEK bị xoá (review #2) không quan sát được trên máy mà không thêm log (cấm log khoá): phần đó chỉ được kiểm
bằng unit test với đồng hồ giả lập có ngủ sâu; trên máy chỉ kiểm hành vi nhìn thấy được.

- [ ] Ngủ sâu sau khi khoá (review #2): đến hạn backup, khoá máy rồi ngay lập tức
  `adb shell dumpsys deviceidle force-idle`; chờ 5 phút; `adb shell dumpsys deviceidle unforce`; mở khoá. Không crash,
  không còn file `.tmp` trong thư mục; nếu việc chạy sau hạn chót thì không có backup mới và lần khoá đến hạn sau vẫn
  chạy bình thường.
- [ ] Khoá giữa lúc ghi sổ (review #1): nhật ký thử vừa đủ lớn để backup tự động chạy gần 60 giây; khoá nhiều lần khi
  đến hạn. Mỗi lần mở khoá: hoặc có bản mới và "Lần backup tự động gần nhất" đúng giờ, hoặc không có bản mới và màn
  Backup báo lỗi; không bao giờ "vừa xong" mà thư mục không có bản đó.
- [ ] Đổi thư mục (review #3): giữ 3; tắt backup tự động, bật lại với một thư mục khác, tạo đủ 4 bản ở thư mục mới
  (đổi giờ máy): bản cũ nhất của thư mục mới bị xoá; các bản ở thư mục cũ vẫn nguyên.
- [ ] Chờ sau lỗi cần người dùng (review #4): thu hồi quyền thư mục rồi khoá khi đến hạn: màn Backup báo "không dùng
  được thư mục" kèm giờ; khoá thêm vài lần trong ngày: giờ lỗi không đổi (không chạy lại trong 24 giờ). Bật lại với
  một thư mục: lần khoá kế tiếp có backup.
- [ ] Khoá giữa lúc kiểm file khôi phục (review #6): backup vài trăm bài có ảnh, "Khôi phục từ backup…", nhập mật khẩu
  rồi bấm nút nguồn khi đang kiểm; mở khoá: phải chọn lại file, không crash.
- [ ] Thời gian đóng CSDL khi khôi phục (review #7): "Thay thế" với nhật ký thử vài nghìn bài (sau
  `fiveThousandEntriesListQuickly`) và một ảnh lớn; bấm nút nguồn ngay khi lượt 2 bắt đầu; mở khoá lại: nhật ký mở
  được, không có lỗi "database is locked". Nếu lỗi: ghi lại để sửa (chờ lâu hơn cho transaction khôi phục, hoặc xoá
  theo lô).
- [x] `data/RestoreInstrumentedTest` chạy lại sau review #13e (ảnh đọc vào mảng đúng kích thước): ảnh khôi phục vẫn
  khớp từng byte. — đạt 6/6 2026-12-14, Xiaomi 23078PND5G, Android 16 (API 36), `main` `166c754`.

## Giao diện Android (`phase-android-ui`, `docs/design/android-ui.md`)

- [x] `security/SecureWindowInstrumentedTest.dropdownMenusAreSecure`: menu ⋮ (`SecureDropdownMenu`) là cửa sổ riêng có
  `FLAG_SECURE`.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.security.SecureWindowInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] Các instrumented test mở Cài đặt bằng icon trên thanh tiêu đề của dòng thời gian (`UiTags.TIMELINE_SETTINGS`)
  thay cho tab dưới: `FlowsInstrumentedTest`, `StartupCasesInstrumentedTest` (chạy cả class như mục "How to run"). — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".

## Dọn thùng rác (`fix/trash-purge`, 2026-12-15)

- [x] `data/DatabaseInstrumentedTest.purgedEntriesLeaveTheSearchIndexAndTheTrash` (SQLCipher thật, FTS5): bài quá hạn
  biến khỏi thùng rác trước cả khi dọn; sau khi dọn, dòng FTS5 mất và tìm kiếm không còn ra bài đó. — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] `data/DatabaseInstrumentedTest.secureDeleteIsOffAsDocumented`: ghi nhận `PRAGMA secure_delete` của bản SQLCipher
  đóng gói (dự kiến 0). Nếu fail tức là đang bật: ghi lại và báo chủ dự án.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.DatabaseInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17". Kết quả: `secure_delete` = **1**, SQLCipher đóng gói đã bật sẵn; test đổi thành `secureDeleteIsOn`.
- [ ] Kiểm tay: khôi phục một bản sao lưu thử có bài nằm thùng rác quá 30 ngày (kèm ảnh): màn kết quả báo "Bỏ qua 1 bài…",
  thùng rác không có bài đó, `run-as` thấy không có file `.bin` mới nào của ảnh đó.
## Ô bí mật và trợ năng (`fix/password-a11y-exposure`, 2026-12-15)

- [ ] Điện thoại, bản debug: gõ mật khẩu thử ở màn khoá, chạy `adb exec-out uiautomator dump /dev/tty`: nút của ô có
  `password="true"` và `text` chỉ là các dấu "•" (đúng số ký tự), không có nguyên văn. Lặp lại ở ô nhập khoá khôi phục
  (màn "Mở bằng khoá khôi phục"), ô đổi mật khẩu, ô mật khẩu sao lưu riêng.
  **2026-12-17, một phần:** đạt ở màn tạo mật khẩu, màn khoá và màn khoá khôi phục (chỉ thấy dấu "•"). Còn lại: đổi mật khẩu, mật khẩu sao lưu riêng.
- [ ] Điện thoại, TalkBack bật: chạm vào ô mật khẩu đã gõ, TalkBack đọc là ô mật khẩu và số ký tự, không đọc chữ; vẫn
  gõ và xoá được bằng bàn phím khi TalkBack bật.
- [ ] Điện thoại, một dịch vụ autofill bên thứ ba bật (ví dụ trình quản lý mật khẩu): gõ mật khẩu ở màn khoá rồi
  `adb shell dumpsys autofill`: không có phiên hay giá trị nào của `app.privatediary`; trình quản lý mật khẩu không đề
  nghị lưu mật khẩu.
  **2026-12-17, một phần:** `dumpsys autofill` ghi "No sessions" và không có giá trị nào; nhưng lịch sử cho thấy có yêu cầu điền được tạo khi chạm ô nhập. Cần xem dịch vụ nhận được gì (BACKLOG).
- [ ] Laptop: Compose Desktop đưa trợ năng ra Windows qua Java Access Bridge (Narrator dùng UI Automation, có thể không
  thấy gì nên không chứng minh được). Bật bằng `D:\dev\android-sdk\jbr\bin\jabswitch.exe -enable`, mở app, rồi dùng
  `jaccessinspector.exe` (cùng thư mục): nút của ô mật khẩu màn khoá và ô mật khẩu chuyển giao (xuất gói) có vai trò
  `password text` và `AccessibleText` chỉ là các dấu "•", kể cả khi bấm con mắt. Có thể kiểm thêm bằng NVDA (đọc Java
  Access Bridge). Xong thì `jabswitch -disable` nếu trước đó tắt.

## Tự khoá khi đang ở hộp chọn file (`fix/autolock-during-picker`, 2026-12-15)

- [ ] Sao lưu thủ công → "Chọn nơi lưu…", chọn thư mục rồi đứng ở hộp chọn quá 30 giây (hoặc tạo thư mục mới), rồi lưu.
  App đã khoá; trong thư mục đó **không còn** file 0 byte vừa tạo. Mở khoá, vào Cài đặt: thông báo "App đã tự khoá khi
  bạn còn ở hộp chọn nơi lưu… file rỗng “…” đã được xoá" hiện một lần; vào lại thì không còn.
- [ ] Khôi phục → "Chọn bản sao lưu…", đứng ở hộp chọn quá 30 giây rồi chọn file: sau khi mở khoá có thông báo "việc đang
  làm bị huỷ", không có gì bị ghi.
- [x] Sao lưu thủ công bình thường (dưới 30 giây ở hộp chọn) vẫn chạy như trước. — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [ ] Ghi đè file có sẵn: "Chọn nơi lưu…", chạm vào một file `.pdbak` đã có, chọn "Ghi đè" sau hơn 30 giây (app đã
  khoá). Mở khoá: thông báo "File … bạn chọn để ghi đè vẫn giữ nguyên"; file cũ còn nguyên (`Kiểm tra file backup`
  vẫn mở được). Lặp lại với "Mật khẩu sao lưu riêng" rồi bấm Huỷ: file cũ vẫn còn nguyên.
- [ ] Kiểm hộp chọn có hỏi "Ghi đè?" và trả về file cũ thật không (DocumentsUI của Android 16); ghi kết quả vào đây.
- [ ] Bấm nhanh hai lần "Chọn nơi lưu…": chỉ một hộp chọn mở ra.

## Giai đoạn 5d: nhập gói chuyển (`phase-5d`, 2026-12-15)

- [x] `data/PackageImportInstrumentedTest` (SQLCipher, libsodium, FTS5 thật): nhập gói do `PackageWriter` viết, tìm
  "quy nhon" ra bài, ảnh đọc lại đúng từng byte; nhập lại không thêm gì; gói `device` bị từ chối; khoá giữa lượt 2 thì
  CSDL và thư mục ảnh như cũ, báo sau khi mở khoá.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.PackageImportInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [ ] Kiểm tay, gói thật: xuất trên laptop (mật khẩu chuyển giao thật, tham số desktop 256 MiB/ops 3), chép sang điện
  thoại qua USB (Downloads), Google Drive và Telegram; nhập từng cách. Ghi thời gian mở gói (Argon2id 256 MiB) và thời
  gian lưu.
  **2026-12-17, một phần:** gói tạo bằng `PackageWriter` với tham số desktop (256 MiB, ops 3), chép qua USB: mở, xem trước, lưu, "Xoá file gói" đều đạt. Còn lại: Drive, Telegram.
- [ ] Xem trước: danh sách đúng bài, bài đã có được đánh dấu, không hiện tên/mã máy laptop; TalkBack đọc được danh sách.
- [ ] Sau khi nhập: câu hỏi "Xoá file gói?"; "Giữ lại" thì file còn; "Xoá" thì file mất (Downloads); với một
  nơi không cho xoá (ví dụ Drive chỉ đọc) thì hiện hướng dẫn kèm tên file.
  Mở gói từ Google Drive hay USB rồi chọn "Xoá": xác nhận file bị xoá ở đúng nơi đó (Drive, USB), như câu hỏi đã nói
  (review phase-5d #4).
- [ ] Khoá giữa chừng: tắt màn hình lúc đang mở gói (Argon2id), lúc đang xem danh sách, lúc đang lưu; mở khoá lại:
  nhật ký không đổi, có thông báo ở Cài đặt (khi đang lưu); `run-as` không thấy file `.bin` mới nào sót.
- [ ] `adb shell am force-stop` lúc đang lưu một gói lớn; mở lại: nhật ký không đổi, có thông báo, file mồ côi được dọn.
- [ ] Hết chỗ: thử với máy gần đầy (hoặc gói ảnh lớn): báo "cần khoảng … MB, máy còn … MB", không có gì được ghi.
- [ ] Bản `offline` có mục "Nhập gói chuyển" và nhập được.
- [ ] Gói 10 000 bài (tạo bằng `PackageWriter` trong test JVM tạm, không commit): thời gian mở, cuộn danh sách mượt,
  thời gian lưu, bộ nhớ (`dumpsys meminfo`).
- [ ] `logcat` trong lúc nhập không có tiêu đề, nội dung hay mật khẩu; `grep -r` trên thư mục dữ liệu không thấy chữ
  của bài đã nhập.

## Giai đoạn 3a: ảnh trong bài (`phase-3a`, 2026-12-15)

- [x] `data/photo/PhotoPipelineInstrumentedTest` (ImageDecoder và bộ nén của máy): JPEG tạo trong code có EXIF hướng 6
  và GPS ra ảnh đã xoay đứng (đỏ trên, xanh dưới), cạnh dài 2560, không còn khối `Exif`; PNG có vùng trong suốt ra WebP
  giữ trong suốt, không phóng to ảnh nhỏ; PNG đục ra JPEG; ảnh quá 16384 px bị từ chối từ header; file cắt cụt bị từ
  chối; giải mã để hiển thị đúng kích thước và bitmap xoá được.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.photo.PhotoPipelineInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] `data/photo/NoPlaintextImageOnDiskInstrumentedTest`: sau khi thêm 3 ảnh (JPEG có EXIF, PNG trong suốt, PNG đục)
  và giải mã cả ba để hiển thị, không file nào trong `cacheDir`, `codeCacheDir`, `filesDir`, `noBackupFilesDir`, thư
  mục CSDL, cache ngoài bắt đầu bằng `FF D8 FF`, `RIFF....WEBP`, `‰PNG`, hay chứa một đoạn của ảnh đã nén lại.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.photo.NoPlaintextImageOnDiskInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17". Lần đầu báo nhầm (so một đoạn toàn byte giống nhau với trang CSDL trống), đã sửa test.
- [x] `data/AttachmentDbInstrumentedTest` (SQLCipher thật): dòng ảnh và khoá còn nguyên sau khi khoá/mở; ảnh thứ 21 bị
  từ chối trong transaction; không thêm ảnh vào bài trong thùng rác; xoá hẳn bài thì dòng ảnh đi theo; dòng thời gian
  có ảnh đầu tiên, lọc "Có ảnh", kế hoạch truy vấn không có `TEMP B-TREE` với SQLite của SQLCipher.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.AttachmentDbInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] Hiệu năng (mục 10.4), bản `benchmark`: `AttachmentDbInstrumentedTest#fiveThousandEntriesWithPhotosListQuickly`
  (trang 50 bài trong 5 000 bài, một phần ba có 3 ảnh, qua đúng nguồn Paging của dòng thời gian, trang đầu và trang sâu,
  có và không có bộ lọc "Có ảnh") trung vị < 100 ms; chạy lại cả
  `DatabaseInstrumentedTest#fiveThousandEntriesListQuickly` (cột ảnh đầu tiên mới thêm vào mọi truy vấn của dòng thời
  gian). Ghi số đo vào đây.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullBenchmarkAndroidTest -PtestBuildType=benchmark -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.AttachmentDbInstrumentedTest#fiveThousandEntriesWithPhotosListQuickly"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [ ] Kiểm tay, cuộn dòng thời gian có ảnh thu nhỏ (khoảng 50 bài có ảnh, bản release): cuộn mượt, ảnh thu nhỏ hiện dần,
  không giật; `adb shell dumpsys meminfo app.privatediary` khi đang xem ảnh toàn màn hình rồi sau khi khoá (bộ nhớ đồ
  hoạ giảm lại).
- [ ] Hiệu năng sao lưu (mục 10.4): 1 000 bài + 500 ảnh thật (thêm qua trình soạn, khoảng 1–2 MB mỗi ảnh) → "Sao lưu
  ngay" < 60 giây. Ghi thời gian và kích thước file.
  **2026-12-17, một phần:** **KHÔNG ĐẠT**: bản `benchmark`, 1.000 bài và 500 ảnh (877 MB, khoảng 1,75 MB mỗi ảnh), gồm cả bước kiểm lại: khoảng 110 giây, mục tiêu dưới 60 giây. Xem BACKLOG.
- [ ] Photo Picker (Android 16): nút ảnh ở thanh định dạng mở hộp chọn ảnh hệ thống, không có hộp thoại xin quyền đọc
  thư viện ảnh; chọn nhiều ảnh được tới số chỗ còn lại (ví dụ bài có 18 ảnh thì chỉ chọn được 2); còn 1 chỗ thì hộp chọn
  một ảnh; đủ 20 ảnh thì nút mờ.
  **2026-12-17, một phần:** không hỏi quyền, chọn nhiều ảnh được, bài có 5 ảnh thì hộp chọn ghi "Chọn tối đa 15 mục". Còn lại: còn 1 chỗ, đủ 20 ảnh thì nút mờ.
- [ ] Photo Picker và tự khoá: mở hộp chọn, đứng quá 30 giây rồi chọn ảnh. App đã khoá, ảnh **không** được thêm; mở
  khoá: dòng thời gian báo "App đã tự khoá khi bạn còn ở hộp chọn file…" một lần. Tự khoá không bị kéo dài khi hộp chọn
  đang mở.
- [ ] Khoá giữa lúc thêm ảnh: chọn 10 ảnh lớn rồi tắt màn hình ngay khi "Đang thêm ảnh…" hiện. Mở khoá: dòng thời gian
  báo "Đã dừng thêm ảnh vì app khoá…" một lần; bài có đúng số ảnh đã thêm xong, mỗi ảnh mở được; `run-as
  app.privatediary ls -l no_backup/att` không có file nào thừa sau lần mở khoá kế tiếp quá 10 phút (dọn file mồ côi).
- [ ] `adb shell am force-stop app.privatediary` giữa lúc thêm ảnh: mở lại, ảnh đã thêm xong còn; file mồ côi được dọn
  ở lần mở khoá sau 10 phút.
- [ ] HEIC (ảnh chụp từ camera của máy, nếu máy lưu HEIF): thêm được, lưu thành JPEG, xoay đúng; ảnh chụp dọc (EXIF hướng
  6) hiện đứng ở dòng thời gian, lưới ảnh và màn xem ảnh. Ảnh PNG chụp màn hình ra JPEG; ảnh PNG có nền trong suốt ra
  WebP.
- [x] Ảnh lớn: ảnh panorama hoặc ảnh 50–200 MP (nếu có): ảnh vượt 100 MP hay 16384 px bị báo "quá lớn", app không
  crash, không hết bộ nhớ. — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] Xoá ảnh: "×" trên ảnh trong trình soạn → hộp hỏi → "Bỏ ảnh": ảnh biến mất, file `.bin` của nó không còn trong
  `no_backup/att` (`run-as`). — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17". Số file trong `att` giảm từ 6 còn 5.
- [ ] Màn xem ảnh: bấm ảnh trong lưới mở đúng ảnh đó, vuốt sang ảnh kế, chụm hai ngón phóng to, kéo khi đã phóng to;
  khi chưa phóng to thì vuốt ngang chuyển ảnh. Khoá app khi đang xem ảnh (tắt màn hình): mở khoá về dòng thời gian,
  không crash (bitmap đã bị xoá và thu hồi).
- [ ] Bộ lọc "Có ảnh" ở dòng thời gian chỉ còn bài có ảnh; ảnh thu nhỏ 56 dp ở góc phải thẻ bài.
- [ ] TalkBack: nút "Thêm ảnh", "Bỏ ảnh 1", ô ảnh trong lưới ("Ảnh 1", "Xem ảnh lớn") đọc đúng.
- [ ] Sao lưu rồi khôi phục (Thay thế) một nhật ký có ảnh thêm từ trình soạn: ảnh mở được, đúng thứ tự.
- [ ] `adb logcat` khi thêm, xem, xoá ảnh: không có tiêu đề, nội dung hay đường dẫn ảnh.
- [ ] Ultra HDR (review phase-3a #4): chụp một ảnh Ultra HDR bằng máy rồi thêm vào bài: ảnh hiện đúng màu;
  `PhotoPipelineInstrumentedTest#theGainMapOfAnUltraHdrPhotoAndItsXmpAreDropped` đạt (Android 14 trở lên).
- [ ] Nhiều ảnh (review phase-3a #2): bài có 20 ảnh lớn, và một bài nhập từ gói `.pdpkg` có khoảng 100 ảnh: mở bài, cuộn,
  mở trình soạn, bỏ một ảnh; app không crash, ảnh hiện dần khi cuộn tới. Ghi `adb shell dumpsys meminfo app.privatediary`.
  **2026-12-17, một phần:** gói có bài 100 ảnh nhập được. Còn lại: mở bài, cuộn, bỏ ảnh, bộ nhớ.
- [ ] Ảnh hỏng (review phase-3a #1): trên nhật ký thử, bản debug, dùng `run-as` cắt cụt một file trong `no_backup/att` và
  xoá một file khác: lưới ảnh, dải ảnh, màn xem và dòng thời gian báo "Không mở được ảnh này" hoặc biểu tượng cảnh báo;
  bỏ ảnh đó khỏi bài được; sau đó sao lưu chạy lại được.
- [ ] TalkBack ở màn xem ảnh với một ảnh hỏng (review phase-3a N2): câu "Không mở được ảnh này" được đọc đúng một lần.
- [ ] Bấm nhanh hai lần nút ảnh (review phase-3a #10): chỉ một hộp chọn mở ra; đóng hộp không chọn gì thì nút sáng lại;
  xoay máy khi hộp đang mở rồi chọn ảnh: ảnh vẫn được thêm.
- [x] Khôi phục và nhập gói nhiều ảnh nay có `fsync` từng file (review phase-3a #5): ghi lại thời gian khôi phục 500 ảnh. — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17". 1.000 bài, 500 ảnh, 877 MB: 61 giây.

## Giai đoạn 3b: tìm kiếm (`phase-3b`, 2026-12-16)

- [x] `data/SearchInstrumentedTest` (FTS5 thật của SQLCipher, 6 test): từ cuối khớp khi đang gõ dở; từ khớp được đánh dấu
  trong tiêu đề và đoạn trích; chữ cùng mọi bộ lọc; bài khớp nhất trước, kế hoạch truy vấn không có `TEMP B-TREE`; khoá
  thì bị từ chối; 10.000 bài dưới 300 ms.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.SearchInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17". Riêng 10.000 bài: bản debug 329–479 ms, vượt; bản `benchmark` đạt.
- [x] Hiệu năng (mục 10.4), bản `benchmark`: tìm trong 10.000 bài, trung vị < 300 ms cho cả 7 truy vấn (kể cả gõ một chữ
  cái "n"). Ghi các dòng `PERF search` vào đây.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullBenchmarkAndroidTest -PtestBuildType=benchmark -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.SearchInstrumentedTest#tenThousandEntriesAreSearchedQuickly"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] Chạy lại `data/DatabaseInstrumentedTest` và `data/DiaryMigrationInstrumentedTest`: các test tìm kiếm cũ nay đi qua truy
  vấn mới. — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [ ] Kiểm tay: icon kính lúp trên dòng thời gian mở màn tìm, bàn phím hiện sẵn (Gboard có biểu tượng ẩn danh). Gõ tiếng
  Việt bằng Telex/VNI: kết quả hiện dần, không nháy, không mất chữ đang gõ. Từ khớp được tô nền vàng nhạt, đọc rõ ở cả
  giao diện sáng và tối.
- [ ] Kiểm tay bộ lọc: hộp chọn khoảng ngày cuộn và chọn được trên máy nhỏ, cỡ chữ lớn nhất; chỉ chọn ngày đầu thì chip ghi
  "Từ …"; "Bỏ lọc ngày"; menu tâm trạng; tag; kết hợp nhiều bộ lọc. Chụp màn hình khi hộp ngày hay menu đang mở: bị chặn.
- [ ] Kiểm tay: mở một bài từ kết quả, sửa hoặc xoá, quay lại: kết quả cập nhật, chữ đang tìm và bộ lọc còn nguyên, bàn phím
  không tự bật.
- [ ] Khoá khi đang ở màn tìm (tắt màn hình): mở khoá về dòng thời gian; mở lại màn tìm thì ô trống. Giết tiến trình từ Tuỳ
  chọn nhà phát triển khi app ở nền: chữ đang tìm không quay lại.
- [ ] TalkBack: ô tìm, nút xoá chữ, các chip (đang chọn hay không), thẻ kết quả đọc đúng.
- [ ] `adb logcat` khi tìm: không có chữ đang tìm, tiêu đề hay nội dung.

## Giai đoạn 3c: thanh tab, lịch, ngày này năm xưa, thống kê (`phase-3c`, 2026-12-16)

- [x] `ui/NavLockInstrumentedTest` (4 test): khoá xoá mọi tab, kể cả tab không hiện, khi app ở trước **và** khi app ở nền
  (không chờ app quay lại). **Cần cho review 3e-1.**
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.ui.NavLockInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] `security/SecureWindowInstrumentedTest` (thêm `bottomSheetsAreSecureAndExcludedFromAutofill`): tấm dưới là cửa sổ riêng
  có FLAG_SECURE, không autofill.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.security.SecureWindowInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] `data/InsightsInstrumentedTest` (3 test, SQLCipher thật): số liệu khớp, khoá thì bị từ chối, 10.000 bài; ghi các dòng
  `PERF` (lịch, ngày này năm xưa, thống kê, tâm trạng) vào đây.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.InsightsInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] Chạy lại `ui/FlowsInstrumentedTest`, `ui/StartupCasesInstrumentedTest`, `ui/DiaryFlowInstrumentedTest`,
  `security/BiometricFailureInstrumentedTest`: các test này nay mở Cài đặt bằng tab (`UiTags.TAB_SETTINGS`). — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [ ] Kiểm tay thanh tab: 5 tab, cỡ chữ lớn nhất nhãn vẫn một dòng; Back từ mọi tab về "Nhật ký"; chuyển tab giữ vị trí cuộn và
  chữ đang tìm; mở bàn phím ở tab Tìm thì thanh tab ẩn, ô và kết quả không bị che. Xoay ngang / chia đôi màn hình (từ 600
  dp): dải tab bên trái, tiêu đề không nằm dưới thanh trạng thái.
- [ ] Kiểm tay khoá: gõ chữ ở tab Tìm, chuyển sang tab khác, tắt màn hình, mở khoá: ô tìm trống, lịch về tháng này.
- [ ] Kiểm tay lịch: chấm đúng ngày, màu phân biệt được ở giao diện sáng và tối; tấm dưới cuộn được khi ngày có nhiều bài, nút
  "Viết cho ngày này" luôn thấy; bài mới mang đúng ngày đó; chụp màn hình khi tấm dưới đang mở bị chặn; quay lại từ một bài
  thì tấm dưới hiện lại với dữ liệu mới.
- [ ] Kiểm tay "Ngày này năm xưa": tạo bài cùng ngày-tháng năm trước; thẻ hiện ở đầu dòng thời gian, ẩn khi bật bộ lọc.
- [ ] Kiểm tay thống kê: chuỗi ngày đúng quanh nửa đêm và khi đổi múi giờ của máy; biểu đồ cuộn ngang, bấm cột hiện giá trị.
- [ ] TalkBack: tab đọc tên đầy đủ và trạng thái chọn; ngày trong lịch đọc ngày, số bài, tâm trạng; từng cột của biểu đồ đọc kỳ
  và giá trị.

## Không mất chữ khi khoá lúc đang soạn (`fix/editor-text-on-lock`, 2026-12-16)

Lỗi mất dữ liệu có từ Giai đoạn 2b: tắt màn hình khi đang gõ làm mất chữ gõ từ lần tự lưu gần nhất.

- [ ] `ui/EditorScreenOffInstrumentedTest` (tắt màn hình thật: chạy riêng, sau cùng): chữ vừa gõ có trong CSDL sau khi khoá.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.ui.EditorScreenOffInstrumentedTest"`
  **2026-12-17, một phần:** lúc đạt lúc lỗi. Theo code thì lỗi ở test: nó hỏi `awaitCleanup` trước khi `lock()` kịp xếp lượt dọn. Sau khi sửa test: đạt 3/3 rồi dừng (chủ dự án yêu cầu thôi tắt màn hình). Cần chạy lại khoảng 10 lần để chắc.
- [ ] Kiểm tay: gõ liên tục trong trình soạn (bài mới và bài cũ) rồi bấm nút nguồn ngay khi còn đang gõ; mở khoá: đủ chữ, kể cả
  phím cuối, không có bài trùng. Làm với Gboard Telex khi từ cuối còn gạch chân.
- [ ] Kiểm tay: gõ liên tục khoảng 30 giây không nghỉ rồi `adb shell am force-stop app.privatediary`: mất nhiều nhất khoảng 10
  giây chữ cuối.
- [ ] Nếu làm được: máy gần hết bộ nhớ, gõ tới khi báo "Chưa lưu được bài…", khoá, mở khoá: trình soạn hiện lại đủ chữ và báo;
  giải phóng bộ nhớ rồi "Thử lại": lưu được.

## Giai đoạn 3d: nhắc nhở, mẫu bài, cài đặt hiển thị (`phase-3d`, 2026-12-16)

- [x] `data/reminder/ReminderInstrumentedTest` (3 test): lịch nằm trong WorkManager thật của app; chỉ receiver của app nghe sự kiện
  khởi động máy; thông báo đúng chữ, `VISIBILITY_SECRET`.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.reminder.ReminderInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] `data/TemplatesInstrumentedTest` (2 test, SQLCipher thật): tạo, sửa, xếp, xoá mẫu; cài đặt hiển thị đọc lại sau khi khoá và mở.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.TemplatesInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] Chạy lại `security/SecureWindowInstrumentedTest` (thêm hộp chọn giờ). — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [ ] Nhắc nhở: bật → Android hỏi quyền; đặt giờ sau 5 phút, khoá app, tắt màn hình: thông báo đến (ghi trễ bao nhiêu phút). Lặp lại với
  máy để yên qua đêm (Doze) và khi bật Tiết kiệm pin.
- [ ] Từ chối quyền: công tắc vẫn tắt, có khung cảnh báo; nút mở đúng trang thông báo của app. Tắt thông báo trong cài đặt Android khi nhắc
  đang bật: mở lại Cài đặt của app thấy cảnh báo.
- [ ] Màn hình khoá của máy **không** hiện thông báo này (kể cả khi Android đặt "hiện mọi nội dung"). Icon trên thanh trạng thái rõ nét.
- [ ] Bấm thông báo: app đang khoá → màn hình khoá; đang mở khoá ở nền chưa quá thời gian tự khoá → đúng màn đang dở, không mở thêm màn.
- [ ] Khởi động lại máy, **không mở app**: tới giờ vẫn nhắc. Tắt máy qua giờ nhắc hơn 2 giờ rồi bật: không nhắc, hôm sau nhắc lại.
- [ ] Đổi múi giờ (Cài đặt Android → Ngày và giờ) khi nhắc đang bật: nhắc theo giờ mới. Đổi về giờ mạng.
- [ ] `adb logcat` quanh lúc nhắc và lúc khởi động máy: không có lỗi từ `RescheduleReceiver` đã gỡ, không có nội dung nhật ký.
- [ ] Cỡ chữ 150 % cộng cỡ chữ lớn nhất của Android: trình soạn, lịch, thống kê, hộp thoại và hộp chọn giờ không bị cắt chữ; màn hình khoá
  không đổi cỡ.
- [ ] Tắt tâm trạng: không còn thấy ở trình soạn, thẻ, xem bài, bộ lọc tìm kiếm, lịch, thống kê; bật lại thì tâm trạng cũ còn nguyên.
- [ ] Ngày đầu tuần Chủ Nhật và Thứ Bảy: tiêu đề cột và ngày trong lịch khớp nhau; biểu đồ tuần đổi theo.
- [ ] Mẫu bài: gõ Telex trong mẫu rồi bấm nút nguồn ngay: mở khoá, mẫu đủ chữ; chèn vào bài mới ở giữa câu; hoàn tác một lần là mất.
- [ ] TalkBack: công tắc đọc trạng thái; nút lên/xuống/xoá của mẫu; hộp chọn giờ.

## Giai đoạn 3e-1: cài đặt bảo mật (`phase-3e-1`, 2026-12-16)

**Chỉ làm trên nhật ký thử.** Các mục này xoá dữ liệu thật trên máy.

- [x] `ui/WipeInstrumentedTest` (4 test): xoá từ Cài đặt; lần sai thứ 20 (tắt thì không xoá, bật thì xoá); bị cắt ngang sau khi mất tệp
  khoá thì xoá nốt; bị cắt ngang trước đó thì không xoá gì.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.ui.WipeInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17". Test "bị cắt ngang trước đó" được sửa; hành vi thật (dấu + tệp khoá, khởi động lại) đã thử bằng `run-as`: không xoá gì.
- [x] Chạy lại `ui/OnboardingKeyInstrumentedTest`, `ui/FlowsInstrumentedTest`, `security/LockInstrumentedTest` (màn khoá khôi phục và
  `AppLock` đã sửa). — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [ ] Sau "Xoá tất cả": Cài đặt Android → Ứng dụng → Nhật Ký → Bộ nhớ: dữ liệu gần bằng lúc mới cài; làm lại thiết lập, bật vân tay, viết một
  bài, khoá, mở: bình thường. File sao lưu cũ ở thư mục ngoài còn nguyên và khôi phục được.
- [ ] Xoá khi đang bật nhắc nhở và sao lưu tự động: tới giờ không có thông báo; khoá app không sinh file sao lưu mới.
- [ ] Bấm "Xoá tất cả" rồi vuốt tắt app ngay: mở lại thì hoặc còn nguyên (màn hình khoá), hoặc xoá nốt rồi vào màn giới thiệu; không có
  trạng thái thứ ba.
- [ ] Bấm "Xoá tất cả", về màn hình chính ngay, đợi vài giây, `adb shell am kill app.privatediary`, mở lại từ Gần đây: vào màn giới thiệu,
  không kẹt ở "Đang xoá dữ liệu" hay màn hình khoá (review 3e-1 #1).
- [ ] "Ngay lập tức": về màn hình chính rồi quay lại là màn hình khoá; mở hộp chọn nơi lưu bản sao lưu thì bị khoá và có thông báo sau
  khi mở khoá; xoay máy, kéo thanh thông báo, hộp vân tay và hộp xin quyền thông báo **không** làm khoá.
- [ ] 1 phút, 5 phút: khoá đúng lúc khi app ở nền; khởi động lại app thì vẫn nhớ.
- [ ] Tạo khoá khôi phục mới: chép, gõ lại 2 nhóm; mở bằng khoá mới được, khoá cũ bị từ chối; bản sao lưu mới mở bằng khoá mới, bản cũ
  bằng khoá cũ. Chụp màn hình khi đang hiện 14 nhóm bị chặn.
- [ ] Đang hiện 14 nhóm: về màn hình chính rồi quay lại trong 30 giây → bị ẩn, mật khẩu hiện lại đúng khoá đó; tắt màn hình → khoá app, khoá
  cũ vẫn dùng được.
- [ ] TalkBack: các màn trên, nhất là hộp hỏi cuối và công tắc "Xoá dữ liệu sau 20 lần sai".

## Sửa các mục Thấp của review 3e-1 (`fix/review-3e-1-low`, 2026-12-16)

- [ ] Chạy lại `data/DatabaseInstrumentedTest`, `data/TemplatesInstrumentedTest`, `ui/NavLockInstrumentedTest`,
  `ui/EditorScreenOffInstrumentedTest`, `ui/DiaryFlowInstrumentedTest` (cách lưu bài và cách xoá màn khi khoá đã đổi).
  **2026-12-17, một phần:** đạt, trừ `EditorScreenOffInstrumentedTest` (xem mục của nó).
- [ ] Bài mới: gõ vài chữ rồi bấm nút nguồn ngay, lặp 10 lần: mỗi lần đúng một bài, đủ chữ.
- [ ] Trình soạn: gõ tên tag, Enter rồi bấm nút nguồn ngay, lặp 10 lần: app không crash, chữ còn đủ.
- [ ] Đọc một bài, bấm Back rồi bấm nút nguồn ngay: mở khoá về dòng thời gian, không nháy nội dung bài.
- [ ] Chạm thẻ bài rồi chạm ngay một tab khi màn bài đang trượt vào: bài mở bình thường, Back về đúng tab.

## Sửa review gộp 3d (`fix/review-3d`, 2026-12-16)

- [ ] Chạm đúp thật nhanh nút ← ở: xem bài, trình soạn, tag, thùng rác, mẫu bài, các màn của Cài đặt: chỉ lùi một màn, không bao giờ trắng.
- [ ] Máy gần đầy (chép tệp lớn vào máy), trình soạn báo chưa lưu được, rồi thêm và gỡ tag: có báo "Chưa lưu được tag", app không tắt, chữ
  còn; giải phóng bộ nhớ, "Thử lại": lưu được.
- [ ] Emoji: gõ rồi xoá emoji bằng bàn phím tiếng Việt đang dùng, vài lần trong một bài: không sinh bài "Bản khôi phục".
- [ ] Để yên app 3 đến 5 ngày không mở, nhắc vẫn đến mỗi ngày (ghi độ trễ).
- [ ] Tắt thông báo của app trong Android rồi quay lại Cài đặt: cảnh báo hiện ngay; bật lại rồi quay về: cảnh báo mất ngay.
- [ ] Hộp chọn giờ ở cỡ chữ 150 % và cỡ chữ lớn nhất của Android: số và nút không bị cắt.

## Giai đoạn 3e-2: xuất Markdown, cài đặt trong backup, Riêng tư, Giới thiệu (`phase-3e-2`, 2026-12-16)

- [x] `data/ExportInstrumentedTest` (4 test): xuất từ SQLCipher thật có ảnh mã hoá, không gồm thùng rác, thư mục app không có tệp mới; app
  khoá thì dừng và xoá tài liệu.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.data.ExportInstrumentedTest"` — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [x] Chạy lại `data/RestoreInstrumentedTest`, `data/BackupSourceInstrumentedTest`, `data/AutoBackupEnvironmentInstrumentedTest` (backup nay có
  cài đặt hiển thị). — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), xem "Lần kiểm 2026-12-17".
- [ ] Xuất cả nhật ký vào Tải xuống: cảnh báo, mật khẩu, hỏi lại, chọn nơi lưu. Mở ZIP trên máy tính: tiếng Việt đúng, ảnh mở được, tag và tâm
  trạng ở đầu file. Thử cả với Google Drive làm nơi lưu.
- [ ] Đang xuất (nhật ký nhiều ảnh) thì bấm nút nguồn: không còn file dở ở thư mục; mở khoá có báo một lần.
- [ ] Đang xuất thì `adb shell am force-stop app.privatediary`: mở lại, mở khoá: file dở bị xoá, có báo một lần.
- [ ] Xuất vào Google Drive, tắt mạng rồi bấm Huỷ giữa chừng: nếu file còn thì app phải nêu tên file (review 3e-2 #1).
- [ ] Xuất ra USB hoặc thẻ nhớ, rút ra giữa chừng: app nói không còn thấy file và nhắc tự xoá, không nói "đã xoá" (review 3e-2 #2).
- [ ] Đo thời gian xuất một nhật ký nhiều ảnh vào bộ nhớ máy và Google Drive (ghi số ảnh, dung lượng).
- [ ] Chọn ghi đè một file có sẵn: xuất xong file có nội dung mới; bấm nút nguồn khi còn ở hộp chọn: file cũ giữ nguyên.
- [ ] Xuất một bài không ảnh: ra file `.md` (tên không bị Android thêm đuôi khác); bài có ảnh: ra ZIP.
- [ ] Đổi giao diện sang Tối, ngôn ngữ English, cỡ chữ 115 %, sao lưu; đổi lại hết; khôi phục **Gộp**: cài đặt không đổi; khôi phục
  **Thay thế**: theo bản sao lưu ngay, không cần mở lại app, màn kết quả vẫn còn sau khi ngôn ngữ đổi.
- [ ] Sau khi khôi phục Thay thế: thời gian tự khoá, vân tay, giờ nhắc, thư mục sao lưu tự động vẫn là của máy.
- [ ] Bật một dịch vụ trợ năng của app khác (ví dụ trình quản lý mật khẩu): Cài đặt → Riêng tư nêu đúng **tên** dịch vụ; "Tôi tin app này" thì
  ẩn; màn tạo khoá khôi phục mới vẫn nêu tên. TalkBack bật thì không có cảnh báo.
- [ ] Giới thiệu: đúng phiên bản và bản build; mở từng giấy phép đọc được, cuộn mượt với giấy phép dài.
- [ ] TalkBack và cỡ chữ lớn nhất: màn xuất, các hộp hỏi, danh sách giấy phép.

## Giai đoạn 3f-2: mở `.pdpkg` từ app khác (`phase-3f-2`, 2026-12-16)

Cần một gói `.pdpkg` thật xuất từ laptop. **Mục đầu tiên quyết định có giữ Activity trung chuyển hay không** (SPEC 5.4).

- [ ] Gửi gói cho mình qua Telegram, bấm vào file → "Mở bằng" → Nhật Ký, app đang mở khoá: vào thẳng bước mật khẩu, gõ mật khẩu, nhập được
  (quyền đọc đi qua được Activity trung chuyển). Lặp lại với Google Drive và ứng dụng Tệp; với cả "Chia sẻ".
  **2026-12-17, một phần:** ứng dụng Tệp → "Mở bằng" → "Nhập gói chuyển", app đang mở khoá: vào thẳng bước mật khẩu và nhập được 100 ảnh, tức quyền đọc đi qua được Activity trung chuyển. Còn lại: Telegram, Google Drive, "Chia sẻ".
- [ ] Như trên khi app đang khoá, và khi app đã bị vuốt tắt: mở khoá xong vào thẳng bước mật khẩu.
- [ ] App mở khoá nhưng để nền quá thời gian tự khoá, rồi mở gói từ Telegram: hiện màn hình khoá, mở khoá xong vào bước mật khẩu.
- [ ] App đang khoá, mở gói, tắt màn hình, bật lại, mở khoá: vào nhật ký, không có màn nhập.
- [ ] Đang viết bài dở, mở gói từ Telegram: màn nhập nằm trên, Back về đúng bài, đủ chữ.
- [ ] Sau khi mở gói, bấm icon app từ màn hình chính và mở từ Gần đây: chỉ có một app, không quay lại màn nhập, Back không ra bản thứ hai.
- [ ] App đã vuốt tắt, mở gói từ Telegram, nhập xong, bấm Back tới khi thoát, chạm thẻ app trong Gần đây: app mở bình thường (review 3f-2 #1).
- [ ] Chia đôi màn hình với Telegram, mở gói: màn nhập hiện ở nửa của app, cả khi đang khoá lẫn đang mở.
- [ ] Chia sẻ hai file cùng lúc: Nhật Ký không có trong danh sách chia sẻ (chỉ nhận từng file).
- [ ] Đang ở hộp chọn nơi lưu bản sao lưu, bấm icon app: hộp chọn vẫn còn. Mở gói từ Telegram lúc đó: hộp chọn đóng, không có file rỗng sót lại.
- [ ] Mở một file lạ khác (`.bin`) bằng Nhật Ký: báo không phải gói chuyển.

## Lần kiểm 2026-12-17

Thiết bị: Xiaomi 23078PND5G, Android 16 (API 36). Code: `phase-3a` `4a118fd`. Chỉ dữ liệu thử. Khoảng 45 phút.

- **Instrumented test** (bản `fullDebug`, trừ hai class tắt màn hình): 129/137 đạt ngay. 7 trong 8 lỗi là của test, đã sửa và
  đạt lại trên máy; lỗi thứ 8 (tìm trong 10.000 bài) chỉ vượt ngưỡng trên bản debug. `ScreenOffInstrumentedTest` 2/2.
- **Số đo trên bản `benchmark`** (trung vị): trang dòng thời gian 5.000 bài 6–7 ms, lọc "Có ảnh" 13–14 ms, danh sách 11 ms;
  tìm trong 10.000 bài: 149, 230, 155, 18, 297, 97, 14 ms (ngưỡng 300; truy vấn 297 ms sát ngưỡng); lịch 4 ms, ngày này năm
  xưa 11 ms, thống kê 228 ms, tâm trạng 20 ms.
- **Qua app thật, đạt:** thiết lập lần đầu; mở bằng khoá khôi phục và đặt mật khẩu mới; viết bài, Back thì lưu; thêm ảnh (ảnh cụt,
  ảnh 17.000 px và 108 MP bị từ chối đúng lý do); màn xem ảnh; về màn hình chính hơn 30 giây thì khoá; sao lưu 19 ảnh (5 giây);
  nhập gói; khôi phục 877 MB (kiểm 31 giây, khôi phục 61 giây).
- **Không đạt:** sao lưu 1.000 bài và 500 ảnh mất 110 giây (mục tiêu 60).
- **Chưa làm:** mọi mục còn `[ ]` ở trên, nhất là khoá hoặc tắt app giữa lúc sao lưu, khôi phục, thêm ảnh; sao lưu tự động.

Lần sau: cài APK và chạy bằng `adb shell am instrument` (6 phút cả bộ, chỉ hỏi cho phép mỗi lần cài), không dùng
`connectedFullDebugAndroidTest`. Test tắt màn hình để cuối, báo trước cho chủ dự án.

## Xoá hẳn: secure_delete, optimize, cắt WAL (`fix/secure-delete`, 2026-12-17)

- [ ] `DatabaseInstrumentedTest.secureDeleteIsOn` và `deletingForGoodMergesTheIndexAndEmptiesTheWal` đạt; ghi số ms của dòng PERF
  (`adb logcat -d -s System.out | findstr PERF`), và đo thêm với dữ liệu thử 1.000 bài.

## Sao lưu của Android trên máy Android 16 QPR2 (`fix/cross-platform-transfer`, 2026-12-17)

- [ ] Bản release: `adb logcat -s BackupManagerService FullBackup BackupScheme` trong lúc `adb shell bmgr backupnow app.privatediary`:
  không có "Failed to interpret the backup scheme", bản sao lưu rỗng. Thử chuyển máy (D2D) bằng local transport:
  `adb shell settings put secure backup_local_transport_parameters is_device_transfer=true`, rồi backupnow: cũng rỗng; xong
  thì `settings delete secure backup_local_transport_parameters`.

## Sao lưu báo đúng lý do (`fix/backup-error-reason`, 2026-12-17)

- [ ] Dữ liệu thử: xoá file của một ảnh bằng `run-as` (thư mục `no_backup/att/`), rồi sao lưu tay: màn Sao lưu nêu đúng ngày và tiêu đề
  bài có ảnh đó. Ghi đè một file ảnh khác bằng rác: cũng nêu đúng bài. Bỏ ảnh khỏi bài: sao lưu được.
- Giới hạn đã biết (review #113 #3): ảnh mất hay hỏng chỉ lộ ra lúc ghi, sau khi file đích đã mở; nếu đang ghi đè lên bản sao lưu cũ thì bản
  cũ bị xoá như mọi lần sao lưu thất bại giữa chừng. Nên sao lưu vào file mới khi màn hình đã báo ảnh hỏng.
- [ ] Sao lưu tự động khi có ảnh hỏng: màn Sao lưu báo lỗi "nhật ký có chỗ cần sửa", và không thử lại ở mỗi lần khoá trong 24 giờ.

## BẮT BUỘC trước khi dùng nhật ký thật: đổi sang khoá ký release (2026-12-17)

- [x] Gỡ bản đang cài (ký bằng debug key; Android không cho bản ký khoá khác cài đè). Việc gỡ xoá dữ liệu trên máy: hiện chỉ
  có dữ liệu thử nên được xoá. Rồi cài bản đầu tiên ký bằng khoá release (`tool/build_apk.ps1`, README "Release key"),
  kiểm `apksigner verify --print-certs` không phải "CN=Android Debug". Từ đây mọi bản cài đè lên nhau được. — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), bản offline, xem "Buổi kiểm 7d, phần điện thoại".

## BẮT BUỘC trước khi dùng ảnh thật

Chủ dự án yêu cầu, 2026-12-17. Phần tự động đã đạt trên máy ngày 2026-12-17 với ảnh tạo trong code; hai mục dưới là phần còn lại, với
ảnh chụp thật và các màn thật của app.

- [x] **BẮT BUỘC trước khi dùng ảnh thật: ảnh không còn EXIF/GPS.** Bật vị trí cho camera, chụp một ảnh dọc (thử cả HEIC nếu máy có),
  kiểm rằng ảnh gốc có GPS. Thêm vào một bài thử, "Xuất bài này" ra ZIP, chép sang laptop, đọc ảnh trong ZIP: không có khối
  EXIF, GPS, XMP; ảnh đứng đúng chiều. Xoá ZIP và ảnh thử. — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), theo cách khác: `RealPhotoInstrumentedTest` đưa ảnh camera có GPS qua `AndroidPhotoCodec` (đường mọi ảnh đi qua trước khi mã hoá). Chưa đi qua màn "Xuất bài này"; chưa có ảnh HEIC (camera chụp JPEG).
- [ ] **BẮT BUỘC trước khi dùng ảnh thật: không có tệp ảnh bản rõ trong thư mục app.** Bản debug, sau khi thêm, xem lớn, xoá ảnh, sao
  lưu, khôi phục, nhập gói và khoá app: dùng `tool\adb_guard.ps1 shell run-as app.privatediary.debug` đọc vài byte đầu của mọi file trong thư mục dữ liệu và
  cache. Không file nào bắt đầu bằng `FF D8 FF`, `RIFF....WEBP`, `‰PNG` hay có `ftypheic`; file trong `no_backup/att` đều bắt
  đầu bằng `PDAT`.
  **2026-12-17, một phần:** 24 test tự động đạt và quét `run-as` sau đó không thấy ảnh rõ; chưa làm lại bằng các màn thật.

## Giai đoạn 7a-1: clipboard, root, manifest (`phase-7a-1`, 2026-12-17)

- [ ] Chép một đoạn từ ô viết bài: Gboard không hiện xem trước chữ đã chép (Android 13+ hiện "Đã ẩn nội dung" hoặc tương tự).
- [ ] Chép, ở lại trong app hơn 60 giây: dán vào ô khác của app thì không còn gì.
- [ ] Chép, sang app khác ngay, quay lại sau hơn 60 giây: clipboard trống sau khi app hiện lại. Chép trong app, sang app khác
  chép một chữ khác, quay lại: chữ của app khác vẫn còn.
- [ ] Chép rồi bấm khoá (hoặc chờ tự khoá khi đang mở app): clipboard trống.
- [ ] Chép từ ô trong một hộp thoại (Tag → Đổi tên): cũng không có xem trước, cũng bị xoá sau 60 giây.
- [ ] Sau 60 giây, lịch sử clipboard của Gboard không còn đoạn đã chép (Gboard có tôn trọng cờ nhạy cảm không).
- [ ] Cài đặt → nhóm Riêng tư: máy thường không có dòng cảnh báo root.

## Autofill và tốc độ sao lưu (`chore/autofill-audit`, 2026-12-17)

- [x] `security/AutofillExposureInstrumentedTest` (4 test: màn khoá, ô viết bài, ô trong hộp thoại, và một ô thường để chứng minh dịch vụ
  giả có nhận được): dịch vụ autofill giả trong APK test chỉ ghi số lượng; không ghi nội dung. `theProbeSeesAnOrdinaryField`
  phải đạt thì ba test kia mới có nghĩa.
  `adb shell am instrument -w -e class app.privatediary.security.AutofillExposureInstrumentedTest app.privatediary.debug.test/app.privatediary.GuardedTestRunner`
  — đạt 2026-12-17, Xiaomi 23078PND5G, Android 16 (API 36), 4/4, xem "Buổi kiểm 7d, phần điện thoại".
- [x] Ngay sau test trên: `adb shell settings get secure autofill_service` phải là dịch vụ chủ dự án đang dùng (ghi lại **trước** khi
  chạy). Nếu test bị ngắt giữa chừng thì đặt lại bằng `settings put secure autofill_service <giá trị cũ>`. — đạt 2026-12-17,
  đã trả về giá trị cũ (xem "Buổi kiểm 7d, phần điện thoại").
- [ ] `adb shell device_config list autofill`: ghi lại kết quả.
- [ ] Chạm giữ ô mật khẩu màn khoá và ô nội dung bài: menu có mục "Tự động điền" hay không; ghi kết quả.
- [ ] Sau khi sửa tốc độ sao lưu: đo lại 1.000 bài và 500 ảnh trên bản `benchmark`, ghi riêng thời gian ghi và kiểm; rồi khoá app khi
  đến hạn để xem sao lưu tự động có xong trong 60 giây không.

## Desktop — cần ngồi trước laptop

Giai đoạn 5c. Không cần điện thoại. Các test JVM (kể cả test Win32 thật: `GetWindowDisplayAffinity`, clipboard,
DPAPI, `MoveFileEx`, message `WTS`/`POWERBROADCAST` gửi bằng `SendMessage`) đã chạy trong `gradlew.bat check`; các
mục dưới đây cần mắt người hoặc thao tác thật của Windows. Đánh dấu kèm ngày và phiên bản Windows khi đã chạy.

Chuẩn bị: chạy app bằng `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :desktopApp:run"` (bản phát
triển), hoặc cài bản portable (mục cuối, cách dùng thật). Dữ liệu nằm ở `%LOCALAPPDATA%\PrivateDiary\`; muốn thử lại từ đầu thì thoát app
rồi xoá thư mục đó (chỉ khi không có bản nháp thật).

### Lần kiểm thử desktop 2026-12-05

Windows 11, máy SAMUELCRUZ. Ghi nguyên kết quả theo người kiểm và bản đã kiểm; các mục ở trên đã đánh dấu theo đây.

Claude điều khiển máy, bản phát triển (`gradlew run` với `-Dprivatediary.dev.allowCapture=true`, JBR, dữ liệu
`%LOCALAPPDATA%\PrivateDiary-dev`) — **ĐẠT**:
- Dòng cảnh báo "BẢN PHÁT TRIỂN — chặn chụp màn hình đang TẮT".
- Màn hình thiết lập: cảnh báo không có recovery key; chặn mật khẩu < 10 ký tự; chặn mật khẩu dễ đoán (zxcvbn); báo hai
  mật khẩu không khớp.
- `Ctrl+N` tạo bài; tiêu đề, nội dung, tag tiếng Việt có dấu; tự lưu; đếm từ; tâm trạng; xem trước Markdown.
- Ảnh từ Internet trong Markdown không tải, hiện khung thay thế.
- Thêm ảnh bằng nút (sau bản sửa lỗi "Can't get drawing surface lock", #27); app bị tắt đột ngột thì bản nháp vẫn còn.
- Nháp → Sẵn sàng; xuất `.pdpkg`: chặn mật khẩu yếu, lưu được với mật khẩu mạnh.
- Đánh dấu đã gửi: bài sửa sau khi xuất được giữ lại, không bị huỷ.
- Bật DPAPI phải nhập mật khẩu hiện tại (sai thì báo lỗi); màn hình khoá không tự mở; mở được bằng nút "Mở bằng tài
  khoản Windows".
- `Ctrl+L` khoá, không lộ nội dung; sai mật khẩu báo lỗi, đúng thì mở được.

Claude điều khiển máy, bản portable đã cài (0.5.3, JRE Temurin) — **ĐẠT**:
- Shortcut "Nhật Ký" trong Start Menu, icon riêng trên taskbar (không phải icon Java).
- Chặn chụp màn hình: cửa sổ không xuất hiện trong ảnh chụp màn hình.

Chủ dự án tự kiểm bằng tay — **ĐẠT**:
- Tự khoá sau 5 phút không thao tác.
- Gõ Telex trong app.
- `Win+L` rồi mở lại: app đã khoá.
- Thêm ảnh trên bản portable (JRE Temurin).

Claude điều khiển máy, bản phát triển, đợt hai cùng ngày — **ĐẠT**:
- Khoá 30 giây sau 5 lần sai mật khẩu: đếm lùi, ô và nút bị vô hiệu, hết giờ mở được.
- Copy từ app không vào lịch sử `Win+V`; clipboard tự xoá sau 60 giây; `Ctrl+L` xoá clipboard.
- Ô mật khẩu chặn `Ctrl+C`/`Ctrl+X`; `Ctrl+Z` không khôi phục sau khi app xoá ô.
- `Ctrl+L` ngay sau khi gõ không mất chữ.
- `Ctrl+B`, `Ctrl+I`, `Ctrl+S`, `Ctrl+Enter`, `F11`, `Esc`.
- Đổi tên máy; tắt DPAPI thì nút "Mở bằng tài khoản Windows" biến mất; đổi mật khẩu.

Lỗi trải nghiệm thấy trong đợt này, sửa ở nhánh `fix/desktop-lock-ux`: đếm lùi chỉ hiện ở lần thử thứ 6 (không ngay sau
lần sai thứ 5); trong ô mật khẩu, `Ctrl+Z` khôi phục được nội dung người dùng tự xoá.

Liên kết `https://` / `file:` trong bản xem trước: chưa kiểm, chủ dự án tự làm.

Lưu ý: số phiên bản `appVersion` vẫn là 0.5.3 cho cả bản build trước và sau bản sửa thêm ảnh, nên "0.5.3" không cho biết
bản cài có bản sửa hay chưa.

### Kiểm tra bằng lệnh 2026-12-05 (Claude)

Không đụng bản 0.5.3 đang dùng, shortcut thật và `%LOCALAPPDATA%\PrivateDiary`: cài/chạy/gỡ đều trong
`%TEMP%\pd-install-check` với `LOCALAPPDATA` trỏ sang thư mục tạm; `PrivateDiary` thật chụp danh sách (thời gian sửa,
kích thước, SHA-256) trước và sau mọi bước, không đổi.

- Shortcut thật (đọc qua bản sao tên ASCII vì `WScript.Shell` không mở được tên "Nhật Ký.lnk"):
  `TargetPath: C:\Users\Sammy\AppData\Local\Programs\NhatKy\0.5.3\runtime\bin\javaw.exe`;
  `Arguments: -XX:+DisableAttachMechanism -XX:-HeapDumpOnOutOfMemoryError -XX:+SuppressFatalErrorMessage -XX:ErrorFile=NUL -XX:-CreateCoredumpOnCrash -XX:-UsePerfData -Dcompose.application.configure.swing.globals=true -Dskiko.library.path=…\0.5.3\app -cp "…\0.5.3\app\*" app.privatediary.desktop.MainKt`.
- CodeIntegrity: `records: 631; oldest 2026-10-18 02:14; newest 2026-12-05 07:30; block/audit (3033/3076/3077/3089/3118): 27;
  naming NhatKy/javaw/jnidispatch/libsodium/skiko/PrivateDiary: 2` (cả hai 2026-12-04 18:36, `NhatKy.exe` của jpackage).
- Bản portable đang chạy (pid 15604, cửa sổ "Nhật Ký"): `jcmd -l` → `15856 KotlinCompileDaemon`, `16204 GradleDaemon`,
  `4604 JCmd -l`; `app pid 15604 listed by jcmd: False`; `hsperfdata_Sammy: 15856, 16204`; `file for app pid: False`.
- `install.ps1` khi app chạy: `exit 1`, "Nhật Ký đang chạy. Đóng app rồi chạy lại lệnh cài.". Cập nhật 0.5.4: `folder: 0.5.3`,
  `folder: 0.5.4`, `shortcut target: …\0.5.4\runtime\bin\javaw.exe`. Gỡ `-KeepData`: `install root left: False`,
  `shortcuts left:` (trống), thư mục dữ liệu tạm còn.
- Bản phát triển (`gradlew :desktopApp:run`) chạy 121 giây, cửa sổ "Nhật Ký": `PrivateDiary` không đổi (cả 6 mục, mới
  nhất 2026-12-04 22:35:30).
- Ảnh có EXIF (test tạm qua `AttachmentsViewModel`, không commit): `input: 415 B, 64x32, Exif=true, GPS IFD=true,
  Orientation=6` → `stored: … 430 B, header=PDOA, plaintext JPEG=false, Exif in file=false` → `decrypted: 384 B,
  image/jpeg, 32x64, Exif=false, GPS/marker=false, XMP=false, top-left blue=true, top-right red=true`.

### Giao diện

- [x] Thiết lập: cảnh báo "không có recovery key" hiện trên cùng; thanh độ mạnh chạy theo mật khẩu; nút Tạo chỉ bật khi
  mật khẩu ≥ 10 ký tự, đủ mạnh và gõ lại khớp; tên máy mặc định là tên máy tính; ô "Nhớ mật khẩu trên tài khoản Windows
  này" mặc định tắt, bật thì hiện cảnh báo.
  **Đạt 2026-12-05** (Claude (bản phát triển)): cảnh báo không có recovery key, thanh độ mạnh, chặn mật khẩu < 10 ký tự và mật khẩu dễ đoán (zxcvbn), báo hai mật khẩu không khớp, tên máy mặc định là tên máy tính, ô "Nhớ mật khẩu…" mặc định tắt và hiện cảnh báo khi bật.
- [x] Gõ mật khẩu tiếng Việt bằng Unikey/EVKey (Telex) ở thiết lập, rồi mở khoá bằng cùng mật khẩu gõ lại: mở được.
  **2026-12-05, một phần:** chủ dự án (bằng tay): gõ Telex trong app đạt. Chưa ghi nhận riêng việc đặt mật khẩu bằng Telex rồi mở khoá bằng chính mật khẩu đó.
  **Đạt 2026-12-06** (chủ dự án, bản portable): mật khẩu gõ Telex có dấu.
- [x] Màn hình chính: 2 cột, danh sách bên trái, soạn thảo bên phải; dark mode theo Windows; chữ tiếng Việt hiển thị đúng.
  **2026-12-05, một phần:** đạt (Claude (bản phát triển)): bố cục 2 cột; tiêu đề, nội dung, tag tiếng Việt có dấu hiển thị đúng. Chưa kiểm: dark mode theo Windows.
  **Đạt 2026-12-06** (chủ dự án, bản portable): dark mode theo Windows ("Theo Windows" đổi ngay, kể cả thanh tiêu đề).
- [x] Phím tắt: `Ctrl+N` bài mới, `Ctrl+S` lưu ("Đã lưu"), `Ctrl+B`/`Ctrl+I` bọc phần chọn, `Ctrl+Enter` chuyển
  Nháp ↔ Sẵn sàng, `Ctrl+L` khoá, `F11` toàn màn hình chỉ còn tiêu đề và nội dung, `Esc` thoát.
  **Đạt 2026-12-05** (Claude (bản phát triển)): `Ctrl+N`, `Ctrl+S`, `Ctrl+B`/`Ctrl+I`, `Ctrl+Enter`, `Ctrl+L`, `F11`, `Esc`.
- [x] Tự lưu: gõ, chờ 2 giây, trạng thái thành "Đã lưu"; gõ rồi bấm `Ctrl+L` ngay: mở khoá lại thì chữ vẫn còn.
  **Đạt 2026-12-05** (Claude (bản phát triển)): tự lưu, đếm từ; gõ rồi bấm `Ctrl+L` ngay, mở khoá lại chữ vẫn còn; app bị tắt đột ngột thì bản nháp vẫn còn.
- [x] Xem trước Markdown: tiêu đề, đậm, danh sách hiện đúng; `![](https://…)` hiện khung "không tải"; bấm liên kết
  `https://` mở trình duyệt, liên kết `file:` không mở gì.
  **2026-12-05, một phần:** đạt (Claude (bản phát triển)): xem trước Markdown; ảnh từ Internet không tải, hiện khung thay thế. Chưa kiểm (chủ dự án tự làm): liên kết `https://` mở trình duyệt, liên kết `file:` không mở gì.
  **Đạt 2026-12-06** (chủ dự án, bản portable): liên kết `https://` và `file:` đều hỏi trước khi mở; `file:` không tự chạy.
- [ ] Ảnh: kéo thả 2–3 ảnh chụp bằng điện thoại (ảnh dọc, có GPS) từ Explorer vào khung soạn thảo, và thêm bằng nút
  "Thêm ảnh": ảnh thu nhỏ hiện đúng chiều (không bị xoay ngang). Xuất gói, nhập trên điện thoại (khi có 5d) hoặc kiểm
  bằng test: không còn EXIF/GPS.
  **2026-12-05, một phần:** đạt (Claude (bản phát triển)): thêm ảnh bằng nút. Đạt (Claude, lệnh, xem "Kiểm tra bằng lệnh"): ảnh JPEG có EXIF GPS và Orientation=6, sau khi thêm vào bản nháp thì file trong outbox đã mã hoá (header `PDOA`), giải mã ra không còn EXIF/GPS/XMP và đúng chiều (64×32 → 32×64). Chưa kiểm: kéo thả; ảnh chụp thật bằng điện thoại.
  **2026-12-06, thêm một phần:** đạt (chủ dự án, bản portable): kéo thả ảnh. Còn lại: ảnh dọc chụp bằng điện thoại hiện đúng chiều (bảng kiểm tay, K10).
- [ ] Xuất gói: mật khẩu chuyển giao yếu thì nút xuất không bật; chọn nơi lưu (thử ổ USB); "Đánh dấu đã gửi" liệt kê
  đúng bài, ô "Xoá luôn file gói" mặc định bật; sau khi xác nhận, bài biến mất khỏi danh sách và file gói bị xoá.
  **2026-12-05, một phần:** đạt (Claude (bản phát triển)): mật khẩu yếu bị chặn, lưu `.pdpkg` được với mật khẩu mạnh; "Đánh dấu đã gửi" giữ lại bài sửa sau khi xuất (không huỷ). **Không áp dụng:** lưu ra ổ USB (cùng một luồng ghi file cho mọi đường dẫn). Chưa kiểm: ô "Xoá luôn file gói" mặc định bật, file gói bị xoá sau khi xác nhận (bảng kiểm tay, K18).
- [ ] Cài đặt: đổi tên máy; đổi mật khẩu (mật khẩu cũ sai thì báo sai); bật "Nhớ mật khẩu…" (phải nhập mật khẩu), khoá
  app, bấm "Mở bằng tài khoản Windows": mở được không cần mật khẩu; tắt lại thì nút biến mất.
  **2026-12-05, một phần:** đạt (Claude (bản phát triển)): đổi tên máy; đổi mật khẩu; bật DPAPI phải nhập mật khẩu hiện tại (sai thì báo lỗi), màn hình khoá không tự mở, mở được bằng "Mở bằng tài khoản Windows"; tắt DPAPI thì nút biến mất. Chưa ghi nhận riêng: đổi mật khẩu với mật khẩu cũ sai thì báo sai (bảng kiểm tay, K19).
- [x] Sai mật khẩu 5 lần ở màn hình khoá: hiện đếm ngược 30 giây, ô mật khẩu bị khoá; hết giờ thì thử lại được.
  **Đạt 2026-12-05** (Claude (bản phát triển)): khoá 30 giây sau 5 lần sai, đếm lùi, ô và nút bị vô hiệu, hết giờ mở được. Lỗi trải nghiệm thấy khi kiểm: đếm lùi chỉ hiện ở lần thử thứ 6, không hiện ngay sau lần sai thứ 5; sửa ở nhánh `fix/desktop-lock-ux`.
- [ ] Cảnh báo OneDrive: trong `cmd`, `set OneDrive=%LOCALAPPDATA%` rồi chạy app từ chính cửa sổ đó: màn hình cảnh báo
  hiện tên thư mục, "Thoát" đóng app, "Tôi hiểu, tiếp tục" đi tiếp; mở lại app thì cảnh báo hiện lại.
  Chưa kiểm: bảng kiểm tay, K20.
- [x] Mở app lần thứ hai khi app đang chạy: cửa sổ thứ hai báo "đang chạy ở một cửa sổ khác".
  **Đạt 2026-12-06** (chủ dự án, bản portable).

- [ ] Thêm ảnh bằng nút và bằng kéo thả, trên cả bản phát triển (`gradlew run`, JBR) và bản portable (JRE Temurin): nút
  "Thêm ảnh" mở hộp chọn file của Windows, chọn 2–3 ảnh thì ảnh thu nhỏ hiện ra; kéo thả từ Explorer cũng vậy. Trước
  bản sửa (2026-12-05) nút này hiện hộp thoại lỗi Java "Can't get drawing surface lock" rồi tắt app. Thử thêm nút
  "Xuất gói" (cũng mở hộp chọn file). Không còn hộp thoại lỗi Java nào; nếu có lỗi bất ngờ thì app hiện một dải
  thông báo ở đáy và vẫn chạy (từ `phase-5c-ui`; trước đó là một dòng ở trên cùng).
  **2026-12-05, một phần:** đạt: nút "Thêm ảnh" trên bản phát triển (Claude (bản phát triển)) và trên bản portable JRE Temurin (chủ dự án (bằng tay)); hộp lưu `.pdpkg` mở được trên bản phát triển (Claude (bản phát triển)); không có hộp thoại lỗi Java. Chưa kiểm: kéo thả trên cả hai bản.
  **2026-12-06, thêm một phần:** đạt (chủ dự án, bản portable): kéo thả ảnh; hộp chọn file mở lặp lại nhiều lần không lỗi.
  Còn lại: kéo thả trên bản phát triển (K11); "Chọn nơi lưu…" và câu hỏi thay file trên cả hai bản (K12).

### Giao diện mới (nhánh `phase-5c-ui`, `docs/design/desktop-ui.md`)

Đã có Compose UI test và test Win32 thật (chuyển sáng/tối, 5 pha trăng, Nháp/Sẵn sàng, nút Windows chỉ khi DPAPI bật,
khung hộp thoại, dải thông báo, hộp chọn file mở thật rồi đóng); các mục dưới đây cần mắt người. Thử trên cả bản phát
triển (JBR) và bản portable (Temurin), ở tỉ lệ màn hình 100 % và 150 % (hoặc 200 %).
**Quyết định 2026-12-06 (chủ dự án):** tỉ lệ 200 % dời sang Giai đoạn 7 (`docs/BACKLOG.md`); tỉ lệ 150 % kiểm ở bảng kiểm
tay (K2).

- [ ] Sáng/tối: Cài đặt → "Giao diện": Theo Windows (mặc định), Sáng, Tối đổi ngay. Ở "Theo Windows", đổi Windows
  Settings → Personalization → Colors → "Choose your mode" (App mode): app và **thanh tiêu đề** đổi ngay, không cần mở
  lại app. Đóng app mở lại: màn hình khoá vẽ đúng chủ đề đã chọn.
  **2026-12-06, một phần:** đạt (chủ dự án): Sáng/Tối trong Cài đặt đổi ngay và giữ sau khi khoá (bản phát triển);
  "Theo Windows" đổi ngay khi đổi App mode, kể cả thanh tiêu đề (bản portable). Còn lại: đóng hẳn app rồi mở lại,
  trên cả hai bản; "Theo Windows" trên bản phát triển (K1).
- [x] Màu đúng bảng token (desktop-ui mục 2) ở cả hai chủ đề; không chỗ nào lệch màu (đặc biệt lịch chọn ngày, menu
  "…", tooltip, công tắc Windows trong Cài đặt).
  **Đạt 2026-12-06** (chủ dự án, kiểm bằng mắt trên bản phát triển): chưa đo từng mã màu; độ tương phản đã có test tự
  động.
- [x] Font: giao diện là Be Vietnam Pro, tiêu đề/nội dung bài là Lora; chữ "ặ ỡ ự Đ" hiển thị đúng; chữ đậm (`**`) và
  nghiêng (`*`) trong xem trước là font thật, không bị làm đậm/nghiêng giả (so với chữ thường cùng font).
  **Đạt 2026-12-06** (chủ dự án, kiểm bằng mắt trên bản phát triển). `BundledFontsTest` kiểm SHA-256 của file font.
- [ ] Màn hình khoá: icon 76 có bóng, "Nhật Ký" Lora 32, ô mật khẩu có tiêu điểm ngay khi mở, nút con mắt hiện/ẩn,
  "hoặc" + "Mở bằng tài khoản Windows" (icon người kèm khiên) chỉ khi DPAPI bật; sai mật khẩu và đếm ngược màu `danger`
  ngay dưới ô; hai dòng chân trang.
  **2026-12-06, một phần:** đạt (chủ dự án, bản phát triển): màn hình khoá cả sáng lẫn tối. Còn lại: từng chi tiết (K3).
- [ ] Thiết lập lần đầu: cùng cột 380, cảnh báo không có recovery key trong khung `dangerSoft`; thanh 4 vạch và chữ
  Yếu/Trung bình/Mạnh/Rất mạnh.
  Chưa kiểm: K4.
- [ ] Màn hình viết: ba cột 232/320/phần còn lại; kéo cửa sổ hẹp hơn 1100 dp thì cột điều hướng thành dải icon 64 dp
  (tooltip ở bên phải, không che nút); không kéo được nhỏ hơn 960×600; thẻ bài nhóm theo tháng, rê chuột đổi nền;
  huy hiệu số bài sẵn sàng màu vàng, nút xuất mờ khi bằng 0; "Đánh dấu đã gửi" chỉ hiện sau khi xuất.
  **2026-12-06, một phần:** đạt (chủ dự án, bản phát triển): cửa sổ hẹp thì cột điều hướng thành dải icon; không kéo
  nhỏ hơn cửa sổ tối thiểu. Còn lại: K5.
- [ ] Thanh trên: nút ngày "Thứ Bảy, 5 tháng 12, 2026" mở lịch; nhóm "Nháp | Sẵn sàng gửi" (nút đang chọn nổi trên
  nền `surface`); "✓ Đã lưu · N từ"; sao vàng khi yêu thích; con mắt xem trước; "…" → "Huỷ bản nháp" vẫn hỏi lại.
  **2026-12-06, một phần:** đạt (chủ dự án, bản phát triển của PR #34): nhãn ngày hiện đủ, cửa sổ hẹp thì dạng ngắn.
  Còn lại: K6.
- [ ] 5 pha trăng đúng hình (trăng non chỉ viền → lưỡi liềm → bán nguyệt → khuyết lồi → tròn), mức chọn viền và màu
  vàng; bấm lại để bỏ chọn; trình đọc màn hình (Narrator) đọc "Rất tệ" … "Rất vui".
  **Quyết định 2026-12-06 (chủ dự án):** phần Narrator dời sang Giai đoạn 7 (`docs/BACKLOG.md`). Còn lại: hình và
  chọn/bỏ chọn (K7).
- [ ] Thanh định dạng nổi ở giữa đáy, có bóng, không che chữ khi cuộn tới cuối; tooltip hiện tên nút (B, I kèm
  Ctrl+B/Ctrl+I); H, danh sách, danh sách việc, trích dẫn thêm/gỡ tiền tố đầu dòng; bấm nút không làm mất vị trí con trỏ.
  **2026-12-06, một phần:** đạt (chủ dự án, bản portable): H, danh sách, danh sách việc, trích dẫn bật/tắt. Còn lại: K8.
- [ ] Ảnh 168×116 cạnh nhau, xuống dòng; ô "Thêm ảnh" viền đứt; rê chuột lên ảnh hiện "Bỏ"; dùng Tab tới "Bỏ" và × của
  tag thì hiện ra kèm viền tiêu điểm rõ. Tag: viên thuốc tím nhạt, "+ Thêm tag" viền đứt.
  Chưa kiểm: K9.
- [x] F11: chỉ còn tiêu đề và nội dung, cột viết vẫn tối đa 720; Esc hoặc F11 để thoát.
  **Đạt 2026-12-06** (chủ dự án, bản portable).
- [ ] Hộp thoại (Xuất gói, Đánh dấu đã gửi, Huỷ bản nháp, Cài đặt): lớp phủ toàn cửa sổ, khung bo 18 có bóng, ô biểu
  tượng 44; Esc = Huỷ, Enter = nút chính khi được phép, chạy khi **nhả** phím. Xuất gói: danh sách bài (ngày Lora, tiêu đề, "N từ · N ảnh"),
  khung lưu ý nền tím nhạt có khiên, nút "Chọn nơi lưu…" có biểu tượng tải xuống.
  **2026-12-06, một phần:** đạt (chủ dự án, bản phát triển): hộp xuất gói. Còn lại: K15.
- [ ] Khoá giữa lúc gõ (review phase-5c-ui #1): gõ vài chữ rồi Ctrl+L ngay (trước 2 giây tự lưu), hoặc Win+L; mở khoá:
  đúng bài đó mở lại với đủ chữ vừa gõ. Huỷ một bài khác rồi khoá khi bài đó đang mở: mở khoá không có bài nào mở,
  không có dòng "bị hỏng". Tự động đã đạt: `LockDropsContentTest`, `MainViewModelReopenTest`.
  **2026-12-06, một phần:** đạt (chủ dự án): chữ gõ dở được giữ, mở khoá thì đúng bài đó mở lại (bản phát triển);
  Win+L khi đang soạn (bản portable). Còn lại: huỷ bài rồi khoá ngay (K16); khoá khi hộp "Huỷ bản nháp?" đang mở (K16b).
  Tự động (nhánh `fix/discard-during-lock`, 2026-12-06), `LockDropsContentTest`: huỷ rồi khoá ngay, cả khi khoá tới
  trước lúc outbox huỷ xong lẫn khi outbox đã huỷ mà màn hình chưa dọn (trước bản sửa: bài đã huỷ mở lại, hoặc chữ của
  nó quay lại editor kèm báo lỗi); huỷ gặp lỗi đĩa lúc khoá thì thử lại sau khi mở khoá, vẫn lỗi thì báo "Chưa huỷ
  được bài" và bài hiện lại trong danh sách; khoá khi hộp "Huỷ bản nháp?" đang mở (K16b). K16 và K16b vẫn kiểm tay.
- [ ] Giữ Enter (review phase-5c-ui #3), bàn phím thật, cả Enter chính lẫn Enter bàn phím số: (a) xuất gói xong, giữ
  Enter 3 giây: hộp "Đánh dấu đã gửi" chỉ hiện khi nhả phím; (b) trong hộp đó (ô xoá file gói bật), giữ rồi nhả Enter:
  không bài nào bị huỷ, file gói còn, tiêu điểm ở "Huỷ" (viền tiêu điểm thấy rõ); (c) "…" → "Huỷ bản nháp": Enter
  không huỷ; (d) giữ Enter trong ô nội dung rồi bấm chuột mở hộp xuất gói (đã gõ mật khẩu đạt): nhả Enter không mở hộp
  chọn nơi lưu. Tự động đã đạt: `DialogFrameTest`, `EnterGateTest`, `ExportFlowTest` (sự kiện phím giả lập).
  **2026-12-06, một phần:** đạt (chủ dự án, bản phát triển): (b) và (c), Enter chính: hộp không hoàn tác được không
  xác nhận khi giữ Enter. Còn lại: (a), (d) và Enter bàn phím số (K17).
- [ ] Hộp chọn file là hộp thoại **kiểu Windows 11** (thanh địa chỉ, ô tìm kiếm, khung Home/Gallery…), không phải
  kiểu cũ, trên **cả** bản phát triển (JBR) **và** bản portable (Temurin): "Thêm ảnh" (chọn nhiều ảnh, lọc "Ảnh") và
  "Chọn nơi lưu…" (tên mặc định `PrivateDiary-YYYYMMDD-HHmm.pdpkg`, hỏi trước khi ghi đè). Không có hộp thoại lỗi Java,
  không có lỗi "Can't get drawing surface lock". Khi hộp đang mở, cửa sổ app không bấm được nhưng vẫn vẽ (kéo hộp qua lại
  không để lại vệt). Bấm Win+L khi hộp đang mở: mở khoá lại, chọn file trong hộp cũ → không có gì được thêm.
  Tự động đã đạt: `WindowsFileDialogTest` (JBR qua `check`; Temurin qua `smokeTestInstalledApp`).
  **2026-12-06, một phần:** đạt (chủ dự án): hộp kiểu Windows 11 trên bản phát triển; trên bản portable mở lặp lại
  nhiều lần không lỗi. Còn lại, trên cả hai bản: "Chọn nơi lưu…" (K12); Win+L khi hộp đang mở và kéo hộp không để lại
  vệt (K13).
- [ ] Dải thông báo: chọn một file không phải ảnh → dải ở đáy vùng viết (trên thanh định dạng), tự ẩn sau 6 giây; rê
  chuột lên thì không ẩn; nút × đóng ngay.
  Chưa kiểm: K14.

### Lần kiểm thử giao diện desktop 2026-12-06

Anh kiểm giao diện phase 5c trên **bản phát triển** (`gradlew run`, JBR), `main` sau PR #33. Bản portable (Temurin) và
tỉ lệ 150 %/200 % chưa kiểm, nên các ô ở mục "Giao diện mới" phía trên chưa đánh dấu xong.

**ĐẠT:**
- Màn hình khoá và màn hình chính, cả sáng lẫn tối.
- Đổi chủ đề trong Cài đặt có hiệu lực ngay, và giữ nguyên sau khi khoá.
- Thanh tiêu đề Windows tối khi app tối.
- Giữ Enter ở hộp thoại không hoàn tác được ("Huỷ bản nháp", "Đánh dấu đã gửi" khi bật xoá file gói): không xác nhận.
- Khoá giữa lúc gõ: chữ gõ dở được giữ, mở khoá thì đúng bài đó mở lại.
- Thu cửa sổ hẹp: cột điều hướng thành dải icon; không kéo nhỏ hơn cửa sổ tối thiểu.
- Hộp xuất gói.
- Hộp chọn file kiểu Windows 11.

**CHƯA KIỂM:**
- "Theo Windows" tự đổi khi đổi chế độ sáng/tối trong Windows (không mở lại app).
- F11 chế độ tập trung.
- Các nút H, danh sách, trích dẫn của thanh định dạng.
- Dải thông báo lỗi.

**Lỗi tìm thấy, đã sửa trên nhánh `fix/desktop-ui-polish` (PR #34)** — anh kiểm lại trên bản phát triển của nhánh
đó, **ĐẠT 2026-12-06** cả 5 điểm:
- [x] Thanh trên của vùng viết: nhãn ngày hiện đủ ("Chủ Nhật, 6 tháng 12, 2026") khi còn chỗ; cửa sổ hẹp thì "CN, 6/12";
  chỉ bị cắt "…" khi cả dạng ngắn cũng không vừa. (2026-12-06, đạt)
- [x] Ctrl+N: gõ ngay tiêu đề bài mới mà không cần bấm chuột vào ô. Giới hạn đã chấp nhận: Ctrl+N lưu bài đang mở trước
  (vài ms); phím gõ trong khoảng đó có thể mất. (2026-12-06, đạt)
- [x] Đổi bài hoặc tạo bài mới khi đang cuộn xuống giữa một bài dài: bài mới mở ở đầu. (2026-12-06, đạt)
- [x] Nút xuất ở cột điều hướng ghi "Xuất gói" không bị cắt; rê chuột hiện "Xuất gói sang điện thoại (N)".
  (2026-12-06, đạt)
- [x] Hộp chọn file: modal (cửa sổ chính không nhận click khi hộp mở), hiện ở **góc trên-trái của cửa sổ app** (ngay dưới
  thanh tiêu đề) theo cách Windows tự đặt Common Item Dialog; khi app phóng to, góc đó là góc màn hình.
  `WindowsFileDialogTest` đo cùng kết quả trên `ComposeWindow` thật. Chủ repo quyết định **không** thêm mã Win32 để canh
  giữa. (2026-12-06, đạt)
- [x] Nút xác nhận "Huỷ bản nháp" và "Đánh dấu đã gửi" (khi bật xoá file gói) màu đỏ `danger`, chữ đọc rõ, cả sáng lẫn
  tối; bỏ chọn xoá file gói thì nút "Đánh dấu đã gửi" về màu tím. (2026-12-06, đạt)

### Lần kiểm thử bản portable 2026-12-06

Windows 11, máy SAMUELCRUZ. Anh kiểm tay trên **bản portable** `NhatKy-0.5.3-20261206-1003.zip` (JRE Temurin), build lúc
10:03, sau khi merge PR #34 (`8860bbc`, 09:59). Các ô ở trên đã đánh dấu theo đây; ô nào chỉ đạt một phần thì phần còn
lại nằm trong bảng kiểm tay bên dưới.

**ĐẠT:**
- Cài không cần quyền admin, không có hộp thoại SmartScreen.
- Mở app lần thứ hai: báo đang chạy ở cửa sổ khác.
- Snipping Tool chụp và quay video: cửa sổ app ra đen.
- `Win+L`; gập máy/ngủ; màn hình tự tắt: mở lại thì app đã khoá.
- Mật khẩu gõ Telex có dấu.
- Kéo thả ảnh.
- Hộp chọn file kiểu Windows 11, mở lặp lại nhiều lần.
- "Theo Windows" đổi ngay khi đổi chế độ sáng/tối của Windows, kể cả thanh tiêu đề.
- F11.
- Nút H, danh sách, danh sách việc, trích dẫn bật/tắt.
- Liên kết `https://` và `file:` hỏi trước khi mở; `file:` không tự chạy.

**Phân loại các ô còn trống (quyết định của chủ dự án, 2026-12-06):**
- Không áp dụng: hộp chọn file khi chụp màn hình (SPEC 5.5: hộp chọn file không được chặn chụp, chỉ hiện tên file).
- Dời sang Giai đoạn 7 (`docs/BACKLOG.md`): Narrator đọc tên 5 pha trăng; tỉ lệ màn hình 200 %.
- Đạt, kiểm bằng mắt trên bản phát triển 2026-12-06: màu theo bảng token (chưa đo từng mã màu; độ tương phản có test
  tự động) và font.
- Còn lại: bảng kiểm tay dưới đây. Tag `phase-5c` gắn ở `8860bbc` (hoặc commit code sau đó nếu phải sửa thêm) khi mọi
  dòng của bảng đạt và việc review lại các bản sửa #1–#5 (`docs/reviews/phase-5c-ui.md`) đạt.

### Bảng kiểm tay còn lại cho phase 5c

Cột "Bản": **portable** = bản đã cài, mở từ Start Menu, dữ liệu thật ở `%LOCALAPPDATA%\PrivateDiary`; **phát triển** =
`gradlew run` trong repo, dữ liệu thử ở `%LOCALAPPDATA%\PrivateDiary-dev`. Mục chỉ là giao diện Compose (cùng code ở cả
hai bản, chỉ khác JRE) thì kiểm trên bản portable, vì đó là bản dùng thật. **Ngoại lệ, kiểm trên cả hai bản** vì đi qua
AWT/native nên có thể khác nhau giữa JBR (bản phát triển) và Temurin (bản portable): hộp chọn file, kéo thả ảnh,
clipboard, thanh tiêu đề sáng/tối (DWM); cùng với đếm lùi (K24). Bước nào huỷ bài hoặc xoá file thì làm trên bản phát
triển. Trên bản portable chỉ thao tác với **bài thử** tạo riêng cho lần kiểm này, không đụng bài thật. (Quyết định của
chủ dự án, 2026-12-06.)

Lệnh chạy bản phát triển (cmd, trong thư mục repo): `set JAVA_HOME=D:\dev\android-sdk\jbr` rồi
`gradlew.bat :desktopApp:run` (thêm `-Dprivatediary.dev.allowCapture=true` nếu cần chụp màn hình để ghi lại).

Ghi kết quả vào cột cuối (đạt / lỗi + mô tả, kèm ngày), rồi đánh dấu ô tương ứng ở trên.

| # | Ô gốc | Bản | Cách làm | Kết quả mong đợi | Kết quả |
|---|---|---|---|---|---|
| K1 | Sáng/tối | cả hai | (a) Cài đặt → Giao diện → Tối. Thoát hẳn app, mở lại (portable: từ Start Menu; phát triển: chạy lại lệnh). Làm lại với Sáng, rồi để lại "Theo Windows". (b) Chỉ bản phát triển (bản portable đã đạt 2026-12-06): ở "Theo Windows", đổi Windows Settings → Personalization → Colors → "Choose your mode" giữa Light và Dark. | (a) Màn hình khoá và thanh tiêu đề vẽ ngay đúng chủ đề đã chọn, không chớp sang chủ đề khác. (b) App và thanh tiêu đề đổi ngay, không cần mở lại app. | |
| K2 | Tỉ lệ 150 % (đầu mục "Giao diện mới") | portable | Settings → System → Display → Scale: 150 %. Xem màn hình khoá, màn hình viết (cửa sổ phóng to và thu nhỏ tối đa), hộp xuất gói, Cài đặt. Trả tỉ lệ về như cũ. | Chữ và icon sắc nét; không chữ nào bị cắt hay chồng lên nhau; cửa sổ nhỏ nhất vẫn dùng được. | |
| K3 | Màn hình khoá | portable | Mở app (Ctrl+L nếu đang mở). Gõ ngay không bấm chuột; bấm con mắt; gõ sai một lần. Bật rồi tắt "Nhớ mật khẩu trên tài khoản Windows này" trong Cài đặt, khoá lại mỗi lần. | Icon có bóng; "Nhật Ký" font Lora lớn; ô mật khẩu nhận chữ ngay; con mắt hiện/ẩn mật khẩu; dòng báo sai màu đỏ ngay dưới ô; "hoặc" + "Mở bằng tài khoản Windows" (icon người kèm khiên) chỉ có khi bật nhớ mật khẩu; hai dòng chân trang. | |
| K4 | Thiết lập lần đầu | phát triển | Thoát app. Đổi tên `%LOCALAPPDATA%\PrivateDiary-dev` thành `PrivateDiary-dev.bak`. Chạy bản phát triển **không cờ** (làm cùng K23). Gõ dần một mật khẩu từ yếu đến mạnh. Xong: thoát, xoá thư mục `PrivateDiary-dev` mới, đổi tên `.bak` về như cũ. | Cột form cùng bề rộng với màn hình khoá; cảnh báo không có recovery key nằm trong khung nền đỏ nhạt; thanh 4 vạch kèm chữ Yếu / Trung bình / Mạnh / Rất mạnh đổi theo mật khẩu. | |
| K5 | Màn hình viết | portable | Phóng to cửa sổ. Tạo 2 bài thử, đổi ngày một bài sang tháng trước. Rê chuột lên thẻ bài. Thu cửa sổ hẹp, rê chuột lên các icon. Chuyển một bài thử sang "Sẵn sàng gửi", rồi về Nháp. | Ba cột: điều hướng / danh sách / soạn thảo; thẻ bài nhóm theo tháng, rê chuột thì đổi nền; tooltip của dải icon hiện bên phải, không che nút; có bài sẵn sàng thì huy hiệu số màu vàng, không có thì nút xuất mờ; "Đánh dấu đã gửi" không hiện khi chưa xuất. | |
| K6 | Thanh trên | portable | Trên bài thử: bấm nút ngày; bấm Nháp / Sẵn sàng gửi; gõ vài chữ; bấm sao; bấm con mắt; "…" → "Huỷ bản nháp" rồi bấm **Huỷ**. | Lịch chọn ngày mở ra; nút đang chọn của nhóm Nháp \| Sẵn sàng gửi nổi lên; "✓ Đã lưu · N từ" cập nhật; sao vàng khi yêu thích; con mắt bật/tắt xem trước; "Huỷ bản nháp" hỏi lại, bấm Huỷ thì bài còn nguyên. | |
| K7 | 5 pha trăng | portable | Trên bài thử: bấm lần lượt 5 mức tâm trạng, rồi bấm lại mức đang chọn. | Hình: trăng non chỉ viền → lưỡi liềm → bán nguyệt → khuyết lồi → tròn; mức đang chọn có viền và màu vàng; bấm lại thì bỏ chọn. (Narrator: Giai đoạn 7.) | |
| K8 | Thanh định dạng | portable | Bài thử dài hơn một màn hình, cuộn tới cuối. Rê chuột lên từng nút. Đặt con trỏ giữa một dòng, bấm H rồi gõ tiếp ngay. | Thanh nổi giữa đáy, có bóng, không che dòng cuối khi đã cuộn hết; tooltip có tên nút (B, I kèm Ctrl+B / Ctrl+I); sau khi bấm nút, con trỏ vẫn ở chỗ cũ, chữ gõ tiếp vào đúng chỗ đó. | |
| K9 | Ảnh và tag | portable | Bài thử: thêm 4–5 ảnh; rê chuột lên một ảnh; thêm 2 tag; bấm Tab đi qua ảnh và tag. | Ảnh thu nhỏ cùng cỡ, nằm cạnh nhau, hết chỗ thì xuống dòng; ô "Thêm ảnh" viền đứt; rê chuột lên ảnh hiện "Bỏ"; Tab tới "Bỏ" và dấu × của tag thì chúng hiện ra, kèm viền tiêu điểm rõ; tag là viên thuốc tím nhạt; "+ Thêm tag" viền đứt. | |
| K10 | Ảnh (chụp bằng điện thoại) | portable | Chép 2–3 ảnh **dọc** chụp bằng điện thoại (có vị trí GPS) sang laptop, kéo thả vào bài thử. | Ảnh thu nhỏ đứng như trên điện thoại, không bị xoay ngang. (Bỏ EXIF/GPS đã kiểm bằng lệnh 2026-12-05.) | |
| K11 | Thêm ảnh bằng nút và kéo thả | phát triển | Kéo 2–3 ảnh từ Explorer vào khung soạn thảo. | Ảnh thu nhỏ hiện ra; không có hộp thoại lỗi Java. | |
| K12 | Thêm ảnh…; Hộp chọn file | cả hai | Bài thử → Sẵn sàng gửi. Xuất gói, gõ mật khẩu chuyển giao mạnh, bấm "Chọn nơi lưu…", lưu vào một thư mục thử. Không bấm "Đánh dấu đã gửi". Xuất lại ngay vào cùng thư mục, cùng tên (trong cùng phút), đồng ý thay thế. Xong xoá thư mục thử. | Hộp kiểu Windows 11; tên mặc định `PrivateDiary-YYYYMMDD-HHmm.pdpkg`; lần hai Windows hỏi trước khi thay file; đồng ý thì app báo file đã có và **không** ghi đè (review phase-5c-ui, mục "Đường dẫn file được chọn"); không có hộp lỗi Java. | |
| K13 | Hộp chọn file | cả hai | Bấm "Thêm ảnh"; kéo hộp qua lại trên cửa sổ app. Khi hộp đang mở, bấm Win+L; đăng nhập Windows, mở khoá app; trong hộp cũ chọn một ảnh, bấm Open. | Kéo hộp không để lại vệt trên cửa sổ app; sau khi mở khoá, không có ảnh nào được thêm. | |
| K14 | Dải thông báo | portable | Tạo `thu.txt` có vài chữ, đổi tên thành `thu.jpg`, kéo thả vào bài thử (3 lần): lần 1 để yên; lần 2 rê chuột lên dải và giữ hơn 6 giây; lần 3 bấm ×. | Dải "Có file không phải ảnh hoặc ảnh bị hỏng." ở đáy vùng viết, trên thanh định dạng; lần 1 tự ẩn sau khoảng 6 giây; lần 2 không ẩn khi chuột còn trên dải; lần 3 đóng ngay; app vẫn chạy. | |
| K15 | Hộp thoại | portable | Mở lần lượt Xuất gói, Huỷ bản nháp, Cài đặt (và Đánh dấu đã gửi ở K18); ở mỗi hộp bấm Esc. Ở Xuất gói: gõ mật khẩu đạt, nhấn Enter và nhả. | Lớp phủ tối cả cửa sổ; khung bo góc có bóng; ô biểu tượng tròn cạnh tiêu đề; Esc = Huỷ; Enter chỉ chạy khi **nhả** phím và chỉ khi nút chính đang bật. Xuất gói: danh sách bài (ngày font Lora, tiêu đề, "N từ · N ảnh"), khung lưu ý nền tím nhạt có khiên, nút "Chọn nơi lưu…" có biểu tượng tải xuống. | |
| K16 | Khoá giữa lúc gõ (phần sau) | phát triển | Mở một bài thử, gõ thêm vài chữ, rồi ngay (trước 2 giây tự lưu) "…" → "Huỷ bản nháp" → xác nhận, và bấm Ctrl+L ngay sau đó. Mở khoá. Khoá và mở khoá thêm một lần. | Sau khi mở khoá: editor trống, không có bài nào được mở, không có thông báo lỗi hay dòng "bị hỏng"; bài vừa huỷ **không** xuất hiện lại trong danh sách, kể cả sau lần khoá/mở khoá thứ hai (bước lưu lúc khoá không được tạo lại bài đã huỷ). | |
| K16b | Khoá giữa lúc gõ | portable | Mở một bài thử, gõ thêm vài chữ, "…" → "Huỷ bản nháp"; khi hộp "Huỷ bản nháp?" đang mở, bấm Ctrl+L (nếu hộp giữ phím thì dùng Win+L). Mở khoá. | Sau khi mở khoá: hộp "Huỷ bản nháp?" không còn; bài thử vẫn còn nguyên trong danh sách và mở lại với đủ chữ vừa gõ. | |
| K16c | Khoá giữa lúc gõ | phát triển | Có 2 bài thử Sẵn sàng. Xuất gói ra một thư mục, mở "Đánh dấu đã gửi", để nguyên các ô (có xoá file gói), xác nhận và bấm Ctrl+L ngay sau đó. Mở khoá. Khoá và mở khoá thêm một lần. | Sau khi mở khoá: hai bài thử không còn trong danh sách, kể cả sau lần khoá/mở khoá thứ hai; file `.pdpkg` vừa xuất đã bị xoá; không có thông báo lỗi. JVM: `ExportMarkSentLockTest`. | |
| K16d | Khoá giữa lúc gõ | phát triển | Bài thử có 2 ảnh. Rê chuột lên một ảnh, bấm "Bỏ" và bấm Ctrl+L ngay sau đó. Mở khoá. Khoá và mở khoá thêm một lần. | Ảnh biến mất ngay khi bấm "Bỏ"; sau khi mở khoá bài thử mở lại chỉ còn 1 ảnh, kể cả sau lần khoá/mở khoá thứ hai; không có thông báo lỗi. JVM: `MainScreenSlotTest`. | |
| K17 | Giữ Enter | portable | Dùng bài thử, cả Enter chính lẫn Enter bàn phím số: (a) xuất gói xong, giữ Enter 3 giây rồi nhả; (b) trong hộp "Đánh dấu đã gửi" (ô xoá file gói bật), giữ rồi nhả Enter; (c) "…" → "Huỷ bản nháp", giữ rồi nhả Enter; (d) giữ Enter trong ô nội dung, trong lúc giữ bấm chuột mở hộp xuất gói (đã gõ mật khẩu đạt), rồi nhả. | (a) Hộp "Đánh dấu đã gửi" chỉ hiện khi nhả phím; (b) không bài nào bị huỷ, file gói còn, tiêu điểm ở "Huỷ"; (c) bài không bị huỷ; (d) không mở hộp chọn nơi lưu. | |
| K18 | Xuất gói | phát triển | Có 1 bài thử Sẵn sàng. Xuất gói ra một thư mục, mở "Đánh dấu đã gửi", để nguyên các ô, xác nhận. | Hộp liệt kê đúng bài đã xuất; ô "Xoá luôn file gói" bật sẵn; nút xác nhận màu đỏ; sau khi xác nhận, bài biến mất khỏi danh sách và file `.pdpkg` không còn trong thư mục. | |
| K19 | Cài đặt | phát triển | Cài đặt → Đổi mật khẩu: gõ **sai** mật khẩu hiện tại, mật khẩu mới hợp lệ. Đóng hộp, Ctrl+L, mở bằng mật khẩu cũ. | Báo sai mật khẩu, không đổi gì; mở khoá bằng mật khẩu cũ được. | |
| K20 | Cảnh báo OneDrive | phát triển | Mở cmd mới trong thư mục repo: `set OneDrive=%LOCALAPPDATA%`, `set JAVA_HOME=D:\dev\android-sdk\jbr`, `gradlew.bat :desktopApp:run`. Bấm "Thoát". Chạy lại, bấm "Tôi hiểu, tiếp tục". Chạy lại lần ba. Không thấy cảnh báo thì `gradlew.bat --stop` rồi chạy lại. | Màn hình cảnh báo hiện tên thư mục dữ liệu; "Thoát" đóng app; "Tôi hiểu, tiếp tục" đi tiếp; lần ba cảnh báo hiện lại. | |
| K21 | Ghi màn hình | portable | Ở màn hình viết, `Win+Alt+R` (Xbox Game Bar), quay khoảng 10 giây, `Win+Alt+R` để dừng; mở video trong `Videos\Captures`. Xoá video sau khi xem. | Vùng cửa sổ app đen hoặc trống trong video. | |
| K22 | Snipping Tool | portable | `Win+Shift+S` chụp toàn màn hình ở: màn hình khoá, màn hình viết, hộp xuất gói, lịch chọn ngày, Cài đặt. (Màn hình thiết lập: chụp trong K4.) | Mỗi ảnh: cửa sổ app ra vùng đen hoặc trống. | |
| K23 | Bản phát triển cho phép chụp | phát triển | Chạy bản phát triển **không** có `-Dprivatediary.dev.allowCapture=true` (làm cùng K4); `Win+Shift+S`. | Không có dòng đỏ "BẢN PHÁT TRIỂN — chặn chụp màn hình đang TẮT"; ảnh chụp cửa sổ app ra vùng đen hoặc trống. | |
| K24 | Đếm lùi sau `fix/desktop-lock-ux` | cả hai | Màn hình khoá: gõ sai mật khẩu 5 lần. Cài đặt → Đổi mật khẩu, và bật "Nhớ mật khẩu…": gõ sai mật khẩu hiện tại 5 lần. Trong mọi ô mật khẩu: gõ, xoá hết bằng Backspace, bấm Ctrl+Z, Ctrl+Y, Ctrl+Shift+Z. | Đếm lùi 30 giây hiện **ngay** sau lần sai thứ 5, ô và nút bị vô hiệu; hết giờ thì thử lại được; ô mật khẩu vẫn trống sau mọi phím hoàn tác / làm lại. | |
| K25 | Clipboard | cả hai (bản phát triển: chỉ phần chữ của Notepad; phần còn lại đã đạt 2026-12-05) | Bật `Win+V`. Copy một đoạn trong bài thử, dán vào Notepad, mở `Win+V`. Copy trong app, chờ hơn 60 giây, dán vào Notepad. Copy trong app, rồi copy một chữ ở Notepad, chờ hơn 60 giây, dán. Copy trong app rồi Ctrl+L, dán. Ô mật khẩu: Ctrl+C / Ctrl+X. | Dán lần đầu được, đoạn đó không có trong `Win+V`; sau 60 giây clipboard trống; chữ của Notepad vẫn còn sau 60 giây; sau Ctrl+L clipboard trống; ô mật khẩu không copy / cut được. | |
| K26 | Cập nhật | portable | Xem cách build bản mới hơn ngay dưới bảng. | Script in "Đã cài Nhật Ký 0.5.4 …"; `%LOCALAPPDATA%\Programs\NhatKy` có `0.5.3` và `0.5.4`; shortcut (Properties → Target) trỏ `…\0.5.4\runtime\bin\javaw.exe`; mở khoá bằng mật khẩu đang dùng, mọi bản nháp còn đủ, mở được, ảnh hiện. | |
| K27 | Gỡ | portable | Làm sau K26. Đóng app. Trong PowerShell: `powershell -NoProfile -ExecutionPolicy Bypass -File "$env:LOCALAPPDATA\Programs\NhatKy\0.5.4\uninstall.ps1"`. Khi được hỏi về dữ liệu: chỉ bấm **Enter** (không gõ `XOÁ`). Rồi cài lại bằng `install.ps1` trong thư mục giải nén của K26 và mở app. | Shortcut và thư mục `Programs\NhatKy` biến mất; `%LOCALAPPDATA%\PrivateDiary` còn nguyên; cài lại xong, mở khoá thấy đủ bản nháp. | |
| K28 | Bộ đếm bị chương trình khác giữ (`fix/attempts-file-busy`) | phát triển | Khoá app. Trong PowerShell giữ file đếm, chỉ cho đọc chung: `$f = [System.IO.File]::Open("$env:LOCALAPPDATA\PrivateDiary-dev\attempts.json", 'Open', 'Read', 'Read')`. Mở khoá bằng mật khẩu **đúng**. Sau đó `$f.Close()` và mở khoá lại. Làm thêm một lần với mật khẩu **sai** khi file đang bị giữ. | Khi file bị giữ: nút ở "Đang mở…" khoảng 2 giây, rồi hiện "Một chương trình khác đang mở tệp của Nhật Ký. Hãy đóng chương trình đó rồi thử lại."; ô mật khẩu và nút dùng được ngay; app **vẫn khoá**; `attempts.json` không đổi. Sau `$f.Close()`: mở khoá được, `attempts.json` là `{"failures":0}`. JVM: `LockViewModelTest`, `DesktopVaultTest`. | |

**K26: build một bản portable mới hơn để cài đè.** `install.ps1` lấy phiên bản từ `version.txt`; bản build hiện tại là
`0.5.3`, nên cần build ra phiên bản cao hơn:

1. Trên bản đang cài, ghi lại tiêu đề vài bản nháp thật (để so sau khi cập nhật). Đóng app.
2. Trong repo, sửa **tạm** `desktopApp/build.gradle.kts`: `val appVersion = "0.5.3"` → `val appVersion = "0.5.4"`. Không
   commit thay đổi này.
3. Build: `powershell -NoProfile -ExecutionPolicy Bypass -File tool\build_portable.ps1`. Script in đường dẫn
   `build\desktop\NhatKy-0.5.4-<yyyyMMdd-HHmm>.zip` và SHA-256.
4. Hoàn tác bước 2: `git checkout -- desktopApp/build.gradle.kts` (`git status` sạch).
5. Giải nén zip, mở PowerShell trong thư mục `NhatKy-0.5.4` vừa giải nén:
   `powershell -NoProfile -ExecutionPolicy Bypass -File install.ps1`.
6. Mở "Nhật Ký" từ Start Menu, mở khoá, so với danh sách ở bước 1.

`install.ps1` chỉ giữ bản vừa cài và một bản liền trước, nên thư mục `0.5.4` thử có thể để nguyên. Lần nâng phiên bản
thật sau này cài đè lên nó bình thường (cài cùng phiên bản thì script xoá thư mục cũ rồi chép lại).

### Chặn chụp màn hình (SPEC 5.5, 9.2)

- [ ] Snipping Tool (`Win+Shift+S`) và `PrtScn`: cửa sổ app ra vùng trống/đen trong ảnh chụp, ở mọi màn hình (thiết
  lập, khoá, chính, hộp thoại xuất gói, date picker, cài đặt).
  **2026-12-05, một phần:** đạt (Claude, bản portable 0.5.3): cửa sổ không xuất hiện trong ảnh chụp màn hình. **Không áp dụng:** `PrtScn` từng màn hình (máy có 1 màn hình). Chưa ghi nhận riêng từng màn hình của app (thiết lập, khoá, chính, hộp thoại xuất gói, date picker, cài đặt).
  **2026-12-06, thêm một phần:** đạt (chủ dự án, bản portable): Snipping Tool chụp ra đen. Còn lại: chụp riêng từng
  màn hình (K22).
- [ ] Ghi màn hình (Snipping Tool ghi video, Xbox Game Bar `Win+Alt+R`) và chia sẻ màn hình Teams/Zoom/Meet: không thấy
  nội dung app.
  **2026-12-05, một phần:** **Không áp dụng:** chia sẻ màn hình Teams/Zoom/Meet (cùng cơ chế `WDA_EXCLUDEFROMCAPTURE`, đã kiểm bằng ảnh chụp). Chưa kiểm: Snipping Tool ghi video, Xbox Game Bar `Win+Alt+R`.
  **2026-12-06, thêm một phần:** đạt (chủ dự án, bản portable): Snipping Tool quay video ra đen. Còn lại: Xbox Game Bar
  (K21).
- [x] Hộp thoại chọn file của Windows (thêm ảnh, chọn nơi lưu gói) chỉ hiện tên file; ghi lại nó có bị che hay không.
  **Không áp dụng (quyết định của chủ dự án, 2026-12-06):** SPEC 5.5 đã chấp nhận hộp chọn file **không** được chặn
  chụp, vì nó chỉ hiện tên file, không có nội dung nhật ký.

- [ ] Bản phát triển cho phép chụp (chỉ để kiểm thử giao diện): `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :desktopApp:run -Dprivatediary.dev.allowCapture=true"`:
  dòng đỏ "BẢN PHÁT TRIỂN — chặn chụp màn hình đang TẮT" ở trên cùng mọi màn hình, và Snipping Tool chụp thấy cửa sổ.
  Chạy lại không có cờ: không có dòng đỏ, ảnh chụp ra vùng trống/đen. Bản portable cài thật thì không bao giờ có dòng đỏ.
  Cả hai lần `gradlew run` dùng `%LOCALAPPDATA%\PrivateDiary-dev` (lần đầu hiện màn hình thiết lập mới); thư mục
  `%LOCALAPPDATA%\PrivateDiary` của bản đã cài không đổi (xem ngày sửa của các file trong đó).
  **2026-12-05, một phần:** đạt (Claude (bản phát triển), `PrivateDiary-dev`): dòng "BẢN PHÁT TRIỂN — chặn chụp màn hình đang TẮT", ảnh chụp thấy cửa sổ. Đạt (Claude, lệnh): bản phát triển chạy hơn 2 phút không tạo/sửa file nào trong `%LOCALAPPDATA%\PrivateDiary` (thời gian sửa, kích thước, SHA-256 của cả 6 mục giữ nguyên). Chưa kiểm: chạy không có cờ (không có dòng đỏ, ảnh ra vùng trống) (K23).

### Tự khoá (SPEC 5.5, 9.2)

- [x] `Win+L` khi đang soạn: mở khoá Windows thì app đang ở màn hình khoá, không còn nội dung; mở khoá app thì chữ vừa
  gõ vẫn còn.
  **2026-12-05, một phần:** đạt (chủ dự án (bằng tay)): `Win+L` rồi mở lại, app đã khoá. Chưa ghi nhận: chữ vừa gõ còn sau khi mở khoá app.
  **Đạt 2026-12-06** (chủ dự án): `Win+L` trên bản portable; chữ gõ dở còn nguyên sau khi mở khoá (bản phát triển,
  "Khoá giữa lúc gõ").
- [x] Start → Sleep (và gập máy nếu laptop dùng Modern Standby): mở lại thì app đã khoá.
  **Đạt 2026-12-06** (chủ dự án, bản portable): gập máy và ngủ.
- [x] Để màn hình tự tắt (Settings → Power → Screen) khi app mở: bật lại thì app đã khoá.
  **Đạt 2026-12-06** (chủ dự án, bản portable).
- [x] Rảnh 5 phút không chạm phím/chuột: app tự khoá.
  — đạt 2026-12-05 (chủ dự án (bằng tay)).
- [ ] Sau bản sửa `fix/desktop-lock-ux` (2026-12-05), trên bản phát triển và bản portable: sai mật khẩu lần thứ 5 ở
  màn hình khoá thì đếm lùi 30 giây hiện **ngay**, ô và nút bị vô hiệu (trước đó chỉ hiện ở lần thử thứ 6); cũng vậy ở
  "Đổi mật khẩu" và "Nhớ mật khẩu…". Trong mọi ô mật khẩu: gõ, tự xoá hết, `Ctrl+Z` / `Ctrl+Y` / `Ctrl+Shift+Z`:
  ô vẫn trống (trước đó `Ctrl+Z` khôi phục được). JVM: `LockUxTest`, `DesktopVaultTest`,
  `DesktopVaultWindowsAccountTest`.
  Chưa kiểm: K24.

### Clipboard (SPEC 5.5, 9.2)

Clipboard đi qua native nên phải đạt trên cả hai bản (quyết định của chủ dự án, 2026-12-06). Các ô đã đánh dấu dưới đây
mới đạt trên bản phát triển; phần bản portable ở bảng kiểm tay, K25.

- [x] Bật Clipboard history (`Win+V`). Copy một đoạn trong app (`Ctrl+C`) rồi dán vào Notepad: dán được; mở `Win+V`:
  đoạn đó **không** có trong lịch sử.
  **Đạt 2026-12-05** (Claude (bản phát triển)): đoạn copy từ app không vào lịch sử `Win+V`.
- [x] Nếu bật "Sync across devices": đoạn copy từ app không xuất hiện trên máy khác.
  **Không áp dụng (2026-12-05):** cần một máy thứ hai. `WindowsClipboardTest` ("a copy carries the text and the history and cloud exclusion formats") kiểm mỗi lần copy có `CanUploadToCloudClipboard = 0`.
- [ ] Copy trong app, chờ 60 giây, dán vào Notepad: không còn gì. Copy trong app, rồi copy một chữ ở Notepad, chờ 60
  giây: chữ của Notepad vẫn còn.
  **2026-12-05, một phần:** đạt (Claude (bản phát triển)): clipboard tự xoá sau 60 giây. Chưa ghi nhận riêng: copy ở Notepad sau đó thì chữ của Notepad vẫn còn sau 60 giây (đã có `WindowsClipboardTest` "something copied since is never cleared"). Còn lại: K25.
- [x] Copy trong app rồi bấm `Ctrl+L`: clipboard bị xoá ngay.
  **Đạt 2026-12-05** (Claude (bản phát triển)).
- [x] Ô mật khẩu: không copy/cut được; sau khi bấm Mở khoá, ô trống và `Ctrl+Z` không đưa mật khẩu về.
  **Đạt 2026-12-05** (Claude (bản phát triển)): ô mật khẩu chặn `Ctrl+C`/`Ctrl+X`; `Ctrl+Z` không khôi phục sau khi app xoá ô. Lỗi thấy khi kiểm: người dùng tự xoá ô thì `Ctrl+Z` vẫn khôi phục được; sửa ở nhánh `fix/desktop-lock-ux` (tắt hẳn hoàn tác/làm lại trong mọi ô mật khẩu).

### DLL trong thư mục app (`fix/desktop-native-libraries`, 0.5.4, 2026-12-17)

- [ ] Khi Windows không chặn DLL: cài 0.5.4, mở app từ shortcut, mở khoá, viết và xuất gói. Trong lúc app chạy, `%TEMP%` không có thư mục
  `resource-loader*` hay `jna*.dll` mới. Chạy `smokeTestInstalledApp`.
- [ ] Khi Windows đang chặn: app báo gì khi mở? Ghi lại (dự đoán: không mở được; xem có câu nào cho người dùng không).

### Cài, cập nhật, gỡ bản portable (SPEC 5.6) — anh tự làm

MSI đã bỏ: Smart App Control chặn DLL custom action chưa ký của jpackage (lỗi 1723). Đã kiểm chứng tự động khi Smart
App Control bật (2026-12-04): cài vào thư mục tạm, 44 test end-to-end trên JRE của bản cài, cửa sổ có
`WDA_EXCLUDEFROMCAPTURE`, log CodeIntegrity không có sự kiện chặn nào. Các bước dưới đây là cài thật, bằng tay.

1. Build: `powershell -NoProfile -ExecutionPolicy Bypass -File tool\build_portable.ps1`. Ghi lại đường dẫn zip và
   SHA-256 in ra.
2. Giải nén zip vào một thư mục bất kỳ (ví dụ `Downloads`), mở PowerShell trong thư mục `NhatKy-<phiên bản>` vừa giải nén:
   `powershell -NoProfile -ExecutionPolicy Bypass -File install.ps1`

- [x] Cài không cần quyền admin, không có hộp thoại Smart App Control / SmartScreen; script in "Đã cài Nhật Ký …".
  **Đạt 2026-12-06** (chủ dự án, bản portable `NhatKy-0.5.3-20261206-1003.zip`).
- [x] Start Menu có shortcut **"Nhật Ký"** (đúng dấu), icon là icon của app (không phải icon Java). Chuột phải →
  Properties: Target là `…\Programs\NhatKy\<phiên bản>\runtime\bin\javaw.exe` và có đủ 6 cờ `-XX:`
  (`+DisableAttachMechanism`, `-HeapDumpOnOutOfMemoryError`, `+SuppressFatalErrorMessage`, `ErrorFile=NUL`,
  `-CreateCoredumpOnCrash`, `-UsePerfData`).
  **Đạt 2026-12-05:** Claude (bản portable 0.5.3): shortcut "Nhật Ký" trong Start Menu, icon riêng trên taskbar. Claude (lệnh): Target `C:\Users\Sammy\AppData\Local\Programs\NhatKy\0.5.3\runtime\bin\javaw.exe`, đủ 6 cờ `-XX:`, không có `privatediary.dev.*`.
- [ ] Mở app từ shortcut: tiêu đề cửa sổ "Nhật Ký"; chạy các mục "Giao diện", "Chặn chụp màn hình", "Tự khoá",
  "Clipboard" ở trên **trên bản cài này** (không phải `gradlew run`).
  **2026-12-05, một phần:** đạt (Claude (bản portable 0.5.3)): chặn chụp màn hình trên bản cài. Các mục "Giao diện", "Tự khoá", "Clipboard" chưa chạy lại trên bản cài (trừ `Win+L`, tự khoá 5 phút, thêm ảnh do chủ dự án thử).
  **2026-12-06, thêm một phần:** đạt (chủ dự án, bản portable): mọi mục "Tự khoá" trừ đếm lùi sau bản sửa
  `fix/desktop-lock-ux`; các mục "Giao diện" và chặn chụp ghi ở từng ô phía trên. Còn lại: các dòng "portable" của
  bảng kiểm tay, nhất là Clipboard (K25) và đếm lùi (K24).
- [x] Khi app đang chạy: `D:\dev\jdk-temurin-25\bin\jcmd.exe -l` không liệt kê nó; không có file `hsperfdata_*` mới
  cho tiến trình này trong `%TEMP%`.
  **Đạt 2026-12-05** (Claude, lệnh, bản portable build từ `main` 65ad0a1 cài vào thư mục tạm): `jcmd -l` không liệt kê app (chỉ Gradle daemon và Kotlin daemon); không có file `hsperfdata_Sammy\<pid app>`.
- [x] Sau khi dùng thử, Event Viewer → Applications and Services Logs → Microsoft → Windows → CodeIntegrity →
  Operational: không có sự kiện 3077/3033/3118 nào nhắc tới `NhatKy`, `javaw.exe`, `jnidispatch`, `libsodium`, `skiko`.
  **Đạt 2026-12-05** (Claude, lệnh): log CodeIntegrity/Operational 631 sự kiện (2026-10-18 → 2026-12-05); chỉ 2 sự kiện nhắc tới app, đều 2026-12-04 18:36, chặn `NhatKy.exe` chưa ký của jpackage ở lần thử MSI; từ khi cài bản portable (2026-12-04 22:34) không có sự kiện nào liên quan app.
- [x] Chạy `install.ps1` lần nữa khi app đang mở: script từ chối ("đang chạy"). Đóng app rồi chạy lại: cài được.
  **Đạt 2026-12-05** (Claude, lệnh, thư mục cài tạm): khi app đang chạy, `install.ps1` thoát mã 1 với "Nhật Ký đang chạy. Đóng app rồi chạy lại lệnh cài."; tắt app rồi cài (bản 0.5.4) được.
- [ ] Cập nhật: build lại với `appVersion` cao hơn (hoặc thử bằng cách đổi `version.txt` trong thư mục giải nén thành
  ví dụ `0.5.4`), chạy `install.ps1`: có thư mục `…\Programs\NhatKy\0.5.4`, shortcut trỏ sang bản mới, bản cũ
  `0.5.3` vẫn còn (chỉ giữ một bản cũ); bản nháp vẫn mở được; `%LOCALAPPDATA%\PrivateDiary` không đổi.
  **2026-12-05, một phần** (Claude, lệnh, thư mục cài tạm, `version.txt` đổi thành 0.5.4): có `…\NhatKy\0.5.4`, `0.5.3` vẫn còn, shortcut trỏ sang `0.5.4\runtime\bin\javaw.exe`; `%LOCALAPPDATA%\PrivateDiary` thật không đổi. Chưa kiểm: bản nháp vẫn mở được sau khi cập nhật (thư mục dữ liệu tạm chưa có bản nháp) (K26).
- [ ] Gỡ: `powershell -NoProfile -ExecutionPolicy Bypass -File "%LOCALAPPDATA%\Programs\NhatKy\<phiên bản>\uninstall.ps1"`:
  shortcut và thư mục `Programs\NhatKy` biến mất; script hỏi riêng về dữ liệu: **Enter** thì dữ liệu còn nguyên (mở
  lại sau khi cài lại vẫn thấy bản nháp). Chỉ thử gõ `XOÁ` khi không có bản nháp thật.
  **2026-12-05, một phần** (Claude, lệnh, thư mục cài tạm, `uninstall.ps1 -KeepData`): thư mục app và shortcut biến mất ("Đã gỡ Nhật Ký (thư mục app và shortcut)."), thư mục dữ liệu giữ nguyên. Chưa kiểm: câu hỏi tương tác (Enter giữ dữ liệu) và cài lại thì thấy bản nháp (K27).
