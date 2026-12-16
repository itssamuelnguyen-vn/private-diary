# Review: chữ chưa lưu trên desktop (PR #82) và file sao lưu có sẵn trên Android (PR #83)

- **Ngày:** 2026-12-17
- **Phạm vi:**
  - `7edbf0d`: desktop, giữ chữ quanh lúc khoá
  - `a748840`: test xuất Markdown
  - `293b822`: không xoá file có sẵn trước khi bắt đầu ghi
  - `e2e62b1`: báo khi Android không có hộp chọn file
  - Đọc trên worktree có HEAD `2765a2b` (main đã gồm #82, merge thêm #83).
- **Tài liệu đối chiếu:** `CLAUDE.md`; `docs/SPEC.md` mục 4.4, 5.2, 5.3, 5.5, 7.3.
- **Người review:** một phiên agent mới, không tham gia viết code này và không sửa file nào.

## Kết luận

Không có lỗi mức Cao. Các lỗi cũ mà hai PR nhắm tới đều đã được sửa ở đường chính. Còn ba lỗi Trung bình:

- **#1 (do #82 tạo ra):** chữ giữ lại có thể mất nếu app khoá lại ngay sau khi mở khoá.
- **#2 (có từ trước):** chữ gõ trong lúc chuyển bài bị bỏ.
- **#3 (do #83 tạo ra):** app có thể báo "vẫn giữ nguyên" cho một file đã bị xoá.

Đề nghị sửa #3 trước khi merge #83 và sửa #1, #2 trong một bản vá desktop. Các mục Thấp có thể gộp vào bản vá đó hoặc ghi BACKLOG.

## Cách kiểm

Chỉ đọc code và lần theo từng nhánh, gồm thứ tự luồng, điểm suspend và các lớp được gọi tới (`DesktopVault`, `LockViewModel`, `OutboxDisk`, `DraftFiles`, `PendingDestroy`, `SafBackupDocuments`, `SessionGuard`, `PickerGate`). Không chạy Gradle, test, máy ảo hay thiết bị. Phần chưa xác nhận được ghi "Nghi ngờ".

## Phát hiện

| # | Thuộc | Mức độ | file:dòng | Mô tả | Kịch bản cụ thể | Cách sửa đề xuất |
|---|---|---|---|---|---|---|
| 1 | #82 (lỗi mới) | Trung bình | `desktopApp/.../ui/main/EditorViewModel.kt:195-199` | `restoreUnsaved` nay chờ `changedSince` trên IO **trước khi** đưa chữ vào trình soạn. Lúc đó ô chờ đã trống (`MainScreenSlot.open` xoá `unsaved`), nên chữ chỉ còn trong coroutine. Sau khi chờ cũng không kiểm lại `closed` hay bài đang mở. Trước PR, chữ được đưa vào trình soạn ngay. Cửa sổ dài bằng lúc chờ outbox: `refresh()` giải mã mọi bản nháp trước và giữ khoá của store. | (a) Lần khoá trước lưu lỗi. Mở khoá, máy ngủ ngay. Bước lưu thấy trình soạn rỗng nên trả `Saved(null)`. Coroutine chạy tiếp, `persist` không ghi gì vì đã `closed`, rồi `dropped` nên thoát. Chữ mất, không báo. (b) Mở khoá rồi bấm `Ctrl+N` và gõ ngay: bài mới bị chữ khôi phục thay chỗ, chữ vừa gõ mất. (c) Bước lưu lúc khoá kết thúc muộn khi người dùng đang gõ: chữ gõ giữa `save()` và `reset()` mất. | Giữ chữ chờ trong một trường của editor hoặc slot cho tới khi ghi xong, và để `saveForLock` trả lại nó. Sau mỗi lần chờ, kiểm lại `closed` và trạng thái bài đang mở (lưu lại nếu UNSAVED). Thêm test khoá giữa `changedSince`. |
| 2 | Desktop, có từ trước (#82 sửa chưa hết) | Trung bình | `desktopApp/.../ui/main/MainViewModel.kt:109-115`, `315-318`, `328-346` | `Leaving.saved()` chỉ chặn khi `FAILED`; `UNSAVED` vẫn được coi là đã lưu. `select()` còn chờ nạp bài mới sau lần lưu mà không lưu lại. | Bấm `Ctrl+N` rồi gõ tiếp khi ổ đĩa đang ghi. Các chữ này vào bài cũ, trạng thái là UNSAVED, `startNew()` xoá chúng. Tương tự khi bấm bài khác và gõ trong lúc nạp. Ngoài ra, khoá từ luồng khác: giữa lúc phiên chuyển sang khoá và lúc `markDropped` (có `clearIfOurs`, có thể thử lại tới khoảng 200 ms) thì `save()` không ghi gì mà `saved()` vẫn trả true. | Chỉ cho rời bài khi không có bài hoặc trạng thái là `SAVED`; `UNSAVED` thì lưu lại, và ở lại nếu phiên đã khoá. Trong `select()`, kiểm và lưu lại ngay trước `open`/`clear`. Thêm test gõ trong lúc lưu và trong lúc nạp. |
| 3 | #83 (lỗi mới) | Trung bình | `androidApp/.../domain/ManualBackup.kt:108`, `158-161` | Sau khi tiến trình chết, "giữ nguyên" được suy ra từ dấu còn trong CSDL và `size != 0`. `size()` trả `null` cả khi file **không còn** lẫn khi nơi lưu không báo kích thước. | Ghi đè một bản sao lưu cũ trên nơi lưu chậm (đám mây). App khoá trong lúc `openOutput` chạy. File mở xong (nội dung cũ mất), gỡ dấu lỗi vì đã khoá, file bị xoá. Android tắt app. Lần mở khoá sau báo "File … vẫn giữ nguyên" dù file đã bị xoá, nên người dùng tưởng còn bản sao lưu. Biến thể: bị giết ngay sau khi mở, nơi lưu không báo kích thước; file rỗng còn lại cũng được báo "giữ nguyên", trái với câu mới trong SPEC 7.3. | Ghi một dấu "đang mở để ghi" trước `openOutput`. Sau khi khởi động lại mà có dấu đó và kích thước là `null`, báo trung tính: "không chắc file còn nguyên, hãy kiểm tra". Nhánh `Failed` cũng nên xem kích thước như `ExportMarkdown.remove`. (Nghi ngờ: có nơi lưu cắt file rồi mới báo lỗi mở.) |
| 4 | #83 | Thấp | `androidApp/.../domain/ManualBackup.kt:105-111` | `takeInterrupted` không chờ lần sao lưu cũ còn đang dừng; `ExportMarkdown` có `busy` (Mutex) cho việc này. Dấu nay còn tới sau khi mở file nên báo cáo có thể sai. | App khoá khi `openOutput` đang chậm. Mở khoá ngay và vào màn Sao lưu: app báo "giữ nguyên" và xoá dấu. Sau đó luồng cũ mở xong, cắt nội dung và xoá file. | Dùng một Mutex chung cho `claim`, `run`, `abandon`, `takeInterrupted`, như `ExportMarkdown`. |
| 5 | #82 | Thấp | `desktopApp/.../ui/CloseGuard.kt:66`; `ui/MainScreenSlot.kt:39`, `66-76` | `awaitCleanup` trả true khi việc dọn xong, nhưng bước lưu quá 2 giây vẫn có thể đang chạy. Lúc đó `holdsUnsavedText` còn false, nên vẫn "tin" một lần khoá chưa lưu xong. | "Đánh dấu đã gửi" với gói nằm trên ổ mạng bị treo. Gõ tiếp bài khác rồi app khoá. `finishForLock` kẹt ở bước xoá gói, outbox đóng, chữ chưa được giao lại. Bấm X: app đóng, không hỏi, chữ mất. | Cho slot nhớ "bước lưu chưa giao kết quả" và coi đó là còn giữ chữ. Nên lưu chữ trước các bước xoá gói. |
| 6 | Desktop, có từ trước | Thấp | `desktopApp/.../ui/AppController.kt:171` | `afterUnlock(Unlocked)` không kiểm lại phiên còn mở, trong khi `showMain()` có kiểm. | Khoá tới từ luồng khác trong vài mili giây giữa `session.open` và lúc giao diện nhận kết quả. Màn hình chính hiện khi phiên đã khoá, lấy chữ khỏi ô chờ. Lần khoá sau không chạy bước lưu vì không còn outbox, nên chữ mất. | Kiểm `session.state` như `showMain()`; nếu đã khoá thì về màn khoá và không gọi `mainSlot.open`. |
| 7 | #82 | Thấp | `desktopApp/.../ui/main/EditorViewModel.kt:263-273` | Bản nháp **không còn** được coi là "chưa đổi", nên chữ mang id cũ và mọi lần lưu đều `NotFound`. SPEC 4.4 nói bài "bị xoá" thì chữ chờ thành bài mới. Cũng không hỏi `discards.isPending`. | (a) Khoá, lưu lỗi vì outbox hỏng. Mở khoá, chọn tạo outbox trống. Chữ hiện lại nhưng không bao giờ lưu được; chỉ còn cách chép ra rồi huỷ. (b) Rất hiếm: bước lưu kết thúc muộn, B đã bị huỷ sau khi mở khoá. Chữ của B hiện lại; nếu bài đang mở không lưu được thì B thành "Bản khôi phục" thật. | Phân biệt ba trường hợp. Người dùng đã huỷ hoặc đánh dấu gửi trong phiên này: bỏ chữ. `NotFound` khác: tạo bản khôi phục. `Corrupted`: giữ trong trình soạn. |
| 8 | #82 | Thấp | `desktopApp/.../ui/main/DraftSaver.kt:56`; `EditorViewModel.kt:272` | `base` lấy từ RAM sau khi lưu. Nửa emoji (surrogate lẻ) trong tiêu đề hay nội dung bị đổi thành `?` khi mã hoá UTF-8, nên nội dung đọc lại khác `base`. | Dán chữ có nửa emoji, app tự lưu. Gõ thêm, khoá và lưu lỗi. Mở khoá: app tạo "Bản khôi phục" và nói bản nháp đã đổi, dù không ai sửa. Không mất chữ. | Chuẩn hoá surrogate lẻ thành U+FFFD trước khi lưu (như SPEC 4.4), hoặc lấy `base` từ bản đã qua mã hoá và giải mã. |
| 9 | #82, SPEC và câu chữ | Thông tin | `EditorViewModel.kt:200-202`, `275-281`; `strings_vi.properties:133`, `168` | Bốn chỗ lệch. (i) Bản khôi phục giữ tag, còn SPEC 4.4 (áp dụng cho cả hai app) nói tag ở lại bài gốc. (ii) Bài đang mở không lưu được thì chữ chờ thành bản sao dù bài của nó chưa đổi; SPEC 5.2 nói lưu vào chính nó. (iii) Khi đó thông báo "Bản nháp đó đã thay đổi" là sai. (iv) Nếu bản sao cũng không ghi được, app báo "Chữ vẫn còn trong khung soạn thảo" dù phần chữ chờ đã mất. | Như cột Mô tả; đều cần bước lưu lúc khoá kết thúc muộn. | Khi bài chưa đổi, lưu thẳng vào id của nó, không qua trình soạn. Thống nhất tag giữa code và SPEC. Tách câu báo cho (iv), hoặc giữ chữ trong ô chờ. |
| 10 | #83, test | Thông tin | `androidApp/.../ui/components/OpenPickerTest.kt` (`everyPickerIsOpenedThisWay`) | Test chỉ bắt biến tên `open`, `create`, `pick`, `saveDocument`. Hiện mọi hộp chọn đều đúng, nhưng tên khác sẽ lọt. | Thêm `val launcher = …OpenDocument()` rồi gọi `launcher.launch(...)`: test vẫn xanh. | Bắt mọi `.launch(` trong file có `OpenDocument`/`CreateDocument`, loại trừ `scope.launch`. |

## Đã kiểm và thấy đúng

**Desktop**
- **Khoá trong lúc chuyển bài:** khi `dropped` đã bật, `saved()` trả false và chữ ở lại cho bước lưu. Test mới kiểm đúng nhánh này, nhưng không kiểm cửa sổ ở #2.
- **Chữ cũ đè bản nháp mới hơn:** `changedSince` chặn đúng khi bản nháp đã được lưu lại. Thêm hay bỏ ảnh không bị tính là đổi nội dung.
- **So với `base` sau khi chuẩn hoá tag:** đúng. `open` lấy nội dung từ đĩa, `save` lấy nội dung đã chuẩn hoá; cả hai khớp bản lưu, trừ #8.
- **Lưu lỗi hai lần:** `base` và id được truyền tiếp. Bản sao chưa ghi được giữ id rỗng, nên không nhân bản và không lặp tiền tố tiêu đề.
- **Huỷ bài mới đúng lúc lưu lần đầu:** `clear()` trả id vừa được gán, nên bài bị huỷ thật.
- **`DraftSaver.reset` chờ trên luồng giao diện:** không thấy deadlock. Bước lưu không chờ luồng giao diện, và `reset`/`onEdited` đã dùng chung khoá này từ trước. Cái giá là giao diện đứng nếu ổ đĩa treo.
- **Ảnh:** bản khôi phục không mang ảnh; ảnh ở lại bài gốc, không mất.
- **Nút Thoát ở màn hỏng keyfile:** nay hỏi như nút X, và hộp hỏi hiện trên mọi màn.

**Android**
- **Không mở được file:** file có sẵn được giữ và báo đúng.
- **Lỗi ghi, lỗi kiểm tra, khoá hay huỷ sau khi mở:** file dở bị xoá, không bị gọi là "giữ nguyên" khi tiến trình còn sống (`ManualBackup` là single trong Koin).
- **Chết trước khi mở:** file cũ được giữ. **Chết ngay sau khi mở, nơi lưu có báo kích thước:** file rỗng bị xoá và báo đúng.
- **Chọn cùng một file hai lần:** `claimed` đặt lại dấu, không dùng nhầm dấu cũ.
- **Bản đã kiểm tra xong:** không bao giờ bị xoá bởi bước ghi sổ sau đó.
- **`PickerGate` khi thiếu hộp chọn:** cả ô CREATE và OPEN đều được giải phóng, không để lại thông báo "đã huỷ" sai sau lần khoá. Màn Xuất quay về bước đầu nên không lặp hộp chọn hay toast.
- **Câu báo:** có ở cả tiếng Việt và tiếng Anh.

**Test**
- `a748840` đúng mục đích: lần xuất không thể tự xong trước khi bấm huỷ, và chốt luôn được nhả trong `finally`.
- Các test mới của `ManualBackup` và `MainScreenSlot` kiểm đúng điều tên test nói. Còn thiếu các trường hợp ở #1, #2, #3, #5.

## Xử lý (2026-12-17)

Desktop: nhánh `fix/desktop-late-text`. Android: ngay trong PR #83.

| # | Trạng thái | Cách xử lý |
|---|---|---|
| 1 | Đã sửa | Chữ chờ vào trình soạn ngay, trước mọi lần chờ. Chữ tới muộn không đi qua trình soạn nữa: nằm ở `LateText`, nơi bước lưu lúc khoá cũng tìm tới. Có test khoá lại ngay sau khi mở khoá và test bài đang viết không bị thay chỗ |
| 2 | Đã sửa | Chỉ rời bài khi đã lưu hết; nạp xong bài kia thì lưu thêm lần nữa; phiên đã khoá thì ở lại. Có test gõ trong lúc lưu và lúc nạp |
| 3 | Đã sửa | Thêm dấu "sắp mở để ghi"; không biết chắc thì nói không chắc và không xoá gì. Nhánh lỗi cũng xem kích thước. Có test |
| 4 | Đã sửa | Một khoá chung cho `claim`, `run`, `abandon`, `takeInterrupted`. Có test |
| 5 | Đã sửa | Bước lưu chưa báo kết quả thì coi như còn giữ chữ |
| 6 | Đã sửa | Mở khoá xong mà phiên đã khoá lại thì về màn khoá. Chưa có test riêng |
| 7 | Đã sửa | Đã huỷ: bỏ chữ; không còn: thành bản nháp mới. Có test cho cả hai |
| 8 | Đã sửa | Nửa emoji được thay trước khi lưu. Có test |
| 9 | Đã sửa | Tag ở lại bài gốc; bài chưa đổi thì lưu vào chính nó; có câu báo riêng khi vẫn chưa ghi được |
| 10 | Đã sửa | Test bắt mọi `.launch(` trong file có hộp chọn, trừ coroutine |
