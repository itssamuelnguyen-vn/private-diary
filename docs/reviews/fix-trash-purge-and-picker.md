# Review độc lập: dọn thùng rác (`fix/trash-purge`) và tự khoá khi đang ở hộp chọn file (`fix/autolock-during-picker`)

- PR được review:
  - #61 (`fix/trash-purge`): commit `f16615a` (`fix(trash): never bring back or list entries past their 30 days`) và commit gộp `f1103bd` (Merge main).
  - #62 (`fix/autolock-during-picker`): commit `02ae1f2` (`fix(backup): never leave an empty document when the app locks in a picker`).
  - Merge-base của cả hai với `main`: `7139599`.
- Ngày: 2026-12-15
- Tham chiếu: `docs/SPEC.md` mục 3.1, 3.3, 3.4, 4.4, 4.11, 6.6, 7.3, 7.5; `CLAUDE.md`; `CONVENTION.md` §5. Cả hai PR đụng tới việc xoá dữ liệu (bài, file ảnh, tài liệu người dùng chọn), nên theo §5 cần review độc lập, gộp nhiều PR.
- Phạm vi:
  - #61: `git diff origin/main...origin/fix/trash-purge` (18 file). Code: `RestoreSink.kt`, `Restore.kt`, `OpenDatabase.kt`, `DatabaseHolder.kt`, `Daos.kt`, `EntryRepository.kt`, `AttachmentFiles.kt`, `RestoreScreen.kt`. Test: `PurgeTrashTest`, `TrashQueryTest`, `RestoreSinkTest`, `DatabaseInstrumentedTest`.
  - #62: `git diff origin/main...origin/fix/autolock-during-picker` (16 file). Code: `PickerGate.kt`, `MainActivity.kt`, `AppPickers.kt`, `BackupScreen.kt`, `RestoreScreen.kt`, `AutoBackupSection.kt`, `SettingsScreen.kt`, `AppModule.kt`. Test: `PickerGateTest`, `PickerLockNoticeTest`.
  - Cả hai: phần thêm vào `docs/SPEC.md`, `docs/BACKLOG.md`, `docs/PENDING-DEVICE.md`.
- Review này **không sửa file nào** ngoài chính file báo cáo này. Người review không viết code này và không xem quá trình viết ra nó.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |
| `AT/` | `androidApp/src/test/kotlin/app/privatediary/` |
| `AI/` | `androidApp/src/androidTest/kotlin/app/privatediary/` |

Số dòng lấy theo nhánh của từng PR (`git show origin/<nhánh>:<file>`).

## Lần chạy kiểm tra

- Đọc code bằng `git fetch`, `git diff`, `git show origin/<nhánh>:<file>`. Không checkout nhánh của PR, không chạy Gradle, không chạy test.
- CI lúc review:
  - #61: `check` và `apk` **xanh**.
  - #62: `check` **đỏ**. Log của job cho thấy trình biên dịch Kotlin hết bộ nhớ (`OutOfMemoryError: GC overhead limit exceeded` trong `compileFullDebugKotlin`, `compileFullReleaseKotlin`, `compileOfflineReleaseKotlin`, lúc sinh mã cho `EnableBiometricScreen`), không phải lỗi biên dịch của code. Cần chạy lại; tới lúc đó mọi kết luận "test sẽ bắt được" của #62 **chưa được CI xác nhận**.
- Hai điểm dựa trên hiểu biết về nền tảng, chưa thử trên máy; bảng ghi rõ ở từng mục:
  - DocumentsUI hỏi "Ghi đè?" khi người dùng chạm vào một file có sẵn trong hộp "Tạo tài liệu" (#1);
  - `ActivityResultRegistry` trả kết quả cho launcher cấp Activity sau khi tiến trình bị giết (#3).

## Trả lời các câu hỏi được giao

**Mất dữ liệu ở #61 (khôi phục, dọn thùng rác)**

- Không tìm thấy đường nào khiến khôi phục hay dọn thùng rác xoá thứ không nên xoá.
- Ba điều kiện dùng cùng một mốc `TrashPolicy.purgeCutoff` và khớp nhau ở biên:
  - dọn: `deleted_at < cutoff`;
  - danh sách thùng rác: `deleted_at >= cutoff`;
  - khôi phục bỏ qua: `deletedAt < cutoff`.
- Gộp: bỏ qua bài quá hạn **trước** khi so `updated_at` (`A/domain/RestoreSink.kt:110`). Vì vậy một bản quá hạn mới hơn không bao giờ đè lên bài đang sống trên máy. Nếu theo đúng luật "mới hơn thắng", bài trên máy sẽ thành bài quá hạn rồi bị dọn ngay, tức mất bài. Test `merge never brings back an expired trash entry over the local copy…` khẳng định đúng trường hợp này.
- Thay thế: người dùng đã chọn xoá hết, nên không khác.
- Còn ba điểm cạnh:
  - `deleted_at` rỗng (NULL) làm bài thành "bóng ma" (#6);
  - danh sách thùng rác đang mở có thể khôi phục một bài vừa quá hạn (#7);
  - bước dọn file mồ côi giờ chạy giữa phiên (#5).
- Đồng hồ: cả dọn lẫn khôi phục dùng giờ tường. Đồng hồ nhảy tới trước thì vẫn xoá sớm như trước PR; PR không làm việc này tệ hơn.

**Xoá file trước khi dòng được commit: không xảy ra ở #61.**

- `purgeTrash` (`A/data/OpenDatabase.kt:76-79`) chạy `DELETE` (tự commit, không trong transaction mở), rồi mới đọc `attachments` và quét thư mục.
- Lỗi ở giữa chỉ để lại file mồ côi.
- Khôi phục ghi file mới bên trong transaction (`RoomRestoreStore.kt:25`, `beginTransactionNonExclusive`) và giữ kết nối ghi chính suốt transaction. Lệnh `DELETE` của vòng dọn hằng giờ phải chờ kết nối đó, nên không thể quét giữa lúc khôi phục. File mới tạo còn được 10 phút ân hạn che. Chi tiết và giới hạn tương lai ở #5.

**FTS: nhất quán.**

- Dòng FTS5 bị xoá bằng trigger `AFTER DELETE` cho từng dòng bị dọn.
- Bài bị bỏ qua khi khôi phục không bao giờ được chèn, nên không có dòng FTS.
- `purgedEntriesLeaveTheSearchIndexAndTheTrash` kiểm trên SQLCipher thật, nhưng **chưa chạy** (nằm trong `PENDING-DEVICE.md`).

**`PickerGate` có xoá tài liệu người dùng muốn giữ không (#62): có, trong hai trường hợp.**

- Người dùng chọn **ghi đè một file có sẵn** (#1, Trung bình).
- Hai hộp chọn được mở chồng nhau làm `pending` bị ghi đè (#2, Thấp).

Các trường hợp còn lại đều ổn:

- **Khoá sau khi kết quả đã về:** `vm.picked` đã nhận URI, đường "backup bị dừng" có sẵn của `ManualBackup` xử lý. Còn một khe rất hẹp trước khi dấu `PENDING_KEY` được ghi (#9).
- **Xoay màn hình hoặc Activity tạo lại khi đang ở hộp chọn:** `PickerGate` là singleton, `pending` còn nguyên. Receiver là `vm::picked` của ViewModel sống qua đổi cấu hình, cùng thế hệ khoá, nên vẫn đúng.
- **Tiến trình bị giết:** kết quả **vẫn về** (#3). Gate mới không có `pending`, nên xoá tài liệu. Hành vi này tốt hơn tài liệu mô tả, nhưng dính #1.
- **`Kind.OPEN` treo:** chỉ khi `launch` ném lỗi (không có DocumentsUI). Hậu quả chỉ là một thông báo sai lần khoá sau (#8).

**Kết quả về màn hình hay ViewModel cũ của phiên trước**

- Với hộp "Tạo tài liệu": không về. Receiver chỉ được gọi khi thế hệ khoá không đổi và phiên đang mở khoá (`PickerGate.kt:58-62`). Test `a lock and unlock while in the picker still counts as interrupted` khẳng định điều này.
- Với hộp OPEN (kiểm tra file, khôi phục, chọn thư mục): có thể về launcher của composable cũ (#8), nhưng vô hại. Mọi handler chỉ đặt state hoặc `launch` trong `viewModelScope` đã bị huỷ. Việc này có từ trước PR.

**Luồng chạy**

- `SessionManager.lock()` gọi listener trên luồng gọi (`SessionManager.kt:86-96`).
- Mọi nơi khoá `SessionManager` chính đều trên main:
  - `AppLock` dùng `Dispatchers.Main.immediate`;
  - receiver `SCREEN_OFF` đăng ký không kèm `Handler`, nên chạy trên main;
  - nút khoá trong `AppNavHost`.
- `lock()` trong `AutoBackupAndroid.kt:126`, `:129` là của một `SessionManager` tạm riêng, không có listener của gate.
- Vậy hôm nay đúng là "chỉ main thread", nhưng không có gì ép (#10).

**Thời gian tự khoá: không đổi.** PR không đụng `AppLock`/`AutoLockTimer`, nên DEK không ở trong RAM lâu hơn mục 6.6.

**Log và bản rõ ra đĩa: không có ở cả hai PR.**

- Không thêm `Log`/`println`.
- Thông báo của gate chỉ giữ tên file, trong RAM.
- #61 còn bớt ghi ra đĩa: ảnh của bài quá hạn không được giải mã rồi mã hoá lại thành file mới.

## Phát hiện

Có 1 phát hiện mức Trung bình (#1, PR #62). Không có phát hiện mức Cao.

| # | PR | Mức độ | file:dòng | Mô tả | Kịch bản / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|---|
| 1 | #62 | Trung bình (theo hiểu biết về DocumentsUI, chưa thử trên máy) | `A/domain/PickerGate.kt:58-70`, `:10-12`; `docs/SPEC.md:892-899` (nhánh #62) | Gate cho rằng kết quả của `CreateDocument` luôn là "tài liệu rỗng vừa tạo", và xoá mà không kiểm. Nhưng trong hộp "Tạo tài liệu", chạm vào một file có sẵn thì DocumentsUI hỏi "Ghi đè?" (`OverwriteConfirmFragment`) và trả về **URI của file cũ, còn nguyên nội dung**. Một số nhà cung cấp tài liệu cũng có thể trả tài liệu cùng tên có sẵn. | Người dùng giữ một file "bản sao lưu mới nhất" và mỗi lần chọn ghi đè lên nó. Ở hộp chọn quá 30 giây, hoặc tiến trình bị giết (#3): lần khoá đó **xoá luôn bản sao lưu cũ còn tốt** (có thể là bản duy nhất). Thông báo còn nói đó là "file rỗng". Trước PR, file cũ còn nguyên. Cùng gốc, có từ trước PR: `BackupViewModel.cancelSeparate` → `ManualBackup.abandon` cũng xoá file vừa chọn trước khi ghi byte nào, nên cũng xoá bản cũ khi người dùng ghi đè. | Trước khi xoá, đọc kích thước (`DocumentsContract.Document.COLUMN_SIZE` hoặc `OpenableColumns.SIZE`). Chỉ xoá khi đọc được và bằng 0. Không đọc được hoặc khác 0 thì không xoá, và báo "đã huỷ, file '…' không bị đụng tới". Thêm `size(uri)` vào `BackupDocuments`, và một case vào `PickerGateTest` (file có nội dung sau khi khoá thì còn nguyên). Áp cùng phép kiểm cho `ManualBackup.abandon` khi chưa ghi byte nào. Thêm bước vào `PENDING-DEVICE.md`: chọn ghi đè một `.pdbak` có sẵn, chờ quá 30 giây, file cũ còn nguyên. Sửa câu SPEC "tạo tài liệu rỗng ngay khi người dùng chọn". | |
| 2 | #62 | Thấp | `A/domain/PickerGate.kt:48-50`, `:58-63`; `A/ui/backup/BackupScreen.kt:78-79`, `:88` | Chỉ có **một** ô `pending`. Bấm hai lần nhanh (Tạo bản sao lưu ×2, hoặc Tạo rồi Kiểm tra file, trước khi hộp chọn kịp che màn hình) thì `expect` thứ hai ghi đè ô thứ nhất. | Kết quả "Tạo tài liệu" về khi `pending` là OPEN hoặc đã bị tiêu, nên `asked == null`. Tài liệu người dùng vừa chọn bị xoá **ngay trong phiên đang mở khoá**, backup không chạy, và hiện thông báo sai "App đã tự khoá…". Không mất dữ liệu nhật ký, nhưng sai hành vi và dính #1 nếu đó là file ghi đè. | Tách hai ô `pendingCreate`/`pendingOpen`. Bỏ qua `expect(CREATE)` khi đã có một ô đang chờ (hoặc vô hiệu nút khi đang chờ). Khi `asked == null` mà phiên vẫn mở khoá và chưa có lần khoá nào kể từ lần `expect` gần nhất, đừng nói "tự khoá". Thêm test cho hai lần `expect`. | |
| 3 | #62 | Thấp (theo hiểu biết, chưa thử) | `A/domain/PickerGate.kt:14-16`; `docs/SPEC.md:899` (nhánh #62); `A/MainActivity.kt:48-50` | KDoc và SPEC ghi: "Android giết tiến trình khi app ở nền thì kết quả không về". Nhưng launcher đăng ký ở field của Activity có khoá ổn định (`activity_rq#0`), và `ActivityResultRegistry` lưu, khôi phục khoá đó qua saved state. Vì vậy sau khi Activity được tạo lại, kết quả **vẫn về** `onCreated`. Gate mới (`pending == null`) xoá tài liệu và hiện thông báo "App đã tự khoá…". | Hành vi tốt hơn tài liệu (không để lại file 0 byte), nhưng tài liệu sai. Đường này còn xoá mà không có lần khoá nào, nên dính #1. Thông báo nói "tự khoá" dù thực ra là tiến trình bị giết. | Sửa KDoc và SPEC 7.3 cho đúng ("kết quả vẫn về sau khi tiến trình bị giết; tài liệu được xoá"; giới hạn chỉ còn khi người dùng vuốt bỏ task). Thêm bước vào `PENDING-DEVICE.md`: mở hộp chọn, chạy `adb shell am kill app.privatediary` (app đang ở nền), rồi chọn nơi lưu. | |
| 4 | #62 | Thấp | `A/domain/PickerGate.kt:66-67`; `A/MainActivity.kt:48-50` | `displayName` (truy vấn `ContentResolver`) và `DocumentsContract.deleteDocument` chạy **đồng bộ trên main thread**, trong callback kết quả của Activity. `ManualBackup.delete` làm cùng việc trên `io`. | Với nhà cung cấp tài liệu qua mạng (Drive, Dropbox), xoá có thể chặn vài giây: màn khoá đứng hoặc ANR. StrictMode bản debug sẽ báo. | Chạy hai lệnh trên một scope ứng dụng với `Dispatchers.IO` (không cần DEK), rồi đặt `notice` trên main. Test: `FakeDocuments` chặn, kiểm `onCreated` trả về ngay. | |
| 5 | #61 | Thấp | `A/data/OpenDatabase.kt:76-79`; `A/data/DatabaseHolder.kt:163-165`; `A/data/backup/AttachmentFiles.kt:74-85`; `docs/SPEC.md:1014-1018` (mục 7.5) | Bước quét file mồ côi trước đây chỉ chạy lúc mở CSDL, "trước khi phiên ghi gì". Giờ nó chạy **mỗi giờ, giữa phiên**. Lớp bảo vệ còn lại cho một file vừa ghi mà dòng chưa commit chỉ là 10 phút ân hạn theo `lastModified` so với `clock()` (giờ tường). Hôm nay an toàn: nơi duy nhất ghi file ảnh là khôi phục, chạy trong transaction giữ kết nối ghi chính, nên `DELETE` của vòng dọn phải chờ commit. | Khi có chèn ảnh trong trình soạn (SPEC 4.4) hay nhận ảnh qua đồng bộ (Giai đoạn 6): nếu file được ghi trước rồi dòng được chèn muộn hơn 10 phút (bản nháp giữ ảnh, hàng đợi), hoặc đồng hồ nhảy tới trước hơn 10 phút, vòng quét giờ sẽ xoá ảnh trong khi dòng sắp trỏ tới nó. Hậu quả: mất ảnh, dòng trỏ vào file không có. SPEC 7.5 vẫn ghi quét "mỗi lần mở CSDL… trước khi phiên ghi gì", không nhắc ràng buộc mới. | Gọn và chắc nhất: trong cùng một transaction, `SELECT file_name FROM attachments WHERE entry_id IN (bài sẽ dọn)`, `DELETE`, commit; rồi chỉ xoá **đúng các file đó**. Quét mồ côi toàn thư mục giữ riêng cho lúc mở CSDL như cũ. Nếu giữ cách hiện tại thì ghi vào SPEC 3.4/7.5 ràng buộc cho mọi nơi ghi file sau này: dòng phải được chèn trong 10 phút, hoặc giữ kết nối ghi suốt từ lúc ghi file đến lúc commit. | |
| 6 | #61 | Thấp | `A/domain/RestoreSink.kt:110`; `A/data/db/Daos.kt:74-77`; `A/data/OpenDatabase.kt:57`; `shared/.../model/BackupModel.kt:24-25` | Backup có bài `is_deleted = true` mà `deleted_at` rỗng: trình đọc nhận (mặc định `null`, không kiểm), sink giữ lại (`?: Long.MAX_VALUE`), nên bài được ghi vào CSDL. Sau đó: thùng rác **mới** không liệt kê (`NULL >= cutoff` không đúng), vòng dọn không bao giờ xoá (`NULL < cutoff` không đúng), dòng thời gian không hiện (`is_deleted = 0`). Tương tự với `deleted_at` ở tương lai xa: bài nằm thùng rác quá 30 ngày (cái này có từ trước). | App tự nó không ghi ra cặp giá trị này, nhưng một file `.pdbak` sửa tay hoặc do bản khác tạo thì có thể. Bài thành "bóng ma": nội dung còn trong CSDL (và trong FTS, trong các backup sau), người dùng không thấy và không xoá được. Trước PR, ít nhất bài còn hiện trong thùng rác. | Trong `RestoreSink.entry`, chuẩn hoá: `isDeleted && deletedAt == null` thì `deletedAt =` thời điểm khôi phục (còn 30 ngày); `deletedAt > now` thì kẹp về `now`. Hoặc để `BackupReader` từ chối. Viết thêm truy vấn thùng rác `(deleted_at IS NULL OR deleted_at >= :cutoff)` làm lưới. Test cho cả hai trường hợp. | |
| 7 | #61 | Thấp | `A/data/db/Daos.kt:83`; `A/data/EntryRepository.kt:132` | Danh sách lọc theo mốc lúc nạp, nhưng `TrashDao.restore` (`WHERE id = :id AND is_deleted = 1`) không kiểm mốc. | Màn Thùng rác mở qua thời điểm một bài hết hạn (hoặc bài hết hạn giữa hai vòng dọn, tối đa 1 giờ): bấm "Khôi phục" vẫn đưa bài quá 30 ngày trở lại, trái câu mới ở SPEC 4.11 ("không bao giờ hiện… quá hạn"). Cửa sổ nhỏ, không mất dữ liệu: ngược lại, giữ lại thứ đáng lẽ đã xoá. | `restore(id, cutoff)` thêm `AND deleted_at >= :cutoff`. Trả 0 thì làm mới danh sách, kèm thông báo "đã hết hạn". Test JVM giống `TrashQueryTest`. | |
| 8 | #62 | Thông tin | `A/ui/backup/BackupScreen.kt:65-67`; `A/ui/backup/RestoreScreen.kt:52-54`; `A/ui/backup/AutoBackupSection.kt:42-44`; `A/domain/PickerGate.kt:53-55`, `:76-82` | (a) Kết quả hộp OPEN sau lần khoá có thể vẫn về launcher của composable cũ (kết quả được gửi trước `onResume`, còn composable bị pop chỉ được huỷ ở khung hình đầu). Nó gọi `picked`/`verifyPicked`/`folderPicked` trên ViewModel đã bị xoá. Vô hại, vì mọi handler chỉ đặt state hoặc `launch` trong `viewModelScope` đã huỷ; có từ trước PR. (b) `launch` ném lỗi (không có trình chọn) thì `pending` OPEN treo lại, và lần khoá sau hiện "việc đang làm bị huỷ" sai. | (a) Không ghi, không giải mã gì. (b) Chỉ là thông báo sai. | (a) Không cần sửa. Nếu muốn chắc, handler kiểm `pickers.gate` còn `pending` của mình trước khi chuyển kết quả. (b) Gọi `expect` sau một `launch` thành công, hoặc bọc `try`. | |
| 9 | #62 | Thông tin | `A/ui/backup/BackupViewModel.kt` (`picked`, `launchGuarded`); `A/domain/ManualBackup.kt:70-76` | Khe còn lại: kết quả về khi còn mở khoá, receiver chạy `vm.picked`, rồi khoá (ví dụ tắt màn hình ngay) **trước** khi `claim` ghi `PENDING_KEY`. ViewModel bị xoá, `viewModelScope` huỷ, `claim` nhận `CancellationException` (được ném lại, không `abandon`). | Tài liệu 0 byte còn lại, không dấu, không thông báo. Khe cỡ mili-giây; có từ trước PR. | Chạy `claim` trong `NonCancellable` (như `abandonAfter`), hoặc để gate giữ URI tới khi `claim` xong rồi tự xoá nếu bị huỷ. | |
| 10 | #62 | Thông tin | `A/domain/PickerGate.kt:18`, `:41-46` | "Chỉ main thread" đúng hôm nay (xem phần trả lời ở trên), nhưng chỉ là quy ước: `pending`/`notice` là field thường, listener chạy trên luồng của người gọi `lock()`. | Một nơi khoá mới ngoài main (ví dụ đồng bộ ở Giai đoạn 6, watchdog) sẽ tạo race trên `pending`: kết quả bị chuyển nhầm hoặc tài liệu không bị xoá. | Thêm `@MainThread` và `check(Looper.myLooper() == Looper.getMainLooper())` trong `expect`/`onCreated`/`onLock`, hoặc `synchronized`. | |
| 11 | #61 | Thông tin | `A/data/DatabaseHolder.kt:146`; `A/data/OpenDatabase.kt:76-79` | Lúc mở CSDL, bước quét mồ côi giờ chỉ chạy khi `purge` thành công (`purged && …`). Trên `main`, nó luôn chạy. | CSDL bận lúc mở (trường hợp `database is locked` mục 6.6 nói tới) thì phiên đó bỏ qua quét an toàn 2; lần mở sau quét tiếp. Tác động nhỏ. | Lúc mở, gọi `sweepOrphans` bất kể kết quả `purge` (như cũ); chỉ vòng hằng giờ mới điều kiện theo `purged`. | |
| 12 | #61 | Thông tin | `A/data/backup/RoomBackupSource.kt:66-87` | (a) Backup (thủ công và tự động) vẫn chép bài đã quá hạn nhưng chưa bị dọn (tối đa 1 giờ, hoặc tới lần mở sau với backup tự động chạy lúc khoá). Khôi phục bỏ qua chúng, nhưng nội dung vẫn nằm trong file backup mới. (b) `openAttachment` đọc dòng rồi đọc file bằng hai truy vấn riêng. Vòng dọn hằng giờ giờ xoá cả file, nên nếu chen vào giữa thì backup đang chạy thất bại với `IOException` (trước đây file còn). | Riêng tư: bài người dùng tưởng đã xoá hẳn vẫn đi vào backup mới. Backup thất bại hiếm, và được báo. | Lọc nguồn backup: `NOT (is_deleted = 1 AND deleted_at < :cutoff)` cho bài, và ảnh theo bài. | |
| 13 | cả hai | Thông tin | `AT/data/PurgeTrashTest.kt:61`; `AT/data/TrashQueryTest.kt`; `AT/domain/RestoreSinkTest.kt`; `AI/data/DatabaseInstrumentedTest.kt:199-231`; `AT/domain/PickerGateTest.kt:83` | Test đúng trọng tâm và chứng minh hành vi chính. Còn thiếu: (a) test biên `deleted_at == cutoff` và `cutoff - 1` cho cả ba điều kiện (dọn, danh sách, khôi phục), để chứng minh chúng khớp nhau; (b) `purge` thất bại (bận) thì không file nào bị xoá; (c) vòng hằng giờ của `DatabaseHolder` thật sự truyền `attachmentsDir`; (d) hai test instrumented mới chưa chạy trên máy; (e) test JVM của màn Sao lưu chạy với `LocalAppPickers == null`, nên nhánh launcher cấp Activity trong `BackupScreen` không được test nào chạy qua; (f) test `a created document nobody waits for is deleted` đang khoá đúng hành vi của #1 và #3. | Một hồi quy ở biên (`<` thành `<=` ở một chỗ) hay ở nhánh `pickers != null` sẽ không bị bắt. | Thêm (a), (b). (c) có thể là một test Robolectric với `purgeIntervalMs` nhỏ. (f): sửa cùng #1, thêm case file có nội dung. | |
| 14 | cả hai | Thông tin | `A/domain/RestoreSink.kt:108-109`; `docs/SPEC.md:406-413` (nhánh #61); `docs/BACKLOG.md:9-14` (nhánh #62); `docs/BACKLOG.md` mục "Thùng rác giữ bài quá hạn" | Tài liệu: (a) chú thích "an entry deleted for good on this phone must not come back with a backup" nói quá: chỉ bài **còn trong thùng rác nhưng đã quá hạn theo backup** bị chặn; bài đã xoá hẳn mà backup có ở dạng sống vẫn quay lại khi Gộp (quyết định G, đã chấp nhận). (b) SPEC 7.5 chưa nói bước quét mồ côi giờ chạy cả mỗi giờ (#5). (c) Mâu thuẫn giữa hai PR: #61 ghi `secure_delete` "chờ chủ dự án quyết", còn #62 thêm vào BACKLOG "Chủ dự án chọn ON (2026-12-15)". Gộp cả hai thì SPEC và BACKLOG nói ngược nhau. (d) #62 mang hai mục BACKLOG không liên quan tới hộp chọn (`secure_delete`, `ExportFlowTest`). (e) #61 không đánh dấu `[x]` mục BACKLOG mà nó sửa. | Người đọc SPEC hiểu sai phạm vi bảo vệ. Hai PR có thể xung đột khi gộp (`BACKLOG.md`, `UiTags.kt` cùng thêm hằng ở cuối, `strings.xml` cùng thêm ở cuối). | Sửa câu chú thích (a). Cập nhật 7.5 (b). Sửa SPEC 4.11 theo quyết định đã có (c). Chuyển (d) sang commit hoặc PR tài liệu riêng. Đánh dấu (e) khi gộp. Gộp PR sau thì rebase và giải xung đột ba file trên. | |

Tổng: Cao 0, Trung bình 1 (#1), Thấp 6 (#2–#7), Thông tin 7 (#8–#14).

## Chi tiết

### #1 Tài liệu được chọn không phải lúc nào cũng rỗng

`PickerGate.onCreated` xoá mọi URI trả về khi phiên đã khoá, hoặc khi không ai chờ. Giả định "hộp chọn nơi lưu đã tạo một tài liệu rỗng" đúng khi người dùng gõ tên mới. Nhưng DocumentsUI cho chọn một file có sẵn trong chế độ `ACTION_CREATE_DOCUMENT`: hiện hộp "Ghi đè …?" và trả về `derivedUri` của **chính file đó**.

Với một nhật ký mà người dùng giữ một file backup cố định để ghi đè (rất tự nhiên khi bật "tên ngẫu nhiên" hoặc khi chỉ muốn một bản trên USB), kịch bản là:

1. Sao lưu → Chọn nơi lưu.
2. Duyệt tới USB hay Drive mất hơn 30 giây.
3. Chạm file cũ → Ghi đè.
4. App đã khoá, nên gate xoá file cũ còn tốt.

Bản sao lưu duy nhất ngoài máy mất. Thông báo lại nói đó là "file rỗng", nên người dùng không nhận ra.

Phép kiểm kích thước rẻ, không cần khoá. Nó cùng loại truy vấn với `displayName` (đã có). `COLUMN_SIZE` có thể rỗng với vài nhà cung cấp, nên rỗng thì **không xoá**. Hệ quả xấu nhất của cách an toàn này là trở lại giới hạn cũ: còn một file 0 byte, kèm thông báo có tên file.

### #5 Quét mồ côi giữa phiên

Lý do việc quét hôm nay an toàn là một tính chất của SQLite trên Android, không nằm trong code của PR. Với WAL, chỉ có một kết nối ghi chính. `beginTransactionNonExclusive` của khôi phục giữ kết nối đó tới `endTransaction`, nên `execSQL("DELETE …")` của vòng dọn trên luồng khác phải chờ trong pool kết nối, và `sweepOrphans` chỉ chạy sau khi khôi phục đã commit.

Tính chất này mất ngay khi có một nơi ghi file ảnh không giữ kết nối ghi trong lúc ghi file. Ví dụ trình soạn: ghi file ảnh khi chọn, chèn dòng khi tự lưu. Mục 4.4 mô tả quy trình "mã hoá → ghi file" mà chưa nói lúc nào chèn dòng.

Xoá đúng các file của các dòng vừa xoá (đọc tên trong cùng transaction với `DELETE`) tránh hẳn ràng buộc này, và cũng không phải liệt kê cả thư mục mỗi giờ.

## Đã kiểm và thấy ổn

- **Thứ tự dòng trước, file sau (#61).** `purge` commit rồi mới đọc `attachments` và xoá file. Lỗi ở bất kỳ bước nào chỉ để lại file mồ côi.
- **Cascade và trigger.** `PurgeTrashTest` (Robolectric) khẳng định dòng ảnh bị cascade và file bị xoá; ảnh của bài còn hạn giữ nguyên. FTS5 có test trên máy (chưa chạy).
- **Khôi phục bỏ qua cả ảnh.** Bài bị bỏ qua không vào `restoredEntries`, nên `attachment()` trả về trước khi đọc hay ghi gì (`RestoreSink.kt:134`). Không có file mới, không có bản rõ thừa trong RAM. `RestoreSinkTest` kiểm `newFiles` rỗng.
- **Gộp an toàn.** Bỏ qua trước khi so `updated_at`, nên không bao giờ thay bài đang sống trên máy bằng một bản sẽ bị dọn ngay.
- **Mốc tính một lần cho mỗi lần khôi phục**, bên trong transaction (`Restore.kt:155`), và cùng hàm với vòng dọn.
- **Thông báo số bài bỏ qua** chỉ là một con số, không có nội dung bài.
- **Không gia hạn tự khoá (#62).** `AppLock`, `AutoLockTimer` không đổi. Gate chỉ cần quyền URI mà hộp chọn cấp để xoá, không cần DEK.
- **Kết quả không về phiên trước.** Điều kiện `generation == lockGeneration() && Unlocked`; khoá rồi mở khoá giữa chừng vẫn bị coi là gián đoạn (có test).
- **Hộp "Tạo tài liệu" đăng ký ở cấp Activity** nên kết quả luôn có chỗ nhận, kể cả khi màn Sao lưu đã bị pop, hay Activity tạo lại. Receiver giữ `vm::picked` của đúng ViewModel của phiên.
- **Thông báo chỉ trong RAM, hiện một lần.** `PickerLockNoticeTest` chứng minh màn thứ hai không hiện lại. Nội dung chỉ là tên file.
- **Không log, không thư viện mới, không bản rõ ra đĩa** ở cả hai PR.

## Kết luận

- **PR #61 (`fix/trash-purge`): có thể merge.** Sửa đúng lỗi của khảo sát #24 ở cả ba chỗ: danh sách, dọn và khôi phục. Không tìm thấy đường mất dữ liệu nào. Nên sửa #6 và #7 (nhỏ, có test dễ), và #5 trước khi làm chèn ảnh trong trình soạn (hoặc ít nhất ghi ràng buộc vào SPEC 7.5). #11–#14 làm khi tiện.
- **PR #62 (`fix/autolock-during-picker`): chưa nên merge.** Hai lý do:
  - phải sửa #1 trước (thêm phép kiểm kích thước trước khi xoá), vì bản sửa có thể xoá một bản sao lưu còn tốt mà người dùng chọn ghi đè;
  - CI `check` phải được chạy lại cho xanh (lần đỏ hiện tại là trình biên dịch hết bộ nhớ, không phải lỗi code).

  Nên sửa cùng lúc #2, #3 (tài liệu) và #4. #8–#10 không chặn.
- Gộp hai PR sẽ xung đột ở `docs/BACKLOG.md`, `UiTags.kt`, `strings.xml` (cùng thêm ở cuối file), và mâu thuẫn về `secure_delete` (#14c). PR gộp sau cần rebase và sửa câu SPEC 4.11.
