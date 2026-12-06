# Review: huỷ bản nháp trong lúc khoá app (`fix/discard-during-lock`)

- PR được review: #36 (`fix/discard-during-lock`, đầu nhánh `71e133f`), 2 commit: `e822741` (`test(desktop): lock
  while the discard question is open keeps the draft`) và `71e133f` (`fix(desktop): never lose a confirmed discard to
  a lock`), so với `main` = `ad6a37e` (cũng là merge-base).
- Ngày: 2026-12-06
- Tham chiếu: `docs/SPEC.md` mục 5.2, 5.3 (dòng mới "Huỷ và khoá app"), 5.5; `CLAUDE.md`; `CONVENTION.md`;
  `docs/reviews/phase-5c-ui.md` #1 (`MainScreenSlot`, bước lưu lúc khoá).
- Phạm vi: 4 câu hỏi của yêu cầu: (1) danh sách huỷ chờ chỉ giữ UUID, không giữ nội dung; (2) `saveStep` làm nốt việc
  huỷ trước khi đóng outbox và không bao giờ ghi lại bài đã huỷ; (3) lỗi đĩa: giữ id qua lúc khoá, thử lại sau mở
  khoá, báo lỗi không tự ẩn; (4) không có đường nào làm mất bài **không** bị huỷ. Không review phần "Audit" trong mô tả
  PR (Đánh dấu đã gửi, Bỏ ảnh): PR tự ghi là để nhánh khác.
- Review này **không sửa file code nào**. Người review không viết code này và không xem quá trình viết ra nó.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `D/` | `desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/` |
| `DT/` | `desktopApp/src/jvmTest/kotlin/app/privatediary/desktop/` |

## Lần chạy kiểm tra

- CI của PR #36 lúc review: job `apk` **pass**, job `check` **đang chạy**.
- Chạy lại trên JVM Windows (JBR), nhánh `fix/discard-during-lock` (`71e133f`):
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :desktopApp:jvmTest --tests *LockDropsContentTest
  --tests *MainViewModelReopenTest --rerun"`: **BUILD SUCCESSFUL**. Từ XML của lượt chạy này: `LockDropsContentTest`
  **9 test**, `MainViewModelReopenTest` **2 test**, 0 lỗi, 0 bỏ qua.
- Các phát hiện rút ra từ đọc code; không viết test tái hiện vì review không được sửa code.

## Trả lời 4 câu hỏi

**(1) Chỉ giữ UUID: đạt.** Danh sách chờ là `Discards.pending: MutableSet<String>` (`D/ui/main/MainViewModel.kt:135`);
thứ đi qua lúc khoá là `MainScreenSlot.discards: Set<String>` (`D/ui/MainScreenSlot.kt:31`); cờ báo lỗi là
`StateFlow<Boolean>`; `holdsPendingDiscards` chỉ là `Boolean`. Không có `DraftSummary`, `EditorState` hay tiêu đề nào
đi kèm id, không có log. Model bị bỏ chỉ còn được `leaving` tham chiếu tới khi `saveStep` chạy xong (`getAndSet(null)`).

**(2) Làm nốt việc huỷ trước khi đóng outbox, không ghi lại bài đã huỷ: đạt, trừ #1.**
- Thứ tự: `DesktopSession.cleanUp` chạy các save step rồi mới `close()`; trong `saveStep`, `finishForLock` chạy trước
  `saveForLock` (`D/ui/MainScreenSlot.kt:67-68`).
- `confirmDiscard` bỏ bài khỏi editor ngay, trên luồng UI (`D/ui/main/MainViewModel.kt:233-239`): `editor.clear()` huỷ
  job autosave và `saver.reset(null)`. `DraftSaver.reset` lấy cùng monitor với `DraftSaver.save`, nên một lần autosave
  đang ghi trên luồng IO chạy xong trước; lần autosave nào vào sau thì thấy `editVersion == savedVersion` và không ghi.
  Vì vậy `saveForLock` gặp editor rỗng, trả `Saved(null)`: không ghi gì, không có id để mở lại.
- `OutboxStore.save(id, …)` ném `NotFound` khi id không còn trong index; chỉ `newDraft` tạo bài, và luôn với id mới. Không
  có đường nào tạo lại đúng id đã huỷ trên đĩa.
- Quá thời hạn 2 s của bước lưu: luồng lưu bị `interrupt`, I/O bị ngắt ném `ClosedByInterruptException` (là
  `IOException`, bị bắt) hoặc outbox đã đóng ném `OutboxException.Closed` (bị bắt): id được giữ lại, không mất.

**(3) Lỗi đĩa: đạt, trừ hai điểm nhỏ (#3, #4b).** Id huỷ lỗi lúc khoá vào `MainScreenSlot.discards`; `open()` chuyển cho
`MainViewModel` mới, và `init` gọi `discards.retry` **thay cho** `refresh()` đầu tiên (`D/ui/main/MainViewModel.kt:79`),
nên bài không hiện trong danh sách trước khi thử lại xong. Vẫn lỗi: `failed = true`, `NoticeBar(autoHide = false)`,
`refresh()` liệt kê lại bài. Bước lưu xong muộn (sau lần mở khoá kế tiếp) thì giao id cho màn hình mới
(`D/ui/MainScreenSlot.kt:77-84`). Thử lại sau mở khoá mà app lại khoá: `outbox {}` trả `null`, id vẫn ở `pending`, bước
lưu lần sau làm tiếp.

**(4) Không mất bài không bị huỷ: đạt trong các đường bình thường, có hai khe hẹp (#2, #4).** Id được huỷ là
`selectedId ?: editor.itemId` (như trước PR); `NotFound` được coi là đã huỷ, nên huỷ hai lần (nền và bước lưu cùng chạy)
không báo lỗi giả. Bước lưu dài vì phải chờ việc huỷ đang chạy (monitor của `OutboxStore`) thì hết giờ, `saveForLock`
gặp outbox đã đóng và trả `Unsaved`: chữ giữ trong RAM tới lần mở khoá sau, không mất.

## Phát hiện

Không có phát hiện mức Cao hay Trung bình. Bản sửa đúng cho cả hai thứ tự khoá/huỷ mà PR nhắm tới; các mục dưới là khe
hẹp còn lại và test còn thiếu.

| # | Mức độ | file:dòng | Mô tả | Kịch bản / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Thấp | `D/ui/main/MainViewModel.kt:179-186`, `:200-221`, `:233-239`; `D/ui/main/MainViewModel.kt:111-124` | Bài đang chờ huỷ vẫn nằm trong `state.drafts` và vẫn mở được. `confirmDiscard` bỏ `selectedId` nhưng không bỏ bài khỏi danh sách; `refresh()` và `select()` không xét `pending`. Từ lúc xác nhận tới khi luồng IO huỷ xong, bấm vào bài đó trong danh sách: `select` đọc bài (nếu tới trước việc huỷ) và mở lại chữ của nó trong editor. Cùng gốc: `AfterUnlock.reopen`/`restore` sau mở khoá cũng không xét `pending`. | Chữ của bài đã huỷ quay lại editor. Gõ thêm: autosave lỗi (`NotFound`); khoá lúc đó: `finishForLock` huỷ trên đĩa, rồi `saveForLock` ném `NotFound` → `Unsaved`, **bản rõ của bài đã huỷ được giữ trong RAM qua lúc khoá** và hiện lại sau mở khoá kèm "chưa lưu được": đúng triệu chứng PR muốn sửa, qua đường hẹp hơn. Không ghi lại lên đĩa. Nếu `select` tới sau việc huỷ: bài hiện là "bị hỏng" tới lần `refresh` sau. Khe thời gian là một lần ghi `index.bin` (fsync) cộng xoá file, có thể dài hơn khi monitor của `OutboxStore` đang bị giữ (ghi ảnh lớn). | Thêm `Discards.isPending(id)` (`pending` đang `private`); trong `refresh()`: lọc `drafts.filterNot { discards.isPending(it.itemId) }`; trong `confirmDiscard`: bỏ bài khỏi `state.drafts` ngay; `select`, `reopen`, `restore` bỏ qua id đang chờ huỷ. Test: chặn việc huỷ trên IO (fake files treo), `select(id)` → editor vẫn rỗng, danh sách không có bài. | Đã sửa — `ba49b0a`: bài đang chờ huỷ rời danh sách ngay khi xác nhận; `refresh()` không đưa nó trở lại; `select`, `AfterUnlock.reopen` không mở nó (`Discards.isPending`). Test `MainViewModelDiscardTest` (hàng đợi IO chạy tay, việc huỷ bị giữ). SPEC 5.3 |
| 2 | Thấp | `D/ui/MainScreenSlot.kt:67-68`; `D/ui/main/MainViewModel.kt:163-176`; `D/outbox/OutboxDisk.kt:54`, `:97` | `discardNow` chỉ bắt `OutboxException` và `IOException`. Lỗi khác (ví dụ `UncheckedIOException` khi lặp `Files.list` trong `deleteDraftFiles` gặp lỗi đọc thư mục, sau khi `index.bin` đã ghi) thoát khỏi `finishForLock`, nên `saveStep` dừng trước `saveForLock`; `runStep` của session nuốt lỗi. | Câu (4): chữ chưa lưu của **một bài khác** (không bị huỷ) đang mở trong editor không được ghi và không được giữ qua lúc khoá: mất. Cần cùng lúc: một lần huỷ còn chờ lúc khoá, editor đang có chữ chưa lưu của bài khác, và một lỗi runtime trong việc huỷ. Hiếm, nhưng là đường duy nhất tìm thấy làm mất chữ không bị huỷ. | Bước lưu chữ không được phụ thuộc vào việc huỷ: trong `saveStep`, bọc `finishForLock` (`try`/`finally` hoặc `runCatching`, lỗi thì giữ toàn bộ `pending` làm id thất bại) để `saveForLock` luôn chạy; hoặc `discardNow` coi mọi `RuntimeException` là thất bại (giữ id). Test: fake `files` ném `UncheckedIOException` khi xoá, có bài khác đang gõ dở lúc khoá → bài đó vẫn được lưu, id huỷ vẫn được giữ. | Đã sửa — `0e0079e`: `discardNow` bắt `Exception` (không bắt `Error`) cho từng bài, giữ id như lỗi đĩa; `saveStep` lưu editor và giao lại kết quả trong `finally`, nên một `Error` vẫn đi lên sau đó. Test `MainScreenSlotTest` (`RuntimeException` và `Error` khi ghi `index.bin`). SPEC 5.3 |
| 3 | Thông tin | `D/ui/main/MainViewModel.kt:163-176`; `D/outbox/OutboxStore.kt:156-161` | `OutboxStore.discard` ghi `index.bin` (khoá rời index, bị xoá khỏi RAM) **rồi** mới xoá file. `IOException` khi xoá file thì `discardNow` coi là chưa huỷ. | Ngoài lúc khoá: báo "Chưa huỷ được bài … Bài vẫn còn trong danh sách" trong khi `refresh()` cho thấy bài đã biến mất; theo SPEC 5.3 bài đã bị huỷ (khoá đã mất), file còn lại được dọn ở lần mở sau. Thông báo sai, không mất hay lộ dữ liệu. Trong lúc khoá: id được giữ, lần thử sau gặp `NotFound` và coi là xong, nên không sai. | Sau lỗi, xét lại index: id không còn trong `store` thì coi là đã huỷ (ví dụ `store.list().none { it.itemId == itemId }` trong nhánh `catch`). Test: fake `files` chỉ lỗi khi xoá → không có thông báo, bài không còn trong danh sách. | Đã sửa — `f47ad5a`: `OutboxStore.discard` coi bài đã huỷ khi `index.bin` đã ghi; id của bài còn file sót vào danh sách dọn rác (chỉ UUID, không đường dẫn, không log), xoá lại ở lần huỷ sau và khi `close()` (trước khi xoá khoá, khoá vẫn được xoá nếu lỗi); lần mở sau vẫn dọn file không còn khoá. Test `OutboxStoreTest` (4), `MainViewModelDiscardTest` (không có thông báo). SPEC 5.3 |
| 4 | Thông tin | `D/ui/main/MainViewModel.kt:145-157`, `:233-239`; `D/ui/MainScreenSlot.kt:54-68`; `D/ui/ScreenModel.kt:27-30` | Kiểm `dropped` và đọc/ghi `pending` không nguyên tử với `saveStep`. (a) Khoá tới từ luồng khác (Win+L, hết giờ rảnh, máy ngủ) đúng lúc luồng UI xử lý cú bấm "Huỷ" của hộp thoại chưa kịp vẽ lại: `selectedId` đã về `null` nhưng editor còn bài, nên `confirmDiscard` vẫn chạy; nếu `finishForLock` đã đọc `pending` trước đó thì id được thêm vào model đã bỏ, không bao giờ được huỷ, không có thông báo. (b) Việc huỷ nền thất bại: `done` qua được kiểm `!dropped`, `pending -= failedIds` chạy trước `finishForLock`, rồi `mutableFailed = true` rơi vào model đã bỏ: thông báo bị mất. | (a) Bài người dùng vừa xác nhận huỷ vẫn còn trên đĩa (nội dung lần lưu trước, chữ gõ từ đó bị bỏ vì editor đã rỗng), hiện lại trong danh sách sau mở khoá, không báo gì. (b) Bài huỷ lỗi vẫn hiện trong danh sách sau mở khoá nhưng không có thông báo. Cả hai cần hai sự kiện trùng nhau trong vài micro giây. | `confirmDiscard`: `if (dropped) return` ở đầu (khoá thắng, giống K16b). Để kín hẳn: một monitor chung cho "thêm vào `pending`/bỏ khỏi `pending`" và "bước lưu lấy `pending`", kèm cờ "đã giao cho bước lưu" để thao tác tới sau đó bị bỏ qua (a) hoặc để id thất bại vẫn được giao tiếp (b). | Không sửa (quyết định của chủ repo, 2026-12-06) — `fa06cf5`: ghi vào SPEC 5.3 là giới hạn đã biết |
| 5 | Thông tin | `DT/ui/LockDropsContentTest.kt` | Test còn thiếu cho đúng các câu hỏi của review: (a) câu (4): khoá khi còn một lần huỷ chờ **và** editor có chữ chưa lưu của bài khác → bài kia được lưu và mở lại, bài huỷ biến mất; (b) huỷ lỗi đĩa **không** có khoá → thông báo ngay, bài liệt kê lại; (c) #1, #2, #3. | Không có hậu quả hôm nay; không gì chặn hồi quy. | Thêm test như cột "Cách sửa" của #1–#3 và hai test (a), (b). | Đã sửa — (a) `0e0079e` (đạt ngay trên code cũ: test chống hồi quy); (b) `846f4c3` (chống hồi quy); (c) trong commit của #1, #2, #3 |

Tổng: Cao 0, Trung bình 0, Thấp 2 (#1, #2), Thông tin 3 (#3, #4, #5). Không có mục nào chặn merge về mặt mất dữ liệu
thường gặp; #1 và #2 nên sửa trên nhánh `fix/review-discard-during-lock` (CONVENTION §1.1) trước khi tag.

### Trạng thái sau khi sửa

Các mục được sửa trên nhánh `fix/review-discard-during-lock` (tạo từ `fix/discard-during-lock` theo yêu cầu của chủ
repo, PR vào nhánh đó), mỗi mục một commit, footer `Review: docs/reviews/fix-discard-during-lock.md #N`. Tổng: Thấp 2/2
đã sửa (#1, #2); Thông tin: #3 đã sửa, #4 không sửa (ghi vào SPEC là giới hạn đã biết), #5 đã sửa. Không đổi định dạng
file nào, không thêm thư viện. Có một `@Suppress("TooGenericExceptionCaught")` mới, kèm chú thích, ở
`MainViewModel.Discards.discardNow` (#2, theo yêu cầu: bắt `Exception` cho từng bài). Thêm hạ tầng test: `ManualIo`
(hàng đợi IO chạy tay) và hai chế độ lỗi của `FlakyOutboxFiles` (`failingDeletes`, `indexWriteError`).
