# Review gộp: việc huỷ đã xác nhận và khoá app (`fix-lock-pending-ops`)

- PR được review (gộp một đợt): #40 "never lose a confirmed mark as sent to a lock" (merge `69c4b45`, commit của PR
  `4b842d6`); #42 "never let a lock bring back an image the user removed" (merge `579a34b`, commit của PR `23460f8`,
  xếp chồng trên `4b842d6`); #41 sửa test `LockUxTest` (merge `9f35d7b`, commit của PR `49ad30d`). Các merge
  `b67dcc9`, `f661f50`, `8a9cace`, `80d6405` chỉ kéo `main` vào nhánh, không có sửa xung đột. Code đọc trên `main` =
  `bf6f36c`.
- Ngày: 2026-12-06
- Tham chiếu: `docs/SPEC.md` mục 5.2 ("Bỏ ảnh và khoá app", "Khi khoá"), 5.3 ("Huỷ và khoá app", "Giới hạn đã biết
  (review fix-discard-during-lock #4)"), 5.4 ("Đánh dấu đã gửi và khoá app"), 5.5 (thứ tự khoá);
  `CONVENTION.md` mục 3, 5.
- Phạm vi: 5 câu hỏi của yêu cầu: (1) danh sách chờ chỉ giữ id/revision/đường dẫn gói; (2) bước lưu lúc khoá làm xong
  việc chờ trước khi outbox đóng; (3) không còn huỷ dở dang im lặng; (4) không mất/huỷ thứ người dùng không yêu cầu;
  (5) #41 sửa test hay che lỗi app. Review gộp theo `CONVENTION.md` §5 (xoá dữ liệu), không chạy lại test.
- Review này **không sửa file nào**. Người review (một phiên agent mới) không viết code này và không xem quá trình viết
  ra nó; phiên viết code chỉ giao câu hỏi và vị trí code, không giao kết luận.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `D/` | `desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/` |
| `DT/` | `desktopApp/src/jvmTest/kotlin/app/privatediary/desktop/` |

## Lần chạy kiểm tra

- Không chạy test hay Gradle (chính sách review gộp, `CONVENTION.md` §5: CI đã chạy).
- CI (xem bằng `gh pr view`): #40, #41, #42 đều có job `check` **SUCCESS** và `apk` **SUCCESS**.
- Mọi phát hiện rút ra từ đọc code và `git diff`/`git log`; không viết test tái hiện. Các kịch bản dưới đây đã lần theo
  code; khả năng xảy ra ghi rõ ở từng mục.

## Trả lời 5 câu hỏi

1. **Danh sách chờ không chứa nội dung nhật ký: đạt.** `PendingDestroy.Draft` chỉ có `itemId` và `readyAt`,
   `Attachment` chỉ có hai UUID (`D/outbox/PendingDestroy.kt:19`, `:34`; `toString` của data class chỉ in id và số);
   `Package` giữ đường dẫn và `PackageStamp` (kích thước, thời điểm sửa: `D/outbox/ExportReceipt.kt:26`), `toString`
   là `Package(***)` (`PendingDestroy.kt:51`). Qua lúc khoá, `MainScreenSlot` chỉ giữ `reopenId`, `discards:
   Set<PendingDestroy>` và `unsaved` (ngoại lệ đã ghi trong SPEC 5.2: chữ chưa lưu được)
   (`D/ui/MainScreenSlot.kt:26-33`, `:79-91`). Tiêu đề bài chỉ nằm trong `MarkSentUiState.toDestroyTitles`
   (`toString` chỉ in số lượng, `D/ui/export/ExportViewModel.kt:60`), bị bỏ cùng biên nhận ngay trong lock listener
   (`:102-107`); `MarkSentConfirmation`/`ExportReceipt` chỉ in số lượng (`ExportReceipt.kt:22`, `:60-61`). Không có
   chỗ nào log. Lưu ý nhỏ: đường dẫn gói do người dùng chọn (SPEC cho phép); kẽ hở ghi lại danh sách vào màn hình đã
   bỏ ở #6.
2. **Bước lưu lúc khoá làm xong việc chờ trước khi outbox đóng: đạt trừ #1.** `lock()` gỡ outbox khỏi session rồi chạy
   listener (`D/security/DesktopSession.kt:86-95`; `drop()` ở `D/ui/AppController.kt:210` đặt `leaving`), sau đó trên
   luồng dọn dẹp: `runSaveSteps` (luồng `session-save`, `join` tối đa 2 s rồi `interrupt`) → `close()` → xoá DEK
   (`:135-158`, `:161`). `saveStep` chạy `finishForLock` rồi `saveForLock` trong `finally` (`MainScreenSlot.kt:68-76`);
   `carryOut` bắt mọi `Exception` nên chữ luôn được ghi (`D/ui/main/MainViewModel.kt:254-265`); với `Error`, `failed`
   là ảnh chụp mọi việc chờ (`MainScreenSlot.kt:70`), chữ vẫn ghi, `Error` vẫn đi lên (test từ #38).
   `OutboxStore.close` là `@Synchronized` nên chờ lời gọi đang chạy. Bước quá hạn: các việc còn lại và lần ghi chữ gặp
   `OutboxException.Closed` → giữ lại; nếu kết thúc sau lần mở khoá kế tiếp thì `handOn` trao cho màn hình mới
   (`MainScreenSlot.kt:86-95`, `retry`). Thiếu sót: việc huỷ chạy **trước** chữ, từng bài một, trong cùng 2 s, và khi
   tắt app thì những gì `handOn` giữ mất cùng tiến trình (#1).
3. **Không còn huỷ dở dang im lặng: đạt trừ #1, #4** (và #3: bài được giữ không báo, nhưng không mất gì).
   - Khoá trước IO: `retry` thêm vào `pending` trước khi chạy nền (`MainViewModel.kt:190`), `finishForLock` làm nốt
     (test `DT/ui/export/ExportMarkSentLockTest.kt:70`, `DT/ui/MainScreenSlotTest.kt:138`).
   - Khoá trong lúc IO: việc nền và bước lưu có thể cùng làm một việc; mọi việc idempotent (`NotFound` coi là xong,
     `PendingDestroy.kt:27`, `:38`; `discardIfUnchanged` trả `false`; dấu gói không còn khớp), lời gọi store tuần tự.
   - Lỗi đĩa: giữ qua lúc khoá (`MainScreenSlot.kt:85`), thử lại khi mở (`MainViewModel.kt:84`), vẫn lỗi thì ba dải
     không tự ẩn "Chưa huỷ được bài", "Chưa xoá được file gói", "Chưa bỏ được ảnh" (`MainViewModel.kt:196-201`,
     `D/ui/main/MainScreen.kt:224-253`; test `ExportMarkSentLockTest.kt:89-120`, `:156`,
     `MainScreenSlotTest.kt:156-192`).
   - Outbox đóng giữa chừng, `RuntimeException`: `carryOut` trả `false` → giữ, như lỗi đĩa. `Error` trong việc nền
     (không phải bước lưu): các việc chưa làm nằm lại trong `pending` (ẩn khỏi danh sách, không có dải "Chưa huỷ"),
     chỉ có dải lỗi không mong muốn, làm nốt ở lần khoá sau; chấp nhận được với `Error` (OOM).
   - Dùng lại xác nhận: `claimMarkSent` khoá trên `confirmation.used` (`D/outbox/OutboxExporter.kt:122-125`), giao diện
     bỏ câu hỏi và biên nhận ngay (`ExportViewModel.kt:161-163`).
   - Còn hở: tắt app khi bước lưu quá hạn hoặc lỗi (#1); cú bấm rơi vào màn hình đã bị bỏ trong khoảng một khung hình
     (#4).
4. **Không mất hay huỷ thứ người dùng không yêu cầu: đạt.** Bài sửa sau khi xuất / đổi revision / về Nháp:
   `discardIfUnchanged` kiểm và huỷ trong cùng một khối `@Synchronized` (`D/outbox/OutboxStore.kt:228-232`). Bài đang mở
   có chữ chưa lưu bị loại khỏi danh sách huỷ (`MainViewModel.kt:212-214`) và `saveForLock` ghi chữ đó sau (test
   `ExportMarkSentLockTest.kt:123`). Chữ chưa lưu của bài khác: `saveForLock` luôn chạy trong `finally`. Lưu chữ dùng
   danh sách ảnh **trên đĩa** (`OutboxStore.kt:107`), không dùng danh sách của editor, nên editor không xoá hay đưa lại
   ảnh nào; bỏ ảnh chỉ qua `removeAttachment`, kiểm ảnh còn đó (`:150`). Ảnh thêm khi đang chờ bỏ: lọc qua `visible`
   (`D/ui/main/AttachmentsViewModel.kt:108`, `MainViewModel.kt:175-183`). File gói bị thay/chuyển: dấu kích thước +
   thời điểm sửa, `NOFOLLOW_LINKS`, chỉ file thường (`ExportReceipt.kt:26-37`), kiểm lại ngay lúc xoá
   (`PendingDestroy.kt:47`; khe TOCTOU giữa kiểm và xoá chỉ người dùng cục bộ khai thác được). Trường hợp cực hiếm:
   bước lưu quá hạn trao việc huỷ cho màn hình mới khi bài đó có thể đang mở và có chữ chưa lưu (xem #1).
5. **#41: sửa test đúng; lỗi app là thật và vẫn còn (#2).** Test cũ đọc `attempts.json` liên tục trong lúc vault ghi
   số lần thử; trên Windows, đổi tên đè lên file đang mở để đọc thất bại (tác giả đo 1195/2000 lần, chưa kiểm lại).
   Test mới chỉ đọc file khi màn hình đã hiện kết quả (`result() && vaultFailures() == failures`, `&&` ngắt mạch;
   `DT/ui/LockUxTest.kt:64-77`), lúc vault không còn ghi: với mật khẩu sai, chỉ `beforeAttempt` ghi, trước KDF
   (`D/security/FailedAttempts.kt:72-81`), sau đó chỉ đọc. Ổn, trừ một điểm chưa kiểm: nếu finder không chờ idle thì
   dải lỗi của lần thử trước có thể còn trong cây semantics ngay sau cú bấm. Hành vi app bị né vẫn còn: trong app
   thật, người đọc file là tiến trình ngoài (antivirus, indexer, phần mềm backup); `WindowsFileOps.moveReplacing`
   không thử lại (`D/security/windows/WindowsFileOps.kt:18-23`) và ném `IOException` ra khỏi `vault.unlock`
   (`D/security/DesktopVault.kt:340`, hoặc `onSuccess` ở `:371-378`); `LockViewModel.unlock` không bắt
   (`D/ui/lock/LockViewModel.kt:63-68`, `D/ui/ScreenModel.kt:27-30`). Hậu quả: dải "lỗi không mong muốn" (tên loại
   lỗi) ở màn hình khoá, `busy` kẹt ở `true`: ô mật khẩu và nút "Đang mở khoá…" bị vô hiệu
   (`D/ui/lock/LockScreen.kt:79`, `:90-93`) cho tới khi có sự kiện khoá mới (Win+L, ngủ, tắt màn hình tạo
   `LockViewModel` mới, `AppController.kt:211-213`; Ctrl+L không chạy ở màn hình khoá) hoặc khởi động lại app. An toàn
   vẫn đóng: ghi bộ đếm lỗi thì KDF không chạy và lần thử không bị tính; nếu `onSuccess` lỗi sau mật khẩu đúng thì DEK
   bị xoá và lần thử vẫn tính (+1). PR #41 đã ghi điều này trong mô tả nhưng chưa có trong SPEC hay test.

## Phát hiện

Không có phát hiện mức Cao hay Trung bình. Không tìm thấy đường nào mất dữ liệu người dùng không yêu cầu huỷ trong
điều kiện thường; các mục dưới là kẽ hở ở biên (tắt app, quá hạn, cửa sổ đua) và một lỗi có sẵn ở màn hình khoá.

| # | Mức độ | file:dòng | Mô tả | Kịch bản / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Thấp | `D/ui/MainScreenSlot.kt:68-76`, `:79-96`; `D/ui/main/MainViewModel.kt:189-204`, `:246-247`; `D/security/DesktopSession.kt:146-161`; `D/ui/AppController.kt:129-134`, `:217`; `D/outbox/OutboxStore.kt:172-178`; `D/outbox/OutboxDisk.kt:52-56` | Bước lưu lúc khoá làm **mọi** việc huỷ chờ trước, từng bài một, rồi mới ghi chữ, trong cùng giới hạn 2 s. Mỗi bài của "Đánh dấu đã gửi" là một lần ghi lại `index.bin` (fsync + `MoveFileExW` write-through) cộng một lần liệt kê cả thư mục outbox. Quá 2 s thì các việc còn lại và lần ghi chữ gặp `Closed` và chỉ được giữ trong RAM của `MainScreenSlot`. Khi đóng cửa sổ, `shutDown` khoá, chờ tối đa 3 s rồi thoát: những gì `handOn` giữ (việc huỷ lỗi hoặc chưa làm, chữ chưa lưu) mất cùng tiến trình, không thông báo. Cùng gốc: `handOn` trễ gọi `retry` trên màn hình mới mà `retry` không nhìn editor, nên một bài của đợt đó có thể bị huỷ khi đang mở với chữ chưa lưu. | (a) Đánh dấu đã gửi vài chục tới vài trăm bài trên laptop yếu rồi đóng app ngay: phần chưa huỷ hiện lại ở lần mở sau mà không có "Chưa huỷ được bài"; file gói còn nguyên dù người dùng chọn xoá, không có "Chưa xoá được file gói"; chữ gõ < 2 s trước đó trong bài đang mở bị mất. (b) Lỗi đĩa đúng lúc đóng app: ảnh đã "Bỏ" quay lại bài mà không báo và đi vào gói sau (đúng điều #42 muốn chặn). (c) Cực hiếm: bước lưu quá hạn, mở khoá ngay, mở một bài của đợt đó và gõ; `handOn` trễ huỷ bài trước lần tự lưu, chữ mới chỉ còn trong editor ("Không lưu được"). Khả năng (a), (b) thấp, (c) rất thấp. Chưa có test. | Ghi chữ **trước** rồi mới làm việc huỷ: thứ tự không ảnh hưởng đúng sai, vì `OutboxStore.save` giữ danh sách ảnh trên đĩa và bài đang mở không bao giờ là đích của một `PendingDestroy.Draft` (cần sửa câu "làm nốt việc bỏ trước khi lưu chữ" ở SPEC 5.2). Gộp các bài của một lần "Đánh dấu đã gửi" vào **một** lần ghi `index.bin` (ví dụ `discardAllIfUnchanged`). Khi đóng app mà slot còn giữ việc chờ hoặc chữ: chờ thêm hoặc báo trước khi thoát; nếu không, ghi vào "Giới hạn đã biết" của SPEC 5.3/5.4. `retry` áp cùng luật với `markSent` cho bài đang mở. Test: bước lưu quá 2 s với đợt huỷ lớn; `shutDown` khi còn việc chờ. | Mở |
| 2 | Thấp | `D/ui/lock/LockViewModel.kt:63-68`, `:83-103`; `D/ui/ScreenModel.kt:27-30`; `D/security/DesktopVault.kt:340`, `:371-378`; `D/security/FailedAttempts.kt:72-89`, `:121-124`; `D/security/windows/WindowsFileOps.kt:18-23` | Có từ trước, không do ba PR này tạo ra; là hành vi mà #41 né trong test. `vault.unlock` ném `IOException` khi không ghi được `attempts.json` (trước KDF hoặc ở `onSuccess`). `LockViewModel` không bắt lỗi: coroutine thất bại, `busy` không bao giờ về `false`. `MoveFileExW` không thử lại khi gặp `ERROR_ACCESS_DENIED`/`ERROR_SHARING_VIOLATION`. | Antivirus, indexer hoặc phần mềm backup mở `attempts.json` đúng lúc app ghi. Màn hình khoá kẹt ở "Đang mở khoá…", ô và nút bị vô hiệu, chỉ có dải lỗi mang tên loại lỗi; người dùng phải Win+L, cho máy ngủ hoặc khởi động lại app. Không yếu an toàn (KDF không chạy nếu chưa ghi được bộ đếm). Nếu lỗi xảy ra ở `onSuccess` sau mật khẩu đúng, lần thử vẫn bị tính, nên lỗi lặp lại có thể dẫn tới khoá tạm dù mật khẩu đúng. Khả năng thấp. | Bắt `IOException` ở ranh giới `LockViewModel` (cả đường tài khoản Windows): trả `busy = false` và một `LockMessage` mới ("Không ghi được bộ đếm lần thử, hãy thử lại"). `WindowsFileOps.moveReplacing` thử lại vài lần với mã lỗi 5/32, chờ ngắn giữa các lần (có lợi cho cả `index.bin`). Test: `FileOps` làm hỏng lần đổi tên của `attempts.json` → màn hình báo lỗi và thử lại được. | Mở (đã ghi ở `docs/BACKLOG.md`, nhóm "Làm trước khi dùng desktop với nhật ký thật", PR #44) |
| 3 | Thông tin | `D/ui/main/MainViewModel.kt:211-214`, `:246-247`; `D/ui/main/EditorState.kt:89`, `:103`; `D/ui/main/EditorViewModel.kt:98` | Bài có trong danh sách "sẽ huỷ" có thể được giữ mà không báo. (a) `markSent` giữ bài đang mở khi `saveStatus != SAVED`, nhưng chọn lại đúng ngày cũ trong date picker vẫn đánh dấu `UNSAVED` (`dirty()`) mà không có thay đổi nội dung, nên không có lần tự lưu nào và revision giữ nguyên. Câu "(đã khác bản đã xuất)" của SPEC 5.4 không đúng trong trường hợp này. (b) Một việc bỏ ảnh chờ cho cùng bài: `finishForLock` duyệt key set của `ConcurrentHashMap`, thứ tự bất kỳ; nếu bỏ ảnh chạy trước thì revision +1 và bài được giữ. | Người dùng xác nhận "Đánh dấu đã gửi" cho A; A còn nguyên ở trạng thái Sẵn sàng, không có thông báo. Không mất dữ liệu; lần xuất sau gửi lại A (điện thoại bỏ qua item đã có). | Giữ bài đang mở theo `DraftSaver.hasUnsaved` (thay đổi thật), không theo `saveStatus`; không `dirty()` khi giá trị không đổi. Làm `Attachment` sau `Draft(readyAt)` cho cùng bài (hoặc ngược lại, nhưng phải nhất quán). Tuỳ chọn: một dòng "N bài được giữ vì đã sửa". | Mở |
| 4 | Thông tin | `D/ui/MainScreenSlot.kt:57-61`, `:68-70`; `D/ui/main/AttachmentsViewModel.kt:119-125`; `D/ui/main/MainViewModel.kt:189-191`; `D/ui/export/ExportViewModel.kt:154-165` | Sau `drop()` (khoá từ luồng khác), composition cũ vẫn nhận chuột tới khung hình kế tiếp. Bấm "Bỏ" ảnh lúc đó thêm việc vào `pending` của model đã bỏ, có thể **sau** khi `saveStep` đã chụp danh sách: việc đó không bao giờ được làm hay trao tiếp. Bấm xác nhận "Đánh dấu đã gửi" sau `export.onLocked()` thì không làm gì (biên nhận đã mất). "Giới hạn đã biết" ở SPEC 5.3 chỉ nói tới hộp "Huỷ bản nháp" và "vài micro giây"; cửa sổ thật dài tới một khung hình (~16 ms). | Win+L, ngủ hoặc tắt màn hình trùng cú bấm "Bỏ": ảnh hiện lại sau khi mở khoá, không có thông báo, và đi vào gói sau. Khả năng rất thấp (nhóm sự kiện khoá này hiếm khi trùng cú bấm chuột; hết giờ rảnh thì không có cú bấm). | Model đã bỏ chuyển việc mới cho slot (đồng bộ với `saveStep`/`handOn`), hoặc bỏ qua input khi `dropped`. Ít nhất: mở rộng "Giới hạn đã biết" ở SPEC 5.3 cho "Bỏ" ảnh và "Đánh dấu đã gửi", sửa "vài micro giây" thành "tới một khung hình". | Mở |
| 5 | Thông tin | `D/outbox/OutboxExporter.kt:105-106`, `:121-131`; `D/ui/export/ExportViewModel.kt:156-160` | `claimMarkSent` không còn kiểm `deviceId` (chỉ `confirmMarkSent` còn kiểm), nên việc chờ có thể chạy trên một outbox khác: ví dụ outbox hỏng được tạo lại qua `createEmptyOutbox` giữa lúc khoá và mở khoá. `ConfirmationMismatch` thành danh sách rỗng, không báo gì (hiện không đi tới được từ giao diện). | Vô hại hôm nay: id là UUID nên `NotFound` và coi là xong; file gói vẫn chỉ bị xoá khi dấu còn khớp. Nhưng bảo đảm "chỉ trên đúng outbox đó" (SPEC 5.4) giờ dựa vào việc UUID không trùng, không còn dựa vào code. | Gắn `deviceId` vào `PendingDestroy.Draft` (hoặc vào slot) và bỏ tường minh việc của outbox khác; báo lỗi thay vì nuốt `ConfirmationMismatch`. | Mở |
| 6 | Thông tin | `D/ui/ScreenModel.kt:27-30`; `D/ui/main/MainViewModel.kt:359-366`; `D/ui/main/AttachmentsViewModel.kt:54-58`; `D/ui/MainScreenSlot.kt:93-95` | Giới hạn luồng của `StateFlow`: `onLocked` chạy trên luồng khoá và xoá state, trong khi callback `done` trên luồng giao diện làm "kiểm `dropped` rồi ghi" không nguyên tử. `handOn` trễ gọi `retry`/`restore` từ luồng `session-save`. `MutableStateFlow.update` vẫn an toàn, nhưng đây là những chỗ model chạy ngoài luồng giao diện. Đã có từ trước; #40/#42 thêm callback theo cùng mẫu (`showImagesAgain`). | Cửa sổ micro giây: danh sách (tiêu đề, trích đoạn) hoặc ảnh thu nhỏ có thể được ghi lại vào model vừa bỏ sau khi `onLocked` xoá, và nằm trong RAM tới khi GC thu hồi (model không còn được tham chiếu sau `saveStep`). Không hiện ra màn hình. | Kiểm lại `dropped` bên trong lambda `update`, hoặc đưa phần xoá của `onLocked` lên dispatcher giao diện; trao kết quả trễ của `handOn` qua `scope.launch`. | Mở |
| 7 | Thông tin | `DT/ui/export/ExportMarkSentLockTest.kt`; `DT/ui/MainScreenSlotTest.kt`; `DT/ui/LockUxTest.kt`; `D/ui/main/MainViewModel.kt:23-24` | Thiếu test (code hiện đúng hoặc lỗi đã nêu ở trên): (a) bước lưu quá 2 s khi còn "Đánh dấu đã gửi"/bỏ ảnh chờ, `handOn` trễ, `Closed` giữa đợt; (b) `shutDown` khi còn việc chờ; (c) việc nền và `finishForLock` cùng làm một việc (khoá **trong** lúc IO: `ManualIo` luôn giữ IO tới sau lúc khoá); (d) `markSent` với bài mở ở `FAILED`/`UNSAVED` không đổi; (e) "Đánh dấu đã gửi" cùng bỏ ảnh của cùng bài; (f) `LockViewModel` khi `vault.unlock` ném. Thêm: thứ tự import (`java.util.concurrent` chen giữa các import `kotlinx`); test xoá gói dùng `dos:readonly` (`ExportMarkSentLockTest.kt:162`), chỉ đúng trên Windows. | Không có hậu quả hôm nay; không gì chặn hồi quy ở các đường trên. | Thêm các test (a)–(f) cùng lúc với sửa #1–#4; sắp lại import. | Mở |

Tổng: Cao 0; Trung bình 0; Thấp 2 (#1, #2); Thông tin 5 (#3–#7). Tất cả ở trạng thái Mở.
