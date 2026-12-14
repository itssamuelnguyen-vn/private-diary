# Review bảo mật: Giai đoạn 4b-3 và 4b-4 (khôi phục Gộp/Thay thế; backup tự động sau khi khoá, xoay vòng)

- PR #52 (`phase-4b-3`, merge `83677b2` trên `main`), ba commit:
  - `da5874f` feat(backup): restore a backup by merge or replace in one transaction
  - `189638f` feat(backup): add the restore screen, from settings, onboarding and the key-missing screen
  - `deeb727` test(backup): check restores on the phone and record the 4b-3 decisions
- PR #53 (`phase-4b-4`, merge `c2fd821` trên `main`), bốn commit:
  - `7a9287a` build(deps): add WorkManager for the automatic backup, without its permissions
  - `5fb1052` feat(backup): back up automatically right after a lock, with a 60 s temporary DEK
  - `33fee1c` feat(backup): add the automatic backup settings and the last backup line
  - `7d08d16` test(backup): check the temporary-DEK environment on the phone and record 4b-4
- Ngày: 2026-12-08
- Tham chiếu: `docs/SPEC.md` (bản trên `main` tại `c2fd821`) mục 1.3, 3.2, 3.4, 3.5, 4.2, 6.1–6.7, 7.1–7.5 (nhất là
  phần "Hiện thực 4b-4" ở 7.3 và "Hiện thực 4b-3" ở 7.5 mà hai PR thêm), 9.1, 10.1, 11.1 (kế hoạch Giai đoạn 4);
  `CLAUDE.md`; `CONVENTION.md` §3, §4, §5; `docs/reviews/phase-4b-1.md`, `docs/reviews/phase-4b-2.md` (lõi `KekCopies`,
  `AttachmentCipher`, writer/reader `.pdbak`, `KekCopyKeeper.forBackup` đã review ở đó; ở đây chỉ xem cách code mới dùng
  chúng).
- Phạm vi: review gộp theo `CONVENTION.md` §5 (khôi phục và xoá dữ liệu; khoá DEK tạm). Diff `git diff 1f806f1 c2fd821`
  (47 file). `androidApp`: `Restore`, `RestorePorts`, `RestoreSink`, `SessionGuard` (tách ra từ `ManualBackup`),
  `BackupPasswordTries`, `AutoBackup` (`AutoBackupConfig`, `TempDekVault`, `AutoBackupTrigger`), `AutoBackupRunner`,
  `AutoBackupSetup`, phần sửa ở `ManualBackup`, `OnboardingInteractor`, `SessionManager` (`addHandOffStep`),
  `DatabaseHolder`/`OpenDatabase` (dọn ảnh mồ côi), `data/backup/*` (`AttachmentFiles.write`, `AttachmentSweep`,
  `RoomRestoreStore`, `AndroidRestoreReader`, `AutoBackupAndroid`), `di/AppModule.kt`, `PrivateDiaryApp`,
  `AndroidManifest.xml`, `ui/backup/*` (khôi phục, backup tự động), `ui/onboarding/*`, `ui/settings/SettingsScreen.kt`,
  `ui/AppNavHost.kt`; test dưới `androidApp/src/test` và `androidApp/src/androidTest`; phần SPEC 7.3/7.5 và
  `PENDING-DEVICE.md` mà PR thêm.
- Review này không sửa file nào trong repo. Người review là một phiên agent mới, không viết code này và không xem quá
  trình viết ra nó; phiên giao việc chỉ giao phạm vi và danh sách điều cần tìm, không giao kết luận.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `S/` | `shared/src/commonMain/kotlin/app/privatediary/shared/` |
| `J/` | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/` |
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |
| `AT/` | `androidApp/src/test/kotlin/app/privatediary/` |
| `AI/` | `androidApp/src/androidTest/kotlin/app/privatediary/` |

## Lần chạy kiểm tra

- `main` đã checkout và sạch. Đọc code bằng `git log 1f806f1..c2fd821`, `git diff 1f806f1 c2fd821` và đọc file trong
  working tree. Không checkout, không commit, working tree không bị đụng tới.
- Không chạy Gradle (tránh ghi thư mục build vào repo), không chạy test, không chạy chương trình nào ngoài repo (kể cả
  `gh`; review không xem kết quả CI của hai PR).
- Một số kết luận dựa trên hành vi của nền tảng và thư viện mà review biết, chưa thử trên máy; bảng ghi rõ chỗ nào:
  - Android: `ScheduledThreadPoolExecutor` đo thời gian bằng `System.nanoTime()`, tức `CLOCK_MONOTONIC`, không chạy
    khi CPU ngủ sâu (suspend); `SystemClock.elapsedRealtime()` thì có chạy. JobScheduler giữ wakelock cho app **trong
    lúc** job chạy, không giữ trước khi job bắt đầu.
  - AOSP: `DocumentsContract.deleteDocument` trên URI của một cây đã trả quyền ném `SecurityException`.
    `ExternalStorageProvider` dùng đường dẫn làm document ID.
  - WorkManager 2.x: manifest của thư viện khai báo `SystemJobService` (`exported="true"`, quyền `BIND_JOB_SERVICE`) và
    `DiagnosticsReceiver` (`exported="true"`, quyền `DUMP`); CSDL `androidx.work.workdb` là SQLite thường trong
    `no_backup`.

## Phát hiện

Không có phát hiện mức Cao: khôi phục thật sự nằm trong một transaction (lỗi, khoá, huỷ hay tiến trình chết đều không để
lại nhật ký dở), ảnh được mã hoá bằng khoá mới trước khi chạm đĩa, DEK tạm không bao giờ vào dữ liệu của WorkManager hay
lên đĩa, và mọi đường thoát của `AutoBackupRunner` đều xoá DEK. Hai vấn đề chính: (1) phần ghi sổ sau khi backup tự
động đã kiểm xong nằm trong khối "lỗi thì xoá tài liệu", nên một lần hết hạn/huỷ đúng lúc đó xoá mất backup tốt (và có
thể cả bản cũ) trong khi app ghi "lần backup gần nhất: vừa xong"; (2) bộ hẹn giờ xoá DEK tạm đếm theo đồng hồ không chạy
khi máy ngủ, nên "hạn chót cứng 60 giây" không cứng khi job không chạy ngay.

| # | Mức độ | file:dòng | Mô tả | Kịch bản tấn công / hậu quả | Cách sửa đề xuất |
|---|---|---|---|---|---|
| 1 | Trung bình | `A/domain/AutoBackupRunner.kt:125-144`, `:157-166`, `:169-177`; `A/domain/ManualBackup.kt:143-146`, `:119-120` | Sau khi đổi tên xong (`:136`), `succeeded()` (`:138`) vẫn nằm **trong** `try`, mà `catch (Throwable)` ở `:140-141` xoá `document`, lúc này là URI của bản backup chính thức đã kiểm đủ. `succeeded` ghi lần lượt `AUTO_DOCS` (`:160`), `AUTO_LAST` (`:161`), `LAST_BACKUP` (`:162`), rồi `rotate` xoá các bản cũ (`:173`) và ghi lại `AUTO_DOCS` (`:176`). Mỗi lần ghi `env.settings` ném `SessionLockedException` khi bộ hẹn giờ đã `expire()` phiên, và ném `CancellationException` khi WorkManager dừng worker. Lỗi xảy ra sau `:162` thì `LAST_BACKUP`/`AUTO_LAST` đã ghi "vừa xong" mà tài liệu bị xoá; `failed()` (`:187-193`) không ghi được lỗi vì phiên đã hết hạn. Lỗi xảy ra trong `rotate` sau khi đã xoá vài bản cũ thì cả bản cũ lẫn bản mới đều mất. Cùng gốc ở backup thủ công (mới ở PR #53): sau `clearMarker` (`:144`), nếu app khoá đúng lúc `settings.put(LAST_BACKUP)` (`:145`) thì `SessionLockedException` đi vào `:119-120`, và `abandonAfter` xoá bản backup vừa kiểm đạt. Không có test nào cho lỗi ở bước ghi sổ. | Nhật ký gần sát 60 giây (đúng trường hợp SPEC 7.3 gọi là "giới hạn đã biết") hoặc nhà cung cấp mạng làm `delete` chậm trong lúc xoay vòng: hạn chót rơi vào vài mili giây ghi sổ. Kết quả: trang Cài đặt hiện "Lần backup gần nhất: hôm nay", nhắc 14 ngày tắt, `isDue` trả false trong cả một chu kỳ (một ngày hoặc một tuần), trong khi thư mục không có bản mới nào và có thể đã mất thêm bản cũ nhất. Lỗi INTERRUPTED chỉ được báo ở lần chạy kế tiếp (vì `AUTO_PENDING` còn), tức sau cả chu kỳ đó. Người dùng tin mình có backup trong khi không có: đó là đúng tình huống tệ nhất của một tính năng backup. Khả năng xảy ra thấp, nhưng hậu quả là mất dữ liệu âm thầm nếu máy hỏng trong chu kỳ đó. | Ranh giới rõ: sau khi đã đổi tên (hoặc kiểm đạt với tên chính), tài liệu **không bao giờ** bị xoá nữa. Đặt `document = null` (hoặc một cờ `kept = true`) ngay sau `:136`, trước `succeeded`. Ghi `AUTO_DOCS` trước, rồi mới `AUTO_LAST`/`LAST_BACKUP`; xoay vòng chạy sau cùng, ngoài khối xoá, và mỗi lần xoá một bản cũ thì ghi lại danh sách ngay. Ghi sổ lỗi thì bản backup vẫn còn; lần chạy sau đối chiếu `AUTO_PENDING`/`AUTO_DOCS`. Với backup thủ công: đưa `settings.put(LAST_BACKUP)` vào `try` riêng, lỗi thì bỏ qua (bản backup đã kiểm đạt). Thêm test: hết hạn/huỷ ở từng lần ghi của `succeeded` và giữa hai lần xoá của `rotate`. |
| 2 | Trung bình | `A/domain/AutoBackup.kt:101-121`, `:132-135`; `A/data/backup/AutoBackupAndroid.kt:131-140`, `:147-155`; `A/di/AppModule.kt:139`; `androidApp/src/main/AndroidManifest.xml:17-19`; `docs/SPEC.md:899-901`, `:913-915` | `TempDekVault` dựa vào `ThreadWatchdog` (một `ScheduledThreadPoolExecutor`) để xoá DEK đúng lúc hết hạn nếu chưa ai lấy. Bộ hẹn giờ này đếm theo `System.nanoTime()`, không chạy khi CPU ngủ sâu, trong khi hạn chót (`deadlineElapsedMs`) đo bằng `elapsedRealtime` (có chạy). App đã gỡ `WAKE_LOCK`, nên giữa lúc giao DEK và lúc job bắt đầu không có gì giữ máy thức. Nếu job không chạy ngay (Android 10–11, minSdk 29: job thường; Android 12+: hết quota expedited thì `RUN_AS_NON_EXPEDITED_WORK_REQUEST`; bucket standby; Doze), máy ngủ sau khi tắt màn hình (chính là lúc khoá) và bản chép DEK nằm trong heap cho tới khi máy thức đủ 60 giây cộng dồn hoặc job chạy. Có thể là nhiều giờ. `take()` vẫn từ chối dùng DEK quá hạn, nên không có backup sai; vấn đề là thời gian sống của khoá. Suy ra từ hành vi đồng hồ của Android, chưa thử trên máy; `AutoBackupEnvironmentInstrumentedTest` không thử trường hợp máy ngủ. | "Hạn chót cứng 60 giây" là bổ sung an toàn 1 của kế hoạch 4b, và SPEC 7.3 ghi giới hạn đã biết là "tối đa 60 giây". Thực tế DEK (khoá mở toàn bộ CSDL, ảnh và mọi bản sao KEK) có thể nằm ngoài phiên đã khoá hàng giờ trên một máy đang khoá màn hình. Chỉ T8 (đọc RAM: máy root, mã độc cấp hệ thống, tấn công vật lý vào RAM của máy đang khoá) lợi dụng được, nên ngoài phạm vi; nhưng đây là đúng cửa sổ mà bổ sung an toàn này hứa đóng lại, và SPEC (dòng "Android dưới 12… không làm gì") ngầm giả định DEK đã bị xoá ở giây 60. | Không giao DEK khi không chắc job chạy ngay: chạy backup trực tiếp trong tiến trình (một coroutine trong scope toàn app, bắt đầu ngay ở bước giao) và chỉ dùng job expedited để giữ tiến trình; hoặc chỉ giao khi `SDK_INT >= 31` và job thật sự được nhận là expedited. Nếu giữ thiết kế hiện tại: giữ một partial wakelock có timeout 60 s từ lúc giao tới lúc `take()` (cần lại `WAKE_LOCK`, chủ dự án quyết định), hoặc ghi rõ giới hạn này vào SPEC 7.3 thay cho câu "tối đa 60 giây". Thêm bước kiểm tay: khoá màn hình khi hết quota expedited, xem bản chép bị xoá lúc nào. |
| 3 | Thấp | `A/domain/AutoBackupRunner.kt:169-177`; `A/domain/AutoBackupSetup.kt:226-244`; `A/data/backup/AndroidBackupEngine.kt:77-85`; `AT/domain/AutoBackupTest.kt:136-145` | Xoay vòng dừng hẳn (`break`, `:173`) ở bản cũ nhất không xoá được. `disable()` trả quyền của cây nhưng không xoá `AUTO_DOCS`; `enable()` cũng không. Bật lại với **thư mục khác**: các URI của thư mục cũ vẫn đứng đầu danh sách, `deleteDocument` ném `SecurityException` (quyền đã trả), `delete` trả `FAILED`, và từ đó không bản nào bị xoá nữa. Một bản cũ bị khoá vĩnh viễn (provider từ chối xoá) cũng gây ra điều này. Test `:136-145` khẳng định đúng hành vi dừng này. | Thư mục backup mới phình thêm một file mỗi ngày, không giới hạn, trái "giữ N bản gần nhất" của SPEC 7.3; trên bộ nhớ máy có thể làm đầy đĩa và làm hỏng các lần ghi khác (kể cả CSDL). Không lộ dữ liệu; không có lỗi nào báo cho người dùng. | Bỏ qua bản không xoá được và xét tiếp các bản sau (vẫn giữ nó trong danh sách, nhưng không tính vào N). Khi bật với một cây khác, bỏ khỏi `AUTO_DOCS` các URI không thuộc cây hiện tại (hoặc lưu danh sách theo từng cây). Thêm test "tắt, bật thư mục khác, xoay vòng vẫn chạy". |
| 4 | Thấp | `A/domain/AutoBackup.kt:185-189`; `A/domain/AutoBackupRunner.kt:104-107`, `:143`, `:187-193` | `isDue` chỉ xét cấu hình và `AUTO_LAST`. Lỗi kéo dài (`KEYS_NEEDED`: bản sao khoá cũ cho tới khi người dùng nhập lại mật khẩu; `FOLDER`: quyền bị thu hồi, thẻ nhớ bị rút; nhật ký luôn quá 60 giây) không làm `AUTO_LAST` thay đổi, nên **mỗi** lần khoá (tắt màn hình, rời app) đều chép DEK ra ngoài phiên và xếp một job chắc chắn thất bại; với `FOLDER` và nhật ký lớn thì còn tạo rồi xoá một tài liệu mỗi lần. | Số lần DEK nằm ngoài phiên tăng từ "một lần mỗi chu kỳ" lên "mỗi lần khoá", mà không đổi lại được backup nào; cộng với #2, cửa sổ T8 lớn hơn nhiều so với SPEC mô tả. Ngoài ra tốn pin và ghi/xoá file liên tục. | Khi lần chạy trước lỗi vì `KEYS_NEEDED` hoặc `FOLDER`, không giao DEK nữa cho tới khi người dùng xử lý (nhập lại mật khẩu, chọn lại thư mục) hoặc giãn cách (backoff theo `AUTO_ERROR`). Ghi quy tắc vào SPEC 7.3. |
| 5 | Thấp | `A/domain/AutoBackupRunner.kt:105`, `:129-137`; `A/data/backup/AutoBackupAndroid.kt:112-116` | Hạn chót chỉ được kiểm ở mỗi lần đọc/ghi tài liệu và bằng `expire()` (khoá phiên, xoá DEK). `BackupKeks.Ready` (bản rõ `KEK_pass`, `KEK_rec`) và BK chỉ được xoá khi `write` trả về (`keks.use`). Nếu một lời gọi của provider bị treo (`openOutput`, `write`, `openInput`, `rename` của provider mạng), `check()` không được gọi, và hai KEK nằm trong heap cho tới khi lời gọi trả về, có thể quá 60 giây rất lâu. `KEK_pass` cộng với `keyfile.json` trên đĩa mở được DEK, nên về hiệu lực đây là DEK sống quá hạn. | Chỉ T8. Hạn chót của SPEC 7.3 chỉ nói về DEK, nhưng KEK có quyền ngang DEK (SPEC 7.3 "Hệ quả đã chấp nhận"). Khả năng thấp (provider treo). | Cho `expire()` xoá luôn các khoá mà lần chạy đang giữ: đăng ký `BackupKeks.Ready` (và BK) với môi trường, để bộ hẹn giờ gọi `close()` của chúng (writer phải chịu được khoá bị xoá giữa chừng: chỉ làm bản backup hỏng, và bước kiểm sẽ bắt). Hoặc ghi giới hạn vào SPEC 7.3. |
| 6 | Thấp | `A/domain/Restore.kt:93-97`, `:113-121`; `A/domain/BackupPasswordTries.kt:244`, `:257-263` | Lượt 1 của khôi phục (`reader.open`, giải mã và kiểm toàn bộ file) đọc tài liệu **không** qua `GuardedInput`/`SessionGuard`, khác lượt 2 và khác backup thủ công (review 4b-2 #3). App khoá giữa lượt 1: listener khoá gọi `discard()` (lúc đó chưa có gì), còn lượt 1 chạy tiếp tới hết file. Sau đó `ready()` gặp `SessionLockedException` ở `diaryIsEmpty()` và đóng BK; nếu người dùng đã mở khoá lại kịp thì BK được giữ lại trong `pending` dù đã có một lần khoá giữa chừng (ViewModel đã bị xoá nên thực tế coroutine bị huỷ và BK bị đóng). | Sau khi khoá, BK cùng bản rõ của từng bài và từng ảnh (tới 32 MiB mỗi ảnh) vẫn được giải mã trong RAM tới hết file: hàng chục giây với backup lớn. Trái câu SPEC 7.5 "app khoá hay rời màn hình thì BK bị xoá" theo tinh thần 6.6. Chỉ T8. | Dùng `SessionGuard` (lấy thế hệ khoá lúc bắt đầu `open`) và bọc luồng của lượt 1 bằng `GuardedInput`, như lượt 2. Thêm test "khoá giữa lượt 1". |
| 7 | Thấp | `A/domain/RestoreSink.kt:67-69`, `:122-124`; `A/data/backup/RoomRestoreStore.kt:125-132`; `A/data/OpenDatabase.kt` (`close`, chờ tối đa `CLOSE_WAIT_MS`) | Lượt 2 chỉ dừng ở `checkpoint()` trước mỗi lần ghi và ở mỗi lần đọc tài liệu. Một số bước đơn lẻ có thể dài hơn 2 giây chờ của bước đóng CSDL lúc khoá: `clearDiary()` (một `DELETE FROM entries` kèm trigger FTS5 và cascade trên nhật ký vài nghìn bài), mã hoá và ghi một ảnh 32 MiB trên máy yếu. Khi đó CSDL bị đóng trong lúc transaction ghi còn mở: đúng tình huống SPEC 6.6 mô tả ("kết nối của nó không bao giờ được trả lại… lần mở khoá sau gặp `database is locked`"). Chưa đo trên máy; không chắc 2 giây bị vượt trên máy thật. | Không mất dữ liệu (SQLite rollback khi đóng kết nối), nhưng app có thể không mở được nhật ký ở lần mở khoá kế tiếp cho tới khi tiến trình khởi động lại; người dùng tưởng khôi phục làm hỏng nhật ký. | Đo trên điện thoại với nhật ký lớn (thêm vào `PENDING-DEVICE.md`). Nếu vượt: cho phép transaction khôi phục được chờ lâu hơn (bước đóng chờ riêng tới khi khôi phục rollback xong, có giới hạn), hoặc xoá theo lô có `checkpoint()` giữa các lô. |
| 8 | Thấp | `AT/domain/AutoBackupTest.kt:41`; `AT/domain/RestoreTest.kt:61`, `:63`; `AT/ui/backup/RestoreScreenTest.kt:68`, `:73`; `AT/domain/RestoreFakes.kt:156`, `:212`; `A/data/backup/AttachmentFiles.kt:36-57` | Thiếu test và dòng fixture. (a) Không có test cho các nhánh lỗi ở #1 (ghi sổ, xoay vòng giữa chừng), #3 (đổi thư mục), #6 (khoá giữa lượt 1). (b) `AttachmentFiles.write`, điểm mã hoá mới, chỉ có round-trip gián tiếp trong test trên máy (`AI/data/RestoreInstrumentedTest.kt`); chưa có test cho nhánh lỗi (khoá bị xoá khi ghi lỗi, file dở bị xoá) và chưa có ca sai khoá/sai `id`/sửa/cắt cụt ở mức `AttachmentFiles` (lõi `AttachmentCipher` đã có ở `shared`). (c) Khoá và mật khẩu viết cứng trong các test trên thiếu dòng `// TEST FIXTURE ONLY — not a real secret` (`CONVENTION.md` §3.5, SPEC 6.7); dòng ở `AutoBackupTest.kt:297` và `RestoreFakes.kt:240` chỉ che phần bên dưới chúng. | Không chặn được hồi quy ở đúng các nhánh có lỗi của review này. | Thêm các test trên; thêm dòng fixture. |
| 9 | Thông tin | `A/ui/AppNavHost.kt:343-353`; `A/ui/backup/RestoreScreen.kt` (`Choose`, `ReplaceChoice`) | Khôi phục (Gộp và Thay thế) chỉ cần phiên đang mở khoá, không cần nhập lại mật khẩu app. Người cầm máy đang mở khoá (T2) dùng backup do chính họ tạo trên máy khác (mật khẩu của họ, không tính bộ đếm) để Thay thế toàn bộ nhật ký, hoặc Gộp bài giả vào nhật ký. | Đúng SPEC 7.5 (chỉ cần gõ `THAY THẾ`), và T2 vốn đã xoá vĩnh viễn được qua thùng rác (SPEC 4.11) và viết bài được, nên không mở thêm năng lực mới. Ghi lại vì khác hướng của 4b-2 #6 (nhập lại mật khẩu trước thao tác quan trọng). | Chủ dự án quyết định: giữ như SPEC, hoặc bắt nhập lại mật khẩu app (tính bộ đếm) trước khi Thay thế. |
| 10 | Thông tin | `A/domain/AutoBackupRunner.kt:126-128`, `:136`, `:148-153` | (a) Tài liệu `.tmp` được tạo (`:126`) trước khi ghi dấu `AUTO_PENDING` (`:128`): tiến trình chết giữa hai bước để lại file rỗng không ai biết. (b) Sau khi đổi tên, `AUTO_PENDING` vẫn là URI `.tmp` cũ; chết trước `succeeded` thì lần sau xoá một URI không còn (GONE), còn bản chính thức nằm ngoài `AUTO_DOCS`, không bao giờ bị xoay vòng. (c) Khi provider không đổi tên được, kết quả `delete` của `.tmp` (`:151`) bị bỏ qua. | File rỗng hoặc bản backup hợp lệ dư trong thư mục; không lộ dữ liệu (nội dung đã mã hoá), không báo nhầm. Cửa sổ rất nhỏ. | Ghi dấu trước khi tạo (dấu mang tên định tạo, rồi URI), cập nhật dấu thành URI mới ngay sau khi đổi tên; hoặc ghi nhận giới hạn vào SPEC 7.3. |
| 11 | Thông tin | `A/domain/AutoBackupRunner.kt:169-177`; `A/domain/AutoBackup.kt:57-58` | Xoay vòng xoá theo URI đã lưu. Với provider dùng đường dẫn làm document ID (`ExternalStorageProvider`), nếu người dùng xoá một bản tự động rồi sau đó đặt vào thư mục một file khác **cùng tên** (ví dụ chép lại từ máy tính, hoặc một backup thủ công cùng định dạng tên), URI cũ trỏ vào file mới và xoay vòng xoá nó. | Trái câu "không bao giờ đụng file khác trong thư mục" của SPEC 7.3 trong một kịch bản hiếm. Hậu quả nhỏ (thường là một bản backup cùng tên). | Trước khi xoá, so `COLUMN_LAST_MODIFIED`/kích thước với giá trị lưu lúc tạo; hoặc ghi giới hạn này vào SPEC 7.3. |
| 12 | Thông tin | `androidApp/src/main/AndroidManifest.xml`; `androidApp/build.gradle.kts:144-215`; `docs/SPEC.md:1072`, mục 3.5 | (a) WorkManager thêm vào manifest đã merge `SystemJobService` (`exported="true"`, quyền `BIND_JOB_SERVICE`) và `DiagnosticsReceiver` (`exported="true"`, quyền `DUMP`). App khác không gọi được, nhưng trái nghĩa đen của SPEC 9.1 "không có Service, Receiver nào được export" (cùng loại với review phase-1b #12); tác vụ `verify*Permissions` chỉ kiểm quyền, không kiểm thành phần exported. (b) `androidx.work.workdb` (SQLite thường, ngoài CSDL mã hoá) ghi thời điểm xếp mỗi job, tức thời điểm các lần khoá đến hạn backup: siêu dữ liệu nằm ngoài danh sách SPEC 3.5. Theo hiểu biết về thư viện, chưa xem manifest đã merge. | Không có đường tấn công thực tế với (a); (b) chỉ lộ mốc thời gian dùng app cho T1 đọc được file của app. | Ghi ngoại lệ vào SPEC 9.1 và 3.5 (hoặc `tools:node="remove"` cho `DiagnosticsReceiver`); mở rộng kiểm tra manifest để fail khi có thành phần exported ngoài danh sách cho phép. |
| 13 | Thông tin | `docs/SPEC.md:340`; `A/data/backup/AutoBackupAndroid.kt:77-82`, `:96`; `A/domain/AutoBackup.kt:163-170`; `A/domain/AutoBackupSetup.kt:226-244`; `A/domain/RestoreSink.kt:122`; `A/ui/backup/RestoreScreen.kt` (`Choose`, `diaryEmpty`) | Các điểm nhỏ. (a) Danh sách "Tính vào bộ đếm" ở SPEC 4.2 chưa có hai chỗ mới: mật khẩu file khi khôi phục (file mang salt của app) và mật khẩu app khi bật backup tự động (7.3, 7.5 có ghi). (b) KDoc của `AndroidAutoBackupEnvironments` ghi "nothing written except settings_secure", nhưng `DatabaseHolder` của môi trường vẫn chạy vòng dọn thùng rác khi mở (ghi `DELETE FROM entries`). (c) `checkDue` bắt `Exception`, nên nuốt cả `CancellationException` khi bước save bị cắt ở 2 giây (vô hại vì kết quả là `due = false`, nhưng trái `CONVENTION.md` §3.2). (d) `enable()` giữ quyền bền của cây trước khi ghi cấu hình: ghi lỗi thì quyền không bao giờ được trả; cấu hình hỏng (`decode` trả null) thì `disable()` cũng không trả quyền. (e) `data.readBytes()` tạo bộ đệm trung gian chứa bản rõ của ảnh mà không xoá (chỉ trong heap, không ra đĩa). (f) Nhật ký trống thì nút "Khôi phục" chạy Thay thế không cần `THAY THẾ`; `diaryEmpty` tính lúc lượt 1, không kiểm lại trong transaction (hiện không có gì ghi vào giữa hai lúc; sẽ khác khi có đồng bộ ở Giai đoạn 6). | Tài liệu lệch với code, và vài chỗ dễ thành lỗi ở giai đoạn sau. | Bổ sung SPEC 4.2; sửa KDoc (hoặc bỏ dọn thùng rác trong môi trường backup); ném lại `CancellationException`; trả quyền khi `enable` lỗi; đọc ảnh thẳng vào mảng đúng kích thước `info.size`; kiểm lại "nhật ký trống" trong transaction (nếu không trống thì từ chối, bắt chọn lại). |

Tổng: Cao 0, Trung bình 2 (#1, #2), Thấp 6 (#3–#8), Thông tin 5 (#9–#13).

### Đã kiểm tra và thấy đúng

1. **Một transaction, không khôi phục dở (SPEC 7.5 bước 5):** lượt 2 chạy trong `beginTransactionNonExclusive` /
   `endTransaction` trên một luồng IO, bằng SQL thường, khối không suspend nên không đổi luồng giữa chừng.
   `setTransactionSuccessful` chỉ sau khi reader trả về, tức sau `TAG_FINAL`, không byte thừa, mọi SHA-256 khớp và header
   lượt 2 trùng lượt 1 (`ChangedBetweenPasses`). Mọi lỗi (file hỏng hay đổi giữa hai lượt, lỗi đọc, lỗi SQLite,
   `CONFLICT_ABORT` khi trùng khoá) đều rollback. `withContext(NonCancellable + io)` bảo đảm không bao giờ báo "huỷ" cho
   một transaction đã commit; việc huỷ vẫn dừng lượt 2 qua `SessionGuard` (job không còn active). Có test trên máy cho
   file cắt cụt giữa chừng và khoá giữa chừng (`AI/data/RestoreInstrumentedTest.kt`).
2. **Dấu `restore_pending`:** commit trước transaction, xoá **bên trong** transaction, nên tiến trình chết giữa chừng
   để lại dấu và nhật ký nguyên vẹn (SQLite rollback); lỗi thường thì gỡ dấu (`NonCancellable`); khoá thì giữ dấu để lần
   mở khoá sau báo. Dấu không chứa nội dung.
3. **File ảnh khi khôi phục:** mỗi ảnh có `file_key` mới 32 B từ `randombytes_buf` và tên ngẫu nhiên mới, được mã hoá
   (`AttachmentCipher`, header secretstream ngẫu nhiên) **trước** khi ghi; không có bản rõ nào lên đĩa. Bản rõ và khoá
   bị xoá ngay sau khi dùng (`RestoreSink.attachment`, `AttachmentFiles.write` xoá khoá khi lỗi). Ảnh chỉ tới sink sau
   khi reader đã kiểm kích thước (≤ 32 MiB, đếm khi đọc) và SHA-256. File của lần khôi phục không commit bị xoá ngay; file
   của ảnh bị thay chỉ bị xoá sau commit; tiến trình chết thì để vòng dọn mồ côi lo.
4. **Dọn ảnh mồ côi (bổ sung an toàn 2):** chỉ trong `noBackupFilesDir/att/`, chỉ file `<tên>.bin` với tên khớp
   `SAFE_NAME`, chỉ khi không có dòng `attachments` nào trỏ tới, bỏ qua file sửa trong 10 phút; chạy lúc mở CSDL, trước
   khi phiên ghi gì; lỗi không làm hỏng việc mở khoá. Môi trường backup tự động không dọn (không truyền `attachmentsDir`).
   Không tìm thấy đường nào để vòng dọn xoá ảnh của một transaction khôi phục đang chạy: khôi phục chỉ chạy trong phiên
   đã mở, còn vòng dọn chỉ chạy khi mở CSDL mới, và mọi lần mở mới đều đi sau một lần khoá đã dừng khôi phục.
5. **Gộp/Thay thế đúng quyết định G và SPEC 7.5:** bài theo `id`, chỉ thay khi `updated_at` mới hơn hẳn; ảnh của bài
   giữ bản máy bị bỏ qua; tag trùng `id` hoặc trùng `TagNames.key` dùng tag trên máy; mẫu bài trùng `id` giữ bản máy.
   Thay thế xoá bài (cascade sang `entry_tags`, `attachments`, FTS qua trigger), tag, mẫu bài; không đụng
   `settings_secure` (có test trên máy giữ `kek_pass_copy`), `sync_peers`, `received_items`. Khoá ngoại bật vì entity
   Room khai báo `ForeignKey` (Room bật `foreign_keys` khi mở).
6. **Bộ đếm mật khẩu khi khôi phục:** `BackupPasswordTries` (dùng chung với "Kiểm tra file") tính lần thử khi salt trong
   header trùng salt của slot `pass` trong keyfile, đi qua `PasswordGate`; kết quả mở được bị đóng khi cổng huỷ hay lỗi
   (`discard`). So salt bằng `contentEquals` là chấp nhận được (salt công khai). Sửa salt trong header để né bộ đếm không
   giúp gì: khi đó Argon2id ra KEK khác và lớp bọc không mở được.
7. **BK không nằm trong ViewModel (SPEC 6.6):** `OpenedBackup` nằm trong `Restore` (singleton), che `toString`, bị đóng
   khi khoá (listener), khi huỷ, khi `onCleared`, khi chọn file khác, và sau `run` (`use`). ViewModel chỉ giữ URI và bản
   tóm tắt. Mật khẩu đi qua `Password.fromChars` rồi `clearSecret()` ô nhập; dùng `remember`, không `rememberSaveable`;
   route `RestoreBackup` chỉ mang một `Boolean`.
8. **Onboarding và màn mất khoá (quyết định E, F):** "Khôi phục từ backup" trên màn mất khoá chỉ bật sau khi gõ
   `XOÁ`/`XÓA` và đi qua đúng `vm.wipe` như nút xoá; máy mới tạo mật khẩu, recovery key, keyfile và CSDL trống trước rồi
   mới khôi phục. Cờ `restoreAfterSetup` chỉ nằm trong bộ nhớ, không chứa gì nhạy cảm.
9. **Giao DEK lúc khoá:** `addHandOffStep` chạy trên luồng dọn dẹp sau bước save, trước bước đóng, chỉ khi có DEK;
   `handOff` chép (`copyOf`) rồi mảng gốc vẫn bị xoá trong `finally` như cũ; bước giao lỗi không chặn bước đóng hay việc
   xoá DEK (có test `SessionCleanupTest`). Chỉ chép khi đến hạn (đọc trong bước save lúc CSDL còn mở). Không có gì về
   DEK trong `Data` của WorkManager (request không có input) hay trên đĩa.
10. **`TempDekVault` và `AutoBackupRunner` trên mọi đường:** bản chép bị xoá khi bị thay, khi `take()` thấy quá hạn
    (`elapsedRealtime`), và bởi bộ hẹn giờ (xem #2 về đồng hồ). `take()` giao quyền sở hữu một lần; `expire` chỉ xoá
    nếu bản đó vẫn còn trong két. Runner: `environments.open` lỗi thì xoá DEK; còn lại `env.use` khoá phiên riêng ở mọi
    đường (xong, lỗi, huỷ), nên DEK bị xoá ở bước dọn dẹp của phiên đó; bộ hẹn giờ `expire()` khoá phiên đúng hạn chót kể
    cả khi một lời gọi bị treo (DB đóng, DEK xoá; xem #5 về KEK). Worker không bao giờ retry (`Result.success()`), và
    một lần chạy ở tiến trình mới không tìm thấy DEK nên kết thúc ngay. Tiến trình chết: DEK chỉ ở RAM nên mất theo;
    dấu `AUTO_PENDING` giúp lần sau xoá tài liệu dở.
11. **Phiên riêng của backup tự động:** `SessionManager` và `DatabaseHolder` riêng, không `installDataLayer`, không dọn
    ảnh; mọi đọc qua `withDb` của phiên đó nên `expire()` chặn ngay truy vấn mới. Bản sao KEK luôn được kiểm với keyfile
    hiện tại (`KekCopyKeeper.forBackup`); thiếu hay cũ thì báo `KEYS_NEEDED`, không ghi gì. Ghi `.tmp`, giải mã lại toàn
    bộ từ chính tài liệu với `WithKeks` (salt và tham số đúng của `KEK_pass`), rồi mới đổi tên; provider không đổi tên
    được thì ghi thẳng tên chính, vẫn kiểm trước khi tính là xong.
12. **Bật/tắt backup tự động:** bật cần `Reauthenticated` dùng một lần (mật khẩu app nhập lại qua `PasswordGate`,
    review 4b-2 #6), và recovery key một lần nếu bản sao `KEK_rec` thiếu; ViewModel chỉ giữ bằng chứng một lần đó, không
    giữ khoá. Quyền bền của cây được giữ khi bật và trả khi tắt (xem #13d). Cấu hình, danh sách tài liệu, dấu, lỗi và
    thời điểm nằm trong `settings_secure` (CSDL mã hoá), không có trong DataStore. Thông báo lỗi chỉ có loại lỗi, không
    nội dung.
13. **Xoay vòng chỉ xoá tài liệu app tạo:** chỉ các URI trong `AUTO_DOCS` (do chính lần chạy thành công thêm vào), chỉ
    sau khi bản mới đã kiểm đạt; bản không xoá được ở lại trong danh sách (xem #3, #11).
14. **Quyền và manifest:** WorkManager thêm `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`,
    `FOREGROUND_SERVICE`; cả bốn bị gỡ bằng `tools:node="remove"`, khớp quyết định ghi ở SPEC 7.3 (xem #2 về hệ quả của
    việc gỡ `WAKE_LOCK`, #12 về thành phần exported). WorkManager có trong `verification-metadata.xml` (commit
    `build(deps)` riêng).
15. **Quy tắc dự án:** chỉ dùng libsodium qua `shared` (`randombytes_buf`, `AttachmentCipher`, reader/writer `.pdbak`).
    Không có `Log`, `println`, `!!`, `GlobalScope`, `rememberSaveable` hay `java.util.Random` trong code mới. Không dùng
    API Android 17. Các lớp giữ bí mật mới (`TempDek`, `OpenedBackup`, `StoredAttachment`, `AutoBackupConfig`) che
    `toString`. Các chỗ bắt lỗi rộng đều có comment và là ranh giới (worker, ViewModel, bước khoá, provider) hoặc bắt chỉ
    để xoá rồi ném lại.
