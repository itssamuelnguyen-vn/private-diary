# Review độc lập: DLL của app desktop trong thư mục app (0.5.4) và giới hạn độ dài tên tag

Ngày 2026-12-17. PR #92 (`fix/desktop-native-libraries`) và #93 (`fix/tag-name-length`), review gộp đầy đủ theo CONVENTION.md mục 5 (code native, đổi luật đọc `.pdbak`). Người review là một phiên AI riêng, chưa thấy quá trình viết code.

**Phạm vi:** `git diff origin/main HEAD` trên bản gộp `main` với hai nhánh, gồm commit 97aa513 (nhánh `fix/desktop-native-libraries`), 102f32b và c2a4348 (nhánh `fix/tag-name-length`). Tôi đọc CLAUDE.md, CONVENTION.md, SPEC mục 3.2, 4.10, 5.4, 5.6, 7.1, 7.5, 9.2 và `docs/design/desktop-smart-app-control.md`. Thư viện được đối chiếu bằng javap trên lazysodium-java 5.2.0, resource-loader 2.1.0, jna 5.19.1 và skiko-awt 0.144.6, cùng bảng import của ba DLL. Tôi không chạy Gradle, test, app hay DLL nào. 
## Kết luận

**Phần 1 (DLL của app desktop): không có mục Cao hay Trung bình.** App đã cài không còn đường nào nạp libsodium, jnidispatch hay skiko từ `%TEMP%`, PATH, thư mục hiện hành, System32 hay `.skiko`. Thiếu hay hỏng một DLL thì app không lùi về cách khác, dữ liệu không bị lộ. Còn bốn mục Thấp: lời của SPEC và tên test, cách người dùng nhận biết lỗi, và độ phủ của test.

**Phần 2 (giới hạn tên tag): không có mục Cao hay Trung bình.** `TagNames.key` luôn chạy sau phép kiểm độ dài ở mọi chỗ đọc file lạ. Có ba mục Thấp:
- Tag dài hơn 256 ký tự có từ trước nay làm hỏng mọi lần sao lưu.
- Trong vài trường hợp hiếm, app Android có thể crash vì `IllegalArgumentException`.
- TalkBack không đọc thông báo lỗi khi nó hiện ra.

## Phát hiện

| # | Phần | Mức độ | file:dòng | Mô tả | Kịch bản | Cách sửa đề xuất |
|---|---|---|---|---|---|---|
| 1 | 1 | Thấp | `docs/SPEC.md:815`; `NativeLibrariesTest.kt:76`; `WindowsMessageWindow.kt:31`; `AppServices.kt:44-48` | SPEC ghi "Thiếu một file thì app dừng", nhưng app chỉ dừng khi thiếu jnidispatch, và dừng không một lời. Thiếu hay bị chặn libsodium (đúng tình trạng Smart App Control hiện nay) thì app vẫn mở. Test chỉ chứng minh tiến trình thử nghiệm (probe) thoát với mã khác 0, không chứng minh hành vi của app thật. | **Thiếu jnidispatch:** `AppServices` gọi `Kernel32.INSTANCE` trên luồng main, JNA không tìm được DLL nên ném `UnsatisfiedLinkError` (không có cách lùi vì `jna.nosys` mặc định là true và đã có `jna.nounpack`). `main()` ném lỗi trước khi có cửa sổ; trình xử lý lỗi chỉ ghi vào một biến và vào stderr, mà javaw không có stderr. Người dùng bấm shortcut và không thấy gì. **Thiếu hay bị chặn libsodium:** cửa sổ khoá vẫn hiện; lúc mở khoá hay thiết lập, `Sodium.primitives` ném `IllegalStateException` hoặc `UnsatisfiedLinkError`. Màn hình khoá báo gì thì **Nghi ngờ**: có thể chỉ là một dòng tên loại lỗi của `UnexpectedErrors`. Không lộ dữ liệu, vì chưa giải mã được gì. | Ở đầu `main()`, nạp JNA và `Sodium.primitives` trước `AppServices.start()`. Lỗi thì hiện một hộp thoại AWT đơn giản ("Thiếu hoặc Windows chặn thư viện …, cài lại") rồi thoát. Sửa câu trong SPEC 5.6 cho đúng hành vi. Mục thứ hai của PENDING-DEVICE đã có để quan sát việc này. |
| 2 | 1 | Thấp | `InstalledSodiumTest.kt:21`; `LazySodiumJavaPrimitives.kt:30-32` | Tên test "without the property the library comes from the jar" nói nhiều hơn điều nó kiểm: test chỉ kiểm `installedSodium(null) == null`. Không test nào bắt được việc quay về `SodiumJava()` (tìm libsodium của hệ thống trước). | Nếu ai đó đổi `openSodium()` về `SodiumJava()`: máy phát triển và CI không có `sodium.dll` hệ thống, nên lazysodium lùi về bản trong jar và mọi test vẫn xanh. `NativeLibrariesTest` luôn đặt thuộc tính đường dẫn nên không đi qua nhánh này. | Đổi tên test cho đúng điều nó kiểm. Hoặc tách `openSodium` thành một hàm trả về chế độ nạp và kiểm rằng nó trả về `BUNDLED_ONLY`. |
| 3 | 1 | Thấp (Nghi ngờ) | `NativeLibrariesTest.kt:76-89` | Có thể chập chờn: vòng lặp đổi tên DLL vừa ghi (`renameTo`) ngay sau khi chương trình diệt virus quét file. | Trên máy CI, Defender quét real-time có thể giữ `libsodium.dll` một lúc. `renameTo` trả về false và `assertTrue` fail. Chưa thấy xảy ra; chỉ là suy luận. | Mỗi lần thử dùng một thư mục app mới và chỉ chép DLL cần có, thay vì đổi tên. |
| 4 | 1 | Thông tin | `install.ps1` (`Get-LauncherArguments`); `build.gradle.kts` (`verifyPortableLauncher`) | Đường dẫn chứa ký tự ngoài code page ANSI có thể hỏng tham số dòng lệnh: launcher `java` trên Windows đọc dòng lệnh dạng ANSI (**Nghi ngờ**, chưa thử). Lỗi này đã có từ trước với `-cp` và `-Dskiko.library.path`; bốn cờ mới chỉ thêm chỗ hỏng, và khi hỏng thì app không chạy chứ không nạp nhầm file. `verifyPortableLauncher` chỉ dùng `C:\\NhatKyVerify`, nên không kiểm dấu cách hay tiếng Việt. Độ dài tham số khoảng 570 ký tự với hồ sơ người dùng hiện tại, xa ngưỡng 1.024; phép đọc lại shortcut sẽ bắt được nếu tham số bị cắt. | Tài khoản Windows tên "Nguyễn" trên máy đặt ngôn ngữ en-US: `ễ` thành `?`, file không tìm thấy, app không mở. | Ghi giới hạn này vào README hoặc SPEC. Có thể cho `verifyPortableLauncher` chạy thêm với một `InstallRoot` có dấu cách. |
| 5 | 1 | Thông tin | `build.gradle.kts` (`launcherJvmArgs`) | Bản MSI (đã tạm bỏ) không nhận bốn cờ mới. Nếu MSI quay lại, app sẽ dùng `BUNDLED_ONLY` và lại giải nén vào `%TEMP%`. | Không ảnh hưởng bản portable. | Khi bật lại MSI, thêm `packagedLibraryArgs` vào cấu hình jpackage. |
| 6 | 2 | Thấp | `BackupRules.kt:86`; `docs/SPEC.md:1055` | Tag dài hơn 256 điểm mã do người dùng gõ trên điện thoại trước khi có giới hạn nay **chặn mọi lần sao lưu**, cả tay lẫn tự động. File `.pdbak` cũ có tag như vậy **không còn khôi phục được**. SPEC nói mức 256 là để "tag dài từ trước vẫn sao lưu được", nhưng điều đó chỉ đúng tới 256. | Trước 0.5.4, người dùng dán 300 ký tự vào ô tag; repository lưu nguyên. Từ nay `BackupWriter` ném `InvalidContent("Tag too long")`. Theo mục BACKLOG đang mở, app chỉ báo "thử lại", sao lưu tự động lặp ở mỗi lần khoá, và người dùng không biết tag nào gây lỗi. Gỡ được bằng cách đổi tên tag xuống 64 ký tự, nhưng phải biết mà làm. Rất hiếm, và app chưa dùng với nhật ký thật. | Trước khi bật cho nhật ký thật, xem trên máy thật có tag nào dài hơn 256 không. Hoặc báo lỗi riêng, nêu tên tag cần sửa (gộp vào mục BACKLOG "báo đúng lý do"). Ghi rõ ngoại lệ này trong SPEC 7.1. |
| 7 | 2 | Thấp | `EditorViewModel.kt:32-33, 205`; `TagRepository.kt:22-31`; `LaunchUnlocked.kt:17-26` | ViewModel so tên bằng `String.equals(ignoreCase)`, còn repository so bằng NFC rồi `lowercase(Locale.ROOT)`. Hai cách có thể cho kết quả khác nhau. `require(...)` trong repository ném `IllegalArgumentException`, mà `launchUnlocked` chỉ bắt `SessionLockedException` và `SQLException`, nên app crash. | Có tag cũ dài 80 ký tự "İstanbul …". Người dùng gõ "istanbul …" (cùng độ dài, chữ thường). `refuse` trả về false vì `equalsIgnoreCase('İ','i')` là true. `getOrCreate` không khớp vì `"İ".lowercase(ROOT)` là `"i̇"`, nên ném `IllegalArgumentException` trong `viewModelScope` và app crash. Chiều ngược lại: gõ dạng NFD đúng tên một tag cũ dài thì bị báo "quá dài" dù repository sẽ nhận. `FakeTagStore` so giống ViewModel, nên test không bắt được. | Cho `refuse` so bằng `TagNames.key`, chỉ sau khi đã qua phép kiểm thô. Trong `addTag` và `rename`, bắt `IllegalArgumentException` và chuyển thành trạng thái lỗi, hoặc cho repository trả kết quả thay vì ném. |
| 8 | 2 | Thấp | `components/Screen.kt:127`; `EditorScreen.kt:402-403`; `TagsScreen.kt:253-254` | `ErrorText` không có `liveRegion`, và ô nhập không có ngữ nghĩa lỗi. TalkBack không đọc thông báo khi nó hiện ra. Trong trình soạn, bấm Xong không có tác dụng gì mà không có phản hồi. | Người dùng TalkBack gõ đến ký tự thứ 65 rồi bấm Xong: không có gì xảy ra, không nghe được lý do. | Thêm `semantics { liveRegion = LiveRegionMode.Polite }` cho `ErrorText`, hoặc `error(...)` trên ô nhập. |
| 9 | 2 | Thông tin | `TagsScreen.kt:235-244` | Mở hộp đổi tên của một tag cũ dài hơn 64 ký tự thì lỗi hiện ngay và nút bị tắt. Đổi tên tức là bắt buộc rút gọn. Hợp với SPEC 4.10, nhưng nên ghi rõ. Không có test nào cho phép chặn trong `TagRepository` thật (cần Room nên phải chạy trên máy). | | Ghi một dòng vào SPEC 4.10. Có thể thêm một instrumented test vào PENDING-DEVICE. |

## Đã kiểm và thấy đúng

**Phần 1**

- **`SodiumJava(String)`** gọi `LibraryLoader.loadAbsolutePath`, rồi `SharedLibraryLoader.loadSystemLibrary`, rồi `Native.register(clazz, đường dẫn tuyệt đối)`. Không giải nén, không tìm trong hệ thống.
  - Khi nạp hỏng, JNA chỉ thử lại đúng đường dẫn đó: `findLibraryPath` trả nguyên đường dẫn tuyệt đối, bước thêm tiền tố `lib` chỉ áp dụng cho tên không tuyệt đối, và `extractFromResourcePath` không có resource nào khớp, lại thêm `jna.nounpack`. Không có cách lùi nào.
  - `BUNDLED_ONLY` (chế độ thứ ba trong `loadLibrary`) chỉ giải nén bản trong jar, không thử bản của hệ thống.
- **`installedSodium`** chặn đường dẫn tương đối, rỗng và thư mục.
- **`Native.loadNativeDispatchLibrary`:** chỉ tìm `jnidispatch.dll` trong `jna.boot.library.path` (tách bằng `;`). Lỗi `System.load` được bắt rồi đi tiếp. `jna.nosys` mặc định true nên bỏ qua `System.loadLibrary`. Tiếp theo là classpath, nơi `jna.nounpack` ngăn việc giải nén. `jna.boot.library.name` mặc định là `jnidispatch`.
  - Dấu cách trong đường dẫn: chạy được (test dùng thư mục "an app folder").
  - Dấu `;` trong đường dẫn: bị tách, nên app báo lỗi chứ không nạp file khác.
- **skiko** (`findAndLoadLibrary` khi có `skiko.library.path`): chỉ `System.load` đúng file đó. Lỗi thì ném `LibraryLoadException`, không giải nén vào `.skiko`, trừ trường hợp "already loaded in another classloader".
- **DLL phụ thuộc:**
  - `libsodium.dll` chỉ import các API set `api-ms-win-crt-*`, `ADVAPI32` và `KERNEL32` (không cần `VCRUNTIME`).
  - `jnidispatch.dll` chỉ import `PSAPI` và `KERNEL32`.
  - `skiko` chỉ import DLL hệ thống.
  - Các DLL Windows gọi theo tên qua JNA được tìm ở System32 trước thư mục hiện hành và PATH, như trước đây. `jna-platform` không có DLL.
- **Android** không bị ảnh hưởng: thay đổi chỉ nằm trong `jvmMain`.
- **Build:**
  - `jarOf` lấy đúng một jar ("jna-5" không khớp với `jna-platform`) và thất bại nếu không có hoặc có hai jar.
  - `assemblePortable` lấy DLL nguyên từ jar.
  - `verifyPortableLauncher` đòi tập DLL đúng bằng tập mong đợi và so từng byte của hai DLL với jar (jar đã được `verification-metadata` kiểm), nên DLL sai bản hay thiếu đều làm build thất bại. DLL skiko không được so byte (Thông tin).
  - `smokeTestInstalledApp` truyền đủ bốn cờ.
- **`install.ps1`:** đọc lại mọi dòng bắt đầu bằng `-` sau khi thay `$APPDIR` bằng đúng giá trị `Get-LauncherArguments` dùng; tham số có dấu cách vẫn khớp nhờ so chuỗi con. Shortcut sai thì bị xoá và script dừng.
- **Cờ JVM (SPEC 9.2):** không cờ mới nào chứa `privatediary.dev.`, không cờ nào làm yếu SPEC 9.2. `jna.nounpack` còn làm chặt thêm. Cờ trên dòng lệnh đè lên `JAVA_TOOL_OPTIONS`.
- **`NativeLibrariesTest`** chứng minh được rằng app không giải nén gì (`java.io.tmpdir` riêng), rằng khi thiếu DLL thì không lùi về bản trong jar, và đường dẫn có dấu cách. File tham số dùng `sun.jnu.encoding`, đúng như launcher đọc.

**Phần 2**

- **Thứ tự kiểm và tính khoá:**
  - `BackupContentCheck.tag`: kiểm rỗng, rồi độ dài 256, rồi mới `key`.
  - `BackupReader:178-181`: kiểm từng tag trước khi đưa cho sink, ở cả lượt 1 lẫn lượt 2. `RestoreSink.tag` tính `key` sau phép kiểm.
  - `.pdpkg`: `problem()` chạy trước `key` (`PackageArchive.kt:110-111`).
  - `begin()` của hai sink chỉ tính `key` trên tag có sẵn trên máy.
  - Writer dùng chung phép kiểm (`BackupWriter.kt:42`).
- **Chi phí với tên dài:**
  - `tooLong` kiểm độ dài thô trước khi chuẩn hoá NFC.
  - Ô nhập: trim và đếm O(n) cho mỗi lần vẽ lại; `contains` dừng ngay khi chữ gõ dài hơn tên tag; nút "tag mới" bị ẩn.
  - Repository chỉ nhận tên đã qua ViewModel.
  - NFC của 256 dấu theo kiểu đảo thứ tự, nhân với khoảng 29.000 tag (trần 16 MiB của `tags.json`), mất khoảng vài giây trong trường hợp xấu nhất. Không đáng kể.
- **Nguồn tag khác:** nhập gói giới hạn 64; khôi phục giới hạn 256; gộp tag không đặt tên mới; mẫu bài không có tag. Tag 65–256 ký tự vẫn gắn được (gõ đúng tên hoặc bấm gợi ý), sao lưu, khôi phục và gộp được.
- **Giao diện:**
  - Lỗi hiện ngay từ ký tự thứ 65, chữ đang gõ vẫn còn.
  - Nút Xong không làm gì khi tên quá dài.
  - Hộp đổi tên tắt nút xác nhận.
  - Chữ vi/en đúng `%1$d`.
- **Test:** `TagNamesTest` (NFD 192 điểm mã, emoji 64 và 65, 8 triệu dấu), `BackupZipTest` (từ chối 257 ở cả reader và writer, nhận 256; bản 1 triệu dấu vẫn dưới trần 16 MiB nên đúng là lỗi độ dài được kiểm), `EditorScreenTest` và `TagsScreenTest` đều kiểm đúng điều tên test nói, trừ hai chỗ ở mục 2 và mục 7.
- **Tài liệu:** SPEC 4.10, 7.1 và BACKLOG khớp với code, trừ ngoại lệ ở mục 6. Golden file không đổi.

## Kết quả xử lý

| # | Kết quả |
|---|---|
| 1 | Sửa câu SPEC 5.6 cho đúng hành vi. Hộp báo lỗi lúc khởi động: BACKLOG "Desktop dùng thật" (chưa làm). |
| 2 | Đổi tên test cho đúng điều nó kiểm. |
| 3 | Mỗi trường hợp dùng một thư mục app mới, không đổi tên file. |
| 4 | Ghi nhận; chưa sửa (đã có từ trước với `-cp`). |
| 5 | Ghi vào SPEC 5.6: thêm các cờ khi bật lại MSI. |
| 6 | Ghi ngoại lệ vào SPEC 7.1, gộp vào mục BACKLOG "báo đúng lý do". |
| 7 | `refuse` so bằng `TagNames.key` như repository; `FakeTagStore` so như repository; thêm test NFD và chữ İ. |
| 8 | `ErrorText` có `liveRegion`: TalkBack đọc lỗi khi nó hiện. |
| 9 | Ghi vào SPEC 4.10. |
