# Review bảo mật: Giai đoạn 4b-2 (bản sao KEK, backup thủ công, kiểm tra file backup)

- PR #49 (`phase-4b-2`, HEAD `8f3ed87`), bảy commit trên `origin/main`:
  - `d64eca6` feat(keyfile): hand out KEK copies and check them against the keyfile
  - `8927718` feat(security): keep the KEK copies for backups in settings_secure
  - `a451928` feat(backup): read the diary from Room as a backup source
  - `a360583` feat(backup): write and check a manual backup, safe against locks and kills
  - `a308172` feat(backup): add the backup screen for manual backups and file checks
  - `4992408` docs: record the phase 4b-2 decisions and the checks pending the phone
  - `8f3ed87` fix(backup): satisfy Android Lint in the backup screen and SAF access
- Ngày: 2026-12-06
- Tham chiếu: `docs/SPEC.md` (bản trên nhánh) mục 1.3, 3.2, 3.4, 4.2, 6.1–6.7, 7.1–7.4, 11.1 (kế hoạch Giai đoạn 4);
  `CLAUDE.md`; `CONVENTION.md` §3, §5; `docs/reviews/phase-4b-1.md` (phát hiện #1 được hiện thực ở PR này; lõi
  `KekCopies`, `AttachmentCipher` và writer/reader `.pdbak` đã review ở 4a/4b-1, ở đây chỉ xem cách code mới dùng chúng).
- Phạm vi: review đầy đủ theo `CONVENTION.md` §5 (khoá, mật khẩu, định dạng backup). `shared`: `KeyfileService.kt`
  (các bản sao KEK giao ra từ `create`/`openWithPassword`/`changePassword`/`resetPassword`), `KeyfileKeks.kt` (mới),
  `BackupApi.kt` + `BackupHeader.kt` (`BackupSecret.WithKeks`) và test. `androidApp`: `KekCopyKeeper`,
  `UnlockInteractor`, `OnboardingInteractor`, `KeyCrypto`, `ManualBackup` (`ManualBackup`, `VerifyBackup`),
  `BackupPorts`, `SecureSettings`, `Daos.kt` (`SecureSettingDao`, `BackupDao`), `DiaryDatabase`, `data/backup/*`,
  `di/AppModule.kt`, `ui/backup/*`, phần sửa ở `ui/settings/*`, `ui/AppNavHost.kt`, strings; test dưới
  `androidApp/src/test` và `BackupSourceInstrumentedTest.kt`; phần SPEC 7.3/7.4 và `PENDING-DEVICE.md` mà PR thêm.
- Review này không sửa file code nào. Người review (một phiên agent mới) không viết code này và không xem quá trình
  viết ra nó; phiên viết code chỉ giao phạm vi và câu hỏi, không giao kết luận.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `S/` | `shared/src/commonMain/kotlin/app/privatediary/shared/` |
| `J/` | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/` |
| `T/` | `shared/src/jvmTest/kotlin/app/privatediary/shared/` |
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |
| `AT/` | `androidApp/src/test/kotlin/app/privatediary/` |

## Lần chạy kiểm tra

- `git fetch origin phase-4b-2`. Đọc code bằng `git show origin/phase-4b-2:<path>`, `git diff origin/main...origin/phase-4b-2`
  và `git log origin/main..origin/phase-4b-2`. Không checkout nhánh, working tree không bị đụng tới.
- Không chạy Gradle (tránh ghi thư mục build vào repo). Không chạy chương trình nào ngoài repo.
- `gh pr checks 49` (một lần): `check` pass, `apk` pass trên `8f3ed87`.
- Một số kết luận dựa trên mã nguồn của thư viện và nền tảng mà review biết, chưa thử trên máy; bảng ghi rõ chỗ nào:
  - kotlinx.coroutines: `withContext` bỏ kết quả và ném `CancellationException` khi job ngoài đã bị huỷ (prompt
    cancellation). Con của `SupervisorJob` đã bị huỷ mà kết thúc bằng một exception khác vẫn đưa exception đó tới handler.
  - AOSP: `DocumentsContract.deleteDocument` ném lại `FileNotFoundException` khi tài liệu không còn
    (`ExternalStorageProvider`). Quyền URI không bền từ kết quả hộp chọn gắn với Activity nhận nó, và bị thu hồi khi
    force-stop.

## Phát hiện

Không có phát hiện mức Cao: bản sao KEK luôn được kiểm với keyfile hiện tại trước khi bọc khoá backup, `WithKeks` đúng,
không có khoá nào nằm trong `String`, log hay ViewModel. Vấn đề chính nằm ở việc báo và dọn file backup dở (dấu
`manual_backup_pending`), và ở các đường lỗi/huỷ chưa xoá khoá hoặc làm app crash.

| # | Mức độ | file:dòng | Mô tả | Kịch bản tấn công / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Trung bình | `A/domain/ManualBackup.kt:109-115`, `:65-67`, `:88-93`; `A/data/backup/AndroidBackupEngine.kt:48-58`; `AT/domain/ManualBackupTest.kt:107-124`, `:260-264` | Dấu `manual_backup_pending` vẫn được giữ sau khi tài liệu ĐÃ bị xoá, ở ba nhánh: (1) nhánh khoá (`SessionLockedException`, :112-115; cố ý, vì CSDL đã đóng); (2) nhánh huỷ coroutine (:109-111); (3) nhánh `NeedsKeys` sau `claim` (:65-67): dấu do `claim` ghi không được gỡ. Lần sau, `takeInterrupted` xoá lại URI đó. `SafBackupDocuments.delete` trả `false` khi tài liệu không còn: `deleteDocument` ném `FileNotFoundException`, bị bắt như `IOException`. Kết quả là `Interrupted(deleted = false)`. `FakeDocuments.delete` trả `true` cả khi tài liệu không tồn tại, nên test :107-124 khẳng định `deleted = true`, đúng điều mà máy thật không làm. | Đường chính "khoá giữa lúc backup" (bấm nút nguồn hoặc màn hình tự tắt trong lúc chờ một backup dài, rất dễ xảy ra) luôn kết thúc bằng `backup_interrupted_kept`: "không xoá được file dở. Hãy tự xoá file đó". Thực ra file đã bị xoá, và thông báo không nêu tên file nào. Người dùng có thể đi tìm rồi xoá nhầm một backup tốt trong cùng thư mục (cùng dạng tên `PrivateDiary-….pdbak`), tức mất dữ liệu không liên quan vì một thông báo sai. Nếu không, họ mất lòng tin vào cả thông báo thật. Bước kiểm tay `docs/PENDING-DEVICE.md:250` sẽ thất bại. Suy ra từ mã AOSP của `ExternalStorageProvider`, chưa thử trên máy; provider khác có thể khác. | (a) `BackupDocuments.delete` trả ba trạng thái (`Deleted`, `Gone`, `Failed`); `FileNotFoundException` là `Gone`, tính là đã xoá. (b) Ở nhánh huỷ và nhánh `NeedsKeys`: nếu còn mở khoá thì xoá xong gỡ dấu luôn (`NonCancellable`); nếu không, (a) lo phần còn lại. (c) Lưu tên hiển thị (`OpenableColumns.DISPLAY_NAME`, đọc lúc chọn) cùng dấu, và hiện tên đó trong mọi thông báo "hãy tự xoá". (d) Sửa fake cho giống SAF; thêm test cho từng nhánh. | Đã sửa (PR #51, f44ee7d) |
| 2 | Thấp | `A/ui/backup/BackupViewModel.kt:119-130`; `A/domain/ManualBackup.kt:88-93`; `docs/SPEC.md:862`; `docs/PENDING-DEVICE.md:252` | App không giữ quyền URI của tài liệu mà `ACTION_CREATE_DOCUMENT` trả về: không chỗ nào gọi `takePersistableUriPermission`. Theo AOSP, quyền không bền gắn với Activity nhận kết quả, và bị thu hồi khi `am force-stop` hoặc khi vuốt app khỏi màn Gần đây. Sau khi tiến trình chết, `takeInterrupted` gọi `deleteDocument`, nhận `SecurityException`, và trả `deleted = false`. | Đây đúng là kịch bản mà dấu được thiết kế để xử lý (tiến trình bị giết). SPEC 7.3 hứa "lần sau báo và xoá tài liệu", nhưng nhiều khả năng app chỉ báo được mà không xoá được. File dở mang tên giống hệt một backup thật nằm lại ở Drive hoặc Tải xuống, và thông báo không nêu tên nên khó biết file nào. Không im lặng, nhưng không làm được điều SPEC nói. Bước kiểm tay :252 nhiều khả năng thất bại. Khả năng xảy ra thấp: app phải bị giết đúng lúc đang backup. Chưa thử trên máy. | Trong `picked()`, gọi `takePersistableUriPermission(uri, READ or WRITE)` (kết quả hộp chọn có `FLAG_GRANT_PERSISTABLE_URI_PERMISSION`), và `releasePersistableUriPermission` khi backup xong hoặc đã xoá xong. Kèm tên hiển thị như #1(c). Hoặc ghi giới hạn này vào SPEC 7.3 và sửa bước :252. | Đã sửa (PR #51, f44ee7d; quyết định: giữ quyền bền tạm thời) |
| 3 | Thấp | `A/domain/ManualBackup.kt:102-106`, `:109-111`; `A/data/backup/RoomBackupSource.kt:34`; `A/data/DatabaseHolder.kt:105` | Khoá app hay huỷ coroutine không dừng phần việc blocking bên trong `withContext(io)`. `BackupWriter.write` và `BackupReader.verify` không kiểm huỷ, và `runBlocking` trong `RoomBackupSource` không gắn với job bên ngoài. Backup chỉ dừng ở truy vấn CSDL kế tiếp. Bước kiểm (verify) không đụng CSDL, nên chạy hết dù app đã khoá. `acquire()` lấy `lockGeneration` cho TỪNG truy vấn, nên nếu khoá rồi mở lại nhanh thì bước ghi cũng chạy tiếp. Xong việc, `withContext` thấy job đã bị huỷ, bỏ kết quả và ném `CancellationException`, và nhánh :109-111 xoá một backup đã ghi và kiểm đủ. | Sau khi khoá, BK, `KEK_pass` và `KEK_rec` (tương đương mật khẩu và recovery key) cùng bản rõ của từng bài và ảnh vẫn được giữ và xử lý trong RAM suốt bước kiểm (hàng chục giây với nhật ký nhiều ảnh). Điều này trái câu SPEC 7.3 "App khoá giữa chừng: CSDL đóng, backup dừng" và tinh thần của 6.6. Chỉ T8 đọc được RAM (ngoài phạm vi). Bấm Back khi đang chạy cũng vậy: backup chạy ngầm tới cuối rồi bị xoá, kèm thông báo sai ở #1. | Ghi `lockGeneration` lúc bắt đầu backup. Bọc `OutputStream`/`InputStream` (và `query` của nguồn) bằng một lớp kiểm ở mỗi lần đọc/ghi: thế hệ khoá đã đổi hoặc job không còn active thì ném `SessionLockedException`/`CancellationException`. Cân nhắc `BackHandler` hỏi lại khi đang chạy. | Đã sửa (PR #51, f44ee7d) |
| 4 | Thấp | `A/ui/backup/BackupViewModel.kt:78`, `:84-87`, `:94-99`, `:112-115`, `:126`, `:154`; `A/domain/ManualBackup.kt:64-66`, `:90-91`, `:96-99`, `:125`; `A/data/backup/AndroidBackupEngine.kt:48-58` | Các coroutine của `BackupViewModel` không có ranh giới bắt lỗi (khác `TimelineViewModel`, vốn bắt `SessionLockedException`). Các lỗi sau đều làm app crash: `SessionLockedException` từ Room khi app khoá đúng lúc một truy vấn đang chạy, `IOException` khi đọc keyfile, lỗi SQLite, và `IllegalStateException` của provider khi xoá (`delete` không bắt loại này). Lý do: ViewModel đã bị xoá nên coroutine đã bị huỷ, nhưng exception khác `CancellationException` vẫn tới handler. `settings.put(PENDING_KEY)` (:96) và `passKekFor` (:97-99) nằm ngoài `try`. | Phần lớn là các cửa sổ vài mili giây lúc khoá: crash khi app đang khoá, dữ liệu vẫn an toàn nhờ dấu. Trường hợp kéo dài: khi provider ném `IllegalStateException` lúc xoá, `takeInterrupted` (chạy trong `init`) ném trước khi gỡ dấu, nên màn "Backup & khôi phục" crash mỗi lần mở cho tới khi provider hết lỗi. Nếu `put` ở :96 lỗi (ví dụ đĩa đầy), tài liệu rỗng do hộp chọn tạo nằm lại mà không có dấu và không được báo. | Bắt lỗi ở ranh giới ViewModel (có comment), đưa về trạng thái lỗi (`Failed`/`Idle`). Đưa :96-99 vào `try` sẵn có. Ở ranh giới SAF, `delete` bắt `RuntimeException` (có comment), ít nhất là `IllegalStateException`. `takeInterrupted` gỡ dấu cả khi xoá lỗi (đã báo cho người dùng). | Đã sửa (PR #51, f44ee7d) |
| 5 | Thấp | `A/domain/KekCopyKeeper.kt:163-168`; `A/domain/ManualBackup.kt:97-100`; `A/domain/OnboardingInteractor.kt:106-109`; `A/domain/UnlockInteractor.kt:71-78`; `S/crypto/keyfile/KeyfileService.kt:101-107` | Một số đường lỗi hoặc huỷ không xoá khoá. (a) `forBackup` mở bản sao `KEK_pass` trước, rồi mới gọi `openRecovery()` (suspend, Room). Nếu ở đó gặp `SessionLockedException`, bị huỷ hay lỗi CSDL, `pass` không bao giờ được `close`. (b) KEK của mật khẩu backup riêng: `withContext(io) { passKekFor }` chạy Argon2id khoảng 1 s. App khoá trong lúc đó thì ViewModel bị xoá, `withContext` bỏ kết quả, và `PassKekCopy` không bao giờ bị xoá. Dấu đã ghi (:96) nhưng tài liệu không bị xoá. (c) Nếu `createDatabase()` ném lỗi khác `SessionLockedException`, hai bản sao không được giao cho ai (`pending` đã là `null`). (d) Nếu `session.open` ném, `passKek` không được đóng. (e) Nếu `aead.open` ném lỗi khác `AuthenticationFailed`, KEK không bị xoá (gần như không xảy ra vì keyfile đã được kiểm kích thước). | KEK có quyền ngang mật khẩu hoặc recovery key đối với keyfile và mọi backup, và nằm trong heap cho tới khi GC dọn. Chỉ T8 lợi dụng được. (b) là kịch bản có thật: khoá màn hình ngay sau khi bấm "Tạo backup" với mật khẩu riêng. | (a) `try/finally` quanh `openRecovery`. (b) Dùng mẫu `PasswordGate.runKdf` (biến `produced`, bắt `CancellationException` để xoá) và đưa vào `try` để tài liệu cũng bị xoá. (c)(d) `discardOnFailure`. (e) Bắt rộng chỉ để xoá rồi ném lại. Thêm test huỷ. | Đã sửa (PR #51, e074283, f44ee7d) |
| 6 | Thấp | `A/ui/backup/BackupViewModel.kt:82-88`, `:165-168`, `:203-204`; `docs/SPEC.md:875`, `:340` | Backup thủ công mặc định (bọc bằng bản sao) không hỏi gì khi bản sao còn khớp. "Kiểm tra file backup" nhận mật khẩu mà không tính vào bộ đếm (SPEC 7.4). Ghép lại: người cầm máy đang mở khoá (T2) tạo được, mà không cần mật khẩu, một backup bọc bằng `KEK_pass` (cùng salt và tham số với keyfile). Sau đó họ dò mật khẩu app không giới hạn ngay trong app, hoặc mang file ra ngoài để dò ngoại tuyến. | SPEC 4.2 đếm cả mật khẩu cũ ở màn đổi mật khẩu chính vì lý do này ("người cầm máy đã mở khoá dò được mật khẩu"). Dò ngoại tuyến chỉ ngang với T1 có được keyfile, và mỗi lần thử tốn một lần Argon2id 64 MiB, nên rủi ro tăng thêm ở mức vừa phải. Nhưng T2 có thêm một bản đầy đủ của nhật ký, mở được ngay khi đoán ra mật khẩu, và mật khẩu đoán được cho họ quyền vào app lâu dài. Lý do ở 7.4 ("ai có file cũng thử được ngoài app") bỏ qua việc T2 lấy được file mà không cần gì. | Chủ dự án quyết định một trong ba: (a) tính các lần thử mật khẩu ở "Kiểm tra" vào bộ đếm (ít nhất khi `kdf.salt` của file trùng salt của slot `pass` trong keyfile); (b) bắt nhập lại mật khẩu (có tính bộ đếm) trước mỗi backup thủ công; (c) ghi việc chấp nhận vào SPEC 7.3/7.4, kèm phân tích T2. | Đã sửa (PR #51, f44ee7d; quyết định (b) và (a): nhập lại mật khẩu trước mỗi backup, tính bộ đếm khi file mang salt của app) |
| 7 | Thấp | `T/backup/BackupKeksVerifyTest.kt:37-82`; `T/crypto/keyfile/KeyfileKeksTest.kt:41-131`; `AT/domain/ManualBackupTest.kt:51`, `:154`, `:162`, `:185`, `:211`, `:235`; `AT/domain/KekCopyKeeperTest.kt:36`, `:81`, `:112-113`, `:134` | Thiếu các test bắt buộc (`CLAUDE.md`: round-trip, sai khoá, dữ liệu bị sửa, bị cắt cụt) cho hai hàm giải mã mới `unwrapWithBothKeks` và `KeyfileKeks.opens`. Chưa có ca lật bit trong `wrap_pass`, `wrap_recovery` hay thân file mở bằng `WithKeks`, cũng chưa có file cắt cụt mở bằng `WithKeks`. Chưa kiểm rằng `fromPass` bị xoá khi lớp bọc thứ hai lỗi hoặc hai BK khác nhau. `KeyfileKeks` chưa có ca slot keyfile bị sửa. `ManualBackupTest` chưa có ca huỷ, ca `NeedsKeys` sau `claim`, ca tài liệu đã mất (#1). Khoá và mật khẩu viết cứng trong test thiếu dòng `// TEST FIXTURE ONLY — not a real secret` (CONVENTION §3.5, SPEC 6.7). | Đọc code thì các nhánh giải mã hiện đúng, nhưng không có gì chặn hồi quy. Các nhánh lỗi của `ManualBackup` (nơi có #1, #3, #5) hoàn toàn chưa được test. | Thêm các test trên, mỗi ca assert đúng loại lỗi (`WrongPassword`, `WrongRecoveryKey`, `Corrupted`); thêm dòng fixture. | Đã sửa (PR #51, 443853d, f44ee7d) |
| 8 | Thông tin | `J/backup/BackupHeader.kt:195-221`; `J/backup/BackupApi.kt:109-111`; `A/domain/ManualBackup.kt:103-105` | Bước kiểm ngay sau khi ghi (`WithKeks`) chứng minh hai lớp bọc mở được bằng đúng các KEK đang có trong RAM. Nó không so `kdf.salt` và tham số trong header với salt và tham số của KEK đó, trong khi mật khẩu thật chỉ mở được file khi Argon2id(mật khẩu, salt trong header) ra đúng KEK. | Hiện tại đúng: `FromKeks` ghi thẳng `pass.salt`/`pass.params`, và bản sao đã được so salt và tham số với keyfile. Nhưng một hồi quy ở chỗ ghi salt (writer hoặc `FromKeks`) sẽ lọt qua bước kiểm, tạo ra backup mà mật khẩu không mở được (recovery key vẫn mở). | Cho `WithKeks` mang thêm salt và `KdfParams` mong đợi. `unwrapWithBothKeks` so chúng với `parsed.salt`/`parsed.params` trước khi mở, khác thì ném `Corrupted`. Thêm test. | Đã sửa (PR #51, 443853d) |
| 9 | Thông tin | `A/domain/ManualBackup.kt:76`, `:88-93`, `:96`, `:107`; `A/ui/backup/BackupViewModel.kt:78`, `:126` | Dấu chỉ có một ô và được gỡ vô điều kiện. `takeInterrupted` chạy bất đồng bộ trong `init`, song song với luồng tạo backup; `claim` cũng chạy bất đồng bộ. Provider dùng đường dẫn làm document ID (`ExternalStorageProvider`: `primary:Download/<tên>`) cấp lại cùng URI khi một file cùng tên được tạo lại. | Câu hỏi "dấu cũ có thể xoá tài liệu của một lần backup thành công sau đó không": đã lần theo code, trong luồng bình thường thì không. Dấu cũ được xử lý ngay khi mở màn hình; mỗi lần `backUp` ghi đè dấu (:96) và chỉ gỡ (:107) sau khi kiểm đạt. Chỉ khi `takeInterrupted` chạy lâu hơn cả lượt chọn file (vài giây, ví dụ `deleteDocument` của một provider mạng bị treo) thì nó mới có thể xoá tài liệu mới cùng URI, hoặc gỡ mất dấu của lần backup mới. Khả năng rất thấp. | Chỉ gỡ dấu nếu giá trị vẫn là URI đó (trong một transaction). Chờ `takeInterrupted` xong mới bật nút "Tạo backup". Hoặc cho dấu mang một id ngẫu nhiên riêng của lần backup. | Đã sửa (PR #51, f44ee7d) |
| 10 | Thông tin | `A/data/backup/RoomBackupSource.kt:36-77`; `A/data/DatabaseHolder.kt:150-154` | Nguồn đọc bằng nhiều truy vấn ngắn, không có ảnh chụp nhất quán. Đây là cố ý, để lệnh khoá không phải chờ cả lần backup. Vòng dọn thùng rác hằng giờ có thể chạy song song và xoá bài hoặc ảnh giữa lúc backup. | Không tạo ra file sai: writer so số bài, tag và mẫu với manifest; ảnh thiếu ném `IOException`; rồi cả file được kiểm lại. Kết quả là `Failed`, file bị xoá và người dùng được báo. Chỉ là một lần backup thất bại khó hiểu, hiếm gặp. | Tạm dừng vòng dọn thùng rác khi backup thủ công đang chạy, hoặc ghi giới hạn này vào SPEC 7.3. | Ghi vào SPEC 7.3 (PR #51, f44ee7d) |
| 11 | Thông tin | `docs/SPEC.md:340`; `A/domain/KekCopyKeeper.kt:176-179`; `S/crypto/keyfile/KeyfileService.kt:157-169`; `A/ui/backup/VerifyBackupSection.kt:47-73`; `J/backup/BackupHeader.kt:223-229` | Các điểm nhỏ. (a) Danh sách "Tính vào bộ đếm" ở SPEC 4.2 chưa có hai chỗ mới: mật khẩu app khi thiếu bản sao, và mật khẩu app trước mật khẩu backup riêng (7.3 có ghi). (b) `KekCopyKeeper.forget()` không được gọi ở đâu. (c) `rotateRecoveryKey` xoá KEK_rec mới thay vì giao ra. Khi làm "Tạo recovery key mới" phải làm mới bản sao `KEK_rec` (SPEC 7.3); nếu không, backup sẽ hỏi lại recovery key (vẫn an toàn nhờ phép kiểm). (d) Bước nhập mật khẩu của "Kiểm tra file" không có nút Huỷ. (e) `openOr` biến `InvalidInput` (lỗi lập trình, ví dụ KEK sai độ dài) thành `WrongPassword`/`WrongRecoveryKey`. | Tài liệu lệch với code, và dễ bị quên khi làm 4b-3/4b-4. | Bổ sung SPEC 4.2. Xoá `forget()` hoặc dùng nó. Ghi chú cho phần "Tạo recovery key mới". Thêm nút Huỷ. Để `InvalidInput` đi ra như một lỗi lập trình. | Đã sửa (PR #51: (a)(d) f44ee7d, (b) e074283, (c) ghi chú SPEC 7.3, (e) 443853d) |

Tổng: Cao 0, Trung bình 1 (#1), Thấp 6 (#2–#7), Thông tin 4 (#8–#11).

### Đã kiểm tra và thấy đúng

1. **Kiểm bản sao với keyfile hiện tại (review 4b-1 #1):** `forBackup` đọc keyfile hiện tại rồi mở cả hai bản sao.
   `passCopyMatches` so `salt` (dữ liệu công khai), so `KdfParams` (`equals` so theo giá trị), rồi mở slot `pass` với AD
   `pd-keywrap-v1|pass`. `recoveryKekMatches` mở slot `recovery`. DEK lấy ra trong lúc kiểm bị xoá ngay. Bản sao không
   mở được thì coi như thiếu. Chỉ trả `Ready` khi cả hai khớp. Các cuộc đua giữa những lần ghi nền (làm mới sau khi mở
   khoá, đổi mật khẩu, mở bằng recovery key) chỉ có thể để lại một bản sao cũ, và bản cũ thì bị phát hiện rồi app hỏi
   lại mật khẩu. Không tìm thấy đường nào để một bản sao cũ hay sai bọc được BK. Giữa lúc kiểm và lúc ghi không có
   TOCTOU thực tế: backup chạy trên màn của nó, và rời màn hình là huỷ.
2. **Bộ đếm (SPEC 4.2):** `keepPassCopy` và `reauthenticate` (bước trước mật khẩu backup riêng) đều đi qua
   `PasswordGate`: tăng và ghi bộ đếm trước Argon2id, chỉ reset khi đúng, và xoá kết quả nếu bị huỷ. Recovery key không
   tính vào bộ đếm, đúng 4.2. Lần thử ở "Kiểm tra file" không tính, đúng 7.4 (xem #6).
3. **Người mượn máy (T2):** không tạo được bản sao, vì cần mật khẩu (qua bộ đếm) hoặc recovery key mở được keyfile
   hiện tại. Không xuất được nhật ký dưới mật khẩu của chính họ: mật khẩu riêng cần `Reauthenticated` dùng một lần,
   được `require` và tiêu trước mọi việc. Xem #6 về việc dò mật khẩu.
4. **Giao khoá ở `KeyfileService`:** `create` xoá mọi thứ khi lỗi (`finally`). `openWithPassword` chạy Argon2id một lần
   và xoá KEK khi sai mật khẩu. `unlockWithPassword` đóng bản sao. `Rewrapped.close` xoá cả hai KEK. `wrapPass` và
   `wrapRecovery` xoá KEK khi lỗi. `resetPassword` xoá `KEK_rec` khi lỗi. KDoc ghi rõ ai sở hữu khoá. Không có lần đóng
   hai lần nào (onboarding gán `pending = null` trước khi giao; `keepPass` dùng `use`), nên không có KEK toàn số 0
   (review 4b-1 #2).
5. **`UnlockInteractor`:** nhánh `Interrupted` đóng bản sao. `discardOpened` chạy khi cổng lỗi hoặc bị huỷ. Nhánh
   recovery gọi `reset.close()` cả khi bị huỷ (bắt `Throwable` quanh `withContext`). Đổi mật khẩu: `Rewrapped::close`
   chạy khi cổng huỷ kết quả và khi ghi keyfile lỗi.
6. **Ghi nền ở `KekCopyKeeper`:** dùng scope `SupervisorJob` toàn app (không phải `GlobalScope`), không bao giờ bị huỷ.
   Khoá được xoá bằng `use`/`finally` ở mọi đường. `bestEffort` ném lại `CancellationException`. Việc niêm phong chạy
   bên trong `session.withDek` (DEK không bị chép ra ngoài). App đã khoá thì không lưu gì (có test).
7. **`BackupSecret.WithKeks`:** cả hai lớp bọc đều được mở. Hai BK được so bằng `secretEquals` (`sodium_memcmp`). Bản
   thứ hai luôn bị xoá; bản thứ nhất bị xoá khi hai bản khác nhau hoặc khi lớp thứ hai lỗi. Lỗi được báo đúng loại
   (`WrongPassword`, `WrongRecoveryKey`, `Corrupted`). Header được parse và kiểm kích thước trước khi mở. App chỉ báo
   `Done` sau khi đã kiểm cả file (`TAG_FINAL`, SHA-256 của ảnh), nên không dùng dữ liệu chưa xác thực. Khoá đưa vào
   không bị xoá hay giữ lại (có ghi và có test).
8. **Phía ghi:** `FromKeks` từ chối khoá toàn số 0. BK là khoá ngẫu nhiên mới cho mỗi backup và được xoá sau khi dùng.
   Dấu chỉ chứa URI, lưu trong `settings_secure` (bên trong CSDL mã hoá).
9. **Luồng backup thủ công:** việc kiểm đọc lại từ chính tài liệu, không từ bộ nhớ. Dấu chỉ được gỡ sau khi kiểm đạt.
   Lỗi ghi, lỗi kiểm và lỗi provider khi mở luồng đều dẫn tới xoá file và báo `Failed(deleted)`. Lỗi trong bước ghi khi
   app khoá được xử lý: tài liệu bị xoá, dấu giữ lại. `claim`/`abandon` che được khoảng thời gian nhập mật khẩu riêng.
   Giới hạn đã biết ở SPEC 7.3 khớp với code: kết quả hộp chọn bị bỏ khi màn hình đã bị gỡ khỏi back stack. Một dấu cũ
   không thể xoá tài liệu của lần backup thành công sau đó, trừ cuộc đua ở #9.
10. **`RoomBackupSource`:** mỗi lần đọc là một truy vấn ngắn qua `withDb`, nên lệnh khoá chờ tối đa một truy vấn.
    `SessionLockedException` truyền thẳng qua writer, không bị bọc. Phân trang theo `id` (keyset, thứ tự ổn định, không
    dùng `OFFSET`). Thứ tự ảnh (bài, `position`, `id`) giống manifest. Đường dẫn ảnh qua regex `SAFE_NAME`; kích thước
    được kiểm trước `readBytes`. `file_key` bị xoá trong `finally`. Bản rõ của ảnh bị xoá khi đóng `WipingInputStream`;
    writer đóng bằng `use` và xoá bản chép của nó.
11. **Vệ sinh bí mật:** `BackupKeks.Ready`, `Rewrapped`, `WithKeks` và `PassKekCopy` che `toString`. ViewModel không giữ
    mật khẩu hay khoá: `Password` được chuyển qua rồi đóng bằng `use`; `TextFieldState` bị xoá ngay sau khi gửi; dùng
    `remember`, không dùng `rememberSaveable`. Recovery key chỉ là `String` ở chỗ Compose bắt buộc (SPEC 6.6 chấp nhận).
    Mật khẩu riêng qua `newPasswordForm` (luật mật khẩu và ô nhập lại), Argon2id với salt mới và tham số của máy, và
    được đóng sau khi backup xong.
12. **Quy tắc dự án:** chỉ dùng libsodium qua `shared` (`Aead`, `Kdf`, `Argon2id`, `secretEquals`). Không thêm thư viện.
    Không dùng API Android 17 (`DocumentsContract`, `ContentResolver` có từ API 19). Không có `!!`, `Log` hay `println`.
    Mọi catch rộng đều có comment (`ManualBackup.kt:116`, `bestEffort`, các chỗ bắt chỉ để xoá rồi ném lại). API công
    khai mới trong `shared` có KDoc về quyền sở hữu khoá. CI `check` và `apk` xanh trên `8f3ed87`.
