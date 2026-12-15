# Review độc lập: giai đoạn 5d, nhập gói chuyển `.pdpkg` trên Android (`phase-5d`)

- PR được review: #65 (`phase-5d`), commit `36213d5` (`feat(transfer): import .pdpkg packages on Android`). Merge-base với `main`: `e15d7a8`.
- Ngày: 2026-12-15
- Tham chiếu: `docs/SPEC.md` mục 3.2, 4.2, 4.14, 5.4 (kể cả đoạn mới "Hiện thực 5d", định dạng `.pdpkg` và giới hạn đã biết), 6.6, 7.3, 7.5, 9; `docs/design/glossary.md`; `CLAUDE.md`; `CONVENTION.md` §5. PR đụng tới định dạng file (`.pdpkg`), khoá gói PK và mật khẩu chuyển giao, nên theo §5 phải có review độc lập đầy đủ.
- Đối chiếu với các quyết định chủ dự án đã duyệt: từ chối gói `device` trước KDF; mật khẩu chuyển giao gõ sai không tính vào bộ đếm màn khoá; `origin_device` NULL; xem trước đánh dấu bài đã có và transaction kiểm lại; ảnh lấy id mới; không ghi `received_items` (giới hạn đã biết); nhận quá 20 ảnh/bài nếu gói có; giữ `created_at`/`updated_at`; báo riêng `KdfFailed`; dấu thao tác dở báo sau khi mở khoá; nhãn "từ laptop". Phần thêm: (A) hỏi "Xoá file gói khỏi máy?" và chỉ xoá khi đồng ý; (B) so dung lượng trống trước lượt 2; (C) chỉ vào BACKLOG.
- Phạm vi: `git diff origin/main...origin/phase-5d` (28 file).
  - Code: `ImportPackage.kt`, `PackageImportSink.kt`, `PackageImportPorts.kt`, `RestoreSink.kt` (chuyển `readExactly`), `AndroidPackageImport.kt`, `ImportPackageScreen.kt`, `ImportPackageViewModel.kt`, `ImportTexts.kt`, `SettingsScreen.kt`, `AppNavHost.kt`, `AppModule.kt`, `UiTags.kt`, hai `strings.xml`; trong `shared`: `PackageReader.kt`, `PackageSummary.kt` (thêm `attachmentBytes`, `itemBytes`), sửa chú thích ở `PackageSink.kt`, `TagNames.kt`.
  - Test: `ImportPackageTest`, `PackageImportSinkTest`, `PackageImportFakes`, `ImportPackageScreenTest`, `PackageImportInstrumentedTest`, `PackagePreviewTest`.
  - Tài liệu: `SPEC.md`, `BACKLOG.md`, `PENDING-DEVICE.md`, `android-ui.md`.
  - Đọc kèm để so: `Restore.kt` (4b), `RoomRestoreStore.kt`, `SessionManager.kt`, `SessionGuard.kt`, `DatabaseHolder.kt`, `LockNavigation.kt`, `AndroidBackupEngine.kt`, `PackageHeader.kt`, `PackageArchive.kt`, `PackageLimits.kt`, `PackageKey.kt`.
- Review này **không sửa file nào** ngoài chính file báo cáo này. Người review không viết code này và không xem quá trình viết ra nó.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |
| `AT/` | `androidApp/src/test/kotlin/app/privatediary/` |
| `AI/` | `androidApp/src/androidTest/kotlin/app/privatediary/` |
| `S/` | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/` |

Số dòng lấy theo `origin/phase-5d` (`36213d5`).

## Lần chạy kiểm tra

- Đọc code bằng `git fetch`, `git diff`, đọc file trên nhánh `phase-5d`. Không chạy Gradle, không chạy test.
- CI lúc review: `check` và `apk` của #65 đang **chờ chạy** (pending). Mọi kết luận "test chứng minh …" dưới đây dựa trên đọc test, **chưa được CI xác nhận**. `PackageImportInstrumentedTest` chưa chạy trên máy (đã ghi trong `PENDING-DEVICE.md`).
- Hai điểm dựa trên hiểu biết về nền tảng, chưa thử trên máy; bảng ghi rõ ở từng mục:
  - nhà cung cấp tài liệu của Google Drive và ổ USB (OTG) cho `deleteDocument`, và khi đó file mất khỏi Drive hay USB chứ không chỉ "khỏi máy" (#4);
  - Room `InvalidationTracker.refreshAsync` gần như không bao giờ ném lỗi (#6).

## Trả lời các câu hỏi được giao

**Mất dữ liệu, ghi dở: không tìm thấy đường nào.**

- Lượt 2 chạy trong **một** transaction `beginTransactionNonExclusive` (`RoomRestoreStore.kt:23-34`). Dấu `package_import_pending` được commit trước, và gỡ bên trong transaction (`A/domain/ImportPackage.kt:208`, `:229`).
- Chỉ thêm mới: `entryUpdatedAt(item_id) != null` (kể cả bài trong thùng rác) thì bỏ qua cả bài lẫn ảnh (`A/domain/PackageImportSink.kt:65-68`, `:84`). Không có đường `UPDATE` hay `DELETE` nào. Người gửi biết `item_id` của một bài cũng không sửa được bài đó.
- Ảnh lấy id mới (`:85`), nên id trùng với ảnh đã có không làm hỏng cả lần nhập. Thứ tự là ghi file trước, chèn dòng sau, như 4b.
- Lỗi, khoá, rời màn hình: transaction rollback, rồi xoá các file mới (`ImportPackage.kt:234-237`). Tiến trình bị giết: SQLite rollback, file mồ côi được dọn ở lần mở CSDL sau, dấu thao tác dở được báo.
- Một điểm cạnh (có từ 4b): cờ `committed` được đặt **sau** `refreshAsync` và `release`. Nếu một trong hai ném lỗi sau khi đã commit, thì file ảnh của các dòng đã commit bị xoá (#6, Thông tin).

**Dữ liệu chưa xác thực có bị lộ hay được commit không: không.**

- Reader đưa dữ liệu cho sink trước khi tới `TAG_FINAL`. Nhưng mọi thứ nằm trong transaction chưa commit (người đọc khác không thấy, nhờ cô lập của WAL), và ảnh được mã hoá ngay bằng khoá file mới.
- Commit chỉ xảy ra sau khi `reader.read` trả về, tức là đã qua `TAG_FINAL`, không có byte thừa, và mọi dòng bài, manifest khớp hash của lượt 1 (`PackageKey.seen`).
- `invalidationTracker.refreshAsync()` chỉ chạy sau `endTransaction`.

**Bản rõ ra đĩa, log: không có.**

- Không thêm `Log`/`println`.
- Ảnh: bản rõ nằm trong `bytes` của reader (wipe trong `finally`) và trong `plaintext` của sink (wipe trong `finally`). Khoá file được wipe sau khi chèn.
- `toString` của `OpenedPackage`, `Verified`, `StoredAttachment` không in nội dung. `VerifiedPackage.toString` có in `summary` (kèm `deviceId`), nhưng phía Android bọc lại thành `OpenedPackage(***)`.

**Vòng đời PK, hash, mật khẩu**

Các đường đúng:

- `PackageKey.close` wipe PK và mọi hash của lượt 1.
- Lượt 2 dùng `taken.opened.use { }`.
- Listener khoá gọi `discard()`.
- `ViewModel.onCleared` gọi `discard()`.
- Mật khẩu: ViewModel đóng `Password` trong `finally` (`ImportPackageViewModel.kt:85-87`); KEK được wipe trong `unwrapPk` (`PackageHeader.kt:186-188`).
- Lúc khoá, `leaveProtectedScreens` chạy đồng bộ trong listener (`LockNavigation.kt:37-39`, `:55-62`), nên ViewModel bị xoá ngay và `viewModelScope` bị huỷ. Vì vậy khe giữa `inTransaction` và `synchronized` trong `ready()` an toàn: `withContext` ném `CancellationException` khi quay về (bảo đảm huỷ ngay), và `ready` đóng `opened`.

Một lỗ: `run()` lấy `pending` ra **rồi** mới gọi `withContext(io) { space.availableBytes() }` mà không có `try/finally`. Nếu job bị huỷ trong khe đó (khoá, bấm Back) hoặc `StatFs` ném lỗi, thì `taken.opened` không bao giờ được đóng, và PK cùng các hash nằm trong heap chờ GC (#1).

**`pending` và luồng**

- Mọi lần đọc và ghi `pending` đều nằm trong `synchronized(guard)`.
- Lượt 2 lấy `pending` ra trước khi dùng, nên listener khoá không thể đóng khoá giữa lúc đọc (không có lỗi dùng khoá đã wipe).
- Đường `NotEnoughSpace` trả lại `pending` rồi kiểm `state`. Đường này đúng với cả hai thứ tự (listener chạy trước hay sau khi trả lại), vì `lock()` đặt `Locked` **trước** khi gọi listener (`SessionManager.kt:86-95`).

**Công thức dung lượng trống (B): được kiểm trước mọi lần ghi, kể cả dấu; đủ dùng.**

- `requiredBytes` (`ImportPackage.kt:298-300`) được gọi trước `settings.put` (`:198-208`).
- Ảnh: kích thước khai báo cộng 1/32. Thực tế phần mã hoá chỉ cỡ 17 B mỗi 64 KiB cộng header, nên 1/32 dư nhiều. `attachmentBytes` lấy từ manifest, đã được lượt 1 đối chiếu với số byte đọc thật (`attachmentsSeen == expected.keys` và kiểm kích thước từng ảnh).
- Chữ: `itemBytes × 4`, trong đó `itemBytes` là số byte JSON đọc thật (lớn hơn chữ).
- FTS5 dùng external content (`DiaryDatabase.kt:56`), nên CSDL tăng cỡ 1,5–2 lần lượng chữ (dòng + chỉ mục). Trong một transaction lớn, WAL giữ mọi trang mới cho tới checkpoint, nên đỉnh cỡ 3–4 lần. Hệ số 4 vừa khít, nhưng biên 64 MiB che cho mọi gói dưới khoảng 16 MiB chữ.
- Ước thiếu thì chỉ dẫn tới `SQLITE_FULL`, rollback và `Failed(STORAGE)`: không mất dữ liệu (#8).
- Thư mục được đo là `noBackupFilesDir`. CSDL (`/data/data/…/databases`) và thư mục ảnh (`no_backup/att`) cùng phân vùng.

**DoS bằng gói độc**

- Xem trước: tối đa 10 000 dòng, tiêu đề cắt 80 ký tự, `LazyColumn` có khoá duy nhất (reader bảo đảm `item_id` không trùng).
- Tag trùng trong một bài được reader gộp; giữa các bài, `tagsByKey` lo.
- Id ảnh trùng: id mới.
- Bài trùng id với bài trong thùng rác: bỏ qua, và được đánh dấu "đã có, bỏ qua".
- Còn một điểm: **không có giới hạn số tag mỗi bài hay số tag cả gói**. Một gói 2 GiB có thể chứa hàng chục triệu tag khác nhau. Khi đó `tagsByKey` cùng hàng triệu lệnh `INSERT` làm hết heap; tiến trình chết, SQLite rollback, không mất dữ liệu (#3).

**Khớp tag**

- Khớp đúng bằng `TagNames.key` (trim, NFC, `lowercase(Locale.ROOT)`), không dùng `COLLATE NOCASE`.
- Hai chuỗi bằng nhau theo NOCASE thì cũng bằng nhau theo `key`, nên một tag mới không thể vi phạm ràng buộc với tag cũ.
- Hai tag cũ cùng khoá thì tag đầu tiên thắng. Thứ tự "đầu tiên" là thứ tự `SELECT id, name FROM tags` không có `ORDER BY`, nên không xác định, nhưng vô hại.
- Có test cho NFD, khác hoa thường, và tag mới chỉ tạo một lần.

**`alreadyHere` trong transaction ghi: không phải vấn đề thực tế (#9, Thông tin).**

- Có tới 10 000 lượt tìm theo khoá chính trên luồng IO (`withDb`), cỡ dưới 1 giây.
- `BEGIN IMMEDIATE` giữ khoá ghi trong lúc đó. Hôm nay không có ai ghi song song: trình soạn không mở, vòng dọn hằng giờ thì chờ.
- Khoá app trong lúc truy vấn: bước dọn dẹp chờ truy vấn xong, rồi `ready` bị huỷ như đã nói ở trên.

**ViewModel giữ bí mật: không.**

- ViewModel chỉ giữ `summary` (kể cả `deviceId`, không hiển thị), danh sách xem trước (tiêu đề cắt 80 ký tự, trong RAM, như `Restore`), `uri` và báo cáo.
- Không giữ PK, hash hay mật khẩu.
- ViewModel bị xoá ngay khi khoá.

**Luồng xoá file gói (A): tôn trọng sự đồng ý.**

- Chỉ `deletePackage()` gọi `import.deletePackage(done.uri)`, và hàm đó chỉ chạy khi `step` là `Done` mà chưa có câu trả lời (`ImportPackageViewModel.kt:107-119`).
- `uri` là đúng tài liệu đã đọc ở hai lượt.
- Nhà cung cấp từ chối, hoặc URI không phải tài liệu (`IllegalArgumentException`): kết quả `FAILED`, kèm tên file đã đọc **trước** khi xoá (`ImportPackage.kt:265-266`).
- Có test cho câu hỏi, cho "Giữ lại" và cho lỗi.
- Hai điểm còn lại:
  - câu hỏi nói "khỏi máy", nhưng với Drive hay USB thì file mất khỏi chính nơi đó (#4);
  - không kiểm lại danh tính file lúc xoá, như desktop làm (#10).

**Hiện mã máy gửi: không.** `summaryText` không dùng `deviceId`. Test màn hình kiểm chuỗi `desktop-test` không xuất hiện.

**Thuật ngữ**

- "gói chuyển", "mật khẩu chuyển giao", "tag", "ảnh", "bài", "laptop" khớp `glossary.md` (mục 1, 3). Bản tiếng Anh dùng "transfer package", "transfer password".
- Hai bộ `strings.xml` đủ khoá như nhau.

**Đối chiếu quyết định của chủ dự án: đều đúng như duyệt.**

- **Gói `device` bị từ chối trước KDF:** `open` gọi `inspect` trước. Nếu file đổi giữa chừng, `unwrapPk` ném `WrongSecretKind` trước Argon2id.
- **Mật khẩu chuyển giao không tính vào bộ đếm:** đúng. Đây không phải đường dò mật khẩu app, vì mật khẩu chỉ được thử với `wrap` của gói, không với keyfile của app.
- **`origin_device` NULL; ảnh lấy id mới; giữ hai mốc thời gian:** đúng như mô tả.
- **`KdfFailed` báo riêng:** có.
- **Dấu thao tác dở báo sau khi mở khoá:** có.
- **Không ghi `received_items`:** có ghi vào SPEC.
- **(C):** có mục BACKLOG.
- **Lưu ý về giữ `updated_at`:** khi mốc này ở tương lai thì có hệ quả với "Gộp" (#2).

## Phát hiện

Không có phát hiện mức Cao hay Trung bình.

| # | Mức độ | file:dòng | Mô tả | Kịch bản / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Thấp | `A/domain/ImportPackage.kt:196-215` | `run()` lấy `pending` ra (`:197`), rồi `withContext(io) { space.availableBytes() }` (`:199`) nằm **ngoài** mọi `try/finally` hay `use`. Chỉ nhánh "đủ chỗ" mới có `taken.opened.use { }`. | Bấm "Lưu N bài", rồi tắt màn hình hoặc bấm Back đúng lúc đang đo dung lượng. `leaveProtectedScreens` xoá ViewModel, `withContext` ném `CancellationException` khi quay về. Lúc đó `pending` đã rỗng, nên listener và `onCleared` không còn gì để wipe: PK và hash của lượt 1 nằm trong heap tới khi GC, trái mục 6.6 và KDoc "a lock wipes it". Cũng xảy ra khi `StatFs` ném lỗi (`IllegalArgumentException`). Khe rất hẹp (một lần dispatch), và chỉ ở RAM. | Bọc phần sau `:197` bằng `try { … } catch (t: Throwable) { taken.opened.close(); throw t }`. Nhánh `NotEnoughSpace` trả lại `pending` như hiện nay. Tiện thì lấy `SessionGuard` (thế hệ khoá) ngay đầu `run()` thay vì ở `importInTransaction`. Test: `free` là một `FreeSpace` ném lỗi, hoặc huỷ job trong lúc đo; khẳng định `reader.opened.single().closed`. | |
| 2 | Thấp | `A/domain/PackageImportSink.kt:106-118`; `A/domain/RestoreSink.kt:117`; `A/data/EntryRepository.kt:106` | Giữ nguyên `updated_at` của gói, kể cả khi nó ở **tương lai** (reader chỉ kiểm `≥ 0`). Trình soạn trên điện thoại ghi `updated_at = clock()`, và "Gộp" khi khôi phục chọn bản có `updated_at` lớn hơn. | Laptop chạy nhanh hơn giờ thật (ví dụ lệch 7 giờ vì RTC theo giờ địa phương khi cài song song Linux), hoặc gói bị làm giả. Bài được nhập với `updated_at = T+7h`, rồi bản sao lưu tự động lúc khoá chép bài đó. Người dùng sửa bài trên điện thoại lúc `T+1h`. Về sau, khôi phục bản sao lưu trên ở chế độ Gộp: bản cũ (`T+7h`) "mới hơn", nên **đè lên chữ đã sửa**. Cần trùng nhiều điều kiện, nhưng hậu quả là mất chữ. | Khi nhập: `updatedAt = min(updatedAt, now)` và `createdAt = min(createdAt, updatedAt)`. Hoặc ghi rõ vào SPEC 5.4 rằng mốc tương lai bị kẹp về lúc nhập. Đây là cách hiểu hẹp của quyết định "giữ `created_at`/`updated_at`", nên cần chủ dự án xác nhận. Test sink: `updatedAt` ở tương lai thì bị kẹp. | |
| 3 | Thấp | `S/transfer/PackageArchive.kt:88-97`; `A/domain/PackageImportSink.kt:46`, `:69`, `:75-80` | Không có giới hạn số tag mỗi bài hay số tag khác nhau cả gói. Mỗi tên tag tối đa 64 ký tự, một dòng tối đa 16 MiB, `items.jsonl` tối đa 2 GiB, nên một gói có thể chứa hàng chục triệu tag khác nhau. | Một gói làm riêng, người dùng gõ mật khẩu do người gửi đưa. Lượt 1 qua, xem trước hiện "250 000 tag" trên từng dòng. Nếu vẫn bấm Lưu, `tagsByKey`, các chuỗi tên và hàng triệu `INSERT` làm hết heap: `OutOfMemoryError`, app chết. Không mất dữ liệu: SQLite rollback, dấu thao tác dở báo lần sau. Dung lượng trống thì đã được biên `itemBytes × 4` che. | Thêm vào `PackageLimits` (cần review `shared` riêng, như SPEC 5.4 ghi): tối đa khoảng 100 tag mỗi bài và khoảng 10 000 tag khác nhau mỗi gói, kiểm ở bộ kiểm tra dùng chung để desktop không tạo được gói vượt. Trước khi có giới hạn, sink có thể từ chối khi `tagsCreated` vượt ngưỡng. | |
| 4 | Thấp (theo hiểu biết về Drive và USB, chưa thử trên máy) | `androidApp/src/main/res/values/strings.xml:326` (`import_delete_question`); `A/domain/ImportPackage.kt:264-267`; `docs/PENDING-DEVICE.md` (mục 5d, "Drive chỉ đọc") | Câu hỏi và SPEC nói "Xoá file gói **khỏi máy**", nhưng `DocumentsContract.deleteDocument` xoá ở chính nơi lưu. Với Google Drive thì file vào thùng rác Drive, mất trên mọi máy. Với USB OTG thì file mất trên USB. Chỉ khi file nằm ở Downloads thì mới đúng là "khỏi máy". | Người dùng mở gói thẳng từ Drive (cách PENDING-DEVICE dự kiến thử) và đồng ý vì nghĩ chỉ xoá bản trên điện thoại. File gốc trên Drive biến mất, trong khi họ còn định nhập vào một máy khác. Về riêng tư thì xoá là tốt, nhưng sự đồng ý không khớp với việc app làm. Trong mục 5d, PENDING-DEVICE chỉ dự kiến trường hợp Drive **từ chối**. | Viết câu hỏi theo nơi lưu thật: "Xoá file gói '<tên>' khỏi nơi bạn đã chọn (máy này, Drive hay USB)?". Hoặc hiện tên nhà cung cấp (`uri.authority` → nhãn app, qua `PackageManager.resolveContentProvider`). Thêm bước kiểm trên máy: xoá một gói mở từ Drive và ghi lại kết quả. | |
| 5 | Thông tin | `AT/domain/ImportPackageTest.kt:92-99`, `:179-183` | (a) Test `a wrong transfer password … does not count toward the lock screen` kiểm `attempts.stored`, nhưng `attempts` (`InMemoryAttemptStore`) **không được nối** vào `ImportPackage`, nên test luôn đúng và không chứng minh gì. (b) Test `the free space needed covers …` chỉ kiểm `needed > a + b + margin − 1`. Đổi `TEXT_FACTOR` thành 1 hay bỏ phần ảnh 1/32 thì test vẫn xanh. (c) Thiếu test cho #1, cho lần khoá ngay sau khi lượt 2 commit, và cho rời màn hình trong lúc lượt 2 (job bị huỷ thì rollback, dấu được gỡ). | Hồi quy ở các chỗ này không bị bắt. | (a) Chứng minh bằng cấu trúc: `ImportPackage` không nhận `BackupPasswordTries`. Có thể xoá test, hoặc thay bằng một test kiểm rằng sai nhiều lần liền vẫn trả `WrongPassword`, không trả `LockedOut`. (b) Kiểm đúng giá trị của công thức với hai bộ số. (c) Thêm như mô tả. | |
| 6 | Thông tin (có từ 4b; theo hiểu biết về Room) | `A/domain/ImportPackage.kt:224-236`; `A/data/backup/RoomRestoreStore.kt:23-34`; `A/domain/Restore.kt:153-167` | `committed = true` được đặt khi `inTransaction` **trả về**, tức là sau `endTransaction` (đã commit), `refreshAsync()` và `release()` của `withDb`. Nếu một trong hai bước sau ném lỗi, nhánh `catch` coi là chưa commit và xoá `newFiles`. | Các dòng `attachments` đã commit trỏ vào file đã bị xoá: mất ảnh, và màn hình báo "Nhật ký giữ nguyên" (sai). Rất khó xảy ra: `refreshAsync` chỉ lên lịch. | Trong `RoomRestoreTransactions`, bọc `refreshAsync` bằng `runCatching`. Hoặc truyền một callback `onCommitted` chạy ngay sau `endTransaction` thành công, để cờ được đặt đúng lúc. Sửa chung cho cả `Restore`. | |
| 7 | Thông tin | `A/domain/ImportPackage.kt:222-237`; `A/ui/settings/SettingsScreen.kt:293-295`; `A/ui/transfer/ImportPackageScreen.kt:174-219` | Bấm Back trong lúc "Đang lưu…": ViewModel bị xoá, lượt 2 dừng ở lần kiểm sau rồi rollback. Có hai kẽ nhỏ. (a) Huỷ tới **sau** lần `sessionGuard.check()` cuối thì transaction vẫn commit, nhưng kết quả `Done` mất cùng ViewModel: người dùng không thấy báo cáo và **không được hỏi** xoá gói. (b) Cài đặt hiện lại ngay và gọi `takeInterrupted`. Nếu nó đọc dấu trước khi transaction kết thúc, nó báo "bị dừng… Nhật ký giữ nguyên" dù ở (a) bài đã vào. Khoá app khi đang ở bước `Done` cũng làm mất câu hỏi (file gói ở lại, không có lời nhắc). | Không mất dữ liệu. Gói có thể ở lại máy mà người dùng tưởng đã xử lý. Thông báo có thể sai trong một khe hẹp (có từ 4b với `restoreInterrupted`). | Chặn Back khi đang `Running` (`BackHandler` không làm gì, hoặc hỏi "Dừng nhập?"). Muốn hơn nữa: giữ một "việc nhập vừa xong chưa trả lời câu hỏi xoá" (chỉ URI, trong RAM) ở `ImportPackage`, và hỏi lại khi mở màn hình nhập. | |
| 8 | Thông tin | `A/domain/ImportPackage.kt:284-300`; `docs/SPEC.md:527-529`; `A/domain/ImportPackage.kt:242-250` | (a) Hệ số 4 cho chữ chỉ vừa đủ khi tính cả WAL (dòng + FTS rồi nhân đôi cho WAL trước checkpoint), nhưng KDoc và SPEC không nêu lý do này. (b) Hết chỗ giữa lượt 2 (ước thiếu, hoặc app khác ghi song song): `SQLITE_FULL`, rollback, `Failed(STORAGE)` "Không lưu được vào nhật ký". `settings.remove` cũng có thể thất bại vì đĩa đầy, nên lần mở khoá sau báo thêm "bị dừng (app khoá hoặc bị tắt)", sai lý do. File WAL có thể vẫn lớn tới lần checkpoint sau. | Chỉ là thông báo, không mất dữ liệu. | Ghi một câu lý do vào KDoc và SPEC ("dòng + chỉ mục FTS ≈ 2 lần, WAL nhân đôi tới checkpoint"). Khi `failed` thấy `SQLiteFullException`, trả một `Failure.NO_SPACE` riêng ("máy hết chỗ giữa chừng, nhật ký giữ nguyên"). | |
| 9 | Thông tin | `A/domain/ImportPackage.kt:177-179` | `alreadyHere` dùng `inTransaction` (`BEGIN IMMEDIATE`) cho một việc chỉ đọc, và 10 000 lệnh `SELECT` riêng lẻ. Không có `SessionGuard`. | Giữ khoá ghi khoảng 1 giây. Lúc khoá, bước dọn dẹp chờ xong mới đóng CSDL. Hôm nay không có ai ghi song song nên vô hại. | Dùng `holder.withDb` đọc (không transaction), mỗi lần `SELECT id FROM entries WHERE id IN (…)` theo lô 500. Transaction của lượt 2 vẫn kiểm lại, nên đây chỉ là tối ưu. | |
| 10 | Thông tin | `A/domain/ImportPackage.kt:264-267`; `A/data/backup/AndroidBackupEngine.kt:77-85`; `docs/SPEC.md` mục 5.4 (desktop: "kiểm lại ngay lúc xoá … file đã bị thay thế thì không bao giờ bị xoá") | Xoá theo URI mà không kiểm lại file có còn là gói vừa nhập không (kích thước, thời điểm sửa). Desktop có kiểm. | Phải có người thay file cùng URI trong lúc màn kết quả đang mở (ví dụ chép đè một gói mới vào Downloads qua USB): app xoá gói **mới** chưa nhập. Khe rất hẹp. Người dùng vẫn có bản trên laptop. | Lưu `size` (đã có `BackupDocuments.size`) lúc lượt 2. Trước khi xoá, chỉ xoá khi kích thước còn bằng; khác hoặc không đọc được thì báo "file đã thay đổi, không xoá" kèm tên. | |
| 11 | Thông tin | `docs/SPEC.md:545`; `S/transfer/PackageReader.kt:201-218`; `A/domain/RestoreSink.kt` (`readExactly`) | SPEC ghi "Mỗi ảnh nằm trọn trong RAM khi nhập (tối đa 32 MiB)". Thực tế có **hai** bản rõ cùng lúc: `bytes` của reader và `plaintext` của sink (cộng bộ đệm mã hoá), tức đỉnh khoảng 64 MiB trở lên mỗi ảnh. Khôi phục 4b cũng vậy. | Chỉ là độ chính xác của tài liệu. Máy RAM thấp có thể `OutOfMemoryError` với ảnh 32 MiB: rollback, không mất gì. | Sửa SPEC thành "tối đa hai bản 32 MiB". Muốn bớt thì cho sink đọc thẳng từ `AttachmentInput` vào bộ mã hoá theo chunk (việc của `AttachmentStore`, ngoài 5d). | |

Tổng: Cao 0, Trung bình 0, Thấp 4 (#1–#4), Thông tin 7 (#5–#11).

## Chi tiết

### #1 Khoá gói rơi ra ngoài mọi đường wipe

```kotlin
val taken = synchronized(guard) { pending.also { pending = null } } ?: return Result.NotOpened
val needed = requiredBytes(taken.opened.summary)
val available = withContext(io) { space.availableBytes() }   // <- huỷ hoặc ném lỗi ở đây: taken không được đóng
```

Sau dòng đầu, `taken` là tham chiếu duy nhất tới `OpenedPackage`. Có ba thứ có thể wipe nó, và cả ba đều không còn với tới:

- listener khoá gọi `discard()`, nhưng `pending` đã rỗng;
- `onCleared` cũng gọi `discard()`, cùng lý do;
- `use { }` ở nhánh `else` thì chưa được vào.

`withContext` bảo đảm huỷ ngay khi quay về, nên chỉ cần job bị huỷ bất kỳ lúc nào trong lúc chờ IO (kể cả lúc chờ dispatch về Main) là đủ. Hai đường dẫn tới đó là khoá app (`leaveProtectedScreens` xoá ViewModel đồng bộ) và bấm Back.

Hậu quả nằm trong mô hình T8 (RAM, ngoài phạm vi). Nhưng đây là đường duy nhất trong PR vi phạm câu "a lock wipes it" của chính lớp này, và sửa chỉ mất vài dòng.

### #2 `updated_at` tương lai và "Gộp"

Quyết định giữ `created_at`/`updated_at` hợp lý với đồng hồ đúng. Vấn đề là ba thứ gặp nhau:

- `updated_at` là thứ "Gộp" (SPEC 7.5) dùng để chọn bản thắng;
- trình soạn đặt `updated_at = clock()`, không phải `max(cũ + 1, clock())`;
- reader nhận mọi giá trị `≥ 0`.

Vì vậy một mốc tương lai làm mọi lần sửa trên điện thoại "cũ hơn" bản trong các bản sao lưu cũ, cho tới khi đồng hồ thật vượt qua mốc đó.

Kẹp lúc nhập là cách rẻ nhất. Cách khác, sửa trình soạn thành `max(updated_at + 1, now)`, chữa được cả những nguồn khác (khôi phục từ máy có đồng hồ sai), nhưng nằm ngoài 5d.

### #4 "Khỏi máy" và nơi lưu thật

Bộ chọn `OpenDocument` trả về URI của chính nhà cung cấp. Nhà cung cấp của Drive và của bộ nhớ USB (ExternalStorageProvider cho ổ OTG) hỗ trợ `FLAG_SUPPORTS_DELETE`. DocumentsUI cấp quyền ghi cho `OPEN_DOCUMENT`. Vì vậy `deleteDocument` thành công, và file mất khỏi Drive hay USB.

Đây là phần dựa trên hiểu biết, cần thử ở buổi cắm máy. Nếu đúng, câu hỏi hiện tại không mô tả đúng điều người dùng đồng ý.

## Đã kiểm và thấy ổn

- **Một transaction, dấu trước, gỡ dấu trong transaction**, như `Restore`. `failed()` không gỡ dấu khi bị khoá (CSDL đã đóng); lần mở khoá sau báo.
- **Kiểm dung lượng trước mọi lần ghi.** `NotEnoughSpace` không ghi dấu, không mở transaction (test khẳng định `commits` không đổi). Khoá gói được giữ để bấm lại, hoặc bị wipe nếu đã khoá trong lúc đó.
- **Từ chối gói `device` trước KDF**, kể cả khi file bị thay giữa `inspect` và `verify` (`WrongSecretKind` được ném trước Argon2id).
- **Lượt 1 bị chặn khi khoá** nhờ `GuardedInput` (test `a lock during pass 1 …`). Lượt 2 có `checkpoint()` trước mỗi lần ghi và sau khi ghi file ảnh, trước khi chèn dòng.
- **Ảnh:** id mới, khoá file mới, bản rõ và khoá file được wipe (test kiểm cả hai mảng về 0). Ảnh của bài bị bỏ qua không được đọc vào sink và không ghi file.
- **Bài đã có, kể cả trong thùng rác, không bao giờ bị ghi đè.** Có test JVM và test trên máy ("nhập lại không thêm gì", "không có file ảnh thứ hai").
- **Các trường điện thoại tự đặt:** `origin = 'desktop'`, `origin_device` NULL, `version` 1, `word_count` cùng công thức với `EntryRepository`, `is_deleted = false`.
- **Không tính mật khẩu chuyển giao vào bộ đếm, và không mở đường dò mật khẩu app:** mật khẩu chỉ được thử với `wrap` của gói, không với keyfile của app.
- **`KdfFailed` được báo riêng** ("không đủ bộ nhớ"). Mọi lỗi khác của lượt 1 thành thông báo chung, không lộ chi tiết.
- **ViewModel không giữ khoá hay mật khẩu.** `Password` được đóng trong `finally`, ô nhập được xoá bằng `clearSecret()` trước khi gọi.
- **Không hiện mã máy gửi** (có test màn hình). `toString` của các lớp giữ khoá không in bí mật.
- **Chọn file qua `PickerGate`** (`expect(OPEN)`, `delivered()`), như màn khôi phục.
- **Bấm hai lần:** "Mở gói" và "Lưu" chuyển `step` ngay, lần bấm thứ hai bị bỏ qua và mật khẩu thừa được đóng. "Xoá file gói" chỉ chạy khi chưa có câu trả lời.
- **Xoá file:** chạy trên IO trong `NonCancellable`; tên file được đọc trước khi xoá; `GONE` được coi là đã xoá.
- **Thuật ngữ và chuỗi:** khớp `glossary.md`; bản `vi` và `en` đủ khoá như nhau; không có chuỗi nào chứa nội dung bài.
- **Không thư viện mới, không log, không bản rõ ra đĩa.** Không có API của Android 17.
- **Phần thay đổi ở `shared` chỉ thêm `attachmentBytes`, `itemBytes`** (có giá trị mặc định), không đổi định dạng; golden file không đổi.
- **SPEC 3.2, 4.14, 5.4, 9 khớp code**, trừ câu về RAM (#11) và chữ "khỏi máy" (#4). BACKLOG có mục (C). PENDING-DEVICE có đủ các bước cần máy.

## Kết luận

**Đạt.** Không có phát hiện mức Cao hay Trung bình; PR có thể merge khi CI `check` xanh (lúc review đang chờ chạy).

- Phần cốt lõi đúng và theo sát 4b: một transaction, chỉ thêm mới, dữ liệu chưa xác thực không bao giờ được commit, khoá giữa chừng thì rollback và báo sau. Các quyết định của chủ dự án và hai phần thêm A, B đều đã có trong code.
- Nên sửa trước hoặc ngay sau khi merge:
  - #1 (vài dòng, kèm test);
  - #4 (câu chữ, cộng một bước kiểm trên máy);
  - #2 cần chủ dự án quyết: kẹp `updated_at` tương lai lúc nhập.
- #3 cần thay đổi `shared` (giới hạn tag), nên review riêng; có thể vào BACKLOG.
- #5–#11 làm khi tiện. #6 sửa chung cho cả `Restore`.
- Các test trên máy (`PackageImportInstrumentedTest` và danh sách kiểm tay mục 5d) phải chạy ở buổi cắm máy trước khi tick SPEC mục 9.
