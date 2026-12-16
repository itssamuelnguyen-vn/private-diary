# Review Giai đoạn 3e-2: xuất Markdown, cài đặt hiển thị trong backup, Riêng tư, Giới thiệu

- Mã đã xem: nhánh `phase-3e-2` tại `a2f05a6` (hai commit `286c03e`, `a2f05a6` trên `origin/main` `c0cb7e3`), đọc trong worktree riêng
- Ngày: 2026-12-16
- Phạm vi: `git diff c0cb7e3...a2f05a6`
  - **A.** Xuất Markdown cả nhật ký hoặc một bài
  - **B.** Sáu cài đặt hiển thị trong backup và khôi phục
  - **C.** Cảnh báo dịch vụ trợ năng, lời khuyên Không gian riêng tư
  - **D.** Giới thiệu và giấy phép mã nguồn mở
- Tham chiếu: `docs/SPEC.md` mục 1.3, 2.1, 2.2, 3.5, 4.1, 4.2, 4.4, 4.5, 4.11, 4.15, 6.6, 6.7, 7.1, 7.3, 7.4, 7.5, 9.1; `CLAUDE.md`; `CONVENTION.md`; `docs/design/glossary.md`; `docs/PENDING-DEVICE.md`.
- Người review là một phiên agent mới, không xem quá trình viết mã. Không sửa file nào của dự án.

| Viết tắt | Đường dẫn |
|---|---|
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |
| `AT/` | `androidApp/src/test/kotlin/app/privatediary/` |
| `AI/` | `androidApp/src/androidTest/kotlin/app/privatediary/` |
| `res/` | `androidApp/src/main/res/` |

## Kết luận

**Không có mục Cao. Có 2 mục Trung bình (#1, #2), đều thuộc phần xuất Markdown.**

- Cả hai cùng một hậu quả: một file xuất dở, đọc được, còn nằm ở nơi người dùng chọn mà app **không báo** (#1) hoặc báo **"đã được xoá"** (#2). Chúng chỉ xảy ra khi không xoá được file.
- Khi xoá được file, mọi đường dừng đã soi (khoá, huỷ, lỗi, tiến trình chết) đều không để lại file dở đọc được.
- Không thấy đường nào xoá file có sẵn của người dùng trước khi app bắt đầu ghi đè. Không thấy đường nào xoá một bản xuất đã báo "Đã xuất", trừ trường hợp mất điện nghi ngờ ở #8.
- Một backup lạ hoặc bị sửa không ghi được cài đặt nào ngoài sáu khoá cho phép.
- Không thấy nội dung nhật ký đi vào log, saved state, thông báo, thông điệp lỗi, cache hay WorkManager.

## Cách kiểm

- Chỉ đọc mã. **Không chạy** Gradle, test, app, adb hay máy ảo, và không xem kết quả CI của nhánh này. Không phát hiện nào được tái hiện trong app.
- Đã đọc trọn các file chính của phần mới, cùng `ManualBackup`, `PickerGate`, `SessionGuard`, `SafBackupDocuments`, `DatabaseHolder`, `SessionManager`, `WipeDiary`, `AndroidWipe`, `LockNavigation`, `AppNavHost`, `Restore`, `RestoreSink`, `RoomRestoreStore`.
- Đã đối chiếu mã nguồn công khai:
  - AOSP `DocumentsContract`, `DocumentsProvider` (nhánh main), `ExternalStorageProvider`, `FileSystemProvider` (main và android16-release).
  - AOSP `AccessibilityManagerService` (nhánh 10, 13, 14, 15, 16).
  - libcore `ZipOutputStream`, `DeflaterOutputStream` (android16-release).
  - `kotlinx.coroutines` 1.11.0 (`withContext`).
  - `sqlcipher-android` (nhánh master, không phải đúng thẻ 4.21.0).
  - Giấy phép của `libffi` trong kho JNA (nhánh master).

## Phát hiện

| # | Thuộc | Mức độ | file:dòng | Mô tả | Kịch bản cụ thể | Cách sửa đề xuất |
|---|---|---|---|---|---|---|
| 1 | A | **Trung bình** | `A/domain/ExportMarkdown.kt:138-140`, `:174-184`, `:205-206`; `A/ui/export/ExportViewModel.kt:73-76` | Khi việc xuất bị **huỷ**, kết quả của `abandon` (kể cả `UNFINISHED`: không xoá được) bị bỏ: hàm ném lại `CancellationException`, còn dấu `export_pending` đã bị gỡ. Không còn nơi nào báo. Trái SPEC 4.15: "Không xoá được thì báo tên file để người dùng tự xoá". | (a) Đang xuất vào một nơi không xoá được file (provider không hỗ trợ xoá, hoặc đám mây đang mất mạng), bấm **Huỷ** hoặc Back. Màn hình về bước đầu như không có gì, còn file dở chứa nhiều bài đọc được vẫn ở đó. (b) App khoá khi lần ghi hoặc lần xoá đang treo ở provider chậm, rồi người dùng mở khoá ngay. `cleanUpInterrupted` thấy `busy` nên bỏ qua. Sau đó `abandon` gỡ được dấu vì phiên mới đã mở. Không ai báo, dù xoá được hay không. (c) "Xoá toàn bộ dữ liệu" khi `abandon` còn chạy: dấu mất cùng CSDL. (d) Biến thể rất hẹp: Back đúng sau điểm hoàn tất thì file đầy đủ ở lại mà người dùng tưởng đã huỷ. | Khi bị huỷ, hoặc khi phiên đã đổi, mà còn file: đưa kết quả vào `mutableInterrupted` để hộp báo hiện ở bất kỳ màn nào. Chỉ gỡ dấu khi đã có nơi báo. `cleanUpInterrupted` nên chờ `busy` thay vì bỏ qua, trừ khi lượt xuất vẫn đang chạy bình thường. Test: huỷ với `canDelete = false`; khoá rồi mở khoá khi `delete` còn treo. |
| 2 | A | **Trung bình** (hiếm hơn #1) | `A/data/backup/AndroidBackupEngine.kt:77-85`; `A/domain/ExportMarkdown.kt:192-196` | Mọi `FileNotFoundException` khi xoá được coi là `GONE`, rồi báo "File dở dang … **đã được xoá**" và gỡ dấu. Provider bộ nhớ của Android cũng ném đúng lỗi đó khi **ổ không còn gắn** (`No root for …`), và `DocumentsContract` chuyển nguyên lỗi về app. Với backup thì vô hại vì file đã mã hoá; với bản xuất thì không. | Xuất ra USB OTG hoặc thẻ nhớ, rút ra giữa chừng. Lần ghi lỗi, lần xoá gặp `No root for …`. App báo đã xoá, nhưng USB vẫn giữ ZIP dở có thể đọc được. Nếu Android giết app lúc rút USB thì kết quả vẫn vậy: lần mở khoá sau cũng xoá, cũng gặp `GONE`, cũng báo đã xoá. | Khi đã bắt đầu ghi mà kết quả là `GONE`: không nói "đã xoá". Ví dụ: "Không còn thấy file “…”. Nếu đã rút USB hay thẻ nhớ, hãy cắm lại và tự xoá file". Có thể giữ dấu để thử lại ở lần mở khoá sau. Test với `DeleteResult.GONE` sau khi đã ghi. |
| 3 | A | Thấp | `A/domain/ExportMarkdown.kt:168`; `A/data/export/MarkdownZip.kt:25`, `:35`, `:80-82` | Không có bộ đệm giữa `ZipOutputStream` và tài liệu. `DeflaterOutputStream` ghi từng mẩu 512 byte; phần đầu mỗi mục và mục lục cuối ZIP ghi **từng byte**. Mỗi mẩu là một lần `check()` và một lời gọi hệ thống. | 1 000 ảnh 5 MB là khoảng 10 triệu lần ghi. Việc xuất kéo dài, màn hình phải sáng suốt, khả năng bị khoá giữa chừng tăng. **Nghi ngờ** về mức chậm thật: chưa đo. | `BufferedOutputStream` 64 KiB đặt **ngoài** `GuardedOutput`, để lần đẩy bộ đệm lúc đóng vẫn bị kiểm khoá. Có thể bỏ nén với ảnh vì JPEG/WebP đã nén. |
| 4 | A | Thấp | `res/values/strings.xml:446`; `res/values-en/strings.xml:447`; `A/ui/settings/DeleteAllScreen.kt:37` | Màn "Xoá toàn bộ dữ liệu" chỉ nói các file **sao lưu** không bị xoá. Từ 3e-2 còn có file **xuất ra, không mã hoá**, cũng không bị xoá. | Xuất cả nhật ký vào Tải xuống, vài tháng sau xoá toàn bộ dữ liệu để bán máy hoặc đưa máy cho người khác. App không nhắc bản đọc được vẫn nằm trong Tải xuống. | Thêm một câu: "File đã xuất ra Markdown cũng không bị xoá và không được mã hoá: hãy tự xoá". Cập nhật SPEC 4.15. |
| 5 | B | Thấp | `A/ui/backup/RestoreScreen.kt:83-89`; `A/domain/RestoreSink.kt:123`; `res/values/strings.xml:498` | Chỉ cần một cài đặt là màn kết quả nói "Giao diện, **ngôn ngữ** và các cài đặt hiển thị khác cũng lấy theo bản sao lưu". Câu này thường sai. | Máy cũ để ngôn ngữ theo hệ thống, nên backup không có `language`. Khôi phục Thay thế: ngôn ngữ giữ nguyên nhưng app nói đã lấy theo backup. Tương tự trên Android 10–12, nơi app không đặt được ngôn ngữ, và khi bước áp dụng giao diện bị lỗi. `RestoreScreenTest` chỉ có `mood_enabled` mà vẫn đòi câu này hiện ra. | Đổi câu: "Các cài đặt hiển thị có trong bản sao lưu cũng được lấy theo", hoặc liệt kê đúng mục đã áp dụng. |
| 6 | A | Thông tin | `A/domain/ExportMarkdown.kt:125`; `A/ui/export/ExportViewModel.kt:73-89` | Huỷ rồi xuất lại ngay, khi lượt cũ còn đang dọn. | Lượt mới chờ `busy` mà **chưa** ghi dấu. Huỷ hoặc khoá lúc này để lại tài liệu rỗng không ai biết. Nếu chọn ghi đè đúng file của lượt cũ, file đó bị lượt cũ xoá; lượt mới lỗi và báo nhầm "vẫn giữ nguyên". Không lộ và không mất dữ liệu. | Giữ màn "Đang huỷ…" tới khi dọn xong, hoặc ghi dấu trước khi chờ. Với file đã mất thì không báo "giữ nguyên". |
| 7 | A | Thông tin | `A/domain/ExportMarkdown.kt:208-213` | Dấu nhận file theo URI. Với provider dùng đường dẫn làm định danh, một file **khác** cùng tên có thể bị xoá. Cùng loại giới hạn đã ghi ở SPEC 7.3 cho xoay vòng backup. | App bị giết khi đang xuất. Trước khi mở khoá lại, người dùng tự xoá ZIP dở rồi chép một file khác cùng tên vào đúng chỗ đó. Mở khoá: app xoá file mới. Rất hiếm. | Ghi vào "Giới hạn đã biết" ở SPEC 4.15. |
| 8 | A | Thông tin, **Nghi ngờ** | `A/domain/ExportMarkdown.kt:136` | Điểm hoàn tất là một lần ghi CSDL. SQLCipher chạy WAL với `synchronous = normal`, nên mất điện đột ngột có thể mất lần ghi cuối. | "Đã xuất" hiện ra, máy sập nguồn vài giây sau. Dấu cũ sống lại, lần mở khoá sau app xoá bản xuất đã xong. Tiến trình bị giết thì không sao. Sao lưu thủ công có cùng đặc điểm. | Ghi giới hạn, hoặc đặt `synchronous = FULL` riêng cho lần ghi này. |
| 9 | A | Thông tin | `A/ui/export/ExportScreen.kt:95-101`; `A/MainActivity.kt:54` | Hộp chọn nơi lưu được mở trong `LaunchedEffect`, không bắt `ActivityNotFoundException`. Ghi chú nói nút sẽ mở lại nếu không mở được, nhưng trường hợp này app crash trước đó. Màn Sao lưu cũng không bắt, từ trước. | Ứng dụng Files/DocumentsUI của hệ thống bị tắt: sau khi trả lời "Xuất", app tắt. Không mất dữ liệu. | Bắt lỗi ở `save`, trả lời `gate.onCreated(null)` và báo "Không mở được hộp chọn". |
| 10 | A | Thông tin | `A/data/export/MarkdownZip.kt:25-30`, `:34-41`, `:134` | (a) `ZipOutputStream` chỉ `finish()`, không `close()`, nên `Deflater` giữ bộ nhớ native có bản rõ tới khi GC dọn. (b) Ảnh mất được ghi `[photo 1: lost]`, chữ tiếng Anh viết cứng, cả khi app dùng tiếng Việt. | (a) Chỉ T8 đọc được. (b) Người dùng tiếng Việt mở bài thấy chữ tiếng Anh. | (a) Gọi `end()` cho `Deflater` trong `finally`. (b) Lấy chữ từ `strings.xml`, hoặc ghi vào SPEC đây là định dạng cố định. |
| 11 | B | Thông tin | `A/data/backup/AndroidDisplayOutside.kt:19`; `docs/SPEC.md:970` | SPEC và KDoc nói khoá chưa từng chọn thì bỏ qua. Riêng `theme` luôn được ghi (`system`), và `AndroidDisplayOutsideTest` khẳng định điều đó. | Máy cũ chưa bao giờ chọn giao diện, máy mới đang để Tối. Khôi phục Thay thế: máy mới thành "Theo hệ thống". | Chỉ ghi `theme` khi DataStore có khoá, hoặc sửa SPEC và KDoc. |
| 12 | C | Thông tin | `A/security/AccessibilityServices.kt:17-24`; `A/ui/settings/PrivacyRows.kt:55-65` | (a) Trên Android 10–13, dịch vụ khai loại phản hồi bằng 0 không có trong danh sách hệ thống trả về (nhánh Android 10 và 13 thiếu ngoại lệ, từ 14 đã có). (b) Chỉ hiện **tên** do app kia tự đặt. (c) Đọc danh sách "đã tin" lỗi thì ẩn luôn cả nhóm, kể cả cảnh báo. | (a) App độc hại né được cảnh báo trên máy cũ; máy chính Android 16 không bị. (b) App độc hại tự đặt tên giống dịch vụ của Google, người dùng bấm "Tôi tin app này". (c) CSDL lỗi đọc: không thấy cảnh báo. | (a) Đọc thêm `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`, hoặc ghi giới hạn. (b) Hiện thêm tên gói. (c) Lỗi đọc thì coi như chưa tin dịch vụ nào. |
| 13 | D | Thông tin | `A/ui/settings/OpenSource.kt:37` | File native của JNA có chứa `libffi`, giấy phép MIT, yêu cầu kèm thông báo bản quyền. Danh sách chưa có. Test không thấy được thư viện nằm bên trong. | Không ảnh hưởng người dùng; thiếu sót về giấy phép. | Thêm mục "libffi (JNA)" với văn bản giấy phép. |
| 14 | A, B | Thông tin | `AT/domain/ExportMarkdownTest.kt`; `AI/data/ExportInstrumentedTest.kt`; `AT/domain/RestoreFakes.kt:42`; `A/di/AppModule.kt:265-271` | Khoảng trống test. | Chưa có test cho: huỷ khi không xoá được (#1); `GONE` sau khi đã ghi (#2); hơn 200 bài (trang thứ hai của `RoomExportSource`); `RoomRestoreStore.putDisplaySetting` từ chối khoá lạ (bản giả nhận mọi khoá); `showRestoredSettings` gọi lại `display.load()`. Test "thư mục app không có file mới" chỉ so trước và sau, không thấy file tạm tạo rồi xoá giữa chừng. | Thêm các ca này. Với file tạm: chụp danh sách file ngay trong lúc ghi (móc `onWrite`). |
| 15 | A, B | Thông tin | `docs/SPEC.md:534`, `:1207-1208`; `CLAUDE.md:14`; `res/values/strings.xml:435`, `:480-481` | Tài liệu và từ ngữ chưa khớp. | (a) `CLAUDE.md` vẫn cấm tuyệt đối ghi bản rõ ra đĩa, chưa nhắc ngoại lệ đã duyệt. (b) SPEC 7.5: gạch đầu dòng "Thay thế" nói không đụng `settings_secure`, gạch ngay sau nói ghi bốn khoá vào đó. (c) Chọn "Khoá ngay lập tức" thì cũng không xuất được, nhưng cảnh báo và SPEC 4.15 chưa nêu. (d) Chuỗi xuất dùng "cảm xúc"; glossary và cả app dùng "tâm trạng". (e) `a2f05a6` gộp ba việc (xuất, Riêng tư, Giới thiệu) trong một commit, trái CONVENTION 2.7. | Sửa (a) đến (d) trong cùng PR; (e) chỉ ghi nhận cho lần sau. |

Tổng: Cao 0, Trung bình 2 (#1, #2), Thấp 3 (#3 đến #5), Thông tin 10 (#6 đến #15).

## Bảng kiểm quyết định của chủ dự án

| Quyết định | Kết quả | Bằng chứng |
|---|---|---|
| Chỉ ghi luồng thẳng vào URI đã chọn, ảnh giải mã từng cái trong RAM, không file tạm hay cache | Đạt | `MarkdownZip` chỉ biết `OutputStream`; mảng ảnh bị xoá trong `finally`. Có test so file của app (giới hạn: #14) |
| Cảnh báo, mật khẩu (có đếm), một câu hỏi cuối | Đạt | `ExportScreen`, `PasswordCheck`; `ExportScreenTest` kiểm bộ đếm tăng và không tạo gì trước khi trả lời |
| Bằng chứng mật khẩu bắt buộc và dùng một lần | Đạt | `ExportMarkdown.run` gọi `consume()` trước mọi việc; huỷ hoặc tạo lại ViewModel thì phải nhập lại |
| Khoá giữa chừng thì dừng và xoá file dở | Đạt khi xoá được | `GuardedOutput` kiểm ở mỗi lần ghi và một lần sau khi đóng file. Không xoá được: #1, #2 |
| Không có thùng rác, không có mẫu bài | Đạt | `RoomExportSource` lọc `isDeleted`, không đọc mẫu bài. Có test trên CSDL thật (chưa chạy) |
| Backup chỉ mang sáu cài đặt, không có cài đặt bảo mật hay của máy | Đạt | `BackupSettingsSource` đọc theo tên; writer kiểm lại. Có test với danh sách khoá cấm |
| Gộp giữ của máy; Thay thế và nhật ký trống lấy của backup; thiếu thì giữ | Đạt, trừ chi tiết #11 | `RestoreSink.settings`; nút cho nhật ký trống dùng `REPLACE`. Test JVM và test trên máy |
| Tin từng dịch vụ một; màn khoá khôi phục nêu tất cả | Đạt | `accessibility_trusted` theo id; `RecoveryKeyReaders` nằm trong `VisibleRecoveryKey`, dùng chung cho cả hai màn |
| Giấy phép viết tay, có test, không thư viện mới | Đạt, thiếu `libffi` (#13) | `LicensesTest` đọc catalog và hai file build; diff không đổi dependency |

## Đã soi kỹ, không thấy lỗi

**A. Xuất**
- **File có sẵn chọn để ghi đè:** dấu "đã bắt đầu" cũ bị gỡ trước khi ghi URI mới. Chưa mở để ghi thì chỉ xoá khi provider báo đúng 0 byte; không rõ kích thước thì giữ.
- **Tiến trình chết ở từng bước:**
  - Trước khi mở file: giữ nguyên file.
  - Giữa lúc mở file và lúc ghi dấu "đã bắt đầu": file 0 byte nên bị xoá.
  - Trong lúc ghi: xoá ở lần mở khoá sau.
  - Sau điểm hoàn tất: giữ file.
- **Huỷ đúng lúc hoàn tất:** lần gỡ dấu chạy `NonCancellable`. Theo mã `withContext`, nó không thể bị đổi thành huỷ sau khi đã ghi, nên file đã xong không bị xoá.
- **Tạo lại Activity:** ViewModel còn sống, `PickerGate.expect` không cho mở hộp chọn thứ hai, `cleanUpInterrupted` không đụng lượt đang chạy.
- **Khoá khi đang ở hộp chọn:** `PickerGate` dọn file rỗng và giữ file có sẵn. Ba loại file dùng chung cơ chế này.
- **Crash:** lỗi `Exception` trong lúc xuất thành `Failed`; `launchUnlocked` và `cleanUpInterrupted` bắt lỗi khoá và lỗi SQL. Ngoại lệ duy nhất tìm thấy là #9.
- **Tên trong ZIP:** chỉ có ngày và `[a-z0-9-]`, nên không có `..`, `/` hay tên trùng (kể cả tên ảnh). Mime lạ thành `.bin`.
- **YAML:** dấu ngoặc kép, gạch chéo ngược, ký tự điều khiển (kể cả U+0085) và U+2028/2029 đều được xử lý. Tiêu đề hay tag không thêm được trường.
- **Nơi bản rõ có thể lọt:** route chỉ có id bài, `ExportEntry.toString` chỉ có ngày, dấu trong CSDL chỉ có URI và tên file, tên gợi ý không có tiêu đề.

**B. Cài đặt trong backup**
- **Backup lạ:** được lọc ở reader, ở `RestoreSink` và ở `putDisplaySetting`. Giá trị lạ nhất còn lọt là cỡ chữ 0.5–2.0, đúng SPEC 7.1; trang Cài đặt hiện được, không crash.
- **Rollback:** bốn khoá nằm trong transaction; giao diện và ngôn ngữ chỉ áp dụng sau commit, lỗi ở đó không đổi kết quả khôi phục.
- **Đổi ngôn ngữ làm Activity tạo lại:** kết quả nằm trong ViewModel của màn nên vẫn còn. Suy ra từ mã, chưa thử trên máy.
- **Backup tự động khi đang khoá:** đọc bốn khoá qua phiên riêng, hai khoá kia không cần CSDL.

**C và D**
- `<queries>` chỉ khai đúng một intent, không thêm quyền.
- Dịch vụ có sẵn trên máy, kể cả đã cập nhật, không bị nêu tên. Danh sách được đọc lại ở mỗi lần `ON_RESUME`.
- Chuỗi mới có đủ ở `values` và `values-en`.

## Còn phải kiểm trên điện thoại

- Toàn bộ mục "Giai đoạn 3e-2" trong `docs/PENDING-DEVICE.md`, gồm `ExportInstrumentedTest` và ba lớp test cần chạy lại.
- #1: xuất vào Google Drive khi mất mạng, bấm Huỷ giữa chừng; xem file còn không và app có báo không. Thử cả khoá rồi mở khoá thật nhanh.
- #2: xuất ra USB OTG hoặc thẻ nhớ, rút ra giữa chừng; đọc câu báo, rồi cắm lại xem file còn không.
- #3: đo thời gian xuất một nhật ký nhiều ảnh vào bộ nhớ máy và vào Google Drive.
- Khôi phục Thay thế có đổi ngôn ngữ, cả từ Cài đặt lẫn ngay sau thiết lập lần đầu: màn kết quả còn nguyên sau khi Activity tạo lại.
- File `.md` và `.zip` giữ đúng tên ở Tải xuống và Google Drive, không bị thêm đuôi.
- Cảnh báo trợ năng với một dịch vụ thật trên Android 16: đúng tên, và mất ngay khi tắt dịch vụ rồi quay lại app.

## Xử lý (2026-12-16, cùng nhánh `phase-3e-2`)

| # | Trạng thái | Cách xử lý |
|---|---|---|
| 1 | Đã sửa | Lượt xuất bị huỷ hoặc bị khoá mà còn file thì kết quả vào hộp báo chung (tên file), trước khi gỡ dấu. `cleanUpInterrupted` chờ lượt đang dọn. Test: huỷ khi không xoá được; khoá rồi mở khoá lúc đang xoá. (c) có giới hạn, ghi ở SPEC 4.15: màn "Xoá toàn bộ dữ liệu" nhắc tự xoá file đã xuất. (d) bấm Huỷ đúng sau điểm hoàn tất thì màn hình báo "Đã xuất"; bấm Back đúng lúc đó thì vẫn không báo |
| 2 | Đã sửa | Đã ghi mà lúc xoá không thấy file: kết quả riêng (`MISSING`), nói rõ file có thể còn trên thẻ nhớ hay USB. Test cho cả lúc đang xuất và sau khi app bị giết |
| 3 | Đã sửa | Bộ đệm 64 KiB đặt ngoài `GuardedOutput`. Ảnh vẫn nén như cũ; tốc độ đo trên điện thoại |
| 4 | Đã sửa | Màn "Xoá toàn bộ dữ liệu" nói thêm về file đã xuất |
| 5 | Đã sửa | Câu mới chỉ nói các cài đặt hiển thị **có trong** bản sao lưu |
| 6 | Đã sửa phần chính | Bấm Huỷ thì màn "Đang dừng" giữ tới khi dọn xong. Rời màn hình rồi vào xuất lại thật nhanh thì lượt mới phải chờ; huỷ hay khoá đúng lúc chờ đó còn để lại một file rỗng, không có nội dung |
| 7, 8 | Ghi giới hạn | SPEC 4.15 |
| 9 | Đã sửa phần crash | Không mở được hộp chọn thì như người dùng bấm huỷ; câu báo riêng để ở BACKLOG |
| 10 | Đã sửa | (a) đóng `ZipOutputStream`; (b) SPEC ghi là định dạng cố định |
| 11 | Đã sửa | `theme` chỉ được mang theo khi người dùng đã chọn |
| 12 | Đã sửa (b), (c) | Hiện thêm tên gói; không đọc được danh sách đã tin thì vẫn cảnh báo. (a) ghi giới hạn ở SPEC 4.15 |
| 13 | Đã sửa | Thêm giấy phép `libffi` (từ kho JNA, thẻ 5.19.1) |
| 14 | Đã sửa gần hết | Đã thêm test cho #1, #2, trang thứ hai, `putDisplaySetting`, và so tệp của app ngay trong lúc ghi. Chưa có test cho việc nối `showRestoredSettings` trong `AppModule` |
| 15 | Đã sửa (b), (c), (d) | (a) `CLAUDE.md` là file của chủ dự án: chờ quyết định. (e) ghi nhận cho lần sau |

## Kiểm lại (2026-12-16, cùng người review, tại `ae5d193`)

Không còn mục Cao hay Trung bình.

| # | Mức độ | Nội dung | Trạng thái |
|---|---|---|---|
| N1 | Thấp | Xuất lỗi (không do huỷ hay khoá) mà không xoá được file thì chỉ màn Xuất báo; app khoá trước khi đọc là mất lời báo | Đã sửa: file có thể còn đọc được thì luôn vào hộp báo chung; có test. Chưa được kiểm lại lần nữa |
| I2–I4 | Thông tin | Lời báo thừa: sau khi app bị giết, hai lần liên tiếp, hoặc sau "Xoá toàn bộ dữ liệu" | Chấp nhận, nghiêng về an toàn |
