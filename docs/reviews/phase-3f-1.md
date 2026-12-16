# Review Giai đoạn 3f-1: giới hạn số tag trong gói `.pdpkg`

- Mã đã xem: `dd63220` (một commit, cha là `591cbdf`), đọc trong worktree riêng. Commit này chưa nằm trên `d133446` (PR #79). Phần lệch chỉ là `CLAUDE.md`, `CONVENTION.md`, `build.gradle.kts` và các dòng khác của SPEC.
- Ngày: 2026-12-16
- Phạm vi: `git show dd63220` (22 file)
  - **A.** Luật 50 tag mỗi bài và 10 000 tag khác nhau mỗi gói, trong reader và writer của `shared`
  - **B.** Desktop: lưu bản nháp, ô nhập tag, xuất gói
  - **C.** Android: đường nhập gói (không đổi mã)
- Tham chiếu: `docs/SPEC.md` mục 1.3, 5.2, 5.3, 5.4, 7.1; `CLAUDE.md`; `CONVENTION.md` mục 5; `docs/BACKLOG.md`; `docs/reviews/phase-5d.md` #3.
- Người review là một phiên agent mới, không xem quá trình viết mã. Không sửa file nào của dự án.

| Viết tắt | Đường dẫn |
|---|---|
| `SH/` | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/` |
| `D/` | `desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/` |
| `DT/` | `desktopApp/src/jvmTest/kotlin/app/privatediary/desktop/` |
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |

## Kết luận

**Không có mục Cao. Có 2 mục Trung bình (#1, #2).**

- Hai giới hạn được kiểm đúng chỗ: ở lượt 1 trước khi ghi gì, và lại ở lượt 2. Writer và reader dùng chung một bộ kiểm tra tag.
- Danh sách tag dài không còn tích lại trong RAM qua các bài. Nhưng một gói cố ý tạo ra vẫn làm treo lượt nhập nhiều giờ bằng **một tag duy nhất** (#1, lỗi có từ trước), và vẫn tốn nhiều RAM khi giải mã một dòng (#3).
- Không bản nháp cũ nào bị hỏng, bị huỷ hay không mở được. Nhưng chữ **mới gõ** vào một bản nháp cũ có hơn 50 tag sẽ mất nếu người dùng chuyển bài hoặc đóng app (#2).
- `TooManyTags` được bắt ở mọi nơi có thể ném ra.

## Cách kiểm

- Đọc mã và lần theo từng đường gọi. **Không chạy** Gradle, test, app, adb hay máy ảo, và không xem kết quả CI. Các test mới chỉ được đọc.
- Có chạy một chương trình Java nhỏ ngoài dự án, bằng JBR trên laptop, không dùng mã hay dữ liệu của dự án. Nó đo `java.text.Normalizer` và chi phí xử lý tag trùng. Số đo ở #1 lấy từ đây, **chưa đo trên điện thoại**.
- Mức dùng RAM ở #3 là ước tính, chưa đo.

## Phát hiện

| # | Mức độ | file:dòng | Mô tả | Kịch bản cụ thể | Cách sửa đề xuất |
|---|---|---|---|---|---|
| 1 | **Trung bình** (có từ trước 3f-1) | `SH/container/TagNames.kt:37`; `SH/transfer/PackageArchive.kt:92-98` | `TagNames.problem` chuẩn hoá NFC **cả tên tag** rồi mới đếm 64 ký tự. Với chuỗi dấu kết hợp xen kẽ hai lớp (U+0301, U+0316), NFC tốn thời gian theo bình phương độ dài. Một tag được dài tới gần 16 MiB (giới hạn của dòng). | Gói có một bài, một tag gồm `a` và hàng triệu cặp dấu; nén lại rất nhỏ. Người dùng nhập mật khẩu chuyển giao mà người gửi đưa. Đo trên laptop: tag 160 KB mất 13,6 giây, 320 KB mất 55 giây, 640 KB mất 123 giây; ngoại suy cho 16 MiB là **nhiều giờ**. `GuardedInput` chỉ kiểm khoá ở lần đọc kế tiếp, nên khoá app hay rời màn hình đều không dừng được vòng tính này. CPU chạy mãi và khoá gói PK còn trong RAM tới khi app bị tắt hẳn. Không ghi gì vào nhật ký. | Trước khi gọi NFC, từ chối tên có hơn 256 điểm mã ("Tag too long"). Ngưỡng này không loại nhầm tag hợp lệ: một ký tự phân rã thành tối đa 4 điểm mã (đã kiểm trên toàn bảng Unicode của JBR). Thêm test với một tag dài hàng trăm KB, có giới hạn thời gian. |
| 2 | **Trung bình** (hiếm) | `D/ui/main/MainViewModel.kt:281-285`, `:291-310`; `D/ui/AppController.kt` (`shutDown`); `D/outbox/OutboxStore.kt:290` | `select()` và `newDraft()` gọi `editor.save()` rồi mở bài khác **dù lưu lỗi**, nên chữ chưa lưu bị bỏ. Lỗ hổng có từ trước, nhưng 3f-1 làm nó xảy ra **chắc chắn** với mọi bản nháp cũ có hơn 50 tag, vốn trước đây lưu được. Trái SPEC 5.2 (dòng 632): bản nháp không lưu được thì "giữ nguyên chữ". | Mở bản nháp cũ có 53 tag, viết thêm ba đoạn. Tự lưu lỗi. Bấm một bài khác hoặc `Ctrl+N`: ba đoạn mất, không có câu hỏi. Đóng cửa sổ cũng mất, vì chữ khoá không lưu được chỉ nằm trong RAM. Ở chế độ tập trung (F11), cả "Không lưu được" lẫn dòng báo số tag đều bị ẩn, nên không có dấu hiệu nào. Khoá rồi mở khoá thì **không** mất. Một tag dài hơn 64 ký tự cũng đi vào đường này từ trước. | Trong `select()` và `newDraft()`: nếu sau `save()` trạng thái là `FAILED` thì ở lại bài đang mở và báo. Khi đóng cửa sổ mà còn chữ chưa lưu được thì hỏi lại. Cho dòng báo lỗi hiện cả ở chế độ tập trung. Test: bản nháp 51 tag, sửa nội dung, chọn bài khác, chữ còn nguyên. |
| 3 | Thấp; **Nghi ngờ** về việc app có tắt thật hay không | `SH/transfer/PackageReader.kt:189`; `SH/transfer/PackageArchive.kt:92-98` | Số tag chỉ được đếm **sau khi** giải mã JSON cả dòng thành `List<String>`. Thông điệp commit nói gói lạ không còn làm cạn bộ nhớ bằng tag; điều đó đúng với phần cộng dồn giữa các bài, chưa đúng với một dòng. | Một dòng 16 MiB gồm `"a","a",…` có khoảng 4 triệu tag. Ước tính 150–200 MB RAM cùng lúc (chuỗi, danh sách, mảng byte, bộ đệm dòng). App không khai `largeHeap`, nên máy có heap nhỏ có thể hết bộ nhớ. `OutOfMemoryError` không phải `Exception` nên `guarded` không bắt và app tắt. Đang ở lượt 1 nên không ghi gì, không mất dữ liệu. `attachment_ids` có cùng đặc điểm. | Serializer riêng cho `tags` và `attachment_ids`, dừng khi số phần tử thô vượt một ngưỡng (ví dụ 1 000). Ngưỡng thô là luật mới, cần chủ dự án duyệt. Nếu không làm thì ghi giới hạn vào SPEC 5.4. |
| 4 | Thấp | `D/ui/main/TagEditor.kt:70`, `:119-121` | Ô tag chỉ giữ chữ khi bài **đã đủ** 50 tag trước lúc bấm Enter. Gõ nhiều tag cách nhau bằng dấu phẩy mà chỉ vừa một phần thì phần bị từ chối bị xoá khỏi ô. | Bài có 48 tag, gõ `a,b,c` rồi Enter: `a`, `b` được thêm, `c` mất. App lại báo "Bỏ bớt một tag rồi thêm lại", nhưng không còn thấy tag nào bị từ chối. Ngược lại, khi đã đủ 50 mà gõ một tag **đã có** thì chữ nằm lại, không có lời báo nào. | Sau khi thêm, chỉ để lại trong ô những tag chưa được nhận; tag đã có thì xoá khỏi ô. Test cho cả hai trường hợp. |
| 5 | Thấp | `D/ui/export/ExportDialogs.kt:207-208`; `D/ui/export/ExportViewModel.kt:181-182`; `D/ui/main/EditorViewModel.kt:139-156` | Lời báo khi xuất gộp hai nguyên nhân và không nói **bài nào**. `TooManyTags.inOneItem` có sẵn nhưng giao diện không dùng. Một bản nháp cũ chưa sửa vẫn chuyển được sang Sẵn sàng, vì không có gì phải lưu nên luật không được kiểm. | 40 bài Sẵn sàng, một bài cũ có 53 tag: cả gói bị từ chối. Người dùng phải mở từng bài để tìm, và phải gõ lại mật khẩu chuyển giao ở lần xuất sau. | Tách hai câu theo `inOneItem`. Với trường hợp một bài, nêu tiêu đề: `ExportUiState.ready` đã có danh sách tag của từng bài. Có thể báo ngay khi mở hộp thoại. |
| 6 | Thông tin | `D/ui/export/ExportDialogs.kt:208`; `desktopApp/src/jvmMain/resources/i18n/strings_vi.properties:46`; `strings_en.properties:46` | Số 10 000 in bằng `%s` nên hiện "10000" ở cả hai ngôn ngữ. Test dùng chính hàm `format` đó nên không thấy được. | "…các bài có quá 10000 tag khác nhau". | Dùng `%,d`: `Strings.locale` sẽ cho "10.000" và "10,000". |
| 7 | Thông tin | `shared/src/jvmTest/kotlin/app/privatediary/shared/transfer/PackageItemTest.kt`; `DT/ui/main/TagEditorTest.kt`; `DT/outbox/OutboxExportTest.kt` | Khoảng trống test. | Chưa có test cho: gộp NFC/NFD tại ngưỡng 50 (chỉ thử hoa/thường); đúng 10 000 tag khác nhau vẫn qua; nhiều tag cách bằng dấu phẩy (#4); tự lưu, bước lưu khi khoá, `restoreUnsaved` và chuyển bài với bản nháp quá 50 tag (#2); `ImportPackage.open` trả `Damaged` và không ghi gì khi gặp `TooManyTags`. | Thêm các ca này; ưu tiên ca của #1, #2 và #4. |
| 8 | Thông tin | `docs/SPEC.md:655`, `:718`; thông điệp commit | Tài liệu chưa khớp hết. | (a) SPEC 5.3 liệt kê giới hạn mỗi bản nháp (20 ảnh, JSON 16 MiB) nhưng thiếu 50 tag. (b) SPEC 5.4 chưa nói chữ mới gõ vào bản nháp quá giới hạn sẽ ra sao (#2). (c) Câu "can no longer exhaust the memory" trong commit rộng hơn mã (#3). | Sửa (a), (b) cùng PR; (c) nói hẹp lại trong mô tả PR. |

Tổng: Cao 0, Trung bình 2 (#1, #2), Thấp 3 (#3 đến #5), Thông tin 3 (#6 đến #8).

## Bảng kiểm quyết định của chủ dự án

| Quyết định | Kết quả | Bằng chứng |
|---|---|---|
| Tối đa 50 tag mỗi bài | Đạt | `normalizeTags` đếm sau khi gộp, dừng ngay ở tag khác thứ 51 |
| Tối đa 10 000 tag **khác nhau** mỗi gói | Đạt | `PackageContentCheck.tagKeys` gom theo `TagNames.key`; dùng lại tag không tính thêm |
| Chặn cả hai phía | Đạt | `PackageWriter.write` và `PackageReader` cùng đi qua `PackageContentCheck.item`. `checkItem` (lúc lưu bản nháp) dùng cùng `normalizeItem` |
| Không tăng phiên bản định dạng | Đạt | Không đổi header, `magic` hay `version` |
| Golden file cũ giữ nguyên | Đạt | Commit không đụng file nào trong `fixtures/` |

## Đã soi kỹ, không thấy lỗi

**A. Reader và writer**
- **Thứ tự:** ở lượt 1 không có sink nên không ghi gì. Ở lượt 2, bài được kiểm xong mới tới `sink.item`. Lỗi ở lượt 2 làm transaction rollback và xoá file ảnh mới.
- **RAM qua nhiều bài:** tập khoá tag dừng ở khoảng 10 050 tên ngắn. Danh sách xem trước chỉ giữ **số** tag và tiêu đề cắt 80 ký tự.
- **Tag trùng hàng loạt:** không làm RAM tăng theo. 4 triệu tag trùng mất khoảng 1 giây trên laptop. Tổng bị chặn bởi 2 GiB của `items.jsonl`, và việc khoá app có hiệu lực giữa các dòng.
- **10 000 bài, mỗi bài 50 tag:** tối đa 500 000 liên kết trong một transaction. Sẽ chậm nhưng có giới hạn, và dừng được khi khoá.
- **Cách đếm:** "Đà Lạt", "đà lạt" và dạng NFD cho cùng một khoá. `PackageImportSink` ghép tag bằng đúng khoá này, nên số đếm khớp số tag thật sự tạo ra.

**B. Desktop**
- **Bản nháp cũ quá 50 tag:** `load`, `list`, `version` và `readyDrafts` không kiểm số tag, nên bài vẫn mở và liệt kê được, không bị coi là hỏng. Chuyển Sẵn sàng về Nháp, thêm hoặc bỏ ảnh và huỷ bài vẫn chạy.
- **Khoá app:** `saveForLock` bắt `InvalidDraft` và giữ chữ trong RAM. Sau khi mở khoá, `restoreUnsaved` hiện lại chữ kèm thông báo; khoá lần nữa vẫn giữ.
- **"Đánh dấu đã gửi":** bài đang mở còn chữ chưa lưu thì không bị huỷ. Bài khác chỉ bị huỷ khi đúng bản đã xuất.
- **Xuất lỗi:** file `.part` được xoá, không có file đích, không có biên nhận nên không thể "Đánh dấu đã gửi".
- **Giao diện không cho lọt bài quá giới hạn:** danh sách tag trên màn hình luôn dài bằng hoặc hơn số tag sau khi gộp.
- **Tag bị từ chối:** không làm bài thành "chưa lưu", không kích hoạt tự lưu. Cờ tắt khi bỏ một tag hoặc mở bài khác.

**C. Ngoại lệ và chuỗi**
- **`TooManyTags`:** Android bắt bằng lớp cha `PackageException` ở cả `verify` và `failed`, rồi báo file hỏng, đúng SPEC. Desktop đổi thành `InvalidDraft` khi lưu và thành lời báo riêng khi xuất. Nhánh bắt `PackageException` mới trong `runExport` cũng vá một lỗi cũ: trước đây ngoại lệ này thoát ra ngoài.
- **Chuỗi:** ba chuỗi mới có đủ ở hai ngôn ngữ, số chỗ điền và thứ tự tham số đúng. Nội dung hai bản khớp nhau.
- **Test xuất với bản nháp cũ:** thật sự ghi một bản nháp 51 tag xuống đĩa rồi mở lại. Phép so "không còn file nào" liệt kê mọi file trong thư mục đích, nên có giá trị.

## Xử lý (2026-12-16, cùng nhánh `phase-3f-1`)

| # | Trạng thái | Cách xử lý |
|---|---|---|
| 1 | Đã sửa | Tên dài hơn 256 điểm mã bị từ chối trước khi chạy NFC. Test: tag 800 000 dấu bị từ chối ngay; 64 ký tự ở cách viết dài nhất vẫn nhận. Cùng chỗ yếu trong `.pdbak`: BACKLOG |
| 2 | Đã sửa | Không lưu được thì không rời bài: chọn bài khác và `Ctrl+N` ở lại và báo. Đóng cửa sổ thì hỏi (xem "Kiểm lại"). Chế độ tập trung hiện "Không lưu được". Test: `LeavingTest`, `CloseGuardTest` (gọi đúng hàm của nút X, chưa bấm cửa sổ thật) |
| 3 | Ghi giới hạn | SPEC 5.4 và BACKLOG: ngưỡng thô là luật định dạng mới, chờ chủ dự án |
| 4 | Đã sửa | Tag chưa có chỗ ở lại trong ô, tag đã có thì rời ô. Có test |
| 5 | Đã sửa | Hai câu riêng; câu cho một bài nêu tiêu đề bài đầu tiên quá giới hạn |
| 6 | Đã sửa | "10.000" và "10,000" |
| 7 | Đã sửa phần lớn | Thêm NFC/NFD ở tag thứ 50, đúng 10 000 tag, nhiều tag cách bằng dấu phẩy, chuyển bài, `Damaged` khi nhập. Chưa có test riêng cho bước lưu lúc khoá với bài quá 50 tag (đường giữ chữ đã có test với lỗi lưu khác) |
| 8 | Đã sửa (a), (b) | (c) Commit đầu nói rộng hơn mã; giới hạn thật ghi ở SPEC 5.4 |

## Kiểm lại (2026-12-16, cùng người review, tại `482a5f6`)

#1 đã sửa hẳn. Còn 1 mục Trung bình và 3 mục Thấp quanh việc đóng cửa sổ; cách "đóng thêm lần nữa mới bỏ" đã được thay bằng một hộp hỏi.

| Mức độ | Nội dung | Trạng thái |
|---|---|---|
| Trung bình | Đóng cửa sổ ở màn khoá khi còn chữ lần khoá trước chưa lưu được: mất, không báo | Đã sửa: `CloseGuard` hỏi ở mọi màn hình. Có test |
| Thấp | Bấm đúp nút X được coi là đồng ý | Đã sửa: chỉ nút trong hộp hỏi mới là đồng ý. Có test |
| Thấp | Lời đồng ý cũ còn hiệu lực | Đã sửa: không còn nhớ gì |
| Thấp | Bài mới chưa lưu được lần nào thì không huỷ được | Đã sửa. Có test |
| Thông tin | Dòng báo ở lại sai lúc; đĩa chậm; lỗi lạ khi lưu | Đã sửa: dòng báo tắt khi bài đổi trạng thái; đĩa không trả lời hay lỗi lạ thì hỏi |
| Thông tin | Khoá đúng lúc đang chuyển bài có thể mất vài giây chữ cuối (có từ trước, rất hẹp) | Chưa sửa, ghi BACKLOG |
