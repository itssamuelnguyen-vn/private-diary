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

**Rào chắn khi điều khiển máy bằng adb** (chủ dự án, 2026-12-18; CLAUDE.md): bật Không làm phiền suốt buổi; trước mỗi chuỗi
`input text` hay chạm theo toạ độ, kiểm `adb shell dumpsys window | grep mCurrentFocus` là app Nhật Ký bản debug/benchmark
hoặc đúng màn hệ thống dự kiến (camera, Photo Picker, hộp chọn file), sai thì dừng, không gõ. Bước nào viết được thành test
UI Automator trong APK test thì viết thành test trước buổi.

## Kết quả kiểm trước khi phát hành 1.0 (tóm tắt)

Chi tiết từng buổi nằm trong lịch sử git của file này (trước `chore/cleanup-after-1-0`).

- **Android 1.0.0** (`android-1.0.0`, `e7f3b3d`, 2026-12-19): kịch bản 7d-A tối thiểu đạt trên `c5d65a9` (máy Xiaomi
  23078PND5G, Android 16): bản thử cạnh bản thật, `process_death` 12/12, ảnh thật không còn bản rõ, các mục 9.1 và 10.3 làm được
  bằng adb, hiệu năng 10.4 (mở app khoảng 0,3 giây, mở khoá khoảng 0,26 giây, trang 50 bài 5 ms, tìm 10.000 bài tối đa 238 ms,
  sao lưu 1.000 bài và 500 ảnh 34 giây), tắt màn hình 20/20, nhập gói thật của desktop. Bản sửa ô bí mật (#160) kiểm trên máy;
  APK phát hành cài đè bản cũ, mở tới màn khoá.
- **Desktop 1.0.0** (`desktop-1.0.0`, `22bb664`, 2026-12-18): kịch bản 7d-D (phần A bằng lệnh, phần B có cố vấn) và buổi kiểm
  rút gọn rc1 trên bản portable đã cài đạt.
- Emulator của runner (Android 17, Android 16 trang 16 KB): không crash; các test còn trượt ghi ở BACKLOG "Android 1.0.1".

## Còn chờ (sau 1.0)

### Ô bí mật (#160): phần chưa kiểm trên máy

- [ ] Chia đôi màn hình với app khác khi đang gõ: chữ còn (vào chia đôi từ màn Gần đây là rời màn thật: ô trống là đúng).
- [ ] Vân tay ở màn khoá khi ô mật khẩu đang có chữ: mở khoá được; huỷ vân tay thì gõ lại mật khẩu được.
- [ ] Sao lưu, khôi phục, nhập gói, chọn thư mục sao lưu tự động: chọn file hay thư mục xong quay lại, luồng chạy tiếp; ô nào
  trống thì gõ lại được.
- [ ] (dời sau 1.0, cần tai người) TalkBack đọc nút tạo bài là "Viết bài, nút", một lần.

### Dời sau 1.0 (cần người)

| Mục | Lý do |
| --- | --- |
| 10.3 "Thêm vân tay mới → app bắt nhập mật khẩu" | Phải đặt ngón tay thật để đăng ký; adb không làm được. Đã có `KeystoreKeysInstrumentedTest` (khoá thật có `isInvalidatedByBiometricEnrollment`; lỗi khoá bị vô hiệu được nhận đúng) và `BiometricFailureInstrumentedTest` (khoá vân tay hỏng: mật khẩu vẫn mở, không crash) |
| 9.1 #5 phần TalkBack | Phải nghe trình đọc màn hình; phần máy đọc được (`uiautomator dump`) vẫn làm ở bước 4 |
| 10.3 PCAPdroid một ngày | Cần người dùng app một ngày và bấm đồng ý VPN; bản `offline` không có quyền `INTERNET` (`verifyOffline*Permissions`) |
| Kiểm tay theo cụm màn hình (bố cục, cảm giác dùng, cỡ chữ 200 %) | Đánh giá giao diện cần mắt người; không phải điều kiện bảo mật của 1.0 |

### Kiểm tay còn lại theo giai đoạn

Các mục dưới đây chưa chạy trên máy thật. Kịch bản 7d-A tối thiểu đã thay chúng cho bản 1.0 (chủ dự án, 2026-12-18); chạy dần
khi có buổi cắm máy, ghi ngày và kết quả, mục nào không còn đúng với app thì bỏ.

#### Manual checks on the phone

Đã đạt 1 mục (chi tiết trong lịch sử git của file này).

- [ ] Review 1b finding 11: no password manager (Google, and one third-party such as Bitwarden) offers to save or fill on the 4 password screens.

#### Phase 2b: UI

Đã đạt 3 mục (chi tiết trong lịch sử git của file này).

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

#### Giai đoạn 4b-2: bản sao KEK, backup thủ công, kiểm tra file (`phase-4b-2`, 2026-12-06)

Đã đạt 3 mục (chi tiết trong lịch sử git của file này).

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

#### Giai đoạn 4b-3: khôi phục Gộp/Thay thế (`phase-4b-3`, 2026-12-07)

Đã đạt 2 mục (chi tiết trong lịch sử git của file này).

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

#### Giai đoạn 4b-4: backup tự động, xoay vòng, lần backup gần nhất (`phase-4b-4`, 2026-12-07)

Đã đạt 1 mục (chi tiết trong lịch sử git của file này).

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

#### Sửa review 4b-3/4b-4 (`fix/review-4b-3-4b-4`, 2026-12-14)

Đã đạt 1 mục (chi tiết trong lịch sử git của file này).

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

#### Dọn thùng rác (`fix/trash-purge`, 2026-12-15)

Đã đạt 2 mục (chi tiết trong lịch sử git của file này).

- [ ] Kiểm tay: khôi phục một bản sao lưu thử có bài nằm thùng rác quá 30 ngày (kèm ảnh): màn kết quả báo "Bỏ qua 1 bài…",
  thùng rác không có bài đó, `run-as` thấy không có file `.bin` mới nào của ảnh đó.

#### Ô bí mật và trợ năng (`fix/password-a11y-exposure`, 2026-12-15)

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

#### Tự khoá khi đang ở hộp chọn file (`fix/autolock-during-picker`, 2026-12-15)

Đã đạt 1 mục (chi tiết trong lịch sử git của file này).

- [ ] Sao lưu thủ công → "Chọn nơi lưu…", chọn thư mục rồi đứng ở hộp chọn quá 30 giây (hoặc tạo thư mục mới), rồi lưu.
  App đã khoá; trong thư mục đó **không còn** file 0 byte vừa tạo. Mở khoá, vào Cài đặt: thông báo "App đã tự khoá khi
  bạn còn ở hộp chọn nơi lưu… file rỗng “…” đã được xoá" hiện một lần; vào lại thì không còn.
- [ ] Khôi phục → "Chọn bản sao lưu…", đứng ở hộp chọn quá 30 giây rồi chọn file: sau khi mở khoá có thông báo "việc đang
  làm bị huỷ", không có gì bị ghi.
- [ ] Ghi đè file có sẵn: "Chọn nơi lưu…", chạm vào một file `.pdbak` đã có, chọn "Ghi đè" sau hơn 30 giây (app đã
  khoá). Mở khoá: thông báo "File … bạn chọn để ghi đè vẫn giữ nguyên"; file cũ còn nguyên (`Kiểm tra file backup`
  vẫn mở được). Lặp lại với "Mật khẩu sao lưu riêng" rồi bấm Huỷ: file cũ vẫn còn nguyên.
- [ ] Kiểm hộp chọn có hỏi "Ghi đè?" và trả về file cũ thật không (DocumentsUI của Android 16); ghi kết quả vào đây.
- [ ] Bấm nhanh hai lần "Chọn nơi lưu…": chỉ một hộp chọn mở ra.

#### Giai đoạn 5d: nhập gói chuyển (`phase-5d`, 2026-12-15)

Đã đạt 1 mục (chi tiết trong lịch sử git của file này).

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

#### Giai đoạn 3a: ảnh trong bài (`phase-3a`, 2026-12-15)

Đã đạt 7 mục (chi tiết trong lịch sử git của file này).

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

#### Giai đoạn 3b: tìm kiếm (`phase-3b`, 2026-12-16)

Đã đạt 3 mục (chi tiết trong lịch sử git của file này).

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

#### Giai đoạn 3c: thanh tab, lịch, ngày này năm xưa, thống kê (`phase-3c`, 2026-12-16)

Đã đạt 4 mục (chi tiết trong lịch sử git của file này).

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

#### Không mất chữ khi khoá lúc đang soạn (`fix/editor-text-on-lock`, 2026-12-16)

- [ ] `ui/EditorScreenOffInstrumentedTest` (tắt màn hình thật: chạy riêng, sau cùng): chữ vừa gõ có trong CSDL sau khi khoá.
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:connectedFullDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=app.privatediary.ui.EditorScreenOffInstrumentedTest"`
  **2026-12-17, một phần:** lúc đạt lúc lỗi. Theo code thì lỗi ở test: nó hỏi `awaitCleanup` trước khi `lock()` kịp xếp lượt dọn. Sau khi sửa test: đạt 3/3 rồi dừng (chủ dự án yêu cầu thôi tắt màn hình). Cần chạy lại khoảng 10 lần để chắc.
- [ ] Kiểm tay: gõ liên tục trong trình soạn (bài mới và bài cũ) rồi bấm nút nguồn ngay khi còn đang gõ; mở khoá: đủ chữ, kể cả
  phím cuối, không có bài trùng. Làm với Gboard Telex khi từ cuối còn gạch chân.
- [ ] Kiểm tay: gõ liên tục khoảng 30 giây không nghỉ rồi `adb shell am force-stop app.privatediary`: mất nhiều nhất khoảng 10
  giây chữ cuối.
- [ ] Nếu làm được: máy gần hết bộ nhớ, gõ tới khi báo "Chưa lưu được bài…", khoá, mở khoá: trình soạn hiện lại đủ chữ và báo;
  giải phóng bộ nhớ rồi "Thử lại": lưu được.

#### Giai đoạn 3d: nhắc nhở, mẫu bài, cài đặt hiển thị (`phase-3d`, 2026-12-16)

Đã đạt 3 mục (chi tiết trong lịch sử git của file này).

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

#### Giai đoạn 3e-1: cài đặt bảo mật (`phase-3e-1`, 2026-12-16)

Đã đạt 2 mục (chi tiết trong lịch sử git của file này).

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

#### Sửa các mục Thấp của review 3e-1 (`fix/review-3e-1-low`, 2026-12-16)

- [ ] Chạy lại `data/DatabaseInstrumentedTest`, `data/TemplatesInstrumentedTest`, `ui/NavLockInstrumentedTest`,
  `ui/EditorScreenOffInstrumentedTest`, `ui/DiaryFlowInstrumentedTest` (cách lưu bài và cách xoá màn khi khoá đã đổi).
  **2026-12-17, một phần:** đạt, trừ `EditorScreenOffInstrumentedTest` (xem mục của nó).
- [ ] Bài mới: gõ vài chữ rồi bấm nút nguồn ngay, lặp 10 lần: mỗi lần đúng một bài, đủ chữ.
- [ ] Trình soạn: gõ tên tag, Enter rồi bấm nút nguồn ngay, lặp 10 lần: app không crash, chữ còn đủ.
- [ ] Đọc một bài, bấm Back rồi bấm nút nguồn ngay: mở khoá về dòng thời gian, không nháy nội dung bài.
- [ ] Chạm thẻ bài rồi chạm ngay một tab khi màn bài đang trượt vào: bài mở bình thường, Back về đúng tab.

#### Sửa review gộp 3d (`fix/review-3d`, 2026-12-16)

- [ ] Chạm đúp thật nhanh nút ← ở: xem bài, trình soạn, tag, thùng rác, mẫu bài, các màn của Cài đặt: chỉ lùi một màn, không bao giờ trắng.
- [ ] Máy gần đầy (chép tệp lớn vào máy), trình soạn báo chưa lưu được, rồi thêm và gỡ tag: có báo "Chưa lưu được tag", app không tắt, chữ
  còn; giải phóng bộ nhớ, "Thử lại": lưu được.
- [ ] Emoji: gõ rồi xoá emoji bằng bàn phím tiếng Việt đang dùng, vài lần trong một bài: không sinh bài "Bản khôi phục".
- [ ] Để yên app 3 đến 5 ngày không mở, nhắc vẫn đến mỗi ngày (ghi độ trễ).
- [ ] Tắt thông báo của app trong Android rồi quay lại Cài đặt: cảnh báo hiện ngay; bật lại rồi quay về: cảnh báo mất ngay.
- [ ] Hộp chọn giờ ở cỡ chữ 150 % và cỡ chữ lớn nhất của Android: số và nút không bị cắt.

#### Giai đoạn 3e-2: xuất Markdown, cài đặt trong backup, Riêng tư, Giới thiệu (`phase-3e-2`, 2026-12-16)

Đã đạt 2 mục (chi tiết trong lịch sử git của file này).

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

#### Giai đoạn 3f-2: mở `.pdpkg` từ app khác (`phase-3f-2`, 2026-12-16)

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

#### Xoá hẳn: secure_delete, optimize, cắt WAL (`fix/secure-delete`, 2026-12-17)

- [ ] `DatabaseInstrumentedTest.secureDeleteIsOn` và `deletingForGoodMergesTheIndexAndEmptiesTheWal` đạt; ghi số ms của dòng PERF
  (`adb logcat -d -s System.out | findstr PERF`), và đo thêm với dữ liệu thử 1.000 bài.

#### Sao lưu của Android trên máy Android 16 QPR2 (`fix/cross-platform-transfer`, 2026-12-17)

- [ ] Bản release: `adb logcat -s BackupManagerService FullBackup BackupScheme` trong lúc `adb shell bmgr backupnow app.privatediary`:
  không có "Failed to interpret the backup scheme", bản sao lưu rỗng. Thử chuyển máy (D2D) bằng local transport:
  `adb shell settings put secure backup_local_transport_parameters is_device_transfer=true`, rồi backupnow: cũng rỗng; xong
  thì `settings delete secure backup_local_transport_parameters`.

#### Sao lưu báo đúng lý do (`fix/backup-error-reason`, 2026-12-17)

- [ ] Dữ liệu thử: xoá file của một ảnh bằng `run-as` (thư mục `no_backup/att/`), rồi sao lưu tay: màn Sao lưu nêu đúng ngày và tiêu đề
  bài có ảnh đó. Ghi đè một file ảnh khác bằng rác: cũng nêu đúng bài. Bỏ ảnh khỏi bài: sao lưu được.
- [ ] Sao lưu tự động khi có ảnh hỏng: màn Sao lưu báo lỗi "nhật ký có chỗ cần sửa", và không thử lại ở mỗi lần khoá trong 24 giờ.

#### BẮT BUỘC trước khi dùng ảnh thật

Đã đạt 1 mục (chi tiết trong lịch sử git của file này).

- [ ] **BẮT BUỘC trước khi dùng ảnh thật: không có tệp ảnh bản rõ trong thư mục app.** Bản debug, sau khi thêm, xem lớn, xoá ảnh, sao
  lưu, khôi phục, nhập gói và khoá app: dùng `tool\adb_guard.ps1 shell run-as app.privatediary.debug` đọc vài byte đầu của mọi file trong thư mục dữ liệu và
  cache. Không file nào bắt đầu bằng `FF D8 FF`, `RIFF....WEBP`, `‰PNG` hay có `ftypheic`; file trong `no_backup/att` đều bắt
  đầu bằng `PDAT`.
  **2026-12-17, một phần:** 24 test tự động đạt và quét `run-as` sau đó không thấy ảnh rõ; chưa làm lại bằng các màn thật.

#### Giai đoạn 7a-1: clipboard, root, manifest (`phase-7a-1`, 2026-12-17)

- [ ] Chép một đoạn từ ô viết bài: Gboard không hiện xem trước chữ đã chép (Android 13+ hiện "Đã ẩn nội dung" hoặc tương tự).
- [ ] Chép, ở lại trong app hơn 60 giây: dán vào ô khác của app thì không còn gì.
- [ ] Chép, sang app khác ngay, quay lại sau hơn 60 giây: clipboard trống sau khi app hiện lại. Chép trong app, sang app khác
  chép một chữ khác, quay lại: chữ của app khác vẫn còn.
- [ ] Chép rồi bấm khoá (hoặc chờ tự khoá khi đang mở app): clipboard trống.
- [ ] Chép từ ô trong một hộp thoại (Tag → Đổi tên): cũng không có xem trước, cũng bị xoá sau 60 giây.
- [ ] Sau 60 giây, lịch sử clipboard của Gboard không còn đoạn đã chép (Gboard có tôn trọng cờ nhạy cảm không).
- [ ] Cài đặt → nhóm Riêng tư: máy thường không có dòng cảnh báo root.

#### Autofill và tốc độ sao lưu (`chore/autofill-audit`, 2026-12-17)

Đã đạt 2 mục (chi tiết trong lịch sử git của file này).

- [ ] `adb shell device_config list autofill`: ghi lại kết quả.
- [ ] Chạm giữ ô mật khẩu màn khoá và ô nội dung bài: menu có mục "Tự động điền" hay không; ghi kết quả.
- [ ] Sau khi sửa tốc độ sao lưu: đo lại 1.000 bài và 500 ảnh trên bản `benchmark`, ghi riêng thời gian ghi và kiểm; rồi khoá app khi
  đến hạn để xem sao lưu tự động có xong trong 60 giây không.

#### Giao diện

Đã đạt 8 mục (chi tiết trong lịch sử git của file này).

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
- [ ] Cảnh báo OneDrive: trong `cmd`, `set OneDrive=%LOCALAPPDATA%` rồi chạy app từ chính cửa sổ đó: màn hình cảnh báo
  hiện tên thư mục, "Thoát" đóng app, "Tôi hiểu, tiếp tục" đi tiếp; mở lại app thì cảnh báo hiện lại.
  Chưa kiểm: bảng kiểm tay, K20.
- [ ] Thêm ảnh bằng nút và bằng kéo thả, trên cả bản phát triển (`gradlew run`, JBR) và bản portable (JRE Temurin): nút
  "Thêm ảnh" mở hộp chọn file của Windows, chọn 2–3 ảnh thì ảnh thu nhỏ hiện ra; kéo thả từ Explorer cũng vậy. Trước
  bản sửa (2026-12-05) nút này hiện hộp thoại lỗi Java "Can't get drawing surface lock" rồi tắt app. Thử thêm nút
  "Xuất gói" (cũng mở hộp chọn file). Không còn hộp thoại lỗi Java nào; nếu có lỗi bất ngờ thì app hiện một dải
  thông báo ở đáy và vẫn chạy (từ `phase-5c-ui`; trước đó là một dòng ở trên cùng).
  **2026-12-05, một phần:** đạt: nút "Thêm ảnh" trên bản phát triển (Claude (bản phát triển)) và trên bản portable JRE Temurin (chủ dự án (bằng tay)); hộp lưu `.pdpkg` mở được trên bản phát triển (Claude (bản phát triển)); không có hộp thoại lỗi Java. Chưa kiểm: kéo thả trên cả hai bản.
  **2026-12-06, thêm một phần:** đạt (chủ dự án, bản portable): kéo thả ảnh; hộp chọn file mở lặp lại nhiều lần không lỗi.
  Còn lại: kéo thả trên bản phát triển (K11); "Chọn nơi lưu…" và câu hỏi thay file trên cả hai bản (K12).

#### Giao diện mới (nhánh `phase-5c-ui`, `docs/design/desktop-ui.md`)

Đã đạt 3 mục (chi tiết trong lịch sử git của file này).

- [ ] Sáng/tối: Cài đặt → "Giao diện": Theo Windows (mặc định), Sáng, Tối đổi ngay. Ở "Theo Windows", đổi Windows
  Settings → Personalization → Colors → "Choose your mode" (App mode): app và **thanh tiêu đề** đổi ngay, không cần mở
  lại app. Đóng app mở lại: màn hình khoá vẽ đúng chủ đề đã chọn.
  **2026-12-06, một phần:** đạt (chủ dự án): Sáng/Tối trong Cài đặt đổi ngay và giữ sau khi khoá (bản phát triển);
  "Theo Windows" đổi ngay khi đổi App mode, kể cả thanh tiêu đề (bản portable). Còn lại: đóng hẳn app rồi mở lại,
  trên cả hai bản; "Theo Windows" trên bản phát triển (K1).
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

#### Chặn chụp màn hình (SPEC 5.5, 9.2)

Đã đạt 1 mục (chi tiết trong lịch sử git của file này).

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
- [ ] Bản phát triển cho phép chụp (chỉ để kiểm thử giao diện): `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :desktopApp:run -Dprivatediary.dev.allowCapture=true"`:
  dòng đỏ "BẢN PHÁT TRIỂN — chặn chụp màn hình đang TẮT" ở trên cùng mọi màn hình, và Snipping Tool chụp thấy cửa sổ.
  Chạy lại không có cờ: không có dòng đỏ, ảnh chụp ra vùng trống/đen. Bản portable cài thật thì không bao giờ có dòng đỏ.
  Cả hai lần `gradlew run` dùng `%LOCALAPPDATA%\PrivateDiary-dev` (lần đầu hiện màn hình thiết lập mới); thư mục
  `%LOCALAPPDATA%\PrivateDiary` của bản đã cài không đổi (xem ngày sửa của các file trong đó).
  **2026-12-05, một phần:** đạt (Claude (bản phát triển), `PrivateDiary-dev`): dòng "BẢN PHÁT TRIỂN — chặn chụp màn hình đang TẮT", ảnh chụp thấy cửa sổ. Đạt (Claude, lệnh): bản phát triển chạy hơn 2 phút không tạo/sửa file nào trong `%LOCALAPPDATA%\PrivateDiary` (thời gian sửa, kích thước, SHA-256 của cả 6 mục giữ nguyên). Chưa kiểm: chạy không có cờ (không có dòng đỏ, ảnh ra vùng trống) (K23).

#### Tự khoá (SPEC 5.5, 9.2)

Đã đạt 4 mục (chi tiết trong lịch sử git của file này).

- [ ] Sau bản sửa `fix/desktop-lock-ux` (2026-12-05), trên bản phát triển và bản portable: sai mật khẩu lần thứ 5 ở
  màn hình khoá thì đếm lùi 30 giây hiện **ngay**, ô và nút bị vô hiệu (trước đó chỉ hiện ở lần thử thứ 6); cũng vậy ở
  "Đổi mật khẩu" và "Nhớ mật khẩu…". Trong mọi ô mật khẩu: gõ, tự xoá hết, `Ctrl+Z` / `Ctrl+Y` / `Ctrl+Shift+Z`:
  ô vẫn trống (trước đó `Ctrl+Z` khôi phục được). JVM: `LockUxTest`, `DesktopVaultTest`,
  `DesktopVaultWindowsAccountTest`.
  Chưa kiểm: K24.

#### Clipboard (SPEC 5.5, 9.2)

Đã đạt 4 mục (chi tiết trong lịch sử git của file này).

- [ ] Copy trong app, chờ 60 giây, dán vào Notepad: không còn gì. Copy trong app, rồi copy một chữ ở Notepad, chờ 60
  giây: chữ của Notepad vẫn còn.
  **2026-12-05, một phần:** đạt (Claude (bản phát triển)): clipboard tự xoá sau 60 giây. Chưa ghi nhận riêng: copy ở Notepad sau đó thì chữ của Notepad vẫn còn sau 60 giây (đã có `WindowsClipboardTest` "something copied since is never cleared"). Còn lại: K25.

#### DLL trong thư mục app (`fix/desktop-native-libraries`, 0.5.4, 2026-12-17)

- [ ] Khi Windows không chặn DLL: cài 0.5.4, mở app từ shortcut, mở khoá, viết và xuất gói. Trong lúc app chạy, `%TEMP%` không có thư mục
  `resource-loader*` hay `jna*.dll` mới. Chạy `smokeTestInstalledApp`.
- [ ] Khi Windows đang chặn: app báo gì khi mở? Ghi lại (dự đoán: không mở được; xem có câu nào cho người dùng không).

#### Cài, cập nhật, gỡ bản portable (SPEC 5.6) — anh tự làm

Đã đạt 5 mục (chi tiết trong lịch sử git của file này).

- [ ] Mở app từ shortcut: tiêu đề cửa sổ "Nhật Ký"; chạy các mục "Giao diện", "Chặn chụp màn hình", "Tự khoá",
  "Clipboard" ở trên **trên bản cài này** (không phải `gradlew run`).
  **2026-12-05, một phần:** đạt (Claude (bản portable 0.5.3)): chặn chụp màn hình trên bản cài. Các mục "Giao diện", "Tự khoá", "Clipboard" chưa chạy lại trên bản cài (trừ `Win+L`, tự khoá 5 phút, thêm ảnh do chủ dự án thử).
  **2026-12-06, thêm một phần:** đạt (chủ dự án, bản portable): mọi mục "Tự khoá" trừ đếm lùi sau bản sửa
  `fix/desktop-lock-ux`; các mục "Giao diện" và chặn chụp ghi ở từng ô phía trên. Còn lại: các dòng "portable" của
  bảng kiểm tay, nhất là Clipboard (K25) và đếm lùi (K24).
- [ ] Cập nhật: build lại với `appVersion` cao hơn (hoặc thử bằng cách đổi `version.txt` trong thư mục giải nén thành
  ví dụ `0.5.4`), chạy `install.ps1`: có thư mục `…\Programs\NhatKy\0.5.4`, shortcut trỏ sang bản mới, bản cũ
  `0.5.3` vẫn còn (chỉ giữ một bản cũ); bản nháp vẫn mở được; `%LOCALAPPDATA%\PrivateDiary` không đổi.
  **2026-12-05, một phần** (Claude, lệnh, thư mục cài tạm, `version.txt` đổi thành 0.5.4): có `…\NhatKy\0.5.4`, `0.5.3` vẫn còn, shortcut trỏ sang `0.5.4\runtime\bin\javaw.exe`; `%LOCALAPPDATA%\PrivateDiary` thật không đổi. Chưa kiểm: bản nháp vẫn mở được sau khi cập nhật (thư mục dữ liệu tạm chưa có bản nháp) (K26).
- [ ] Gỡ: `powershell -NoProfile -ExecutionPolicy Bypass -File "%LOCALAPPDATA%\Programs\NhatKy\<phiên bản>\uninstall.ps1"`:
  shortcut và thư mục `Programs\NhatKy` biến mất; script hỏi riêng về dữ liệu: **Enter** thì dữ liệu còn nguyên (mở
  lại sau khi cài lại vẫn thấy bản nháp). Chỉ thử gõ `XOÁ` khi không có bản nháp thật.
  **2026-12-05, một phần** (Claude, lệnh, thư mục cài tạm, `uninstall.ps1 -KeepData`): thư mục app và shortcut biến mất ("Đã gỡ Nhật Ký (thư mục app và shortcut)."), thư mục dữ liệu giữ nguyên. Chưa kiểm: câu hỏi tương tác (Enter giữ dữ liệu) và cài lại thì thấy bản nháp (K27).

## Đã đạt hết, không còn mục chờ

- Buổi kiểm 7d, phần điện thoại (2026-12-17)
- Viết sẵn sau buổi 7d, chạy ở buổi cắm máy sau (2026-12-17) (5 mục đạt)
- Phase 2a: data layer (`data/DatabaseInstrumentedTest`, 18 tests) (19 mục đạt)
- Phase 1b: carried over (written, compiled, never run on a phone) (12 mục đạt)
- Startup checks: keyfile × database (SPEC 4.1, 6.2; `ui/StartupCasesInstrumentedTest`, 8 tests) (6 mục đạt)
- Phase 5b: keyfile store refactor (`GuardedFileStore`) (3 mục đạt)
- Lần chạy 2026-12-04 trên điện thoại: các case FAIL cần sửa
- Lỗi phía test (app làm đúng SPEC) (3 mục đạt)
- Lỗi phía app hoặc test/app lệch nhau (cần xem) (3 mục đạt)
- Lần chạy 2026-12-05 trên điện thoại: lỗi đã biết (3 mục đạt)
- Schema 2: timeline index (`fix/timeline-index`, 2026-12-05) (4 mục đạt)
- Lần chạy toàn bộ 2026-12-05 trên điện thoại
- Lần kiểm trên điện thoại 2026-12-14 (dừng giữa chừng) (2 mục đạt)
- Giao diện Android (`phase-android-ui`, `docs/design/android-ui.md`) (2 mục đạt)
- Lần kiểm 2026-12-17
- BẮT BUỘC trước khi dùng nhật ký thật: đổi sang khoá ký release (2026-12-17) (1 mục đạt)
- Desktop — cần ngồi trước laptop
- Lần kiểm thử desktop 2026-12-05
- Kiểm tra bằng lệnh 2026-12-05 (Claude)
- Lần kiểm thử giao diện desktop 2026-12-06 (6 mục đạt)
- Lần kiểm thử bản portable 2026-12-06
- Bảng kiểm tay còn lại cho phase 5c
