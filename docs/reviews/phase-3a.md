# Review độc lập: giai đoạn 3a, ảnh trong bài (`phase-3a`)

- PR được review: #69 (`phase-3a`), đầu nhánh `097b385`. Merge-base với `main`: `d4bffa1`. 7 commit:
  - `896776e` fix(db): skip the open-time orphan sweep when the purge is busy
  - `fc52476` feat(attachments): add the photo pipeline, store and RAM-only cache
  - `5abba4b` feat(editor): add photos to entries, view them and filter the timeline
  - `7e569aa` test(attachments): add phone checks for photos in entries
  - `8ac7f1e` docs: record the phase 3 decisions and the photos of phase 3a
  - `fd9faf9` fix(attachments): report a photo that cannot be stored instead of crashing
  - `097b385` fix(attachments): clear the Android Lint errors of the photo code
- Ngày: 2026-12-16
- Tham chiếu: `docs/SPEC.md` mục 1.3, 2.2, 3.1–3.4, 4.3–4.5, 4.11, 6.4, 6.6, 6.7, 7.3, 7.5, 9.1, 10, và quyết định Giai đoạn 3 ngày 2026-12-15 ở mục 11.1; `docs/BACKLOG.md`; `docs/PENDING-DEVICE.md` mục "Giai đoạn 3a"; `docs/design/glossary.md`, `docs/design/android-ui.md`; `CLAUDE.md`; `CONVENTION.md` §5 (PR đụng khoá file ảnh và mã hoá ảnh: review độc lập đầy đủ).
- Phạm vi: `git diff d4bffa1..097b385` (65 file: code, test JVM, test trên máy, chuỗi vi/en, tài liệu; các sửa đổi SPEC của PR cũng được review). Đọc kèm ngoài diff: `AttachmentFiles`, `AttachmentSweep`, `AttachmentCipher`, `SecretStreamCipher`, `SessionManager`, `SessionGuard`, `LockNavigation`, `Autosaver`, `DatabaseHolder`, `LeasedPagingSource`, `RoomBackupSource`, `BackupWriter`, `ManualBackup`, `AutoBackupRunner`, `RoomRestoreStore`, manifest.
- Review này **không sửa file nào** ngoài chính file báo cáo này. Người review không viết code này và không xem quá trình viết ra nó.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |
| `AT/` | `androidApp/src/test/kotlin/app/privatediary/` |
| `AI/` | `androidApp/src/androidTest/kotlin/app/privatediary/` |
| `S/` | `shared/src/commonMain/kotlin/app/privatediary/shared/` |

Số dòng lấy theo `097b385`.

## Lần chạy kiểm tra

- Chỉ đọc code. **Không** chạy Gradle, test, máy ảo hay adb.
- CI của #69 (xem một lần, lúc cuối review): `check` **pass**, `apk` **pass**. Vì vậy các test JVM đã xanh trên CI; kết luận "test chứng minh …" dưới đây vẫn dựa trên đọc test.
- Ba lớp test trên máy (`PhotoPipelineInstrumentedTest`, `NoPlaintextImageOnDiskInstrumentedTest`, `AttachmentDbInstrumentedTest`) **chưa chạy**. Vì vậy những điều sau chưa được chứng minh, chỉ suy từ code và hiểu biết về nền tảng: xoay EXIF, mất EXIF/GPS, HEIC, từ chối file cắt cụt, không có bản rõ trên đĩa, ngưỡng 10.4.
- Đã đối chiếu mã nguồn AOSP công khai (nhánh `main`, `libs/hwui/jni/ImageDecoder.cpp` và `libs/hwui/hwui/Bitmap.cpp`) cho #4. Bản trên máy thật có thể khác.
- Các điểm dựa trên hiểu biết hay ước tính, chưa đo: ngưỡng heap (#2, #3), thứ tự ghi xuống đĩa khi mất điện (#5), bấm hai lần mở hai hộp chọn (#10).

## Trả lời các câu hỏi được giao

**Bản rõ ra đĩa, log, saved state: không tìm thấy đường nào trong code của app.**

- `content://` → `WipingBuffer` → `ImageDecoder` từ mảng byte → `Bitmap.compress` vào `WipingBuffer` → `AttachmentFiles.write` (mã hoá xong mới ghi). Không file tạm, không cache.
- Message của `PhotoException` là hằng. Không có `Log`, `println`. `toString` của lớp giữ khoá hay ảnh đã che.
- Route và `rememberSaveable` chỉ mang id và vị trí.

**Xoá bản rõ:** `input`, `photo.bytes`, `fileKey`, bản giải mã để hiển thị đều được xoá trong `finally`, trên cả đường lỗi, huỷ và khoá. Hai ngoại lệ là bitmap bị đẩy khỏi cache (#6) và gainmap (#4).

**Khoá, nonce:** mỗi file có khoá ngẫu nhiên, tên ngẫu nhiên và header secretstream mới. AD là id ảnh. `sha256` và `size_bytes` tính trên bản đã nén lại, đúng thứ `BackupWriter` đối chiếu.

**Khoá app giữa chừng: đúng ở mọi bước đã lần theo.**

- `SessionGuard` giữ lần khoá lúc bắt đầu. Mở khoá lại ngay cũng không giúp ảnh của phiên cũ vào phiên mới: `acquire()` có thể lấy CSDL của phiên mới, nhưng `check()` trong transaction ném lỗi và rollback.
- Lần chèn chạy `NonCancellable`, nên dòng đã commit không bị coi là huỷ. File chưa có dòng thì được xoá.
- Kết quả hộp chọn qua một lần khoá bị `delivered()` từ chối.
- Tiến trình chết: chỉ còn file mồ côi. Mất điện là chuyện khác (#5).

**Bước dọn file mồ côi:** đúng. Nó chỉ xoá file không có dòng và cũ hơn 10 phút, và nay bỏ qua khi lượt dọn thùng rác báo lỗi. Lượt hằng giờ không quét. Kết nối của sao lưu tự động không truyền `attachmentsDir` nên không bao giờ quét.

**Tự lưu chạy cùng lúc thêm/bỏ ảnh: không mất cập nhật.** `EntryRepository.save` đọc rồi ghi trong một transaction và không đụng `attachments`; `touchEntry` tăng `version` bằng SQL tương đối.

**Cache RAM:** `put`, `get` kiểm lần khoá dưới cùng một khoá; `clear` chạy sau khi trạng thái đã Locked. Không tìm thấy thứ tự nào để ảnh phiên cũ được giữ hay trả về. `recycle()` chạy trên luồng chính và painter kiểm `isRecycled`, nên không vẽ bitmap đã thu hồi.

**Truy vấn:** ảnh đầu tiên đúng thứ tự với lưới (`position`, rồi `id`). Câu truy vấn có nhắc tới `attachments` nên Room theo dõi bảng này, và mỗi lần thêm/bỏ cũng ghi `entries`. Chi phí thật trên máy chưa đo đúng đường app dùng (#15).

## Phát hiện

| # | Mức | File:dòng | Mô tả | Kịch bản lỗi / tấn công | Đề xuất sửa | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Trung bình (chắc chắn, đọc code) | `A/data/photo/PhotoImages.kt:33-43`; `A/ui/photos/EncryptedPhoto.kt:49-55`; `docs/design/android-ui.md:173-174`; liên quan (có từ 4b): `A/data/backup/RoomBackupSource.kt:79-87`, `A/domain/ManualBackup.kt:136-139` | File ảnh bị sửa, cắt cụt, sai khoá hay mất được gộp chung với "đang khoá" thành `null`. Màn hình chỉ vẽ ô màu `row`, **giống hệt lúc đang giải mã**, không chữ, không mô tả TalkBack. SPEC 6.4 đòi "báo lỗi", và SPEC 6.7 cấm "bắt lỗi giải mã rồi âm thầm bỏ qua". `android-ui.md` lại ghi cách làm này là chủ ý; SPEC được ưu tiên. | Một file trong `att/` hỏng. Người dùng thấy một ô xám và tưởng ảnh đang tải. Cùng lúc, **mọi** bản sao lưu thất bại: `openAttachment` ném lỗi, sao lưu tay báo "Không tạo được bản sao lưu", sao lưu tự động báo "App thử lại ở lần khoá sau", mãi như vậy. Không nơi nào cho biết nguyên nhân là một ảnh hỏng, nên người dùng không có bản sao lưu mới mà không biết phải bỏ ảnh nào. | `PhotoImages.load` trả kết quả có kiểu: `Image`, `Locked`, `Damaged`. `Damaged` hiện biểu tượng và chữ "Không mở được ảnh này", có mô tả TalkBack, ở lưới, dải ảnh và màn xem. Thêm test cho file bị sửa và file mất. Sửa `android-ui.md`. Việc sao lưu nêu bài có ảnh hỏng thì ghi BACKLOG (code 4b). | Đã sửa: `PhotoImage.Damaged`, ô báo "Không mở được ảnh này"; test `PhotoImagesTest`, `EncryptedPhotoTest`. Phần sao lưu nêu tên bài: BACKLOG |
| 2 | Trung bình (code: chắc chắn; ngưỡng hết bộ nhớ: ước tính) | `A/data/photo/PhotoImages.kt:32`; `A/di/AppModule.kt:245`; `A/ui/entry/EntryScreen.kt:165-182`; `A/ui/editor/EditorPhotoStrip.kt:83-88`; `A/data/backup/AttachmentFiles.kt:29`; `S/attachment/AttachmentCipher.kt:44` | Lưới ảnh và dải ảnh không lazy: mở bài là **mọi** ảnh cùng được đọc, giải mã trên `Dispatchers.IO` (tới 64 luồng), không giới hạn. Mỗi lần đọc giữ khoảng 3 lần kích thước file trong heap Java (file, bản cắt prefix, bản rõ). `OutOfMemoryError` không được bắt ở đâu. | Bài nhập từ `.pdpkg` có hơn 20 ảnh (reader không chặn; ảnh tới 32 MiB): 64 × 3 × 2 MB ≈ 384 MB, vượt heap 256 MB thường gặp, app crash mỗi lần mở bài. Trình soạn cũng crash, và nút xoá bài nằm ở màn xem, nên **không xem, không bỏ ảnh, không xoá được bài**; trái quyết định 2026-12-15 (SPEC 11.1: "xem và bỏ ảnh được"). Bài 20 ảnh bình thường cần khoảng 90–150 MB cùng lúc: sát ngưỡng trên máy heap nhỏ. | Cho `PhotoImages` một dispatcher riêng `Dispatchers.IO.limitedParallelism(2)`. Đổi dải ảnh sang `LazyRow`, lưới chỉ nạp ô đang hiện. Bắt `OutOfMemoryError` quanh một lần giải mã và coi như "không mở được". Thêm test đếm số lần giải mã đồng thời, và mục kiểm trên máy với bài 20 ảnh lớn và bài nhập 100 ảnh. | Đã sửa: tối đa 2 ảnh một lúc, chỉ nạp ảnh trên màn hình, bắt `OutOfMemoryError`; test `PhotoImagesTest`, `EntryScreenTest`. Đo bộ nhớ: PENDING-DEVICE |
| 3 | Thấp (code: chắc chắn; ngưỡng: ước tính) | `A/data/photo/WipingBuffer.kt:30`, `:37-42`; `A/domain/AddPhotos.kt:132-140`; `A/ui/editor/EditorPhotos.kt:86-94` | Đọc một ảnh tới 64 MiB cần đỉnh khoảng 96 MiB lúc nới mảng (32 + 64), rồi tới 128 MiB lúc `takeBytes` chép lại. `failSafe` chỉ bắt `Exception`, không bắt `OutOfMemoryError`. Ảnh trên 100 MP chỉ bị từ chối **sau khi** đã đọc hết vào RAM. | Chọn ảnh 40–60 MB trên máy có heap 128–192 MB (minSdk 29): app crash thay vì báo "quá lớn". Chữ đã tự lưu không mất. SPEC 4.4 và PENDING-DEVICE hứa "không crash, không hết bộ nhớ". | Hỏi kích thước trước (`AssetFileDescriptor.length`) để cấp đúng một mảng và từ chối sớm; không tin giá trị đó, vẫn đếm khi đọc. Bắt `OutOfMemoryError` ở `normalized` và trả `TOO_LARGE` (mảng vẫn được xoá trong `finally`). | Đã sửa: một mảng theo kích thước được báo, từ chối sớm, hết bộ nhớ thành "quá lớn"; test `WipingBufferTest`, `AddPhotosTest` |
| 4 | Thấp (đã đối chiếu nguồn AOSP, chưa thử trên máy) | `A/data/photo/AndroidPhotoCodec.kt:29`, `:92-97`; `docs/SPEC.md:384` | Từ Android 14, `ImageDecoder` tự gắn **gainmap** của ảnh Ultra HDR vào bitmap (trừ khi có post-processor hoặc chính sách tiết kiệm RAM). `Bitmap.compress(JPEG)` khi có gainmap thì ghi JPEG Ultra HDR: thêm khối XMP (`hdrgm`) và một ảnh thứ hai. Câu "bộ nén không ghi EXIF, XMP hay GPS" ở SPEC và KDoc không đúng cho loại ảnh này. `eraseColor(0)` cũng không xoá điểm ảnh của gainmap. | Ảnh chụp bằng máy đời mới (Android 16 là máy chính). Không thấy đường lộ GPS: XMP này do bộ nén tự tạo, chỉ có tham số HDR. Nhưng bất biến "không XMP" sai, file lớn hơn, và một bản sáng–tối của ảnh nằm lại trong RAM. Test trên máy chỉ tìm chuỗi `Exif` nên không phát hiện. | Trước khi nén: `if (SDK_INT >= 34) bitmap.gainmap = null` (hoặc chép sang bitmap mới không gainmap). Thêm test trên máy với bitmap có gainmap: đầu ra không có `http://ns.adobe.com/` và không có APP1. Thêm mục chụp Ultra HDR vào PENDING-DEVICE. | Đã sửa: bỏ gain map sau khi giải mã; test trên máy chưa chạy |
| 5 | Thấp (thiếu fsync: chắc chắn; hậu quả: theo hiểu biết) | `A/data/backup/AttachmentFiles.kt:48-56` (có từ 4b); `A/domain/AddPhotos.kt:145-155`; `docs/SPEC.md` 3.4 | File ảnh được ghi bằng `writeBytes`, **không fsync**, rồi dòng được commit. "File trước, dòng sau" chỉ đúng khi tiến trình chết, không đúng khi máy mất điện hay kernel panic. Keyfile và outbox đều có fsync. | Thêm ảnh, app khoá (đóng CSDL làm checkpoint và fsync CSDL), máy tắt nóng trong vài chục giây: dòng còn, file rỗng hoặc thiếu. Ảnh mất, và kéo theo #1: mọi bản sao lưu thất bại. Khe hẹp. | Trong `writeFile`: ghi qua `FileOutputStream`, gọi `fd.sync()` trước khi trả về, rồi fsync thư mục như `GuardedFileStore`. Lợi cho cả khôi phục và nhập gói. Ghi một câu vào SPEC 3.4. | Đã sửa: `writeDurably` (fsync file và thư mục); test `WriteDurablyTest` |
| 6 | Thấp (chắc chắn; hậu quả thuộc T8) | `A/data/photo/PhotoCache.kt:43`, `:55-65`, `:82-89`; `A/data/photo/AndroidPhotoCodec.kt:19`; `docs/SPEC.md:795-799` | Bitmap bị đẩy ra vì đầy, bị `forget` hay bị ghi đè chỉ được bỏ tham chiếu. Không có gì ghi nhớ để xoá chúng lúc khoá. KDoc nói "Every bitmap is erased and recycled when dropped", và SPEC 6.6 nói bitmap bị xoá điểm ảnh và thu hồi. | Một ảnh 2560 px chiếm khoảng 20 MB, cache thường chỉ 32 MB, nên màn xem giữ được đúng một ảnh lớn. Vuốt qua 5 ảnh rồi khoá: 4 ảnh đầy đủ còn trong RAM cho tới khi GC chạy. | Giữ danh sách `WeakReference` của ảnh đã bỏ trong phiên, và `release` cả chúng trong `clear()` (lúc đó không màn nào còn vẽ). Thêm test. Hoặc sửa câu chữ ở SPEC và KDoc. | Đã sửa: ảnh đã bỏ được giữ bằng tham chiếu yếu và thu hồi khi khoá; test `PhotoCacheTest` |
| 7 | Thấp (chắc chắn) | `A/ui/editor/EditorPhotos.kt:56`, `:59`, `:72-73`; `A/data/photo/PhotoImages.kt:27`, `:33-43`; `A/ui/photos/PhotoViewerViewModel.kt:23-27` | Commit `fd9faf9` nói mọi lỗi CSDL khác được báo thay vì crash. Nhưng `ensureEntry()` và hai lần `actions.photos(id)` nằm **ngoài** `failSafe`. `PhotoImages.load` ghi "Never throws except for cancellation" nhưng không bắt `SQLiteException`. Ngược lại, `remove` lỗi thì bị nuốt, không báo gì. | Đĩa đầy, bài mới, thêm ảnh đầu tiên: `entries.create` ném `SQLiteFullException` trong `viewModelScope`, app crash. Bỏ ảnh lỗi: hộp thoại đóng, ảnh vẫn còn, không lời giải thích. | Bọc cả khối trong `failSafe`; cho `remove` một báo cáo "Chưa bỏ được ảnh"; bắt `SQLiteException` ở `PhotoImages` và màn xem. Test `EditorPhotos` với `PhotoActions` ném lỗi. | Đã sửa; test `EditorPhotosTest` |
| 8 | Thấp (chắc chắn về cơ chế) | `A/ui/photos/EncryptedPhoto.kt:49`; `A/ui/timeline/TimelineScreen.kt:186`; `A/ui/editor/EditorPhotoStrip.kt:87` | `produceState` chạy lại producer khi khoá đổi, nhưng **giữ giá trị cũ** tới khi có giá trị mới. Danh sách ở dòng thời gian và dải ảnh không có `key`, nên một ô đổi `photoId` vẫn vẽ ảnh trước đó. | Viết bài mới rồi quay về: các thẻ dịch xuống, mỗi thẻ hiện ảnh của bài khác cho tới khi giải mã xong. Trong trình soạn, vừa bỏ ảnh 1 thì ô 1 còn vẽ ảnh đã bỏ trong khi nút "×" đã trỏ sang ảnh kế. Hộp hỏi lại không cho biết là ảnh nào. | Bọc thân `EncryptedPhoto` trong `key(photoId, maxEdge)`; thêm `key` cho danh sách. Test: đổi `photoId` với loader treo thì phải thấy ô trống. Nên ghi số ảnh vào hộp hỏi ("Bỏ ảnh 2 khỏi bài?"). | Đã sửa: `key(photoId, maxEdge)`, hộp hỏi ghi số ảnh; test `EncryptedPhotoTest` |
| 9 | Thấp (chắc chắn) | `docs/SPEC.md:440` so với `docs/SPEC.md:1098-1100` | SPEC tự mâu thuẫn: mục 4.11 vẫn ghi bước dọn file mồ côi "chạy ở mọi lần mở **kể cả khi lượt xoá hẳn bị bận**"; mục 7.5 (PR này sửa) và code nói ngược lại. | SPEC là nguồn sự thật: người sau có thể "sửa" code về hành vi cũ. | Sửa câu ở 4.11 theo 7.5. Nhân tiện, mục 4.4 (dải ảnh) thêm lý do "không lưu được" và "bài đã bị xoá" mà code đã có. | Đã sửa SPEC 4.11 và 4.4 |
| 10 | Thấp (theo hiểu biết, chưa thử trên máy) | `A/ui/editor/EditorScreen.kt:171-178`; `A/domain/PickerGate.kt:69-75` | Nút ảnh không bị chặn giữa lúc bấm và lúc hộp chọn hiện ra. `expect(OPEN)` luôn trả `true` và ghi đè lần chờ trước. | Bấm nhanh hai lần: hai hộp chọn chồng nhau. Kết quả đầu được nhận, kết quả sau bị `delivered()` bỏ **không báo gì**: người dùng chọn ảnh mà không thấy ảnh vào. | Giữ cờ "đang mở hộp chọn" trong `EditorPhotos`, đặt khi `launch`, gỡ khi có kết quả, và làm mờ nút. Thêm bước bấm hai lần vào PENDING-DEVICE. | Đã sửa: cờ `picking`; test `EditorPhotosTest`. Kiểm tay: PENDING-DEVICE |
| 11 | Thông tin | `A/data/photo/ContentPhotoSource.kt:15-30` | (a) `openInputStream` và `read` không huỷ được: guard chỉ kiểm giữa hai lần đọc. (b) Lỗi lạ của nhà cung cấp (`IllegalStateException`, `NullPointerException`, `SecurityException` lúc đang đọc) không thành `Unreadable`. | (a) Ảnh trên mây treo mạng: "Đang thêm ảnh…" mãi, không có nút dừng; sau khi khoá, phần đã đọc nằm lại tới khi lệnh đọc trả về. (b) Báo nhầm "máy hết chỗ hoặc lỗi ghi", bỏ luôn các ảnh còn lại. Không crash, không để lại file. | (a) Dùng `CancellationSignal` và đóng luồng khi khoá hay huỷ. (b) Bắt `RuntimeException` ở ranh giới này, trừ `SessionLockedException` và `CancellationException`, rồi trả `Unreadable`. | BACKLOG |
| 12 | Thông tin | `A/domain/RemovePhoto.kt:14-18`; `A/ui/editor/EditorPhotos.kt:68-76` | Việc bỏ ảnh chạy trong `viewModelScope`, không `NonCancellable`. | Xác nhận "Bỏ ảnh" rồi bấm Back hay khoá ngay: hoặc ảnh vẫn còn mà không có thông báo, hoặc dòng đã xoá còn file ở lại tới lần dọn sau (khoá file đã mất nên vô hại). Desktop đã xử lý đúng tình huống này (SPEC 5.2). | Chạy `deleteRow` và `files.delete` trong `NonCancellable`. Nếu khoá chen trước, để lại một thông báo một lần như khi thêm ảnh. | BACKLOG |
| 13 | Thông tin | `A/ui/editor/EditorPhotos.kt:56-59`; `A/ui/photos/PhotosStoppedNotice.kt:17`; `A/ui/photos/PhotoViewerScreen.kt:72-75` | (a) Bài mới được tạo trước ảnh đầu; nếu mọi ảnh bị từ chối thì còn một bài trống. (b) Dải ảnh chỉ cập nhật khi thêm xong **tất cả**. (c) Thông báo "đã dừng thêm ảnh" đọc đúng một lần khi màn hình hiện; nếu lần giải mã cũ chưa dừng xong thì nó hiện muộn. (d) Kéo ảnh đã phóng to không có biên, ảnh trôi khỏi màn hình được. | Phiền, không mất dữ liệu. | (a) Xoá bài nếu nó do lần này tạo và vẫn trống. (b) Nạp lại danh sách sau mỗi ảnh. (c) Dùng `StateFlow`. (d) Kẹp `offset` theo `scale`. | BACKLOG |
| 14 | Thông tin | `A/data/backup/RoomBackupSource.kt:37`, `:68` (có từ 4b) | Sao lưu đọc danh sách ảnh hai lần bằng hai truy vấn. Từ 3a, dòng ảnh có thể đổi khi sao lưu tự động (tối đa 60 giây sau khi khoá) còn chạy. | Khoá, mở lại ngay, thêm hay bỏ một ảnh: bản sao lưu đang ghi không khớp manifest, bị xoá và báo lỗi. An toàn, lần khoá sau thử lại. | Đọc danh sách ảnh một lần và dùng lại, hoặc chấp nhận và ghi vào SPEC 7.3. | BACKLOG |
| 15 | Thông tin | `AI/data/AttachmentDbInstrumentedTest.kt:111-141`; `docs/PENDING-DEVICE.md` mục 3a "Hiệu năng" | Test hiệu năng đo `page`/`pageAfter` (keyset), chỉ test gọi. Dòng thời gian thật dùng `TIMELINE` qua Paging của Room: thêm `COUNT(*)` trên cả câu truy vấn và `LIMIT/OFFSET`. Phần mới nhất ở 3a (ảnh đầu tiên, bộ lọc "Có ảnh") vì vậy không được đo. | Ngưỡng 10.4 có thể được đánh dấu đạt mà đường thật chưa đo. | Đo `entries.timeline(filter).load(Refresh)` và một trang sâu, với `withPhotos` bật và tắt. | Đã sửa: đo qua nguồn Paging; chưa chạy trên máy |
| 16 | Thông tin | `AT/domain/PhotoFakes.kt:14`; `AT/data/photo/WipingBufferTest.kt:10`, `:26-32`; `AT/ui/photos/PhotoViewerScreenTest.kt:36-42`; `AI/data/photo/NoPlaintextImageOnDiskInstrumentedTest.kt:71-74` | Khoảng trống test: (a) `RemovePhoto`, `ContentPhotoSource` và phần báo lỗi của `EditorPhotos` không có test nào. (b) `beforeInsert` có trong fake nhưng không test nào dùng: thiếu ca khoá ngay trong transaction và khoá ngay sau commit. (c) `WipingBufferTest` nói "every buffer it outgrows wiped" nhưng chỉ kiểm kích thước. (d) "shown once" chỉ kiểm cờ đã bị lấy. (e) Không test nào kiểm `fileKey` được xoá. (f) Test không-bản-rõ dùng nguồn giả, không đi qua `ContentPhotoSource`. | Hồi quy ở các chỗ này không bị bắt. | Bổ sung như mô tả; (a) và (b) trước. | BACKLOG |
| 17 | Thông tin | `A/data/EntryRepository.kt:139-142` (có từ trước) | "Xoá vĩnh viễn" trong thùng rác chỉ xoá dòng. File ảnh ở lại tới lần mở CSDL sau, khi đã quá 10 phút. SPEC 3.4: "xoá dòng rồi xoá file". Từ 3a người dùng mới thật sự có ảnh để gặp. | Khoá file đã mất cùng dòng, nên chỉ là dung lượng và độ chính xác của SPEC. | Lấy `file_name` trong transaction rồi `AttachmentSweep.deleteOne`, như `purgeTrash`. | BACKLOG |
| 18 | Thông tin | commit `fd9faf9`, `5abba4b` | Tiêu đề `fd9faf9` dài 74 ký tự (CONVENTION 2.2: tối đa 72). `5abba4b` mang scope `editor` nhưng gồm cả dòng thời gian, màn xem bài và màn xem ảnh. | Không ảnh hưởng code. | Không cần viết lại lịch sử; chú ý ở lần sau. | Không sửa lịch sử commit |

Tổng: Cao 0, Trung bình 2 (#1, #2), Thấp 8 (#3–#10), Thông tin 8 (#11–#18).

## Chi tiết

### #1 Ảnh hỏng trông như ảnh đang tải

`AttachmentCipher.decrypt` làm đúng: dữ liệu sai thì ném lỗi, không trả gì. Vấn đề nằm ở lớp trên:

```kotlin
} catch (expected: SessionLockedException) { null
} catch (expected: IOException) { null        // file mất
} catch (expected: CryptoException) { null    // file bị sửa, cắt cụt, sai khoá
} catch (expected: PhotoException) { null }
```

`EncryptedPhoto` chỉ có hai trạng thái, có bitmap hoặc không. Trạng thái "không" cũng là trạng thái ban đầu.

Mức Trung bình vì ba lý do: SPEC 6.7 yêu cầu review tìm và loại bỏ đúng kiểu này; đây là màn hình duy nhất người dùng có thể phát hiện ảnh hỏng; và một ảnh hỏng chặn mọi bản sao lưu về sau. Trước 3a, ảnh chỉ đến từ nhập gói và khôi phục; từ 3a mọi người dùng đều có ảnh.

### #2 Giải mã không giới hạn

Ba điều gặp nhau:

- `PhotoGrid` là `Column`/`Row` thường trong một trang cuộn, nên mọi ô được compose ngay;
- mỗi ô gọi `loader.load`, và `withContext(Dispatchers.IO)` cho chạy tới 64 việc;
- `AttachmentFiles.read` giữ `file.readBytes()` trong khi `decrypt` chép `copyOfRange` và cấp mảng kết quả.

Ảnh do app tạo (2560 px, JPEG 85) thường 1,5–2,5 MB (ước tính), nên bài 20 ảnh cần 90–150 MB nếu mọi lần đọc trùng nhau. Con số này là trường hợp xấu. Với bài nhập vào có nhiều ảnh thì gần như chắc chắn vượt heap.

Bitmap đã giải mã không đáng lo: lưới chỉ dùng 512 px và điểm ảnh nằm ở heap native.

### #4 Ultra HDR

Trong `ImageDecoder.cpp`, `extractGainmap` được gọi khi `!jpostProcess && !preferRamOverQuality`; codec của app thoả cả hai. Trong `Bitmap.cpp`, `compress` kiểm `hasGainmap() && format == Jpeg` và gọi `SkJpegGainmapEncoder::EncodeHDRGM`. Nhánh WebP không bị ảnh hưởng.

Vì XMP này do bộ nén viết lại từ tham số gainmap, siêu dữ liệu gốc (GPS, kiểu máy) không có đường đi qua. Đó là lý do mức Thấp.

## Đã kiểm và thấy ổn

- **Giới hạn 20 ảnh** được kiểm trong transaction. Hộp chọn trả nhiều hơn (hộp chọn dự phòng) thì phần dư bị từ chối và đếm đúng. Bài có hơn 20 ảnh: `left` = 0, nút mờ.
- **Giới hạn nguồn** kiểm từ header trước khi giải mã; nhân bằng `Long`, không tràn số. Ảnh cực dẹt không về 0 px.
- **Xoay EXIF một lần:** `ImageDecoder` xoay khi đọc, đầu ra không có EXIF nên lần hiển thị không xoay nữa. Kích thước lưu là của bitmap đã xoay (còn chờ test trên máy).
- **MIME** lấy từ định dạng thật sự nén ra, không tin nhà cung cấp; khớp tập `image/jpeg`, `image/webp` của SPEC 3.2 và `.pdpkg`.
- **Ảnh không bao giờ vào bài trong thùng rác hay bài đã mất.** File của ảnh bị từ chối được xoá.
- **Thứ tự xoá:** dòng commit trước, file sau.
- **Sao lưu, Gộp, nhập gói:** `updated_at` tăng khi thêm/bỏ ảnh, nên "Gộp" chọn đúng bản mới. Không đổi schema, không đổi định dạng file, golden file không đổi.
- **Trigger FTS** chỉ chạy khi đổi `title`, `body`, nên thêm ảnh không ghi lại chỉ mục tìm kiếm.
- **Hộp chọn:** các màn khác bỏ qua giá trị trả về mới của `delivered()`, hành vi cũ giữ nguyên. Tự khoá không bị kéo dài.
- **Hộp thoại** dùng `SecureAlertDialog`. Màn xem ảnh nằm trong cùng cửa sổ, có FLAG_SECURE.
- **Quyền và thư viện:** manifest và `libs.versions.toml` không đổi; không có `READ_MEDIA_IMAGES`; không Coil.
- **Phiên bản Android:** `WEBP_LOSSY` nằm sau nhánh API 30; không dùng API của Android 17.
- **Chuỗi vi/en** đủ khoá như nhau, dùng "ảnh"/"photo" đúng bảng thuật ngữ.
- **Không có link phiên** trong commit; mọi commit có `Phase:` và `Refs:`.

## Kết luận

**Chưa đạt.** Không có phát hiện mức Cao. Phần mã hoá, khoá giữa chừng và thứ tự file–dòng đúng và được test kỹ ở tầng domain. Hai phát hiện mức Trung bình phải sửa trước khi merge:

- **#1:** ảnh hỏng hay mất phải được báo rõ, khác với ảnh đang tải (SPEC 6.4, 6.7).
- **#2:** giới hạn số ảnh giải mã cùng lúc và không crash vì hết bộ nhớ khi mở bài nhiều ảnh.

Nên sửa cùng lượt vì nhỏ: #4 (một dòng, kèm test), #5 (fsync), #7, #8, #9. Các mục #3, #6, #10 nên sửa trước buổi cắm máy hoặc ghi BACKLOG. #11–#18 làm khi tiện; riêng #15 cần sửa trước khi ghi số đo 10.4.

Trước khi merge còn phải chạy ba lớp test trên máy và danh sách kiểm tay mục "Giai đoạn 3a" của `docs/PENDING-DEVICE.md`. Đề nghị thêm vào đó: ảnh Ultra HDR (#4), bài 20 ảnh lớn và bài nhập hơn 20 ảnh (#2), một file `.bin` bị sửa (#1), bấm nút ảnh hai lần (#10).
