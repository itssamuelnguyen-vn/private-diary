# Review bảo mật: Giai đoạn 5b (lõi app desktop)

- PR được review: #13 (`phase-5b`, đầu nhánh `9de1ac8`), 10 commit từ `c891af1` (refactor `GuardedFileStore`) tới
  `9de1ac8` (`docs: set the transfer password rule…`), so với `main` = `ca801c5`.
- Ngày: 2026-12-04
- Tham chiếu: `docs/SPEC.md` mục 1.3 (T7), 5.1, 5.3, 5.4, 5.5, 6.1, 6.2, 6.5, 6.6, 6.7, 9.2; `CLAUDE.md`;
  `CONVENTION.md`; `docs/reviews/phase-1a.md`, `docs/reviews/phase-4a-5a.md` (lõi mã hoá, `.pdbak`, `.pdpkg` đã
  review, không review lại ở đây).
- Phạm vi: toàn bộ diff `main...phase-5b`: `shared/.../keyfile/GuardedFileStore.kt`, `KeyfileStore.kt`,
  `PackageWriter.checkItem`, toàn bộ `desktopApp/src/jvmMain/**` (gói `security`, `outbox`), toàn bộ test desktop,
  golden file `desktop-v1/`, phần Gradle sinh golden, và phần SPEC sửa trong PR.
- Review này **không sửa file code nào**. Người review không viết code này và không xem quá trình viết ra nó.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `D/` | `desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/` |
| `DT/` | `desktopApp/src/jvmTest/kotlin/app/privatediary/desktop/` |
| `S/` | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/` |

## Lần chạy kiểm tra

- `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat check :shared:jvmTest :desktopApp:jvmTest --rerun"`
  trên nhánh `phase-5b`: **BUILD SUCCESSFUL**. `--rerun` chỉ áp cho task đứng ngay trước nó, nên `:shared:jvmTest`
  bị coi là UP-TO-DATE; chạy lại riêng `gradlew.bat :shared:jvmTest --rerun :shared:jvmBackupMemoryTest --rerun`:
  **BUILD SUCCESSFUL**.
- Kết quả (đếm từ XML của chính các lượt chạy này):
  - `:desktopApp:jvmTest`: 15 lớp, **137 test, 0 lỗi, 0 bỏ qua**.
  - `:shared:jvmTest`: 40 lớp, **258 test, 0 lỗi, 0 bỏ qua** (gồm `KeyfileStoreTest` 8, `KeyfileServiceTest` 18,
    `KeyfileCodecTest` 5, đúng như trước refactor).
  - `:shared:jvmBackupMemoryTest`: **4 test, 0 lỗi**.
- Test desktop chạy trên JVM Windows (JBR), nên đổi tên trên NTFS, `FileChannel.tryLock` giữa hai tiến trình và
  Argon2id qua JNA đều chạy thật.
- Không chạy test thiết bị Android (không có điện thoại). Kết luận về refactor `GuardedFileStore` trên Android dựa
  vào đọc code và test JVM không đổi.
- Phát hiện #1 rút ra từ đọc code; không viết test tái hiện vì review không được sửa code.

## Phát hiện

Không có phát hiện mức Cao. Định dạng, AD, Argon2id, bộ đếm sai, crypto-shredding và đường xuất gói đều đúng SPEC
(xem phần cuối). Phát hiện đáng kể nhất là việc mở khoá lại ngay sau khi khoá không chờ bước dọn dẹp của lần khoá
trước, nên hai `OutboxStore` có thể cùng ghi một thư mục outbox (#1).

| # | Mức độ | file:dòng | Mô tả | Kịch bản tấn công / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Trung bình | `D/security/DesktopVault.kt:150-152`, `:271-281`; `D/security/DesktopSession.kt:60-77` (dòng 62), `:86-100`, `:103`; `D/outbox/OutboxStore.kt:320-323`; `D/outbox/OutboxDisk.kt:63-81` | `lock()` xoá `dek`/`outbox` khỏi session ngay, còn việc lưu → đóng outbox → xoá DEK chạy sau trên luồng dọn dẹp (bước lưu tối đa 2 giây, và `close()` còn chờ lời gọi store đang chạy). `unlock()` (và `createEmptyOutbox()`) không chờ việc đó: `OutboxStore.open` chạy luôn, kể cả `cleanUp` (xoá mọi `*.tmp`, xoá file bản nháp không có khoá trong index), trong khi store cũ có thể vẫn đang ghi. `session.open` chỉ kiểm `generation` và `dek == null`, cả hai đều đã thoả ngay sau `lock()`. `awaitCleanup` có sẵn nhưng code chính không gọi. SPEC 5.5 nói thứ tự khoá "như Android (mục 6.6)", và 6.6 viết: "Mở khoá lại ngay: truy vấn đầu tiên chờ việc dọn dẹp lần trước xong". Cùng lỗi khi gọi `unlock()` lúc đang mở khoá: store thứ hai vẫn được mở và `cleanUp` vẫn chạy cạnh store đang dùng, rồi mới bị trả `Cancelled`. Mọi test vault/E2E/AutoLock dùng `cleanupExecutor = Executor { it.run() }` (`DT/security/DesktopVaultTest.kt:61`, `DT/DesktopEndToEndTest.kt:62`), nên trường hợp này chưa bao giờ được chạy. | Khoá (Ctrl+L, Win+L, rảnh) đúng lúc bước lưu đang ghi chậm (bản nháp 16 MiB, ổ đĩa bận, phần mềm diệt virus quét file), rồi mở khoá lại. (a) `cleanUp` của store mới xoá `<item>.bin.tmp` của store cũ: lần lưu cuối thất bại, mất chữ vừa gõ. (b) Bước lưu tạo bản nháp mới (`newDraft`): store cũ ghi `X.bin`, store mới coi là file mồ côi và xoá, store cũ ghi `index.bin` có khoá X: X hiện là "bị hỏng", mất bài. (c) Store mới ghi `index.bin` (ví dụ huỷ bản nháp D), rồi store cũ ghi `index.bin` từ bản index cũ trong RAM: khoá của D quay lại `index.bin` (crypto-shredding bị đảo ngược; file của D đã xoá nên chỉ đọc được với dữ liệu SSD còn sót), hoặc thay đổi của store mới bị mất. | Trong `DesktopVault.withDek`/`openInto`: trước `OutboxStore.open`, chờ `session.awaitCleanup(...)` (không giới hạn, hoặc giới hạn và báo lỗi thay vì mở); từ chối `unlock`/`createEmptyOutbox` khi session đang mở **trước** khi mở store. Tốt hơn: `DesktopSession` tự giữ một khoá ghi duy nhất cho thư mục outbox (store mới chỉ được tạo khi store cũ đã `close()` xong). Thêm test với executor bất đồng bộ: bước lưu bị chặn bằng latch, gọi `unlock` ngay, assert store mới chỉ mở sau khi store cũ đóng và không file nào bị xoá. | Đã sửa — `ebb6752`: vault từ chối mở khoá / tạo outbox trống khi đang mở (`AlreadyUnlocked`, trước mọi bước đọc keyfile, đếm hay KDF), tuần tự hoá các thao tác, và chờ `awaitCleanup()` trước khi mở hay xoá outbox. Test `DesktopRelockTest` dùng luồng dọn dẹp bất đồng bộ thật; trước khi sửa nó fail đúng kịch bản (b): bản nháp lưu lúc khoá bị mất. SPEC 5.5 |
| 2 | Thấp | `D/security/DataDirectory.kt:37-56`; `D/security/DesktopVault.kt:55-65`; `D/outbox/OutboxStore.kt:295-323` | `instance.lock` đúng như SPEC 5.5 (`tryLock`, hệ điều hành nhả khi tiến trình chết; có test giết tiến trình con). Nhưng khoá này chỉ có tác dụng nếu mọi lối vào đều gọi `acquireInstanceLock()` trước: `DesktopVault` và `OutboxStore.open/initialize` nhận `Path` trần, không cần và không kiểm tra khoá. Trên Windows, `tryLock` chỉ khoá vùng byte của `instance.lock`, không chặn ai ghi `index.bin`. | Phần `main` của 5c (hoặc một công cụ sau này) tạo `DesktopVault` trước khi lấy khoá, hay lấy khoá ở thư mục khác: hai tiến trình cùng ghi `index.bin`, cùng hậu quả như #1 (c). Hiện tại chưa có `main`, nên đây là lỗ hổng ở hợp đồng API mà 5c sẽ dựa vào. | Cho `DesktopVault` nhận một đối tượng "khoá đang giữ" (ví dụ `DataDirectory.Lease` có `root`, chỉ `acquireInstanceLock()` tạo được) thay vì `Path`, và để `OutboxStore.open/initialize` là `internal`. Test: không tạo được vault khi chưa có khoá. | Đã sửa — `84c054c`: `acquireInstanceLock()` trả `InstanceLock`; `DesktopVault` chỉ nhận khoá đang giữ và mọi thao tác ném `NotLocked` khi khoá đã nhả; `OutboxStore.open/initialize` là `internal`. SPEC 5.5 |
| 3 | Thấp | `D/security/FailedAttempts.kt:97-106` (dòng 100-101) | File bộ đếm hỏng thì bị coi là 5 lần sai (đúng SPEC 6.5), nhưng file **bị xoá** thì về 0. SPEC chỉ nói "file hỏng"; `attempts.json` cũng không được tạo lúc thiết lập, nên "không có file" vừa là lần chạy đầu vừa là file bị xoá. | Người ngồi trước laptop đang đăng nhập Windows (mượn máy) xoá `%LOCALAPPDATA%\PrivateDiary\attempts.json` sau mỗi 4 lần thử là đoán tiếp không bị khoá. Giá trị thực tế thấp: ai đọc được thư mục dữ liệu (T7) đã có thể chép keyfile ra dò ngoại tuyến không giới hạn; bộ đếm chỉ làm chậm việc dò qua giao diện. | Tạo `attempts.json` (`{"failures":0}`) ngay khi ghi keyfile lúc thiết lập; khi đã có keyfile mà thiếu `attempts.json` thì coi như đang bị khoá (5 lần sai), giống file hỏng. Ghi rõ trong SPEC 6.5 rằng bộ đếm không chống được người sửa được thư mục dữ liệu. Test: xoá file sau khi đã có keyfile → `LockedOut`. | Đã sửa — `9ab22db`: thiết lập ghi `{"failures":0}` trước keyfile; khi đã có keyfile mà thiếu file thì tính là 5 lần sai. Định dạng file không đổi. SPEC 6.5 |
| 4 | Thấp | `D/security/AtomicFiles.kt:46-48`, `:54-60`, `:72-77`; `S/crypto/keyfile/GuardedFileStore.kt:140-146` | Trên Windows, `syncDirectory` không làm gì và `Files.move(ATOMIC_MOVE)` gọi `MoveFileEx` không có `MOVEFILE_WRITE_THROUGH`. Đổi tên là atomic nhưng không chắc đã bền khi mất điện. Test crash (`FaultyFileOps`) chỉ mô phỏng tiến trình chết giữa các bước, không mô phỏng mất điện. Đây là nền tảng chính của desktop (cùng gốc với phase-1a #8, khi đó chỉ nói Android). | Huỷ bản nháp hoặc "Đánh dấu đã gửi", rồi mất điện/tắt nguồn trước khi NTFS ghi log siêu dữ liệu: sau khi khởi động lại, `index.bin` cũ (còn khoá của bản nháp đã huỷ) và có thể cả file bản nháp quay lại. Người dùng tin bài đã bị huỷ mà nó vẫn còn và đọc được bằng mật khẩu desktop. Tương tự, đổi mật khẩu có thể bị hoàn tác (mật khẩu cũ mở lại được). | 5c đã thêm JNA: thay bước đổi tên trên Windows bằng `MoveFileExW(..., MOVEFILE_REPLACE_EXISTING \| MOVEFILE_WRITE_THROUGH)`, dùng cho cả `AtomicFiles` lẫn `GuardedFileStore` trên desktop. Trước đó, ghi giới hạn này vào SPEC 5.3/6.5 (mục "Giới hạn đã biết"). | Không sửa, để 5c — cần gọi `MoveFileExW(MOVEFILE_WRITE_THROUGH)` qua JNA (phải hỏi trước khi thêm `jna-platform`, SPEC 11.1), và cùng chỗ sửa đụng `GuardedFileStore` dùng chung với Android (theo yêu cầu: hỏi chủ repo trước). Giới hạn đã ghi vào SPEC 5.3, việc cần làm vào danh sách 5c (SPEC 11.1). **Đã sửa ở 5c** — `4fffe64` (`GuardedFileStore` nhận `FileRename` tuỳ chọn, mặc định như cũ, chủ repo duyệt) và `2a6d2f9` (`WindowsFileOps`: `MoveFileExW(MOVEFILE_REPLACE_EXISTING \| MOVEFILE_WRITE_THROUGH)` cho outbox, bộ đếm và keyfile desktop). SPEC 5.3 |
| 5 | Thấp | `D/outbox/OutboxExporter.kt:93-103`; `D/outbox/ExportReceipt.kt` (`target`) | "Đánh dấu đã gửi" huỷ bản nháp trong outbox nhưng không đụng tới file `.pdpkg` đã xuất. File này thường nằm ngay trên laptop (Downloads, Desktop) và chứa toàn bộ bài đã "huỷ", chỉ được bảo vệ bằng mật khẩu chuyển giao (≥ 10 ký tự ở 5b, chưa có zxcvbn). SPEC 5.4 không nói gì về file gói sau khi đánh dấu đã gửi. | T7: người đọc được laptop sau khi người dùng đã "gửi và huỷ" vẫn lấy được gói và dò mật khẩu chuyển giao ngoại tuyến không giới hạn. Mục tiêu của mục 5 ("laptop bị lộ thì chỉ mất các bản nháp chưa gửi") không đạt với các bài gửi bằng file. | Ở bước xác nhận, nếu `receipt.target` vẫn còn (và đúng kích thước/SHA-256 lúc xuất) thì đề nghị xoá nó cùng lúc; nhắc rằng bản đã chép sang USB/Drive phải tự xoá. Ghi vào SPEC 5.4. Màn hình xuất (5c) nên gợi ý lưu thẳng ra USB. | Đã sửa — `16d2eb5`: biên nhận ghi kích thước và thời điểm sửa của gói; bước hỏi trả `packageFile` khi gói còn nguyên chỗ cũ và chưa đổi; `confirmMarkSent(deletePackage = true)` xoá nó sau khi kiểm lại; gói đã bị chuyển hay thay thì không bao giờ bị xoá. SPEC 5.4 |
| 6 | Thấp | `D/security/DesktopKeyfile.kt:64`; `S/crypto/keyfile/GuardedFileStore.kt:75-87`, `:114-117` | SPEC 6.5: `dpapi` là trường của v1, 5c định nghĩa nội dung "mà không đổi số phiên bản". Bản 5b coi `dpapi` khác `null` là `MalformedKeyfile`. Với `GuardedFileStore`, lỗi đó (và cả `UnsupportedKeyfileVersion`) nghĩa là "bản chính không đọc được" → dùng `.prev`, và mở khoá thành công thì `onUnlockSucceeded(PREVIOUS)` đổi tên `.prev` **đè lên** bản chính. | Người dùng cài 5c, bật DPAPI hoặc đổi mật khẩu (có `.prev` sót lại do crash), rồi chạy lại bản cũ hơn (cài lại bộ cài cũ). Bản cũ mở bằng `.prev` (có thể là mật khẩu cũ) và xoá mất keyfile mới. Không có `.prev` thì chỉ báo "keyfile hỏng", không có lối ra. Hiếm, nhưng là mất dữ liệu cấu hình mà người dùng không biết. | Quyết định trước khi 5c ghi `dpapi`: hoặc 5c tăng `v` lên 2 (golden v2, BREAKING CHANGE), hoặc bản 5b bỏ qua `dpapi` lạ thay vì coi là hỏng. Trong `GuardedFileStore`: không bao giờ đổi tên `.prev` đè lên một bản chính bị từ chối vì `UnsupportedKeyfileVersion` (file từ bản app mới hơn); chỉ đọc `.prev`, giữ nguyên bản chính. Thêm test. | Không sửa, để sau — chỗ sửa (không đổi tên `.prev` đè lên bản chính từ bản app mới hơn) nằm trong `GuardedFileStore`, code dùng chung với Android: theo yêu cầu phải hỏi chủ repo trước. Còn cần quyết định cho 5c: tăng `v` hay để bản cũ bỏ qua `dpapi` lạ. Ghi vào danh sách 5c (SPEC 11.1). **Đã sửa ở 5c** theo quyết định của chủ repo: giữ `v` = 1 (bản 5b chưa phát hành), không sửa `GuardedFileStore`; `7861150`: ở tầng desktop, keyfile có `v` > 1 được báo "từ bản app mới hơn", không đọc `.prev` và không đổi tên `.prev` đè lên nó. SPEC 6.5 |
| 7 | Thấp | `D/outbox/OutboxIndex.kt:17-19`; `D/security/DesktopVault.kt:38-41`; `D/outbox/OutboxExporter.kt:57` | Vệ sinh bí mật (CONVENTION §3.3, SPEC 6.6): (a) `IndexItem` giữ khoá 32 B của bản nháp nhưng không che `toString()` (các lớp khác đều đã che: `OutboxIndex`, `OutboxStore`, `DesktopSession`, `DesktopKeys.Created`). (b) `DesktopPasswordPolicy.isLongEnough` gọi `Normalizer.normalize` trên mật khẩu, tạo thêm một `String` không xoá được cho mật khẩu desktop và mật khẩu chuyển giao, ngoài bản `String` duy nhất mà SPEC 6.6 chấp nhận (ô nhập). | Hôm nay không lộ gì: `Object.toString` chỉ in mã băm. Rủi ro ở bản sau (thêm trường, đổi sang `data class`). (b) chỉ liên quan T8 (đọc RAM, ngoài phạm vi), nhưng nhân số bản sao mật khẩu trong heap. | (a) Override `toString()` = `"IndexItem(itemId=…, key=***)"`. (b) Đếm độ dài trên `Password` đã có (đếm code point từ byte UTF-8 NFC) thay vì tạo `String` NFC mới; tạo `Password` một lần rồi dùng cho cả kiểm độ dài lẫn KDF. | Sửa một phần — `5219041`: (a) `IndexItem.toString` che khoá. (b) để sau: đếm độ dài trên byte của `Password` cần thêm API công khai cho lớp `Password` của `shared` (Android cũng dùng); chỉ liên quan T8. **(b) đã sửa ở 5c** — `42aaaf5` (`Password.codePointCount()`, chỉ thêm API) và `a9ed672` (lõi desktop đếm trên `Password`, tạo `Password` một lần cho cả kiểm độ dài lẫn KDF). zxcvbn vẫn cần chuỗi đã gõ (giới hạn SPEC 6.6) |
| 8 | Thấp | `D/outbox/OutboxExporter.kt:121-141` (dòng 125) | `writeAtomically` mở `<target>.part` bằng `FileOutputStream`, tức là tạo mới **hoặc cắt cụt** file đã có, rồi xoá nó nếu lỗi. SPEC 5.4: "không bao giờ ghi đè file đã có". Chỉ `target` được kiểm, `.part` thì không. | Người dùng chọn tên `nhat-ky.pdpkg` trong thư mục đã có `nhat-ky.pdpkg.part` (của họ, hoặc của một lần xuất trước bị ngắt): file đó bị ghi đè rồi bị xoá. Không lộ dữ liệu, chỉ mất một file của người dùng. | Mở `.part` bằng `Files.newOutputStream(part, CREATE_NEW, WRITE)` và báo `TargetExists` (hoặc chọn tên `.part` ngẫu nhiên). Thêm test: `.part` có sẵn thì không bị đụng tới. | Đã sửa — `327b767`: tạo `.part` bằng `CREATE_NEW`, có sẵn thì báo `TargetExists` và không đụng tới; chỉ xoá `.part` do chính lần xuất đó tạo. SPEC 5.4 |
| 9 | Thấp (thiết kế) | `D/outbox/DraftFiles.kt:68`, `:123-126`; `D/outbox/OutboxIndex.kt` (index không ghi `revision`) | AD của file bản nháp chỉ gồm `item_id`, khoá của bản nháp không đổi suốt đời bản nháp, và `index.bin` không ghi `revision`. Một bản cũ hơn của chính `<item_id>.bin` vẫn mở được bình thường (rollback không bị phát hiện). File ảnh không bị ảnh hưởng (mỗi `att_id` chỉ có một nội dung). | Người **ghi** được thư mục dữ liệu (T7 mạnh hơn: đọc và ghi) chép lại `<item_id>.bin` cũ: người dùng thấy và xuất bản cũ; hoặc đặt lại đúng `revision` đã xuất, khiến "Đánh dấu đã gửi" huỷ bài dù người dùng đã sửa thêm sau khi xuất. Người có quyền ghi vốn đã xoá được file, nên đây là rủi ro toàn vẹn nhỏ, không phải bí mật. | Ghi nhận trong SPEC 5.3 như giới hạn đã biết. Nếu muốn chặn: ở phiên bản định dạng sau (BREAKING CHANGE, golden mới) lưu `revision` của từng bản nháp trong `index.bin` và đưa nó vào AD của file bản nháp. | Không sửa — cách chặn thật là đổi định dạng (`revision` trong `index.bin` và trong AD của file bản nháp), không làm trong lần sửa này (yêu cầu: không đổi định dạng). Người ghi được thư mục dữ liệu vốn đã xoá được file. Ghi là giới hạn đã biết trong SPEC 5.3 |
| 10 | Thấp | `DT/security/DesktopVaultTest.kt:61`, `DT/DesktopEndToEndTest.kt:62`, `DT/security/AutoLockTest.kt:28`; `DT/security/DesktopKeyfileTest.kt:135-178`; `DT/outbox/OutboxStoreTest.kt:181-215`; `DT/outbox/OutboxCrashTest.kt:162-188`; `DT/outbox/OutboxExportTest.kt:192` | Test yếu hoặc thiếu: (a) mọi test vault/E2E/AutoLock dùng executor đồng bộ, nên thứ tự khoá thật (bất đồng bộ) khi mở khoá lại ngay không được test (#1). (b) `malformed files are refused before any key derivation` và `KDF parameters outside SPEC 6_1 are refused` chỉ gọi codec, vốn không thể chạy KDF; không test nào chạy vault với keyfile hỏng hoặc tham số ngoài giới hạn mà đếm Argon2id = 0 **và** bộ đếm sai không tăng. (c) Không test nào kiểm `discard` xoá mảng khoá của bản nháp trong RAM (chỉ có test cho `close()`). (d) Test crash không quét bản rõ trong file `.tmp` còn sót sau crash; không test nào quét đĩa tìm DEK hay khoá bản nháp ở dạng rõ. (e) Mật khẩu viết cứng `"0123456789"` (xuất gói thành công) không có chú thích `// TEST FIXTURE ONLY — not a real secret` (CONVENTION §3.5, SPEC 6.7). | Tạo cảm giác đã được bảo vệ. Hôm nay code đúng ở (b), (c), (d) khi đọc (file `.tmp` chỉ chứa đúng bản mã sẽ được đổi tên), nhưng không có gì chặn hồi quy. | Thêm: test #1 với executor thật; `DesktopVaultTest` cho keyfile hỏng / `ops=11` → `KeyfileDamaged`, `argonCalls` không đổi, `attempts.json` không tăng; test `discard` xoá khoá trong RAM (qua `keyMaterial()` lấy trước khi huỷ); gọi `PlaintextScan` trong `crashEverywhere` ngay sau crash, thêm DEK và khoá bản nháp vào mẫu dò; thêm chú thích fixture. Đổi tên test codec cho đúng điều nó kiểm. | Đã sửa — `f644ea6` (test chặn hồi quy cho (b)–(e), viết sau vì hành vi vốn đúng; thử đột biến bỏ bước xoá khoá trong `discard` thì test mới fail); (a) nằm trong `ebb6752` |

### Trạng thái sau khi sửa

Các mục được sửa trên nhánh `fix/review-5b` (tạo từ `phase-5b` theo yêu cầu của chủ repo, PR vào `phase-5b`), mỗi mục
một commit. Test tái hiện viết trước và đã chạy thấy fail (lỗi lúc chạy, hoặc không biên dịch được khi cần API mới),
trừ các test chặn hồi quy của #10 cho hành vi vốn đúng. Tổng: Cao 0; Trung bình 1/1 đã sửa; Thấp: 6 đã sửa (#2, #3,
#5, #8, #10, và #7 một phần), 3 để sau (#4, #6: cần JNA và/hoặc đụng `GuardedFileStore` dùng chung với Android; #9:
cần đổi định dạng). Không đổi định dạng file nào, không tạo lại golden file nào. `.part` và bộ đếm giữ nguyên định dạng.

## Trả lời từng câu hỏi của yêu cầu review

1. **Refactor `GuardedFileStore` (Android).** Không đổi hành vi. So từng dòng `KeyfileStore` cũ với `GuardedFileStore`:
   thứ tự ghi `.tmp` → `fd.sync()` → bản chính thành `.prev` → `.tmp` thành bản chính (`ATOMIC_MOVE`) → fsync thư
   mục → đọc lại so từng byte → xoá `.prev`; giới hạn đọc `KeyfileCodec.MAX_BYTES` (64 KiB, không cấp phát theo độ
   dài khai báo); `.prev` chỉ dùng khi bản chính mất hoặc lỗi `MalformedKeyfile`/`UnsupportedKeyfileVersion`/
   `KdfParamsOutOfRange`; store không bao giờ thấy mật khẩu nên sai mật khẩu không thể dẫn tới `.prev`;
   `onUnlockSucceeded` xoá `.prev` (MAIN) hoặc đổi tên `.prev` thành bản chính (PREVIOUS). Chỉ khác chuỗi message lỗi.
   `KeyfileSource` chuyển file nhưng giữ nguyên package. **Test 1a không bị sửa**: `git diff main...phase-5b` không
   chạm `shared/src/jvmTest/**/keyfile/**` hay `androidApp/**`; `KeyfileStoreTest` vẫn 8 test, xanh. Lỗi cũ phase-1a
   #8 (nuốt lỗi fsync thư mục trên mọi nền tảng) vẫn còn nguyên (xem #4).
2. **Keyfile desktop.** Đúng (chi tiết ở phần cuối). Bộ đếm được ghi atomic **trước** Argon2id (test đọc file
   ngay trong lời gọi Argon2id thấy `{"failures":1}`; test "giết" tiến trình giữa KDF vẫn mất một lượt). File bộ
   đếm hỏng → 5 lần sai, lần chạy nào cũng khoá lại đủ từ đầu; file **bị xoá** → 0 (#3).
3. **Crypto-shredding.** Đúng ở mức file: khoá rời `index.bin` trước (atomic), mảng khoá bị xoá, rồi mới xoá file;
   file bản nháp và file ảnh dùng chung khoá đó nên cùng không giải mã được (test khôi phục file sau khi huỷ, thử mọi
   khoá còn lại và DEK). `index.bin` không có `.prev`; `.tmp` sau crash chỉ chứa index **mới** (không có khoá) và bị
   xoá ở lần mở sau. Crash giữa lúc ghi `index.bin` được test ở mọi bước. Còn hở: hai store cùng ghi khi mở khoá lại
   ngay (#1), đổi tên chưa bền khi mất điện trên Windows (#4), file `.pdpkg` còn lại sau "Đánh dấu đã gửi" (#5),
   bản cũ của `index.bin` trên SSD (đã ghi trong SPEC 5.3). Trong RAM: khoá chỉ nằm trong `ByteArray`, xoá khi huỷ và
   khi đóng; bản sao JNA không được xoá (giới hạn đã biết, phase-1a #15).
4. **AD.** File bản nháp: `"PDOI|1|<item_id>"`; file ảnh: `"PDOA|1|<item_id>|<att_id>"`. Đổi chỗ file ảnh giữa hai
   bản nháp bị phát hiện hai lần (khoá khác và AD khác); đổi chỗ hai ảnh trong cùng bản nháp (cùng khoá) bị AD chặn;
   test codec dùng **cùng khoá** với `item_id`/`att_id` khác, nên đúng là kiểm AD. Rollback bản nháp về bản cũ của chính
   nó thì không bị phát hiện (#9).
5. **Bản rõ trên đĩa.** Không có: mọi lần ghi đi qua `AtomicFiles.write` với byte đã mã hoá; gói được mã hoá ngay khi
   ghi vào `.part`; ảnh chỉ giải mã trong RAM. `PlaintextScan` duyệt đệ quy (`Files.walk`) mọi file thường dưới thư
   mục gốc, dò NFC, NFD, UTF-16 LE/BE và byte ảnh thô; test tự chứng minh nó bắt được từng dạng. Test E2E quét cả thư
   mục dữ liệu lẫn thư mục xuất gói, có cả ba mật khẩu làm mẫu dò, sau từng bước. Không quét: `.tmp` còn sót sau crash
   và khoá ở dạng rõ (#10 d). Chưa có tắt `hs_err`/heap dump (đã ghi cho 5c trong SPEC 11.1).
6. **Tự khoá.** Thứ tự lưu → đóng outbox (xoá khoá bản nháp và khoá bí mật X25519) → xoá DEK là đúng; bước lỗi không
   chặn việc xoá; bước lưu quá hạn gặp `Closed`; `close()` đồng bộ với lời gọi store nên không có lần ghi nào dùng khoá
   đã xoá; khoá trong lúc Argon2id đang chạy giữ app ở trạng thái khoá (bộ đếm "lần khoá"). **Có tranh chấp** khi mở
   khoá lại ngay (#1).
7. **`instance.lock`.** Tiến trình thứ hai (và lần lấy thứ hai trong cùng JVM) bị từ chối; khoá tự nhả khi tiến trình
   bị giết (test thật với tiến trình con). Hai tiến trình **cùng đi qua khoá** không thể cùng ghi `index.bin`; nhưng
   API không bắt buộc đi qua khoá (#2).
8. **Xuất `.pdpkg`.** Mật khẩu chuyển giao phải ≥ 10 code point sau NFC (test 9 ký tự dựng sẵn và tổ hợp bị từ chối,
   đúng 10 được nhận). Bài sửa (kể cả thêm/bỏ ảnh), chuyển về Nháp hoặc đã huỷ sau khi xuất không bị huỷ; kiểm lại
   `revision` ngay lúc huỷ trong cùng một khối `@Synchronized`; xác nhận dùng một lần và chỉ trên đúng outbox
   (`device_id`).
9. **Bí mật trong `String`/log/exception.** Không có log, `println` hay `printStackTrace`. Message exception chỉ là
   chuỗi cố định (kể cả `InvalidDraft` lấy từ luật item của 5a, vốn không chứa nội dung). Khoá luôn là `ByteArray`.
   Còn #7 (`IndexItem.toString`, bản sao `String` của mật khẩu khi kiểm độ dài).
10. **Golden file.** `backup-v1.pdbak`, `pdpkg-v1-pass.pdpkg`, `pdpkg-v1-device.pdpkg` không đổi
    (`git diff main...phase-5b --stat -- '*fixtures*'` chỉ liệt kê 4 file mới của `desktop-v1/`; `git log` của
    `shared/src/jvmTest/resources/fixtures` vẫn chỉ có hai commit 4a/5a). Công cụ sinh desktop chỉ chạy khi có
    `-PregenerateDesktopGolden`, từ chối nếu thư mục `desktop-v1` đã có, và chép bằng `overwrite = false`.
11. **Test chạy cho có / danh sách cấm 6.7.** Xem #10 và mục 14 bên dưới.

## Những gì đã kiểm tra và thấy ĐÚNG

1. **`desktop_keyfile.json` v1 (SPEC 6.5):** đúng các khoá `v, kdf{alg,ops,mem}, pass{salt,nonce,ct}, dpapi`; trường lạ
   hoặc thiếu bị từ chối (`ignoreUnknownKeys = false`, mọi trường bắt buộc, `dpapi` phải có mặt và là `null`); `v` được
   kiểm trên `JsonObject` trước khi decode (chuỗi `"1"` → `MalformedKeyfile`, `0`/`2` → `UnsupportedKeyfileVersion`);
   `alg` phải là `argon2id13`; kích thước `salt` 16, `nonce` 24, `ct` 48 kiểm qua `PassSlot`; Base64 hỏng, UTF-8 hỏng,
   JSON hỏng → `MalformedKeyfile`; tối đa 64 KiB, kiểm cả trước khi đọc (`GuardedFileStore.readLimited`) và trong codec.
   Không chạy KDF nào trong lúc đọc.
2. **Argon2id:** `KdfParams.DESKTOP` = ops 3, mem 256 MiB cho keyfile và cho gói xuất; salt 16 B mới mỗi lần bọc (thiết
   lập, đổi mật khẩu) và mỗi gói; tham số từ file đi qua `KdfParams.of` (ops ∈ [2, 10], mem ∈ [32 MiB, 1 GiB]) ngay khi
   decode, trước mọi KDF; đổi mật khẩu giữ tham số, đổi salt, giữ DEK.
3. **NFC:** mọi mật khẩu (thiết lập, mở khoá, đổi mật khẩu, tạo outbox trống, mật khẩu chuyển giao) đi qua
   `Password.fromChars` (NFC, không trim). Luật độ dài đếm code point sau NFC. Có test mật khẩu tiếng Việt dựng sẵn
   và tổ hợp mở cùng keyfile.
4. **Bọc DEK:** AD `"pd-desktop-keywrap-v1|pass"`, khác AD Android (test: mục `pass` của Android không mở được như mục
   desktop); bản bọc mới được mở thử bằng chính KEK mới và so bằng `sodium_memcmp` trước khi trả về; KEK bị xoá trong
   `finally`; DEK bị xoá trên mọi đường lỗi (`setup`, `deriveDek`, `openInto`, `outboxProblem`, `session.open` bị từ
   chối). Không có recovery key trên desktop, đúng quyết định 5b.
5. **Bộ đếm sai (SPEC 4.2, 6.5):** 5 lần → 30 s, gấp đôi, tối đa 1 giờ; không tràn số; ghi atomic trước KDF; lần bị
   từ chối vì đang khoá không được đếm và không chạy KDF (test đếm Argon2id); chỉ reset khi mật khẩu đúng; đồng hồ đơn
   điệu, khởi động lại thì khoá lại đủ từ đầu; tính vào bộ đếm: màn hình khoá, mật khẩu cũ khi đổi, tạo outbox trống;
   không ghi được bộ đếm thì không chạy KDF (lỗi I/O ném ra trước).
6. **Quy tắc `.prev` trên desktop:** test "sai mật khẩu trên bản chính đọc được không bao giờ dùng `.prev`" và "mật
   khẩu cũ trong `.prev` không mở được sau khi đổi mật khẩu" đều có và xanh; `.prev` một mình vẫn tính là có keyfile
   (bảng khởi động).
7. **Bảng khởi động (SPEC 6.5):** có/có → khoá; không/không → thiết lập; không/có → `KeyMissing`, hàm xoá từ chối khi
   còn keyfile (kể cả `.prev`); có/không → mở khoá rồi `OutboxMissing`, chỉ tạo outbox trống khi người dùng yêu cầu và
   nhập lại mật khẩu; outbox đọc được hoặc từ bản mới hơn (`NewerVersion`) không bao giờ bị thay.
8. **`index.bin` v1:** `"PDIX"` | u16 BE = 1 | nonce 24 B ngẫu nhiên mỗi lần ghi | XChaCha20-Poly1305 với DEK, AD = 6
   byte đầu + `"|pd-outbox-index-v1"`; độ dài JSON được kiểm trong giới hạn bản rõ; số byte khoá còn lại phải đúng
   32 × (1 + số item); id là UUID chữ thường, không trùng, trạng thái chỉ `draft`/`ready`, `peers` rỗng, tên máy đúng
   luật, khoá công khai 32 B; tối đa 16 MiB và 10 000 item; bộ đệm bản rõ được xoá trên mọi đường; JSON không chứa bí mật.
9. **File bản nháp và ảnh:** magic + version, secretstream (header ngẫu nhiên mỗi file, chunk 64 KiB, `TAG_FINAL`,
   không byte thừa, qua `SecretStreamCipher` chỉ trả bản rõ sau khi xác thực hết); sai khoá, sửa byte, cắt cụt, thêm
   byte → `Corrupted`; JSON giải mã xong mới parse, `item_id` trong JSON phải khớp; giới hạn kích thước file khi đọc.
10. **Thứ tự ghi chịu crash (SPEC 5.3):** tạo = file rồi index; huỷ = index rồi file; thêm ảnh = ảnh rồi bản nháp; bỏ
    ảnh = bản nháp rồi ảnh; mỗi lần ghi là `.tmp` → fsync → đổi tên; lần mở sau xoá `.tmp`, file mồ côi, ảnh không được
    liệt kê, nhưng giữ file lạ và file của bản nháp không đọc được (hiện "bị hỏng", chỉ huỷ được). Test crash ở **mọi**
    bước của 7 thao tác, kể cả ghi nửa file.
11. **Luật bản nháp = luật gói:** `save`/`newDraft` chạy `PackageWriter.checkItem` (đúng luật của reader 5a), tag được
    chuẩn hoá như điện thoại giữ; ảnh: JPEG/WebP, ≤ 32 MiB, cạnh 1–16384, ≤ 20 ảnh; ≤ 10 000 bản nháp; JSON ≤ 16 MiB.
12. **Xuất gói:** chỉ bài Sẵn sàng; không bao giờ ghi đè `target` (kiểm trước và `Files.move` không `REPLACE_EXISTING`);
    lỗi giữa chừng xoá `.part` (test với ảnh hỏng giữa lúc ghi); ảnh giải mã từng cái, `WipingInputStream` xoá khi writer
    đóng luồng, writer xoá bản sao của nó; gói đọc lại được bằng reader 5a với đúng từng trường và từng byte ảnh;
    header ghi đúng tham số KDF; biên nhận và xác nhận che `toString`.
13. **Thư mục dữ liệu (SPEC 5.5, 9.2):** `%LOCALAPPDATA%\PrivateDiary\`, từ chối `LOCALAPPDATA` thiếu/rỗng/tương đối;
    phát hiện OneDrive qua ba biến môi trường, không phân biệt hoa thường, bỏ dấu phân cách cuối, theo cả đường dẫn thật,
    không nhầm thư mục anh em có tên bắt đầu giống; câu trả lời không được lưu.
14. **Danh sách cấm SPEC 6.7:** không AES/ECB/CBC, `java.util.Random`/`kotlin.random`, `MessageDigest`, PBKDF2; nonce
    luôn ngẫu nhiên bên trong `Aead.seal`/secretstream, không có nonce cố định hay đếm tay; không có khoá, salt, nonce
    viết cứng trong code chính (golden dùng mật khẩu có chú thích fixture; xem #10 e); `contentEquals` chỉ dùng cho magic
    và JSON keyfile công khai, so bí mật dùng `secretEquals` (`sodium_memcmp`); không tự ghép encrypt-then-MAC hay
    handshake; không bắt lỗi giải mã rồi bỏ qua: `Corrupted` từ một bản nháp chỉ biến thành dòng "bị hỏng" trong danh
    sách, không dữ liệu chưa xác thực nào được dùng.
15. **Khác:** chỉ thêm `kotlinx.serialization` (có trong SPEC 2.2 cho desktop) và `kotlin("test")`; không đổi
    `verification-metadata.xml`; `UUIDv7` dùng `randombytes_buf`; không có API Android 17; ba chỗ `@Suppress` đều có
    chú thích và chỉ xoá khoá rồi ném lại hoặc giữ cho bước xoá khoá chạy tiếp.
