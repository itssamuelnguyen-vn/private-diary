# Review độc lập: giới hạn khi đọc `.pdbak` và `.pdpkg` (`fix/archive-read-limits`)

## Phạm vi

- `git diff origin/main HEAD` (commit 5a2de70), SPEC 3.2, 5.4, 7.1, 7.2, 7.5, và code gọi tới ở androidApp và desktopApp.
- Không sửa repo, không chạy Gradle hay test. CI của nhánh chưa được kiểm.
- Đối chiếu bytecode `kotlinx-serialization-json` 1.13.0, đúng bản trong `libs.versions.toml`.
- Có chạy một chương trình Java nhỏ ngoài repo, dùng bản chép lại của thuật toán `JsonDepth`.

## Kết luận

**Không có mục Cao hay Trung bình.** Có 4 mục Thấp và 3 mục Thông tin. Nên xử lý #1 và #4 trong PR này; #2 và #3 có thể ghi BACKLOG.

Viết tắt: `S` = `shared/src/jvmSharedMain/kotlin/app/privatediary/shared`, `T` = `shared/src/jvmTest/kotlin/app/privatediary/shared`, `A` = `androidApp/src/main/kotlin/app/privatediary`.

## Phát hiện

| # | Mức độ | file:dòng | Mô tả | Kịch bản | Cách sửa đề xuất |
|---|---|---|---|---|---|
| 1 | Thấp (ngưỡng mới; cách báo lỗi có từ trước) | `S/backup/BackupLimits.kt:22`; `S/backup/BackupRules.kt:31`; `docs/SPEC.md` 7.1 (đoạn "Siết ngày 2026-12-17"); `A/domain/ManualBackup.kt:172-174`; `strings.xml:153`, `:170`, `:215` | SPEC nói 32 GiB "luôn chạm trước 50 000 ảnh". Điều này chỉ đúng khi ảnh trung bình trên khoảng 687 KB. App không phóng to ảnh nhỏ, nên ảnh chụp màn hình hay ảnh từ app nhắn tin có thể nhẹ hơn nhiều. App không có giới hạn hay cảnh báo về tổng số ảnh. | 1) Nhật ký có 50 001 ảnh, trung bình 300 KB (khoảng 15 GB). 2) `checkManifest` ném `TooLarge("attachments")`. 3) Sao lưu thủ công báo "Thử lại hoặc chọn nơi lưu khác", tự động báo "bị lỗi… thử lại ở lần khoá sau"; cả hai lời khuyên đều vô ích. 4) Bản cũ có 50 001–100 000 ảnh nay không khôi phục được, báo "không phải bản sao lưu… hoặc đã bị sửa". 5) Nếu người dùng chọn ghi đè một bản cũ, file bị mở bằng `wt` trước khi kiểm manifest, rồi bị xoá: mất luôn bản cũ. Cần khoảng 14 ảnh mỗi ngày trong 10 năm nên rất khó gặp. | Sửa chữ "luôn" trong SPEC. Ghi BACKLOG: báo riêng khi vượt giới hạn, và kiểm manifest trước khi mở file đích. Nếu muốn chắc hơn thì giữ 100 000 ảnh với manifest 32 MiB. |
| 2 | Thấp (có từ trước, PR chưa che) | `S/backup/BackupRules.kt:26`, `:77`, `:94` | `.pdbak` không giới hạn **số bài**. `entryIds` giữ mọi id trong RAM. `.pdpkg` đã chặn 10 000 bài. BACKLOG lại đánh dấu xong mục "Gia cố thêm việc đọc… số phần tử". | 1) Dòng ngắn nhất khoảng 138 byte, nên 2 GiB chứa khoảng 15 triệu bài. 2) Mỗi id tốn khoảng 80 byte trở lên, tức hơn 1 GB heap (ước tính). 3) Người dùng mở file lạ kèm mật khẩu được cho. 4) Lượt 1 ném `OutOfMemoryError`; các ViewModel chỉ bắt `Exception`, nên app tắt. Chưa ghi gì, không mất dữ liệu. | Thêm `maxEntries` (ví dụ 1 000 000), kiểm ở `counts.entries` và trong lúc đọc. Đây là luật mới, chủ dự án quyết. Nếu để sau thì ghi BACKLOG. |
| 3 | Thấp (cơ chế có từ trước; giới hạn mới thêm lỗi lặp chắc chắn) | `A/domain/AutoBackup.kt:274-278`; `A/domain/AutoBackupRunner.kt:320-325` | `TooLarge` thành `FAILED`, không thuộc nhóm chờ 24 giờ. SPEC 7.3 muốn lỗi chỉ người dùng sửa được không đưa DEK ra ngoài phiên ở mỗi lần khoá. | Nhật ký vượt giới hạn và đã đến hạn: mỗi lần khoá đều chép DEK, tạo `.tmp`, lỗi, xoá, rồi lặp lại mãi. | Cho `BackupException.TooLarge` vào nhóm chờ 24 giờ, kèm thông báo riêng. Làm cùng #1. |
| 4 | Thấp (test) | `S/backup/BackupRules.kt:95-97`; `T/backup/BackupZipTest.kt:294`, `:303` | a) Không test nào chạm tới kiểm 10 000 tag/ảnh mỗi bài ở writer. b) Mẫu bài chỉ được test qua `counts`, không qua `BoundedList` lúc đọc. c) `aSizeDeclaredInTheZipIsNotBelieved` chỉ đòi `BadArchive`, không kiểm nguyên nhân. | a) Xoá dòng 95–97 thì mọi test vẫn xanh. b) Bỏ `limits.maxTemplates` ở `decodeList` vẫn xanh. c) Nếu `declare` sau này ghi lệch chỗ và làm hỏng tên file, test vẫn xanh. Hiện nó ghi đúng chỗ. | a) Test writer với 10 001 tag. b) Thêm ca `templates.json` có 2 mẫu với `maxTemplates = 1`. c) Thêm `assertIs<ZipException>(e.cause)` như các test bên cạnh. |
| 5 | Thông tin | `docs/SPEC.md` 7.1 | a) "Năm dòng giữa" thật ra là **sáu** dòng. b) "Độ lồng nhau: 16 cấp" không áp cho header; header không đi qua `JsonDepth`. c) "Writer từ chối như reader" không đúng với các giới hạn byte của `.pdbak` (16 MiB mỗi file nhỏ, 16 MiB mỗi dòng, tổng gồm cả bài): writer không kiểm, bước đọc lại sau khi ghi mới phát hiện (có từ trước). | Người đọc SPEC hiểu sai phạm vi. Không có lỗi chạy. | Sửa ba câu này. |
| 6 | Thông tin, **Nghi ngờ** | `S/backup/BackupReader.kt:192`; `BackupModel.kt` (`BackupSettings.values`) | `settings.json` không giới hạn số khoá (có từ trước). | 16 MiB khoá ngắn khác nhau là khoảng 1,6 triệu phần tử, ước tính 140 MB heap. Chưa xác nhận có làm app tắt hay không. | Giới hạn số khoá lúc đọc, ví dụ 1 000. |
| 7 | Thông tin | `S/backup/BackupException.kt:49-53` | KDoc của `TooLarge` thiếu giá trị `"tags or images of one entry"` mà writer dùng. | Không ảnh hưởng lúc chạy. | Thêm vào KDoc, hoặc dùng hai tên như reader. |

## Đã kiểm và thấy đúng

**1. `JsonDepth` so với thư viện**
- Lexer chỉ mở chuỗi ở `"`. Nháy đơn, `/*` và `//` không có nghĩa đặc biệt, vì `isLenient` và `allowComments` đều tắt.
- `\` ngoài chuỗi không thoát gì, ở cả hai bên. Sau `\u` thư viện đòi 4 chữ số hex, nên không giấu được nháy hay ngoặc.
- Byte UTF-8 nhiều byte luôn ≥ 0x80. UTF-8 sai bị từ chối trước khi phân tích. BOM và chuỗi không đóng thì thư viện từ chối.
- Ngoặc đóng sai loại: `JsonDepth` trừ cấp, nhưng thư viện dừng ngay tại đó, nên không đi sâu hơn được.
- Chạy thử 400 000 chuỗi ngẫu nhiên: 250 772 chuỗi đọc được, độ sâu khớp ở tất cả. Phép thử dùng bộ đọc cây; đường `skipElement` được kiểm bằng cách đọc bytecode.
- JSON của app sâu nhất 3 cấp, nên không file hợp lệ nào bị từ chối.
- Mọi file JSON bên trong hai định dạng đều đi qua `decodeAndWipe`, nên đều qua `JsonDepth`.
- Header không đi qua nhưng an toàn. `.pdbak` từ chối khoá lạ ngay. `.pdpkg` đọc thành cây, nhưng bản 1.13.0 tự dừng ở 400 cấp. Đã thử header 65 KB toàn ngoặc với stack 256 KB, 512 KB và 1 MB: luôn là `JsonDecodingException`, tức `MalformedHeader`, không tràn stack.

**2. RAM và thời gian**
- Khoá lặp lại và mảng phẳng dưới khoá lạ chỉ tốn theo kích thước dòng hay file đã bị chặn.
- Danh sách ảnh của manifest được đếm sau khi giải mã, nhưng 16 MiB chỉ chứa khoảng 210 000 dòng ngắn nhất, vẫn chịu được.
- `.pdpkg`: bản xem trước, hash từng dòng, tag và id đều có giới hạn.
- Phép kiểm chỗ trống khi nhập gói không tràn số. Khôi phục `.pdbak` không có phép kiểm này (có từ trước); hết chỗ thì rollback.
- Tên tag rất dài trong `.pdbak` (NFC chậm) có từ trước và đã ghi BACKLOG.

**3. Dữ liệu thật**
- Ảnh mỗi bài: tối đa 20 khi thêm trên máy, 1 000 khi nhập gói, đều dưới 10 000. Tag nhập từ gói tối đa 50 mỗi bài.
- Bài và ảnh trong thùng rác có tính vào tổng số ảnh, không có giới hạn riêng.
- 100 000 tag cần hơn 10 gói nhồi đầy; 10 000 mẫu bài không đạt tới bằng tay.
- Nhật ký trên 32 GiB ảnh trước đây cũng hỏng ở bước đọc lại. Nay lỗi sớm hơn, không mất thêm gì.
- Dòng manifest dài nhất là 306 byte. 50 000 dòng cộng phần dư là 15,4 triệu byte, dưới 16 777 216.

**4. Phép cộng và thứ tự:** số lượng, trùng id, rồi từng ảnh (≥ 0 và ≤ 32 MiB) đều được kiểm trước phép cộng. Tổng lớn nhất khoảng 1,7 × 10¹², không tràn `Long`.

**5. Ngoại lệ**
- `TooManyElementsException` được bắt trước `SerializationException` ở cả hai reader. `bytes.wipe()` nằm trong `finally`, chạy cả khi `JsonDepth` ném.
- Lượt 1 lỗi thì khoá BK/PK bị xoá. Lượt 2 lỗi thì `abort`, rollback và xoá ảnh mới ghi.
- Android: kiểm tra file, khôi phục và nhập gói báo file hỏng; sao lưu thủ công và tự động báo lỗi rồi xoá file dở.
- Desktop: báo "Không ghi được" và xoá `.part`.

**6. Test (lần theo tay)**
- Test lồng sâu: bỏ `JsonDepth` thì kết quả thành `BadArchive`, nên test đỏ đúng lý do.
- Test tổng khai báo: 1 025 id khác nhau, mỗi ảnh đúng 32 MiB, nên chỉ phép cộng từ chối. Có kiểm cả writer.
- `aSizeDeclaredInTheZipIsNotBelieved`: file gốc đi tới `finish()` và ra `ManifestMismatch`. File đã sửa bị đọc tới hết luồng, `ZipInputStream` ném `ZipException`, thành `BadArchive`. Xanh đúng lý do, trừ điểm yếu ở #4c.
- Test manifest vừa giới hạn dùng giá trị dài nhất mà luật cho phép, cùng cấu hình JSON với writer.

**7. Golden file và tài liệu:** không golden file nào bị đụng; phiên bản định dạng giữ nguyên. Các con số trong SPEC khớp code, trừ các câu ở #1 và #5. BACKLOG khớp, trừ phần số bài ở #2.

## Xử lý (2026-12-17, PR #89)

| # | Trạng thái | Cách xử lý |
|---|---|---|
| 1 | Đã sửa phần chính | Giữ 100 000 ảnh, manifest 32 MiB: không bản sao lưu cũ nào bị từ chối vì số ảnh. Phần báo đúng lý do: BACKLOG |
| 2 | Đã sửa | Tối đa 1 000 000 bài, ở `counts` và lúc đọc. Có test |
| 3 | Ghi BACKLOG | Cùng mục với #1 |
| 4 | Đã sửa | Test writer với 10 001 tag và ảnh; `templates.json` lúc đọc; kiểm nguyên nhân lỗi ZIP |
| 5 | Đã sửa | Viết lại đoạn trong SPEC 7.1 |
| 6 | Đã sửa | `settings.json` tối đa 1 MiB. Có test |
| 7 | Đã sửa | Writer dùng cùng tên lỗi với reader |
