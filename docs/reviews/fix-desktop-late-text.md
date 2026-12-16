# Review độc lập PR #84: `fix/desktop-late-text`

**Phạm vi:** `git diff origin/main HEAD` tại `một worktree riêng` (HEAD `4aaab92`). Tôi đọc toàn bộ file đã đổi và các lớp được gọi tới. Đối chiếu với CLAUDE.md, SPEC 4.4, 5.2, 5.3, 5.5 và `docs/reviews/fix-desktop-text-and-backup-file.md`. Tôi chỉ đọc code, không chạy test hay Gradle, nên mọi kết luận đều từ việc lần theo code.

## Kết luận

- **Cao:** không có.
- **Trung bình:** có 1 mục (#1), là lỗi do PR này tạo ra. Đường khôi phục lúc mở khoá không còn so với `base`, nên trong trường hợp hiếm, chữ cũ ghi đè bản nháp mới hơn đã lưu. Nên sửa trước khi merge.
- **Thấp hoặc Thông tin:** các mục còn lại. #2 là phần chưa sửa hết của mục 5 cũ, nên sửa cùng lúc.

Hầu hết kịch bản cần một bước lưu kết thúc muộn. Ví dụ thật: "Đánh dấu đã gửi" kèm xoá gói trên ổ mạng bị treo, nên `finishForLock` kẹt quá 2 giây.

## Phát hiện

Đường dẫn tính từ `desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/`.

| # | Mức độ | file:dòng | Mô tả | Kịch bản cụ thể | Cách sửa đề xuất |
|---|---|---|---|---|---|
| 1 | **Trung bình** (lỗi mới) | `ui/main/EditorViewModel.kt:197-200`; `ui/main/LateText.kt:71-77`; `ui/MainScreenSlot.kt:84-97` | `restoreUnsaved` bỏ `changedSince` và lưu thẳng vào id cũ, vì giả định bản nháp không thể đổi trước khi mở khoá. Giả định này sai khi chữ tới muộn lại đi qua ô chờ `unsaved`. Trái SPEC 5.2 ("không bao giờ được ghi đè"). | **(a) Không cần lỗi đĩa.** 1. Đang gõ B, khoá lần 1, bước lưu kẹt ở ổ mạng. 2. Mở khoá, sửa tiếp B, đã lưu. 3. Khoá lần 2, B mới lưu xong. 4. Bước lưu lần 1 hết kẹt khi app đang khoá: `main == null` nên `unsaved` = chữ B cũ. 5. Mở khoá: `restore` chạy `store.save(B, chữ cũ)`, bản mới mất, không báo. Nếu ở bước 2 người dùng **huỷ** B thì B sống lại thành bản nháp mới. **(b)** Chữ muộn của B đang nằm trong `LateText`, B đã được sửa và lưu. Lúc khoá, ghi bản sao lỗi (đĩa đầy). `handOver` trả `Unsaved(B, base cũ)`, lần mở khoá sau ghi đè B. | Trong `restoreUnsaved`, vẫn đưa chữ vào trình soạn ngay, nhưng trên IO so nội dung đang lưu với `state.base` trước lần ghi đầu; đã đổi thì thành "Bản khôi phục". Autosave và bước lưu lúc khoá cũng phải qua phép so này. Giữ danh sách id đã huỷ ở slot thay vì ở từng `LateText`. Thêm test cho (a) và (b). |
| 2 | Thấp (mục 5 cũ chưa sửa hết) | `ui/CloseGuard.kt:57-63`; `ui/MainScreenSlot.kt:40,63,98` | Cờ `ending` không được hỏi khi bài đang mở là `SAVED`. Nó cũng chỉ là một boolean cho nhiều bước lưu. | **(a)** Khoá khi đang gõ B, bước lưu kẹt. Mở khoá, mở bài C (đã lưu), bấm X: `late.isHeld` còn false, trạng thái `SAVED`, app đóng không hỏi, chữ của B mất. **(b)** Bước lưu 1 còn kẹt, khoá lần 2 xong và đặt `ending = false`. Bấm X ở màn khoá: không hỏi, chữ mất. | Nhánh `SAVED` trả `heldByLock()`. Đổi `ending` thành bộ đếm. Thêm test `CloseGuard`. |
| 3 | Thấp | `ui/MainScreenSlot.kt:79,98`; `ui/main/EditorViewModel.kt:179-189`; `ui/main/LateText.kt:64-72` | `saveForLock` và `finish` chỉ bắt `OutboxException` và `IOException`. Ngoại lệ khác (ví dụ `CryptoException`, `IllegalStateException`) làm `handOn` không chạy. Hậu quả: chữ mất (có từ trước) và `ending` kẹt true tới lần khoá thành công sau. Mới: nếu `late.write` ném, chữ của bài đang mở cũng mất vì trình soạn đã bị xoá trước đó. | Bài đang mở lưu lỗi, rồi `late.write` ném ngoại lệ lạ: `outcome` `Unsaved` bị bỏ. Sau khi mở khoá, không mở bài nào mà bấm X thì app vẫn hỏi. Tôi chưa thấy đường thường gặp nào sinh ngoại lệ này. | Bắt `Exception` ở ranh giới bước lưu, như `carryOut` đang làm, và coi là chưa lưu được. Hạ `ending` trong `finally`. |
| 4 | Thấp | `ui/main/MainViewModel.kt:366-384`, `177-178` | Chữ muộn có thể ghi vào B đúng lúc B đang được nạp. `openId` lúc đó vẫn là bài cũ, và `DraftSaver.save` không so `base`. | Mở khoá, bấm B: `load(B)` đọc nội dung cũ. Chữ muộn ghi vào B. Trình soạn mở B với nội dung cũ, người dùng gõ, tự lưu đè mất chữ muộn. Cửa sổ chỉ vài chục ms. | Sau khi ghi muộn vào B, nếu B vừa được mở thì nạp lại; hoặc coi bài đang nạp như đang mở. |
| 5 | Thấp | `ui/main/LateText.kt:30-31,37-38,48-49`; `ui/CloseGuard.kt:57` | `write` giữ khoá trong lúc ghi đĩa, còn `isHeld` và `discard` gọi từ luồng giao diện. Không deadlock, nhưng giao diện đứng theo đĩa. | Ổ đĩa treo lúc đang ghi chữ muộn, bài đang mở đã lưu. Bấm X: `isHeld` chặn luồng giao diện, nên giới hạn 3 giây của `CloseGuard` không chạy được và hộp hỏi không hiện (SPEC 5.2). | Cho `isHeld` đọc một trường `@Volatile`. |
| 6 | Thấp | `ui/main/EditorViewModel.kt:202`; `ui/main/LateText.kt:84-90` | `contentOrNull` không bắt `IOException`, và `restoreUnsaved` cũng không. | File của B đang bị chương trình khác giữ khi mở khoá. `persist` báo `FAILED`, rồi lần đọc ném `IOException` và coroutine dừng. Dải "vẫn chưa lưu được" không hiện, ảnh không nạp. Chữ vẫn còn trong trình soạn. | Bắt `IOException` và coi là "không biết", giữ nguyên id. |
| 7 | Thấp | `ui/main/EditorViewModel.kt:210`; `ui/main/MainViewModel.kt:162` | Trả về `saveStatus == SAVED`, nên `UNSAVED` vì gõ tiếp cũng bị coi là lưu lỗi. | Mở khoá, chữ hiện ra, gõ ngay khi app còn kiểm outbox. Dải "vẫn chưa lưu được… đừng đóng app" hiện và không tự ẩn, dù đã lưu. | Chỉ báo khi trạng thái là `FAILED`. |
| 8 | Thông tin | `ui/main/LateText.kt:64-66`; `ui/main/EditorViewModel.kt:204-208`; `strings_vi.properties:134` (và bản en) | Ba chỗ lệch giữa báo và hành vi. (i) Bản khôi phục tạo trong `finish` lúc khoá không được báo, SPEC nói "và báo". (ii) Bản gốc không còn thì câu báo vẫn nói "đang mở hoặc đã thay đổi… giữ nguyên". (iii) Bản nháp không còn sau khi mở khoá thành bài mới không có tiền tố, không báo, và mất ảnh; SPEC 4.4 nói bài bị xoá thì thành "Bản khôi phục". | (i) Chữ muộn chưa ghi được, B đã đổi, đĩa hết lỗi, khoá: danh sách có thêm một bài mà app không nói gì. | Chuyển kết quả `COPY` qua slot để báo sau khi mở khoá. Thêm câu cho trường hợp bản gốc không còn. Thống nhất (iii) với SPEC. |
| 9 | Thông tin | `ui/AppController.kt:171-174`, `192-196` | Kiểm `UNLOCKED` và đặt màn hình không nguyên tử. `afterUnlock` còn đọc rồi gán lại `mutableScreen` sau `showMain()`. | Nghi ngờ, cửa sổ cỡ micro giây: khoá từ luồng khác chen giữa, `Screen.Lock` bị ghi đè bằng màn chính đã bỏ. Màn này rỗng, không lộ và không mất chữ; `Ctrl+L` đưa về màn khoá. | Để `showMain()` tự đặt màn hình, không gán lại; kiểm phiên lần nữa sau khi gán. |
| 10 | Thông tin (test) | `jvmTest/…/ui/MainScreenSlotTest.kt:219` | Chú thích "A is read" có vẻ sai: theo thứ tự hàng đợi, bước đó chạy `list()` của `refresh`. Test vẫn kiểm đúng việc gõ trước khi A mở. Nhánh mới của `CloseGuard`, cờ `ending` và `afterUnlock` khi phiên đã khoá chưa có test. | Không áp dụng. | Sửa chú thích, thêm test. |

## Đã kiểm và thấy đúng

- **Khoá lại ngay sau khi mở khoá:** chữ vào trình soạn trước lần suspend đầu tiên và nằm trong khoá của slot, nên `drop()` không chen được vào giữa.
- **`UNDISPATCHED`:** `slot.open` chỉ được gọi từ luồng giao diện. Chữ muộn đi qua `background`, nên phần cập nhật màn hình về đúng luồng.
- **Thứ tự khoá:** `LateText` → outbox, `DraftSaver` → outbox, slot → `DraftSaver` (lúc mở). Không có chiều ngược lại. `handOn` gọi `restoreLate` sau khi đã nhả khoá slot. Không thấy deadlock.
- **`ending` khi việc huỷ ném lỗi:** `finally` vẫn chạy `handOn`, kể cả với `Error`. Chỉ kẹt trong trường hợp ở #3.
- **`reset(unsaved = true)`:** chữ gõ xen giữa tăng phiên bản và được lưu ở lần sau, không bị đánh dấu nhầm là đã lưu.
- **Bản trùng:** bản nháp không còn thì chỉ tạo một bài mới. Lần tạo lỗi không để lại id, nên không nhân đôi.
- **Huỷ và đánh dấu đã gửi:** trong cùng một lần mở khoá, chữ muộn của bài đã huỷ bị bỏ đúng. Bài đã đánh dấu gửi không sống lại; chữ chưa gửi thành bản khôi phục.
- **`Leaving.saved()`:** vòng lặp dừng đúng khi khoá. Lưu lỗi thì ở lại, có báo, và vẫn huỷ được bài. Giới hạn 20 lần thực tế không chạm tới. Không có điểm suspend giữa lần lưu cuối và lúc mở bài mới.
- **`AppController`:** tạo outbox trống, thiết lập lần đầu và mở bằng tài khoản Windows đều qua `showMain()`. Phiên đã khoá thì chữ ở lại ô chờ.
- **`wellFormed()`:** không đổi định dạng file, khoá hay hash ảnh. Giới hạn 16 MiB tính sau khi thay ký tự. Tag có surrogate lẻ vốn đã bị từ chối. File cũ đọc như trước.
- **Riêng tư:** không có log mới. `toString` của `LateText`, `EditorState`, `LockSave` và `DraftContent` không in nội dung. Không có đường ghi bản rõ ra đĩa.
- **Giới hạn "mỗi lần khoá chỉ giữ một phần chữ":** code khớp với SPEC.
- **Test mới:** trừ chú thích ở #10, các test kiểm đúng điều tên test nói.

## Xử lý (2026-12-17, ngay trong PR #84)

| # | Trạng thái | Cách xử lý |
|---|---|---|
| 1 | Đã sửa | Slot đánh số các lần khoá. Chỉ chữ của lần khoá mới nhất được vào trình soạn; outbox cũ đã đóng nên bản nháp của nó không thể đổi trong lúc đó. Chữ của lần khoá cũ, và chữ muộn chưa ghi được, luôn đi qua `LateText`, nơi có so với `base`. Bài đã huỷ ở phiên sau thì không sống lại. Có test cho (a), (b) và ca huỷ. Không còn giới hạn "mỗi lần khoá một phần chữ" |
| 2 | Đã sửa | Bộ đếm thay cho cờ; nhánh `SAVED` cũng hỏi ô chờ. Có test |
| 3 | Đã sửa | Bắt `Exception` ở ranh giới bước lưu; bộ đếm hạ trong `finally` |
| 4 | Đã sửa | Bài đang nạp được coi như đang mở. Còn một khe cực hẹp giữa lúc kiểm và lúc ghi |
| 5 | Đã sửa | `isHeld`, `hold`, `discard` không chờ khoá ghi đĩa |
| 6 | Đã sửa | Lỗi đọc được coi là "không biết", giữ nguyên id |
| 7 | Đã sửa | Chỉ báo khi lưu lỗi thật |
| 8 | Đã sửa | (i) báo sau khi mở khoá; (ii) câu báo gồm cả trường hợp không còn bản gốc; (iii) thành "Bản khôi phục" và báo, đúng SPEC 4.4 |
| 9 | Sửa một phần | Không gán lại màn hình sau `showMain()`. Khe micro giây giữa lúc kiểm phiên và lúc mở màn chính vẫn còn |
| 10 | Đã sửa | Sửa chú thích; thêm test cho `CloseGuard`. Nhánh mở khoá xong thì phiên đã khoá chưa có test |

## Lượt 2: review lại phần sửa (`f874e7e`)

Cùng phiên review, chỉ đọc code. Kết luận: không còn mục Cao hay Trung bình; kịch bản (a), (b) và ca huỷ của #1 đã hết.

| # | Mức độ | Phát hiện | Xử lý |
|---|---|---|---|
| 1 | Thấp | Chữ muộn có tag bị outbox từ chối thì không bao giờ ghi được, và chặn các phần chữ đứng sau | Đã sửa: mỗi phần chữ thử riêng; tag bị từ chối thì thành "Bản khôi phục" không kèm tag. Có test |
| 2 | Thấp | Ghi lỗi giữa chừng thì không báo bản khôi phục đã tạo | Đã sửa cùng #1 |
| 3 | Thông tin | `opening` có thể kẹt, hoặc bị lần nạp trước xoá | Đã sửa: `Opening` xoá trong `finally`, chỉ khi còn là id của chính nó |
| 4 | Thông tin, nghi ngờ | Chữ giao cho màn vừa bị khoá; màn cũ ghi muộn lần hai | Đã sửa: giao trong khoá của slot; màn đã bỏ thì không ghi |
| 5 | Thông tin, nghi ngờ | Khe micro giây giữa lúc kiểm phiên và lúc mở màn chính | Chưa sửa, ghi ở `docs/BACKLOG.md` |
