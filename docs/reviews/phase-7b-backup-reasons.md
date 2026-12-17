# Review bảo mật PR #113 `fix/backup-error-reason`: sao lưu báo đúng lý do

## Phạm vi
Tôi đọc `git diff origin/main HEAD` trên bản gộp `main` với nhánh (24 file). Tôi lần theo code liên quan ở `ManualBackup`, `AutoBackupRunner`, `AutoBackupTrigger`/`AutoBackupSetup`, `RoomBackupSource`, `AttachmentFiles`, `PhotoImages`, `BackupWriter`/`BackupReader`/`BackupRules`, `Restore`, `VerifyBackup`, `DatabaseHolder.withDb`, `LockNavigation` và các fake trong test. Tôi chỉ đọc code: không chạy Gradle hay test, không sửa gì trong repo.

## Kết luận
**Không có mục Cao hay Trung bình.** Không có nội dung nhật ký nào lọt vào exception, log, `AUTO_ERROR`, saved state hay `toString`. Phía đọc `.pdbak` và golden file giữ nguyên hành vi. Ở cả hai luồng, file đích chỉ được mở hoặc tạo sau khi `check()` xong. Có 4 mục Thấp (một lỗi phân loại, một chỗ chờ lâu hơn cần thiết, một chỗ hiểu nhầm phạm vi, thiếu test) và 4 mục Thông tin.

## Phát hiện

| # | Mức độ | file:dòng | Mô tả | Kịch bản | Cách sửa đề xuất |
|---|---|---|---|---|---|
| 1 | Thấp | `androidApp/.../data/backup/RoomBackupSource.kt:95` | `readImage` bắt mọi `IOException` rồi coi là ảnh hỏng. Nhưng chú thích của `AttachmentFiles.read` (dòng 32–34) phân biệt `AttachmentLostException` (mất file) với "`IOException` khác khi lần này không đọc được". `PhotoImages.decoded` cũng phân biệt hai loại: mất file là `Damaged`, `IOException` khác là `NotLoaded`. PR này gộp lỗi đọc tạm thời vào nhóm `AttachmentMismatch`. | 1) Trong lúc sao lưu tự động, `file.readBytes()` gặp lỗi EIO một lần. 2) Lỗi thành `AttachmentMismatch(id)`, `errorOf` cho ra `CONTENT`. 3) `waitingForUser` chặn sao lưu tự động 24 giờ, màn hình báo "nhật ký có chỗ cần sửa". Với sao lưu tay, app nói ảnh trong bài X hỏng, dù chạy lại là được. Bộ nhớ trong ít khi lỗi kiểu này, nên đây là chuyện hiếm. | Chỉ bắt `AttachmentLostException` và `CryptoException` (giống `PhotoImages`). Các `IOException` khác cứ để lan ra, thành `FAILED` hoặc `Unknown`. |
| 2 | Thấp | `androidApp/.../domain/AutoBackup.kt:283`; `ManualBackup.kt:204` | `CONTENT` không bị xoá khi người dùng đã sửa xong. Sao lưu tay thành công chỉ ghi `LAST_BACKUP`. `AUTO_ERROR` chỉ bị xoá khi sao lưu tự động thành công, hoặc khi bật/tắt lại. | 1) Sao lưu tự động gặp tag dài, ghi `CONTENT`. 2) Người dùng đổi tên tag, sao lưu tay thành công. 3) Trong tối đa 24 giờ, các lần khoá không chạy sao lưu tự động, màn hình vẫn báo lỗi `CONTENT`. Hết 24 giờ thì chạy lại bình thường, nên không có chuyện "không bao giờ chạy lại". Cách làm này khớp SPEC 7.3 và câu thông báo ("thử lại sau 24 giờ"). | Khi sao lưu tay thành công, xoá `AUTO_ERROR` nếu đang là `CONTENT`: bản tay vừa chứng minh nội dung đã sửa được. Không đổi gì với `KEYS_NEEDED` và `FOLDER`. |
| 3 | Thấp | `shared/.../backup/BackupWriter.kt:36`; `ManualBackup.kt:182` | `check()` chỉ kiểm manifest, tag và mẫu. Ảnh mất hoặc hỏng, đúng trường hợp hay gặp nhất mà mục BACKLOG nói tới, chỉ lộ ra trong lúc `write`, tức là sau khi file đích đã mở. SPEC ghi đúng phạm vi ("giới hạn, tag và mẫu"), nhưng tên PR và câu "file chọn ghi đè có thật giữ nguyên" dễ khiến người đọc nghĩ là áp dụng cho mọi lỗi. | 1) Người dùng chọn ghi đè lên bản sao lưu cũ. 2) Có một file ảnh bị mất. 3) `check()` qua, `openOutput` cắt cụt file cũ, `writingOver` chạy, sau đó lỗi `AttachmentMismatch`. 4) `holds` trả về false, `abandonAfter` xoá file. Bản cũ mất, dù màn hình nêu đúng bài có ảnh hỏng. Hành vi này đã có từ trước PR. | Trong `check()`, xem file của từng ảnh có tồn tại và đúng kích thước không (rẻ, không giải mã), để bắt được trường hợp mất file. Nếu không làm, ghi rõ trong PENDING-DEVICE rằng ảnh hỏng vẫn làm mất file chọn ghi đè. |
| 4 | Thấp | `androidApp/src/test/.../AutoBackupTest.kt:132`; BACKLOG | Thiếu test cho sao lưu tự động. Không test nào kiểm `AutoBackupRunner` gọi `check()` trước `createDocument`, hay `errorOf` biến `TooLarge`/`TagTooLong`/`AttachmentMismatch` thành `CONTENT` (chỉ `ManualBackupTest` dùng `checkError`). Vậy mà BACKLOG đã đánh dấu xong mục có điều kiện "Xong khi có test cho sao lưu thủ công và tự động". Tên test ở dòng 132 vẫn chỉ nói "stale keys or a lost folder" dù vòng lặp đã có thêm `CONTENT`. Phần đổi `IOException` thành `AttachmentMismatch` và `RoomBackupProblems` cũng không có unit test (đã dời sang kiểm trên máy). | Nếu sau này `errorOf` đổi thứ tự nhánh, hoặc `check()` bị dời ra sau `createDocument`, không test nào báo đỏ. | Thêm một test cho runner: `checkError = TooLarge` thì không có document nào được tạo, `AUTO_ERROR` là `CONTENT`, và lần khoá sau không giao DEK. Đổi tên test dòng 132. |
| 5 | Thông tin | `androidApp/.../ui/backup/BackupScreen.kt:151,155` | Chuỗi hiển thị lấy dữ liệu thô. `take(40)` cắt theo đơn vị UTF-16, có thể chia đôi cặp surrogate hoặc cụm emoji. Ký tự điều khiển hướng chữ (U+202E…) trong tên tag hoặc tiêu đề không được cô lập, nên có thể đảo ngược phần câu phía sau. Tiêu đề không bị cắt. Không có lỗi chèn định dạng: tên và tiêu đề chỉ là tham số của `stringResource`, hiển thị bằng Compose `Text`. Dữ liệu là của chính người dùng: tag dài hơn 256 ký tự chỉ có từ thời trước khi có giới hạn, còn `.pdpkg` chặn ký tự vô hình. | Một tag có RLO, bị cắt mất PDF ở ký tự thứ 40, làm câu "Đổi tên… rồi sao lưu lại" hiện ngược. | Cắt theo code point hoặc grapheme. Bọc tham số bằng `BidiFormatter.unicodeWrap` (hoặc FSI…PDI). Cắt tiêu đề như `PackageItemPreview.MAX_TITLE_CHARS`. |
| 6 | Thông tin | `androidApp/.../data/backup/RoomBackupProblems.kt:14` | `entryDao().get` không lọc `is_deleted`, và manifest gồm cả ảnh của bài trong Thùng rác. Câu "Bỏ ảnh đó khỏi bài" không nói bài có thể đang nằm trong Thùng rác. | Một ảnh hỏng thuộc bài đã xoá: người dùng tìm bài trong danh sách mà không thấy. | Khi `isDeleted`, nói thêm "(trong Thùng rác)". |
| 7 | Thông tin | `RoomBackupProblems.kt:11–17` | Để lấy ngày và tiêu đề, code đọc cả dòng `attachments` (kể cả `fileKey`; khoá có được xoá trong `finally`) và cả bài (kể cả `body`, là `String` không xoá được). Không lộ ra ngoài, nhưng giữ khoá và nội dung trong bộ nhớ nhiều hơn cần. | Không có kịch bản khai thác. | Dùng query chỉ lấy `entry_id`, `entry_date`, `title`. |
| 8 | Thông tin | `RoomBackupSource.kt` `manifest()` + `BackupWriter.check` | `check()` đọc lại `attachmentInfos`, `entryCount`, tag (2 lần) và mẫu (2 lần, gồm `body`). Rồi `write` đọc lại tất cả lần nữa. Chỉ là siêu dữ liệu, không đọc nội dung bài hay ảnh, nên chi phí nhỏ so với hạn 60 giây. | Không có kịch bản đáng kể. | Có thể bỏ qua, hoặc cho `check` trả về manifest để `write` dùng lại. |

## Đã kiểm và thấy đúng

**1) Nội dung nhật ký không lọt ra ngoài**
- `TagTooLong` có message cố định "Tag too long" và chỉ mang UUID. `AttachmentMismatch` cũng có message cố định. Test `aTooLongTagIsNamedByItsId…` kiểm tên tag không nằm trong message.
- `AUTO_ERROR` chỉ chứa `"<millis>|CONTENT"`.
- `LongTag` và `DamagedPhoto` tự che `toString`. Vì vậy `Result.Failed` và `CreateStep.Failed`, dù là data class, cũng không in ra nội dung.
- Không có `Log`, `println` hay Timber nào trong `domain`, `data/backup`, `ui/backup`.
- `CreateStep` nằm trong `mutableStateOf` của ViewModel, không dùng `SavedStateHandle` hay `rememberSaveable`. Màn Sao lưu là màn được bảo vệ (`isProtected` = không public): khi khoá, `leaveProtectedScreens` huỷ ViewModel.

**2) Phía đọc `.pdbak` không đổi hành vi**
- `TagTooLong` là lớp con của `InvalidContent`, message giữ nguyên.
- `VerifyBackup.mapErrors` vẫn cho ra `Damaged` qua nhánh `else`. `Restore.kt:112/190` vẫn bắt `BackupException` thành `DAMAGED`. Desktop không bắt `BackupException`. Không có golden file nào thay đổi.

**3) `engine.check()` chạy trước khi mở file đích**
- Sao lưu tay: `check()` chạy trước `untouched.opening` và `openOutput`, sau `passKekFor`. Không đường nào mở file đích sớm hơn: `claim` chỉ gọi `keep`, `displayName`, `size`.
- Khoá giữa lúc `check()`: `withDb` ném `SessionLockedException`, kết quả là `Interrupted`, file chọn ghi đè được giữ. Bị huỷ giữa lúc `check()`: `settings.put` tiếp theo ném `CancellationException`, rồi `abandonAfter` giữ file cũ nhờ `holds`.
- Test "over the limits" có ý nghĩa thật: `FakeBackupDocuments.openOutput` gọi `reset()`, nên nếu file bị mở trước thì nội dung sẽ khác.
- Sao lưu tự động: `check()` nằm trong khối `try` của `write()`, trước `createDocument`, nên lỗi không để lại file nào trong thư mục. Watchdog vẫn bao cả `check()`. Quá hạn chót thì vẫn là `INTERRUPTED`, vì `elapsedMs() >= deadline` được xét trước `errorOf`.

**4) `RoomBackupSource` và `RoomBackupProblems`**
- `SessionLockedException` là `IllegalStateException`, và `query` nằm ngoài `try` của `readImage`, nên không bị nuốt.
- `fileKey` được xoá trong `finally` ở mọi nhánh; khi không có dòng nào thì không có khoá để xoá. `RoomBackupProblems.photoEntry` cũng xoá `fileKey` trong `finally`.
- Lookup chạy trong `withContext(NonCancellable)` và `withDb` tự chuyển sang luồng IO. `problemOrUnknown` không bao giờ ném lỗi, ngoài `CancellationException`. `abandonAfter` vẫn chạy sau lookup.

**5) Sao lưu tự động và màn hình**
- `CONTENT` có chuỗi riêng trong `AutoBackupSection.errorText` (`when` đủ nhánh), có cả bản Việt và Anh.
- Sau 24 giờ, `waitingForUser` thả ra và sao lưu tự động chạy lại. Bật lại thì xoá lỗi (`AutoBackupSetup.enable/disable`).

**6) Test kiểm đúng điều tên test nói**
- `ManualBackupTest`: test 1 đúng như tên. Test 2 kiểm `LongTag`, `DamagedPhoto` và `Unknown` qua một lookup giả; cách nối chuỗi nguyên nhân (cause chain) trong `problemOf` cũng hợp lý.
- `BackupZipTest`: test mới đúng như tên. Phần "trước khi ghi gì" đúng một cách hiển nhiên, vì `check()` vốn không ghi gì.

## Kết quả xử lý

| # | Kết quả |
|---|---|
| 1 | Đã sửa: chỉ `AttachmentLostException` (mất file) và `CryptoException` (hỏng) thành "ảnh cần sửa"; lỗi đọc khác đi lên như cũ. |
| 2 | Đã sửa: sao lưu tay thành công xoá lỗi `CONTENT` của sao lưu tự động (không đụng `KEYS_NEEDED`, `FOLDER`), có test. |
| 3 | Ghi vào PENDING-DEVICE: ảnh mất hay hỏng chỉ lộ ra lúc ghi, nên file chọn để ghi đè vẫn bị xoá; khuyên sao lưu vào file mới. |
| 4 | Đã sửa: test cho sao lưu tự động (không tạo file, lỗi `CONTENT`), đổi tên test 24 giờ. |
| 5 | Đã sửa: cắt theo code point, bọc bằng `BidiFormatter.unicodeWrap`, cắt cả tiêu đề. |
| 6, 7, 8 | Ghi nhận, chưa sửa. |
