# Review bảo mật: sửa lỗi màn hình khoá kẹt khi `attempts.json` bị chương trình khác giữ

- Nhánh `fix/attempts-file-busy`, hai commit trên `main`:
  - `f943ebb` fix(desktop): never leave the lock screen busy when the counter file is held
  - `545c337` docs: record the held counter file fix and the AtomicFiles follow-up
- Ngày: 2026-12-08
- Tham chiếu: `docs/SPEC.md` (bản trên nhánh) mục 1.3, 4.2, 5.5, 6.5, 6.6, 6.7; `CLAUDE.md`; `CONVENTION.md` §3, §4,
  §5; `docs/BACKLOG.md` (mục "Màn hình khoá kẹt ở 'Đang mở khoá' khi chương trình khác đang mở `attempts.json`");
  `docs/PENDING-DEVICE.md` mục K28.
- Phạm vi: review đầy đủ theo `CONVENTION.md` §5 (bộ đếm lần sai mật khẩu, đường mở khoá và đổi mật khẩu). Code:
  `AttemptsFileBusy.kt` (mới), `FailedAttempts.kt`, `DesktopVault.kt`, `LockViewModel.kt`, `LockScreen.kt`,
  `OutboxProblemViewModel.kt`, `StartupScreens.kt`, `SettingsViewModel.kt`, `SettingsDialog.kt`, `Strings.kt`, hai file
  `strings_*.properties`. Test: `FailedAttemptsTest.kt`, `DesktopVaultTest.kt`, `HeldCounterFile.kt` (mới),
  `UiTestSupport.kt`, `LockViewModelTest.kt` (mới). Đọc thêm (không đổi trong nhánh) để kiểm luồng: `AtomicFiles.kt`,
  `DesktopSession.kt`, `ScreenModel.kt`, `AppController.kt`, `SetupViewModel.kt`, `KeyMissingViewModel.kt`.
- Review này không sửa file nào trong repo. Người review là một phiên agent mới, không viết code này và không xem quá
  trình viết ra nó; phiên giao việc chỉ giao phạm vi và danh sách câu hỏi, không giao kết luận.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `D/` | `desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/` |
| `DT/` | `desktopApp/src/jvmTest/kotlin/app/privatediary/desktop/` |

## Lần chạy kiểm tra

- Đọc code bằng `git log main..fix/attempts-file-busy`, `git diff main...fix/attempts-file-busy` và đọc trực tiếp file
  trên nhánh đang checkout (`cat`, `sed`, `grep`). Không checkout, không commit, working tree không bị đụng tới.
- **Không chạy Gradle** (một bản build khác đang chạy trong thư mục này; không đụng thư mục build). Vì vậy không chạy
  test nào; mọi kết luận về test là đọc code, chưa chạy.
- Một số kết luận dựa trên mã nguồn JDK mà review biết, chưa thử trên Windows:
  - `sun.nio.fs.WindowsException.translateToIOException`: `ERROR_ACCESS_DENIED` → `AccessDeniedException`;
    `ERROR_FILE_NOT_FOUND`/`ERROR_PATH_NOT_FOUND` → `NoSuchFileException`; `ERROR_FILE_EXISTS`/`ERROR_ALREADY_EXISTS` →
    `FileAlreadyExistsException`; mọi mã Win32 khác (kể cả `ERROR_SHARING_VIOLATION`, `ERROR_DISK_FULL`,
    `ERROR_WRITE_PROTECT`, `ERROR_NOT_READY`) → `FileSystemException` chung.
  - `FileChannel.write` khi đĩa đầy ném `IOException` thường (không phải `FileSystemException`).
  - `withContext(io) { ... }` với code chặn không có điểm treo: huỷ coroutine không ngắt (`interrupt`) luồng đang chạy.

## Phát hiện

Không có phát hiện mức Cao hay Trung bình. Mục tiêu của backlog đạt được trong code: không có đường nào chạy Argon2id mà
lần thử chưa được ghi xuống đĩa, không có đường nào mở phiên (UNLOCKED) mà bộ đếm chưa về 0 trên đĩa, DEK bị xoá trên
mọi đường lỗi có `Exception`, vòng thử lại bị chặn (8 lần, 1,95 giây), và màn hình khoá không còn kẹt với mọi
`Exception`. Các điểm dưới đây là chỗ phân loại lỗi rộng hơn tên gọi, chỗ SPEC chưa ghi quyết định mới, và chỗ test
chưa phủ hết các đường đã sửa.

| # | Mức độ | file:dòng | Mô tả | Kịch bản tấn công / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Thấp | `D/security/FailedAttempts.kt:152-155`; `DT/security/FailedAttemptsTest.kt:185-191` | `isHeldByAnotherProgram` coi **mọi** `FileSystemException` trừ `NoSuchFileException` là "file bị giữ". Trên Windows, JDK đổi mọi mã Win32 không có lớp riêng thành `FileSystemException` chung, nên `ERROR_DISK_FULL` (khi tạo/đổi tên), `ERROR_WRITE_PROTECT`, `ERROR_NOT_READY`, lỗi mạng, `AccessDeniedException` do ACL (lỗi vĩnh viễn), `AtomicMoveNotSupportedException`, `FileAlreadyExistsException`… đều được thử lại 2 giây rồi báo "Một chương trình khác đang mở tệp của Nhật Ký". Test `an error that is not a held file is not retried` chỉ dùng `IOException` thường (tên biến `diskFull`), nên tên test hứa nhiều hơn điều nó chứng minh: đĩa đầy thật trên Windows thường đi qua nhánh được thử lại. (Suy ra từ mã JDK, chưa thử trên máy.) | Không có lỗ hổng: vòng thử lại bị chặn và vẫn fail-closed (không chạy KDF, không mở khoá). Hậu quả là thông báo sai: người dùng đi tìm "chương trình khác" không tồn tại khi thật ra thư mục dữ liệu mất quyền ghi hoặc đĩa đầy; mỗi lần thử chờ thêm 2 giây. | Hoặc chấp nhận và ghi rõ trong KDoc + SPEC rằng "busy" nghĩa là "lỗi hệ thống file có thể tạm thời"; hoặc thu hẹp: thử lại `AccessDeniedException` và `FileSystemException` đúng lớp chung (`e.javaClass == FileSystemException::class.java`), không thử lại các lớp con khác. Đổi tên test thành "a plain IOException is not retried" và thêm một test cho một lớp con không được thử lại (ví dụ `FileAlreadyExistsException`) nếu thu hẹp. | Đã sửa một phần: thêm test `NoSuchFileException` không được thử lại; lỗi ACL và file bị giữ cùng là `AccessDeniedException` trên Windows nên không tách được, ghi vào SPEC 6.5 |
| 2 | Thấp | `D/security/FailedAttempts.kt:101-119` (không đổi trong nhánh) | Chỉ việc **ghi** được thử lại. Lần **đọc** đầu tiên của mỗi lần chạy (`load` → `readBounded`) gặp file bị giữ không cho đọc chung (bộ lập chỉ mục, OneDrive mở với `FileShare.None`) thì rơi vào nhánh "không đọc được" → `count = 5`, bị khoá 30 giây ngay, và vì `loaded = true` nên cả lần chạy dùng số này; lần thử kế tiếp ghi `{"failures":6}` đè lên số thật. | Fail-closed đúng SPEC 6.5 ("file hỏng được coi là đang bị khoá"), không giúp kẻ tấn công. Nhưng cùng nguyên nhân gốc với backlog: người dùng gõ đúng mật khẩu và thấy "bị khoá 30 giây" mà không có lời giải thích, và bộ đếm bị đẩy lên (lần sai tiếp theo khoá 2 phút thay vì 0). | Thử lại cả `readBounded` với cùng chính sách (chỉ lỗi "bị giữ", không thử lại `NoSuchFileException`), hoặc nếu đọc lỗi vì file bị giữ thì không đánh dấu `loaded` và trả `AttemptsFileBusy` (→ `CounterBusy`) thay vì coi là hỏng. Nếu không làm ngay, ghi vào backlog cạnh mục theo dõi `AtomicFiles`. | Giữ nguyên: ngoài phạm vi nhánh; đọc lỗi thì fail-closed đúng SPEC 6.5. Chỉ xem lại nếu gặp thật |
| 3 | Thấp | `D/ui/lock/LockViewModel.kt:114-123` | `guardedUnlock` chỉ bắt `Exception`; `Error` (ví dụ `UnsatisfiedLinkError`/`NoClassDefFoundError` khi nạp libsodium, `OutOfMemoryError`, `StackOverflowError`) đi thẳng ra scope, `handle` không chạy, `busy` ở `true` mãi. KDoc nói rõ đây là chủ ý. | Không có đường lộ khoá: phiên không mở khi có lỗi. Nhưng tiêu chí "Xong khi" của backlog là "màn hình không bao giờ kẹt"; với `Error` màn hình vẫn kẹt ở "Đang mở…" tới khi khởi động lại (dải `UnexpectedErrors` có hiện tên loại lỗi). DEK: nếu `Error` xảy ra sau `deriveDek`, `settleAfterUnlock`/`openInto` chỉ xoá DEK với `Exception`, nên DEK chờ GC (có từ trước, không do nhánh này). | Dùng `try { … } finally { … }` ở `background` của màn hình khoá để luôn trả `busy = false` (không cần bắt `Error`), hoặc bắt `Throwable` ở `background` rồi ném lại sau khi đặt `busy = false`. Ghi rõ trong backlog/SPEC là `Error` nằm ngoài cam kết "không bao giờ kẹt" nếu chủ dự án chấp nhận. | Giữ nguyên (quyết định): `Error` không bị nuốt, đi tới `UnexpectedErrors` như các màn khác |
| 4 | Thấp | `docs/SPEC.md:694` (mục 6.5), `:333-344` (mục 4.2) | SPEC không đổi trong nhánh, dù nhánh đưa vào quyết định thiết kế mới: thử lại ghi bộ đếm 8 lần/≈2 giây; kết quả `CounterBusy`/`ChangeResult.CounterBusy`; đúng mật khẩu (hoặc mở bằng tài khoản Windows, vốn "không tính lần thử") mà không đặt lại được bộ đếm thì **không** mở khoá; lỗi bất ngờ ở màn hình khoá thành câu chung không có tên loại lỗi (khác cách báo của SPEC 5.5: dải có tên loại lỗi). `CONVENTION.md` §4: "A design change or new decision: update `docs/SPEC.md` in the SAME PR". Commit ghi `Refs: SPEC §4.2, §6.5, §6.6` nhưng không sửa SPEC. | Không phải lỗ hổng. Rủi ro là lần sửa sau (ví dụ mục theo dõi `AtomicFiles` trong backlog) không biết quy tắc "đúng mật khẩu nhưng bộ đếm không về 0 thì vẫn khoá" và nới nó ra, tạo đường mở phiên khi bộ đếm chưa ghi. | Thêm vào SPEC 6.5 (đoạn `attempts.json`) 2-3 câu: thử lại khi ghi bị Windows từ chối (giới hạn, khoảng thời gian), khi hết lượt thì không chạy KDF và không mở khoá (kể cả DPAPI), DEK bị xoá, thông báo không có đường dẫn. Thêm vào SPEC 5.5 ngoại lệ "màn hình khoá báo lỗi bất ngờ bằng câu chung tại chỗ". | Đã sửa: SPEC 6.5 thêm mục "File bộ đếm bị chương trình khác giữ" |
| 5 | Thấp | `DT/security/DesktopVaultTest.kt:383-444`; `DT/ui/lock/LockViewModelTest.kt` | Test chỉ phủ `unlock` (bộ đếm lỗi trước KDF; đúng mật khẩu nhưng không đặt lại được) và `changePassword` (lỗi trước KDF). Chưa có test cho: `windowsAccount.unlock()` khi bộ đếm không về 0 được (DEK từ DPAPI phải bị xoá, phiên vẫn khoá); `windowsAccount.enable()` (cả lỗi trước KDF và lỗi khi đặt lại); `createEmptyOutbox` → `CounterBusy` (và `OutboxProblemViewModel` hiện `FileBusy`); `changePassword` với mật khẩu cũ **đúng** nhưng `onSuccess` lỗi (keyfile phải giữ nguyên, nhánh `rewrap` :265-267). Không test nào khẳng định DEK đã bị xoá trên đường `CounterBusy` (tên test không hứa điều này, nhưng KDoc của `unlockCounted` và commit có hứa). Test `the right password … does not unlock` không khẳng định KDF đã chạy (`argonCalls` tăng), nên không phân biệt được nó với trường hợp lỗi ở `beforeAttempt`; ở đây nó đúng vì `{"failures":1}` trên đĩa chứng minh `beforeAttempt` đã ghi. | Code của các đường này đọc thấy đúng (xem mục kiểm tra 3-5), nên đây không phải lỗi hiện tại; nhưng một thay đổi sau (ví dụ đảo thứ tự `settleAfterUnlock`/`openInto` trong `windowsAccount.unlock`, hay đưa `onSuccess` ra sau `keyfiles.write` trong `rewrap`) sẽ không bị test nào bắt. | Thêm 3-4 test ngắn dùng `HeldCounterFile`/`FileOps` giả như hai test hiện có: (a) DPAPI unlock + đặt lại bị từ chối → `CounterBusy`, `LOCKED`; (b) `enable` → `ChangeResult.CounterBusy`, keyfile không có `dpapi`; (c) `createEmptyOutbox` → `CounterBusy`, không tạo outbox; (d) `changePassword` đúng mật khẩu cũ + đặt lại bị từ chối → keyfile không đổi, mật khẩu cũ vẫn mở được. Nếu có cách quan sát DEK (sodium giả ghi lại mảng đã cấp), khẳng định mảng toàn 0. | Đã sửa một phần: thêm test đổi mật khẩu khi mật khẩu cũ đúng mà không đặt lại được bộ đếm; xoá DEK vẫn do `settleAfterUnlock` (đã có test từ trước) |
| 6 | Thông tin | `D/security/FailedAttempts.kt:78-88`, `:94-99`, `:131-146`; `D/security/DesktopVault.kt:206-211`, `:241-257`, `:305-346` | Lời gọi `sleep` nằm trong monitor của `FailedAttempts` và của `DesktopVault`. Trường hợp xấu nhất khi gõ đúng mật khẩu: ≈1,95 s (`beforeAttempt`) + KDF + ≈1,95 s (`onSuccess`), giữ monitor của vault suốt thời gian đó. Đã kiểm những gì bị chặn: chỉ các thao tác khác của vault (`windowsAccount.isEnabled/disable/enable`, `changePassword`, `deleteOrphanedOutbox`, `setup`), tất cả đều chạy qua `background` trên `io`. **Không** bị chặn: `DesktopSession.lock` (dùng `guard` riêng), `startupState` (không `@Synchronized`), `AppController.shutDown`, luồng UI. Khoá máy trong lúc chờ làm tăng "lần khoá" nên `session.open` trả `Cancelled`, đúng SPEC 6.6. | Không có hậu quả bảo mật; chỉ là các thao tác vault khác chờ tối đa ≈4 s + KDF. | Không cần sửa. Nếu muốn, ghi một dòng trong KDoc của `FailedAttempts` rằng việc chờ xảy ra trong monitor của vault. | Giữ nguyên: chỉ chặn các thao tác vault khác, đều chạy nền |
| 7 | Thông tin | `D/security/FailedAttempts.kt:143`; `D/ui/lock/LockViewModel.kt:119-123`; `D/ui/settings/SettingsViewModel.kt:182-190` | `Thread.sleep` có thể ném `InterruptedException`. Ở màn hình khoá nó bị `guardedUnlock` bắt (là `Exception`) và thành `Failed`, cờ ngắt của luồng không được đặt lại; ở Settings nó không phải `IOException`/`CryptoException` nên ra scope và hộp thoại ở `busy`. `guardedUnlock` cũng bắt `CancellationException` (là `IllegalStateException`); trong `work` chặn không có điểm treo nên chỉ có thể là `java.util.concurrent.CancellationException` từ `Future.get` trong `awaitCleanup`, không phải huỷ coroutine. Trên đường này DEK vẫn bị xoá (`settleAfterUnlock` bắt `Exception` rồi ném lại). | Thực tế không xảy ra: `withContext(io)` không ngắt luồng khi huỷ, và không code nào gọi `interrupt` trên luồng IO. Không vi phạm CONVENTION 3.2 về `CancellationException` của coroutine. | Không cần sửa. Nếu muốn chặt: trong `save`, bắt `InterruptedException`, gọi `Thread.currentThread().interrupt()` rồi ném `AttemptsFileBusy`/`InterruptedIOException`. | Giữ nguyên: không xảy ra trong thực tế |
| 8 | Thông tin | `D/security/FailedAttempts.kt:79-99`; `D/security/DesktopVault.kt:397-406` | Đúng mật khẩu nhưng không đặt lại được bộ đếm thì lần thử vẫn bị tính (N+1 trong RAM và trên đĩa). Nếu trước đó đã sai 4 lần, lần gõ đúng này đưa bộ đếm lên 5: màn hình báo `FileBusy`, và lần thử kế tiếp (sau khi đóng chương trình kia) báo "bị khoá 30 giây" dù người dùng chưa gõ sai thêm. | Đây là fail-closed đúng ý SPEC 4.2/6.5 ("chỉ reset khi mở khoá thành công"); kẻ tấn công không lợi gì. Chỉ là trải nghiệm có thể gây bất ngờ. | Không cần sửa. Có thể ghi vào SPEC cùng với #4, và thêm vào bước kiểm tay K28 một biến thể "đã sai 4 lần trước". | Giữ nguyên: fail-closed, đúng SPEC |

### Đã kiểm tra và thấy đúng

1. **Không có KDF khi lần thử chưa được ghi:** `withDek` (`DesktopVault.kt:363-381`) chỉ gọi `deriveDek` khi
   `gate == Proceed`, và `beforeAttempt` (`FailedAttempts.kt:79-88`) chỉ trả `Proceed` sau khi `save` trả về bình
   thường; `AttemptsFileBusy` hay `IOException` khác ném ra trước `count = next`, nên RAM và đĩa giữ số cũ.
   `changePassword` (`:248-255`) và `windowsAccount.enable` (`:335-345`) gọi `rewrap`/`deriveDek` chỉ sau `Proceed`.
   `keys.unlock` và `keys.changePassword` không có nơi gọi nào khác. `setup` chạy KDF cho mật khẩu **mới** (không cần
   đếm, đúng SPEC).
2. **Không mở phiên khi bộ đếm chưa về 0:** mọi đường tới `openInto`/`session.open` đều đi qua `settleAfterUnlock`
   (`:397-406`), gọi `attempts.onSuccess()` trước; lỗi ở đó xoá DEK rồi ném lại, `unlockCounted` (`:483-487`) đổi
   `AttemptsFileBusy` thành `CounterBusy`. Đúng cho mật khẩu (`unlock`, `createEmptyOutbox`) và DPAPI
   (`windowsAccount.unlock`, `:320-323`). `setup` ghi `{"failures":0}` trước keyfile; lỗi thì ra `SetupError.WriteFailed`
   (`AttemptsFileBusy` là `IOException`), DEK xoá trong `finally` (`:200-202`).
3. **Xoá DEK trên đường lỗi:** `settleAfterUnlock` và `openInto` bắt `Exception` chỉ để xoá rồi ném lại (có comment),
   `outboxProblem` xoá DEK; `enable` xoá trong `finally`; `rewrap` không nhận DEK (chỉ keyfile mới), nên `onSuccess`
   lỗi ở đó không để lại khoá trong RAM và keyfile không bị ghi (`:265-267`).
4. **Vòng thử lại bị chặn:** `SAVE_TRIES = 8`, 7 lần chờ 50/100/200/400/400/400/400 ms = 1 950 ms (`retryDelayMs`
   dùng `coerceIn(0, 3)`, không tràn). Không có vòng lặp nào khác; lỗi không thuộc `FileSystemException` (và
   `NoSuchFileException`) ném ngay. `createDirectories` nằm ngoài vòng nên không bị thử lại. Thử lại là idempotent: cùng
   bytes, `.tmp` bị ghi đè (`TRUNCATE_EXISTING`), file chính chỉ đổi qua `MoveFileEx` atomic.
5. **Màn hình không kẹt với `Exception`:** `LockViewModel.unlock`, `unlockWithWindowsAccount` và
   `OutboxProblemViewModel` bọc bằng `guardedUnlock`; `handle(null)` → `Failed`, `CounterBusy` → `FileBusy`, luôn đặt
   `busy = false`. `OutboxProblemViewModel` không gọi `onResult` với `null`. `SettingsViewModel.toMessage` xử lý đủ
   `ChangeResult.CounterBusy` (`when` trên sealed, trình biên dịch buộc đủ nhánh).
6. **Không lộ đường dẫn hay chi tiết lỗi ra UI:** `AttemptsFileBusy` có message cố định "Attempt counter busy",
   đường dẫn chỉ nằm trong `cause`. `UnlockResult.CounterBusy`, `ChangeResult.CounterBusy`, `LockMessage.FileBusy`,
   `LockMessage.Failed`, `SettingsMessage.FileBusy` là `data object`, không mang dữ liệu. Hai chuỗi mới
   (`counter_file_busy`, `unlock_failed`) có ở cả `strings_en` và `strings_vi`, không có tham số `%s`. Không có
   `println`/log mới.
7. **Bí mật:** không có bí mật mới trong `String` hay message; `attempts.json` và `.tmp` chỉ chứa số đếm. Mật khẩu
   vẫn qua `password.toString()` ở ViewModel như trước nhánh này (giới hạn TextField mà SPEC 6.6 và CONVENTION 3.3 chấp
   nhận); nhánh không giữ chuỗi đó lâu hơn ngoài ≈2-4 s chờ ghi.
8. **Thread-safety:** `count`/`anchorMs`/`loaded` chỉ đọc/ghi trong các hàm `@Synchronized`; một tiến trình mỗi thư
   mục (`instance.lock`), nên không có hai bên ghi. Xem #6 cho phần chờ trong monitor.
9. **SPEC 6.7 (danh sách cấm):** không có mã hoá mới, nonce, khoá/mật khẩu viết cứng (test dùng
   `randomPasswordText()`), so sánh bí mật bằng `==`/`contentEquals` (chỉ so bytes keyfile công khai trong test), hay
   bắt lỗi giải mã rồi bỏ qua. `@Suppress("TooGenericExceptionCaught")` mới có comment giải thích ngay cạnh (CONVENTION
   3.2).
10. **Test đọc thấy đúng với tên của chúng** (trừ #1): `HeldCounterFile` giả lập đúng cách Windows từ chối (đổi tên đè
    lên file đang mở ném `AccessDeniedException`), test đếm thời gian chờ chính xác (`listOf(50, 100, …)`, tổng 1 950),
    test "không chạy KDF" so `argonCalls` và nội dung `attempts.json`, test ViewModel khẳng định `busy == false`, đúng
    thông báo, phiên `LOCKED` và `onResult` không được gọi. Bước kiểm tay K28 khớp với hành vi của code (giữ file với
    `FileShare.Read`: đọc vẫn được, đổi tên bị từ chối).
