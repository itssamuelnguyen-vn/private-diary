# Việc tồn (backlog)

Các việc đã quyết là làm, nhưng chưa thuộc giai đoạn đang làm. Mỗi mục ghi: giai đoạn sẽ làm, nguồn (từ đâu ra, ngày quyết
định) và cách biết là xong. Khi làm xong: đánh dấu `[x]`, ghi ngày và commit/PR. Việc kiểm trên máy thật vẫn ghi ở
`docs/PENDING-DEVICE.md`; ở đây chỉ ghi việc đã dời khỏi đó hoặc việc không thuộc giai đoạn nào.

## Việc tiếp theo (cập nhật cuối ngày 2026-12-17)

**Đã làm hôm nay** (chi tiết ở các PR, SPEC 11.1 và `docs/PENDING-DEVICE.md`):
- Phần điện thoại đầu tiên của buổi kiểm 7d (#119); test force-stop, sao lưu tự động lớn và sửa phần khởi động của test tắt
  màn hình (#120, chưa chạy trên máy).
- Phân tích tìm kiếm chậm và quyết định cách sửa (#122, mục "Tìm 10.000 bài" bên dưới).
- Bước 7c xong: tìm hiểu Store (#121), các quyết định (#123), chỉ phát hành bản `offline` kèm `.sha256` (#124), 1.0.0 (#125), hồ
  sơ Store (#126), README và hướng dẫn sử dụng (#127), MSIX trên CI (#128, `makeappx` đạt trên runner), SPEC (#129).
- Tách bản 1.0: Android trước, desktop sau (#130); brief cho review 7e-A (#131); khoá ký release đã xác nhận sao lưu.

**Cập nhật 2026-12-18 (chủ dự án):** quyền duyệt sẵn tới Android 1.0: Claude tự merge khi CI xanh các việc chỉ sửa tài liệu, chỉ
thêm hay sửa test, sửa phát hiện mức Thấp/Thông tin, và các việc đã có trong kế hoạch Giai đoạn 7 (vẫn liệt kê file trong mô tả
PR). Vẫn dừng hỏi khi đụng mã hoá, định dạng file, khoá hay mật khẩu, xoá dữ liệu, quyền Android mới; khi test tái hiện lỗi app
mức Trung bình trở lên; hay khi phải đổi quyết định đã ghi trong SPEC. **7d-A chỉ làm bản tối thiểu**, Claude tự chạy qua adb
(`docs/PENDING-DEVICE.md`, "Kịch bản 7d-A tối thiểu"); mục cần mắt hay tai người ghi "dời sau 1.0" kèm lý do. **7e-A:** Claude
tự khởi chạy agent review theo review `7e-android-brief` (lịch sử git, `623a99b`) mục 7.

**Chủ dự án làm** (không cần Claude):
1. ~~Build APK release lần đầu~~: **xong 2026-12-18** (`privatediary-1.0.0-20261218-0727.apk`; Claude kiểm SHA-256, chữ ký khoá
   release, `verify_release_apk.ps1 -Signed`, bản `offline` 1.0.0: đạt).
2. (Tuỳ chọn, không chặn bản nào từ 2026-12-18) **Partner Center, bước 1–2** của `docs/store/partner-center.md`, rồi gửi Claude
   ba giá trị Product identity.
3. Chọn ngày cho **buổi cắm điện thoại 7d-A** (bật Gỡ lỗi USB; máy chỉ có dữ liệu thử).

**Buổi 7d-A** (theo kịch bản 7d-A của `docs/PENDING-DEVICE.md`; khoảng 4–5 giờ, chia được hai buổi):
1. Chuẩn bị: ghi và tắt hiệu ứng; cài `offlineDebug` và APK test.
2. Đo tìm kiếm trước khi sửa (10 phút, bản `benchmark`, máy mát): bản hiện tại, tắt `secure-delete`, bỏ `snippet`, `cache_size`.
3. `tool/process_death.ps1` (khoảng 10 phút, 12 lượt).
4. `LargeAutoBackupInstrumentedTest` (khoảng 15 phút, bản `benchmark`, cần khoảng 2 GB trống); ghi dòng `PERF autobackup`.
5. Các mục SPEC 10.3 phần điện thoại (khoảng 75 phút) và 10.4 (10 phút); kiểm tay theo kịch bản (khoảng 2 giờ).
6. Cuối buổi, báo trước: `EditorScreenOffInstrumentedTest` 20 lần liền, rồi `ScreenOffInstrumentedTest`.
7. Cài bản 1.0.0 ký khoá release đè lên bản 0.0.1 đang có trên máy: dữ liệu còn; `apksigner verify --print-certs` (đóng mục
   chứng chỉ debug của MobSF).
8. Ghi kết quả và **commit đã kiểm** vào PENDING-DEVICE; trả cài đặt máy; nhắc tắt Gỡ lỗi USB.

**Sau 7d-A** (Claude, mỗi việc liệt kê file và chờ duyệt):
1. Sửa tìm kiếm theo kết quả đo: B (đoạn trích chỉ cho kết quả đang hiện) và C (`cache_size` 8–16 MB, SPEC 6.6).
2. Sửa những gì 7d-A phát hiện.
3. Claude khởi chạy **7e-A** theo review `7e-android-brief` (lịch sử git, `623a99b`) mục 7 (agent mới, worktree ở commit đã kiểm); Claude sửa lỗi
   mức Cao và Trung bình, mỗi lỗi một PR; báo cáo vào review `phase-7e-android` (lịch sử git, `623a99b`) sau khi merge.
4. Phát hành **Android 1.0**.

**Desktop 1.0** (chủ dự án, 2026-12-18: đã tắt Smart App Control trên laptop; desktop 1.0 là **bản portable cho cá nhân**):
Claude build bản portable 1.0.0 từ `main`, cài bằng `install.ps1`; chuẩn bị kịch bản 7d-D (`docs/PENDING-DEVICE.md`), chạy khi
chủ dự án cho phép, sau 7d-A; rồi 7e-D. **Microsoft Store là tuỳ chọn**, khi có Product identity: Claude điền
`desktopApp/msix/identity.properties`, chạy `msix.yml` với `store`; chủ dự án nộp bài Private audience.

**Việc nhỏ còn tồn** (không chặn bản nào): không còn (`AtomicFiles.readBounded` thử lại khi tệp bị giữ: 2026-12-18, `fix/read-bounded-retry`).

## Sau buổi cắm máy kế tiếp

- [x] (2026-12-19, đo trên máy ở 7d-A: câu chậm nhất 238 ms, đạt không cần sửa; B và C chuyển sang "Android 1.0.1", tuỳ chọn) **Tìm 10.000 bài dưới 300 ms (SPEC 10.4).** Chủ dự án quyết 2026-12-17: giữ `secure-delete` của FTS5; không làm A
  (bỏ secure-delete), D (chỉ mục lọc mới), E (đổi cách xếp hạng hay tìm tiền tố). Trước khi code, đo trên máy (mục cùng tên
  trong PENDING-DEVICE). Sau đó:
  - **B:** truy vấn chính chỉ lấy kết quả theo thứ hạng; `highlight`/`snippet` chỉ tạo cho các kết quả đang hiện, phần còn
    lại tạo khi cuộn tới. Truy vấn đoạn trích cũng đi qua kiểm phiên (`withDb`): đã khoá thì không chạy.
  - **C:** `PRAGMA cache_size` mức vừa (8–16 MB) khi mở CSDL; ghi vào SPEC 6.6 rằng các trang đã giải mã trong bộ nhớ đệm
    được giải phóng khi khoá (CSDL đóng).
  Xong khi: `tenThousandEntriesAreSearchedQuickly` đạt trên bản `benchmark` khi máy mát, có ghi các dòng `PERF search`;
  có test rằng đoạn trích không tạo khi đã khoá.
- [x] (2026-12-17, `fix/await-cleanup`) **`SessionManager.awaitCleanup` có thể trả lời cho lượt dọn cũ.** `lock()` đặt trạng thái Locked trước khi xếp lượt dọn mới; ai hỏi
  đúng lúc đó nhận kết quả của lượt trước. Test trên máy gặp thật; cần xem đường mở khoá có thể gặp không, và sửa cho chắc.
- [x] (2026-12-17, `fix/secure-delete`: code xong; đo và kiểm trên máy ở PENDING-DEVICE) **Bật `PRAGMA secure_delete = ON` (Android).** (2026-12-17: trên máy thật đã là 1 theo mặc định của SQLCipher đóng gói; còn lại
  phần đặt tường minh, `optimize` và cắt WAL.) Chủ dự án chọn ON (2026-12-15). Làm ở nhánh riêng, SAU khi
  `DatabaseInstrumentedTest.secureDeleteIsOffAsDocumented` đã xác nhận trạng thái hiện tại trên máy. Việc cần làm:
  `PRAGMA secure_delete = ON` mỗi lần mở CSDL (cùng chỗ `cipher_memory_security`), có test; sau mỗi lượt dọn thùng
  rác có xoá bài: `INSERT INTO entries_fts(entries_fts) VALUES('optimize')` rồi `PRAGMA wal_checkpoint(TRUNCATE)`, để
  dấu vết bài đã xoá không còn trong chỉ mục FTS5 và file WAL; ghi vào SPEC 3.1 và 6.x. Xong khi: test instrumented đọc
  lại `secure_delete = 1`, sau lượt dọn có xoá thì WAL bị cắt về 0 và `optimize` chạy; ghi chi phí đo được.
- [x] **`ExportFlowTest` (desktop) hết 10 giây chờ khi chạy cả bộ `check`.** Đã sửa (`chore/export-test-light-kdf`, 2026-12-15): môi trường test giao diện truyền `TEST_KDF` cho `OutboxExporter`; app vẫn dùng `KdfParams.DESKTOP` (có test). Thấy 2 lần ngày 2026-12-15 (hai test khác
  nhau, đều chờ bước xuất gói chạy Argon2id); chạy riêng thì qua. Hướng sửa: cho test dùng tham số Argon2 nhẹ (như
  `TEST_KDF` ở `shared`), **không** nới thời gian chờ. Xong khi: `check` đầy đủ chạy 3 lần liền không hết giờ.

- [x] (2026-12-16, `fix/backup-keep-existing-file`) **Sửa trước Giai đoạn 7: file sao lưu có sẵn có thể bị xoá trước khi bản mới bắt đầu ghi** (kiểm lại review
  fix-trash-purge-and-picker #1, 2026-12-15). `ManualBackup` gỡ dấu "file có sẵn chưa bị ghi" (`UntouchedMark.writingOver`)
  ngay *trước* `openOutput("wt")`. Nếu `openOutput` ném lỗi, hoặc tiến trình bị giết đúng giữa hai bước, nhánh Failed
  hay `takeInterrupted` xoá một file cũ chưa bị ghi đè. Khe rất hẹp. Hướng sửa: mở luồng ghi trước, gỡ dấu ngay sau
  khi mở được (khi đó nội dung cũ đã bị cắt), và ghi rõ trường hợp tiến trình chết giữa hai bước (file rỗng còn lại,
  báo "không dùng được"). Xong khi: có test cho `openOutput` ném lỗi (file cũ giữ nguyên) và test tiến trình chết sau
  khi mở.
- [x] **Bước quét file ảnh mồ côi lúc mở CSDL chạy cả khi lượt dọn thùng rác báo bận** (kiểm lại review #5,
  2026-12-15). **Đã sửa 2026-12-15, nhánh `phase-3a`:** chỉ quét khi lượt dọn lúc mở không bận
  (`OpenDatabase.cleanUpAtOpen`); test `PurgeTrashTest` (bận thì không quét, xong thì quét). Hôm nay vô hại: lúc mở CSDL chưa có gì ghi file ảnh song song. Nếu sau này có (ảnh trong trình soạn,
  đồng bộ), chỉ còn 10 phút ân hạn che. Hướng sửa: chỉ quét khi mở CSDL không bận, hoặc khoá ghi file ảnh trong lúc
  quét. Xong khi: có test cho trường hợp lượt dọn bận thì không quét (hoặc quét an toàn).

## Làm ngay sau đợt giao diện Android

- [x] (2026-12-15, #61 `fix/trash-purge`: code và test; còn một lần kiểm tay khôi phục trên máy, mục "Dọn thùng rác" của
  `docs/PENDING-DEVICE.md`) **Thùng rác giữ bài quá hạn 30 ngày (Android).** Khảo sát giao diện 2026-12-14 (mục
  #24): sau khi khôi phục một bản sao lưu có bài xoá ngày 2026-11-01 (43 ngày trước), thùng rác vẫn hiện bài đó với
  "Còn 0 ngày" (xem ngay trong phiên vừa khôi phục; bản đầu của mục này ghi nhầm "sau nhiều lần mở khoá"). SPEC 4.11: bài quá 30 ngày phải bị xoá hẳn. Đây là lỗi dữ liệu/riêng tư, không
  phải lỗi giao diện. Cách làm: nhánh `fix/` riêng sau đợt giao diện; viết test tái hiện trước, báo nguyên nhân cho
  chủ dự án trước khi sửa. Xong khi: test (bài khôi phục đã quá hạn, và bài vừa quá hạn) bị dọn ở lần mở khoá kế tiếp,
  thùng rác không bao giờ hiện "Còn 0 ngày" cho bài quá hạn. Nguồn: cố vấn được chủ dự án uỷ quyền, 2026-12-14.

## Làm trước khi dùng nhật ký thật (điện thoại)

- [x] (2026-12-18, #142 và #144; bước 1 của 7d-A tối thiểu đạt trên máy 2026-12-18) **Gói debug/benchmark tách khỏi gói release** (chủ dự án, 2026-12-18, BẮT BUỘC). Hiện mọi bản (debug, benchmark, release)
  cùng `applicationId` `app.privatediary`; APK test là `app.privatediary.test`. Sửa: `applicationIdSuffix` `.debug`, `.benchmark`
  để cài song song, dữ liệu tách biệt; test, `run-as`, `pm clear` chỉ nhắm gói debug/benchmark; script và test dừng nếu thao
  tác xoá, gỡ hay `pm clear` nhắm vào gói release. Thuộc nhóm xoá dữ liệu: review gộp (CONVENTION §5). Xong khi: có kiểm tự
  động cho rào chắn đó, và trên máy cài được bản debug cạnh bản release mà dữ liệu release không đổi.

- [x] (2026-12-17, `RealPhotoInstrumentedTest` với ảnh camera có GPS; chưa đi qua màn "Xuất bài này", chưa có ảnh HEIC) **Ảnh đã lưu không còn EXIF, GPS, với ảnh chụp thật.** Test trên máy (`PhotoPipelineInstrumentedTest`, ảnh tạo trong code) đạt
  2026-12-17. Còn thiếu ảnh chụp thật từ camera, đi qua đúng các màn của app. Xong khi mục cùng tên ở
  `docs/PENDING-DEVICE.md` đạt.
- [ ] **Không có tệp ảnh bản rõ trong thư mục app, với ảnh chụp thật.** Test trên máy (`NoPlaintextImageOnDiskInstrumentedTest`) đạt
  2026-12-17 sau khi sửa một lỗi của test. Còn thiếu kiểm sau khi dùng app thật. Xong khi mục cùng tên ở
  `docs/PENDING-DEVICE.md` đạt.
- [x] (2026-12-17, `AutofillExposureInstrumentedTest` 4/4 đạt trên máy; các bước kiểm tay đi kèm ở PENDING-DEVICE, mục 9.1 tick khi chúng đạt) **Gia cố ô nhập trước autofill (SPEC 9.1, T3).** Đã sửa 2026-12-17 (`chore/autofill-audit`), có test JVM (`AutofillStructureTest`).
  Xong khi `AutofillExposureInstrumentedTest` đạt trên máy.
- [ ] **Sao lưu nhật ký lớn vượt 60 giây (SPEC 10.4).** 110 giây trên máy; 60 % là nén lại ảnh đã nén. Số đo và hai phương án:
  `docs/design/backup-speed.md`. Phương án 1 được duyệt và làm 2026-12-17 (`perf/store-photos`). Xong khi đo lại trên máy dưới 60
  giây; chỉ làm phương án 2 nếu vẫn quá 45 giây.

## Sửa trước desktop 1.0 (giao diện; 7d-D phần B nhóm 1, 2026-12-18; không cần review)

Nguồn: `docs/PENDING-DEVICE.md`, "Kết quả phần B, nhóm 1". Xong khi từng mục có test (khi tự động hoá được) và kiểm lại bằng mắt.

- [x] Màn khoá: sau một lần sai mật khẩu, ô mật khẩu giữ tiêu điểm (gõ lại ngay không cần bấm chuột).
- [x] Cửa sổ giữ trạng thái phóng to qua mỗi lần khoá và mở khoá.
- [x] Hộp chọn ngày hoàn toàn tiếng Việt (tiêu đề, tháng, thứ) và tuần bắt đầu theo cài đặt (mặc định thứ Hai).
- [x] Ô nội dung: Tab không chèn ký tự tab mà chuyển tiêu điểm (Ctrl+Tab hoặc cách khác nếu cần chèn tab), để dùng được
  bằng bàn phím (trợ năng).
- [x] Esc đóng hộp "Đã xuất …pdpkg" như các hộp khác.
- [ ] Dải thông báo không che hàng tag; rê chuột thật lên dải thì không tự ẩn (chủ dự án thử lại; chuột ảo của công cụ có
  thể không tạo sự kiện rê). **Phần che đã sửa** (vùng viết kết thúc phía trên dải, `EditorNoticeRoomTest`); còn thử rê
  chuột thật.
- [x] Xuất trùng tên: tắt câu hỏi "Replace?" của hộp chọn (app đã từ chối ghi đè và báo), và không xoá hai ô mật khẩu
  chuyển giao khi chỉ phải chọn lại tên.
- [x] Đổi mật khẩu sai mật khẩu cũ: câu báo nằm dưới ô "Mật khẩu cũ"; chỉ xoá ô đó (xét lại theo SPEC 6.7 về xoá ô bí mật).
- [x] (2026-12-18, `fix/desktop-low-7e`) Đếm lùi dưới 1 phút ghi "29 giây", không "0 phút 29 giây".
- [x] Cửa sổ hẹp: nhãn ngày còn dạng ngắn đọc được (ví dụ "T4, 16/12"), không chỉ "T…".
- [x] Cảnh báo OneDrive: đường dẫn ngắt dòng sau "C:" (7d-D K20). Chỉ ngắt sau dấu \ (`BreakablePathTest`).
- [x] Nút Xuất gói khi mờ không hiện huy hiệu "0".
- [x] Ô biểu tượng của hộp xác nhận: tròn như `docs/design/desktop-ui.md`, hoặc sửa tài liệu thiết kế cho khớp.
  **Không sửa:** tài liệu thiết kế (mục 7) ghi "ô biểu tượng 44×44 … bo 12", đúng như app vẽ; không có chỗ nào ghi tròn.

## Sửa trước desktop 1.0 (bảo mật, mức Thấp và Thông tin của review 7e-D, 2026-12-18)

Nguồn: review `phase-7e-desktop` (lịch sử git, `623a99b`). Mức Thấp: Claude tự sửa theo quyền duyệt sẵn, trừ khi đụng mã hoá, định dạng, khoá
hay mật khẩu, xoá dữ liệu (khi đó hỏi trước).

- [x] (2026-12-18, `fix/desktop-low-7e`, chủ dự án duyệt) L2: khi Windows báo sắp ngủ (`PBT_APMSUSPEND`), khoá và chờ dọn dẹp
  (tối đa 1,5 giây) trước khi trả lời; giới hạn đã biết ở SPEC 5.5 (heap của JVM, ngủ đông đột ngột, `pagefile.sys`);
  BitLocker là khuyến nghị, không bắt buộc (README, hướng dẫn).
- [x] (2026-12-18, `fix/desktop-low-7e`) L3: Cài đặt hiện đếm lùi và vô hiệu ô/nút khi vừa bị khoá do sai nhiều lần (như màn khoá).
- [x] (2026-12-18, `fix/desktop-low-7e`) L5: lỗi dọn dẹp khi mở outbox không làm rơi store chưa đóng và không chặn mở khoá (bắt lỗi từng tệp; đóng store khi ném).
- [x] (2026-12-18, `fix/desktop-low-7e`) L6: copy: đặt ba cờ loại trừ trước chữ; lỗi giữa chừng thì xoá clipboard trong cùng lần mở; báo khi copy thất bại.
- [x] (2026-12-18, `fix/desktop-low-7e`) L7: dải cảnh báo cố định khi một lớp bảo vệ Windows không bật (chặn chụp, sự kiện khoá, clipboard).
- [x] (2026-12-18, `fix/desktop-low-7e`) L9: bản cài từ chối chạy (hộp thoại nêu tên biến) khi có `_JAVA_OPTIONS`, `JAVA_TOOL_OPTIONS` hay `JDK_JAVA_OPTIONS`; ghi
  README.
- [ ] Sau 1.0 (review PR #154 I1, chỉ trải nghiệm): mở trang Đổi mật khẩu khi lõi còn đang khoá do sai nhiều lần thì
  hiện đếm lùi ngay (hỏi `FailedAttempts`), thay vì chỉ sau lần bấm đầu. Lõi vẫn chặn trước KDF và không tính thêm lần sai.
- [x] (2026-12-19: I8 đã sửa ở #155; I1, I6 sang "Desktop 1.0.1"; I7, I11, I18, I20 sang "Desktop 1.1") Thông tin: I7 (đóng sớm bộ nhớ native của Skia), I8 (xoá ô mật khẩu chuyển giao khi huỷ hộp hay khoá), I11 (kiểm OneDrive
  bằng đường dẫn thật của thư mục cha), I18 (không nhả khoá một tiến trình khi dọn dẹp quá hạn), I20 (khoá khi đăng xuất hay ngắt
  Remote Desktop); ghi I1, I6 vào giới hạn đã biết của SPEC 5.3, 6.5.

## Android 1.0.1 (sau buổi 7d-A, 2026-12-19)

Các mục sau không chặn 1.0.0. (Chủ dự án, 2026-12-19: 1.0.0 build lại từ code đã kiểm ở 7d-A cộng bản sửa mục Trung bình
P1 của 7e-A và nút tạo bài, `fix/clear-secret-fields`; kiểm lại ngắn trên máy trước khi phát hành.)

- [x] (2026-12-19, `fix/clear-secret-fields`; làm cùng đợt sửa trước 1.0.0 vì APK phải build lại) **Nút tạo bài (FAB) ở dòng
  thời gian không có mô tả cho trình đọc màn hình** (Thấp, 7d-A 2026-12-18): Material giấu nhãn của nút khỏi cây trợ năng;
  nút nay tự mang tên ("Viết bài"), test `TimelineScreenTest.theFabHasANameForScreenReaders`.
- [ ] **Lần chọn gói đầu tiên báo "không phải gói chuyển… hỏng hay bị sửa"** (7d-A 2026-12-19): gói thật của desktop 1.0.0 vừa
  đẩy vào Tải xuống bằng `adb push`; file đúng từng byte, lần chọn lại mở được, không tái hiện. Nghi app đọc file khi hệ
  thống chưa ghi nhận xong file mới, chưa chứng minh. Xong khi đã tìm ra nguyên nhân (đọc `ImportPackage`, provider của Tải
  xuống) hoặc ghi rõ vì sao không phải lỗi của app.
- [ ] **Hai test trượt trên emulator của runner** (run 50456276984): `TestBuildBannerInstrumentedTest.setupShowsTheTestBuildBanner`
  (Android 16 trang 16 KB và Android 17; trên máy thật dải hiện đúng) và `FlowsInstrumentedTest.changePasswordReWrapsTheSameDek`
  (Android 17, quá 30 giây). Xong khi `emulator.yml` xanh trên cả hai image.
- [ ] **Test trên máy cho màn "Dùng khoá khôi phục"** (review bản sửa P1, 2026-12-19, Thấp): `SecretFieldsInstrumentedTest` hiện chỉ
  phủ màn khoá; thêm màn khoá khôi phục (tạo lại activity giữ chữ, rời app thì mất). Xong khi test đạt trên máy.
- [ ] **Test cho đường xoá khi cả app vào nền** (review bản sửa P1, 2026-12-19, Thông tin): `SecretFieldStates` xoá mọi ô khi
  `ProcessLifecycleOwner` báo `ON_STOP`; chưa có test riêng (bước "Home rồi mở lại" trong PENDING-DEVICE kiểm gián tiếp). Xong
  khi có test phát sự kiện của tiến trình và thấy các ô trống.
- [ ] (Tuỳ chọn) **Tìm kiếm B, C** (mục "Tìm 10.000 bài" ở trên): đo 2026-12-19, B+C đưa câu chậm nhất từ 215 xuống 112 ms
  (chỉ truy vấn SQL). Làm khi nhật ký thật lớn lên và tìm kiếm thấy chậm; C phải ghi vào SPEC 6.6.
- [ ] **Tạo khoá vân tay mới trước khi xoá khoá cũ** (nguồn: review phase-1a #5a, Thấp; 2026-12-03). `security/KeystoreKeys.createKey`
  xoá khoá Keystore cũ rồi mới tạo khoá mới; tạo lỗi thì khoá cũ đã mất. Hiện chỉ gọi khi bật vân tay (chưa có mục `bio`). Chọn một:
  tạo dưới alias mới, chỉ xoá khoá cũ sau khi ghi xong mục `bio` mới; hoặc thêm kiểm tra "chỉ gọi khi không có mục `bio`" trong
  `BiometricInteractor` và ghi vào KDoc. Đụng khoá: chủ dự án duyệt. Xong khi: có test JVM (lớp khoá giả) cho trường hợp tạo khoá lỗi.
- [ ] **Mục vân tay mới được mở thử trước khi ghi keyfile, hoặc SPEC ghi ngoại lệ** (nguồn: review phase-1a #7, Thấp; 2026-12-03).
  SPEC 6.2 ghi mọi lần app tự ghi keyfile (kể cả bật/tắt vân tay) đã mở thử bản mới; `KeystoreKeys.wrapDek` /
  `BiometricInteractor.finishEnable` không mở thử mục `bio` (cần thêm một lần xác thực sinh trắc). Chọn: ghi ngoại lệ vào SPEC 6.2,
  hoặc thêm bước xác nhận trước khi ghi. Xong khi: SPEC và code khớp; nếu thêm bước thì có test.
- [ ] **fsync thư mục của keyfile không nuốt lỗi ngoài Windows** (nguồn: review phase-1a #8, Thấp; 2026-12-03; phase-5b nhắc lại).
  `shared` `GuardedFileStore` (bước đồng bộ thư mục) bỏ qua mọi `IOException` trên mọi nền tảng; chỉ Windows cần bỏ qua (desktop đã
  dùng đổi tên bền). Trên Android, lỗi này phải thành lỗi ghi keyfile. Đụng keyfile: chủ dự án duyệt. Xong khi: test JVM với thao tác
  thư mục giả ném lỗi; hành vi desktop không đổi.
- [ ] **Ghi keyfile: báo đúng khi đọc lại không khớp, tuần tự hoá các lần ghi, có test cho bước đọc lại** (nguồn: review phase-1a #9,
  Thấp; review phase-3e-1 #8 phần còn lại, Thông tin; 2026-12-03, 2026-12-16). `shared` `GuardedFileStore.write`: khi đọc lại không khớp
  thì tệp mới đã là bản chính mà người gọi nhận lỗi chung, nên giao diện có thể báo thất bại trong khi thay đổi đã có hiệu lực; các lần
  ghi không được tuần tự hoá. Khôi phục `.prev` trước khi ném lỗi hoặc ném lỗi riêng để giao diện báo đúng (`domain/NewRecoveryKey.kt`,
  đổi mật khẩu); thêm khoá cho các lần ghi đồng thời. Đụng keyfile: chủ dự án duyệt, review đầy đủ (CONVENTION §5). Xong khi: test JVM
  cho đọc lại không khớp, đọc lại lỗi và hai lần ghi chồng nhau, kiểm cả điều được báo cho người dùng. (Cả Desktop 1.0.1.)
- [ ] **Bỏ các khẳng định luôn đúng trong test keyfile** (nguồn: review phase-1a #10, Thấp; 2026-12-03). `KeyfileCodecTest` và
  `KeyfileServiceTest` (shared/jvmTest) có dòng đếm KDF trên đối tượng không bao giờ được gọi và dòng kiểm hằng của chính test. Bỏ các
  dòng đó; muốn chứng minh "từ chối trước mọi KDF" thì đi đường thật (tệp bị sửa qua `KeyfileStore`, service có đếm). Xong khi: test
  mới đỏ khi bỏ bước kiểm tham số lúc giải mã.
- [ ] **`KeystoreKeysInstrumentedTest` đúng trên Android 10** (nguồn: review phase-1a #11, phase-1b #16, Thấp/Thông tin; 2026-12-03).
  Test khẳng định thời hạn xác thực bằng 0 trên mọi API, trong khi bản thật dùng giá trị khác trên API 29. Mong đợi theo `SDK_INT`.
  Xong khi: test có hai nhánh và đạt trên máy chính.
- [ ] **Mật khẩu mới có ký tự UTF-16 lẻ cặp thì báo lỗi** (nguồn: review phase-1a #12, Thấp; 2026-12-03). `shared` `PasswordNfc.kt`
  (`Password.fromChars`) đổi nửa cặp surrogate thành U+FFFD, nên hai chuỗi khác nhau cho cùng byte. Ở bước đặt và đổi mật khẩu (app,
  sao lưu, chuyển giao; cả desktop), từ chối chuỗi không hợp lệ; lúc mở khoá giữ cách cũ để keyfile đã có vẫn mở được. Đụng mật khẩu:
  chủ dự án duyệt. Xong khi: test mật khẩu mới chứa surrogate lẻ bị từ chối, mở khoá không đổi.
- [ ] **`Password` và `RecoveryKey` đã đóng thì không dùng được nữa** (nguồn: review phase-1a #13 và 7e-A C2, Thấp; 2026-12-03,
  2026-12-19). `shared` `crypto/Argon2id.kt` (`Password`), `RecoveryKey.kt`: đọc byte qua getter kiểm `closed` (như `PassKekCopy`),
  thêm cờ `closed` cho `RecoveryKey`; dùng sau `close()` thì ném lỗi. Đụng mã hoá: chủ dự án duyệt, review riêng. Xong khi: test dẫn
  xuất khoá, bọc khoá khôi phục và tạo header sao lưu sau `close` đều ném lỗi. (Cả Desktop 1.0.1.)
- [ ] **Thông điệp lỗi khi đọc file hỏng không mang nội dung** (nguồn: review 7e-A C1, gộp P4, Thấp; 2026-12-19). `shared`
  `backup/BackupReader.kt`, `transfer/PackageReader.kt` (bộ đọc JSON và chỗ bọc lỗi "Malformed …"), và desktop
  `outbox/DraftFiles.kt`, `OutboxException.kt` (`corruptedOnError`): thông điệp lỗi và chuỗi `cause` không được chứa phần dữ liệu đã
  đọc, đúng KDoc "Messages never contain diary content" (tắt thông tin gỡ lỗi trong thông điệp của bộ đọc JSON, không giữ lỗi gốc làm
  `cause`). Xong khi: test đọc một dòng hỏng có chuỗi đánh dấu (sao lưu, gói, bản nháp desktop), không thông điệp nào trong chuỗi lỗi
  chứa chuỗi đó. (Cả Desktop 1.0.1.)
- [ ] **Xoá trạng thái mã hoá luồng khi ghi phần đầu thất bại** (nguồn: review 7e-A C3, Thấp; 2026-12-19). `shared`
  `container/EncryptedContainer.kt` (`EncryptingOutputStream`, dùng bởi `BackupWriter`, `PackageWriter`): ghi phần đầu lỗi thì đóng
  (xoá) bộ mã hoá trước khi ném lại (SPEC 6.6). Xong khi: test với luồng ra ném lỗi ở lần ghi đầu thấy bộ mã hoá đã đóng. (Cả Desktop 1.0.1.)
- [ ] **Ô khoá khôi phục khai kiểu ô mật khẩu với bàn phím** (nguồn: review 7e-A P3, Thấp; 2026-12-19). `ui/components/Inputs.kt`
  (`RecoveryKeyField`, cấu hình bàn phím): thêm biến thể mật khẩu hiển thị được cùng các cờ hiện có (gia cố SPEC 9.1, T4). Xong khi:
  `ImeFlagsInstrumentedTest` kiểm cả biến thể; trên máy vẫn gõ và dán được khoá khôi phục.
- [ ] **Xem lại cấu hình task của Activity chính** (nguồn: review 7e-A P5, Thấp; 2026-12-19). `AndroidManifest.xml`: cân nhắc
  `launchMode` và `taskAffinity` cho `MainActivity` (gia cố); kiểm lại các luồng mở gói từ app khác (`ReceivePackageActivity`), Gần
  đây và hộp chọn file. Sửa manifest: chạy lint. Xong khi: kiểm manifest (task hay test) có cấu hình mới và ba luồng trên đạt trên máy.
- [ ] **"Xoá vĩnh viễn" một bài xoá luôn file ảnh và ảnh trong bộ nhớ** (nguồn: review 7e-A D2 và phase-3a #17, Thấp; 2026-12-19).
  `data/EntryRepository.kt` (xoá vĩnh viễn trong thùng rác) chỉ xoá dòng; file ảnh ở lại tới lần dọn file mồ côi sau, ảnh còn trong
  cache tới khi khoá. Làm như lượt dọn thùng rác (`OpenDatabase`): lấy tên file trong transaction, xoá dòng, xoá từng file và bỏ ảnh
  khỏi `PhotoImages` (SPEC 3.1, 3.4). Xong khi: test xoá vĩnh viễn một bài có ảnh, file và ảnh trong cache không còn ngay sau đó.
- [ ] **"Xoá toàn bộ dữ liệu" không chạy bước bàn giao cho sao lưu tự động** (nguồn: review 7e-A D3, Thấp; 2026-12-19).
  `domain/WipeDiary.kt` (`begin`), `domain/AutoBackup.kt`, `di/AppModule.kt`: đánh dấu "đang xoá" trước khi khoá phiên để lần khoá
  đó không xếp việc sao lưu. Xong khi: test lần khoá do "Xoá toàn bộ dữ liệu" không xếp việc sao lưu nào.
- [ ] **Cắt WAL sau khôi phục và các lần xoá hay thay nội dung khác** (nguồn: review 7e-A D4, Thấp; review
  phase-7b-secure-delete-templates #4, Thông tin; 2026-12-17, 2026-12-19). Sau xoá hẳn bài app đã cắt WAL; sau khôi phục (Thay thế, và
  Gộp có thay bài; `domain/Restore.kt`, `data/backup/RoomRestoreStore.kt`), xoá mẫu, xoá ảnh thì chưa. Gọi bước dọn sẵn có
  (`OpenDatabase.scrubAfterDelete`), làm được thì làm, không chặn người dùng (SPEC 4.11). Xong khi: test instrumented thấy WAL về 0
  byte sau khôi phục Thay thế.
- [ ] **Tên file ảnh hoàn toàn ngẫu nhiên** (nguồn: review 7e-A D5, Thấp; 2026-12-19; có thể dời 1.1). `data/backup/AttachmentFiles.kt`
  (`newName`): tên hiện mang mốc thời gian; đổi sang 16 byte ngẫu nhiên dạng hex (vẫn 32 ký tự), đúng "tên ngẫu nhiên" của SPEC 3.2;
  file tên cũ vẫn đọc và dọn được. Xong khi: test tên mới không mang mốc thời gian, file tên cũ vẫn mở được.
- [ ] **Thiết lập lần đầu không crash khi gặp lỗi ngoài dự kiến** (nguồn: review 7e-A N1, Thấp; 2026-12-19).
  `ui/onboarding/OnboardingViewModel.kt` (`createKeys`, `confirm`, `reveal`): ranh giới bắt lỗi như các ViewModel khác (`guarded`), hiện
  câu báo. Xong khi: test với bước tạo CSDL ném lỗi bất ngờ: không crash, màn hiện lỗi.
- [ ] **Xác minh hai điểm của SQLCipher đóng gói** (nguồn: review 7e-A, phần cần kiểm; 2026-12-19; có thể dời 1.1). Test instrumented
  đọc `PRAGMA compile_options` để chắc tệp tạm của SQLite nằm trong RAM (nếu không, đặt `temp_store` lúc mở CSDL), và xem lớp mở CSDL
  có giữ bản chép passphrase mà `close()` không xoá không (`data/DatabaseHolder.kt`, `data/OpenDatabase.kt`). Xong khi: có test hoặc
  kết quả ghi vào SPEC 6.2/6.6.
- [ ] **Câu báo "sai mật khẩu" khi mở sao lưu hay gói nói cả khả năng file đã bị sửa** (nguồn: review phase-4a-5a #9, Thấp; 2026-12-04).
  Khi phần bọc khoá trong header không mở được, nguyên nhân có thể là sai mật khẩu hoặc file bị sửa; app chỉ nói sai mật khẩu. Đổi câu
  ở `res/values*/strings.xml` (`backup_verify_wrong`, `import_wrong_password`) thành "Sai mật khẩu hoặc file đã bị sửa". Xong khi: hai
  chuỗi (vi, en) nêu cả hai khả năng, test chữ hiển thị xanh. (Phần định dạng: B14.)
- [ ] **Test còn thiếu cho việc mở gói từ app khác** (nguồn: review phase-3f-2 #6 phần còn lại, Thấp; 2026-12-16).
  `ReceivePackageActivity.kt`: chưa có test cho nhánh không chuyển được quyền đọc file sang màn chính; chưa có test dựng
  `ui/AppNavHost.kt` thật với một gói đang chờ; test "chỉ hai Activity mở được từ ngoài" nên xét manifest đã gộp của bản release.
  Xong khi: có ba test này.
- [ ] **Test: ghi file ảnh lỗi lúc khôi phục thì khoá của file bị xoá** (nguồn: review phase-4b-3-4b-4 #8b, Thấp; 2026-12-08).
  `data/backup/AttachmentFiles.kt` (`write`): chưa có unit test khẳng định khoá của file được xoá khi ghi thất bại (test hiện có chỉ kiểm
  không còn file dở). Thêm vào `AttachmentFilesTest`. Xong khi: test ghi lỗi thấy mảng khoá về 0 và không còn file.
- [ ] **Sao lưu tay ghi đè file có sẵn: phát hiện ảnh mất trước khi mở file đích** (nguồn: review phase-7b-backup-reasons #3, Thấp;
  2026-12-17). Bước kiểm trước khi ghi (`BackupWriter.check`, gọi từ `ManualBackup`) chỉ xét giới hạn, tag, mẫu; ảnh mất hay hỏng chỉ lộ
  ra lúc ghi, khi file người dùng chọn ghi đè đã bị mở, nên bản sao lưu cũ đó mất cùng bản dở. Trong bước kiểm, xem file của từng ảnh
  còn và đúng kích thước (không giải mã); nếu không sửa thì ghi giới hạn vào SPEC 7.1 (câu cũ ở PENDING-DEVICE đang bị bỏ). Xong khi:
  test sao lưu tay có một ảnh mất, chọn ghi đè file có sẵn: file đó giữ nguyên, màn hình nêu đúng bài.

## Android 1.1

- [ ] **Cân nhắc tăng tham số Argon2id cho máy nhanh** (chủ dự án, 2026-12-19). Trên Xiaomi 23078PND5G, mở khoá với 64 MiB,
  ops 3 (SPEC 6.1) mất 254–272 ms, dưới ngưỡng dưới 0,5 giây cũ của SPEC 10.4 (nay bỏ). Nếu làm: hiệu chỉnh tăng (ops hay
  mem) tới khoảng 0,5–1 giây trên máy đang dùng, trong giới hạn đọc của SPEC 6.1; có **lộ trình chuyển keyfile** (bọc lại DEK
  bằng tham số mới sau một lần mở khoá đúng, ghi nguyên tử, giữ được keyfile cũ nếu lỗi giữa chừng); bản sao lưu và gói chuyển
  không đổi. Đụng mã hoá và keyfile: chủ dự án duyệt và review riêng.
- [ ] **Test: tệp khoá đã mã hoá không chứa khoá dữ liệu hay khoá khôi phục** (nguồn: review phase-1a, phần thiếu test G1, Thông tin;
  2026-12-03). Thêm test trong `shared/jvmTest` (keyfile) tìm DEK và khoá khôi phục ở mọi dạng (byte, Base64, Base32, hex) trong kết
  quả `KeyfileCodec.encode`. Xong khi: test có và đạt.
- [ ] **detekt cấm thêm các API tạo cửa sổ không có FLAG_SECURE** (nguồn: review phase-1b #13, Thông tin; 2026-12-03).
  `config/detekt/detekt.yml` đã cấm hộp thoại và popup của Compose, chưa cấm các lớp hộp thoại, popup và toast của nền tảng và appcompat.
  `Toast` đang dùng hai chỗ với câu cố định (`ReceivePackageActivity`, `ui/components/AppPickers.kt`): giữ kèm lý do hoặc thay bằng
  thông báo trong app. Xong khi: detekt chặn các import này, mỗi ngoại lệ có lý do.
- [ ] **Ghi giới hạn: tiến trình bị đóng băng ở nền giữ khoá lâu hơn thời gian tự khoá** (nguồn: review phase-1b #15b, Thông tin;
  2026-12-03). Android có thể đóng băng tiến trình ở nền nên hẹn giờ tự khoá chưa chạy; app vẫn khoá trước khung hình đầu khi quay lại,
  nhưng khoá ở trong RAM lâu hơn. Ghi vào SPEC 6.6 (T8), hoặc khoá ngay khi vào nền nếu thời gian tự khoá ngắn. Xong khi: SPEC có câu
  này (hoặc có test cho cách khoá mới).
- [ ] **Hai test kiểm quá ít** (nguồn: review phase-1b T1, T2, Thông tin; 2026-12-03). `AutoLockTimerTest.defaultTimeoutIsThirtySeconds`
  so một hằng với chính nó; `SecureWindowInstrumentedTest.everyActivityOfTheAppIsKnownAndSecured` chỉ so tên Activity. Xong khi: mỗi test
  kiểm đúng điều tên của nó nói (giá trị mặc định thật; cờ bảo mật của Activity có vẽ giao diện).
- [ ] **Đọc ảnh từ nhà cung cấp: huỷ được, lỗi lạ thành "không đọc được"** (nguồn: review phase-3a #11, Thông tin; 2026-12-16).
  `data/photo/ContentPhotoSource.kt`: lần mở và đọc không huỷ được khi nhà cung cấp treo (ảnh trên mây); lỗi lạ khi đọc bị báo nhầm là
  lỗi ghi và dừng các ảnh còn lại. Dùng tín hiệu huỷ, đóng luồng khi khoá hay huỷ; lỗi lạ ở ranh giới này (trừ khoá phiên và huỷ) thành
  "không đọc được". Xong khi: test với nguồn giả bị treo và nguồn ném lỗi lạ.
- [ ] **Bỏ ảnh chạy trọn dù rời màn hay khoá** (nguồn: review phase-3a #12, Thông tin; 2026-12-16). `domain/RemovePhoto.kt`,
  `ui/editor/EditorPhotos.remove` có thể bị huỷ giữa bước xoá dòng và xoá file, hoặc không báo gì khi khoá chen trước. Chạy phần xoá
  không huỷ được; khoá chen trước thì để lại thông báo một lần như khi thêm ảnh. Xong khi: test huỷ ngay sau khi xác nhận bỏ ảnh.
- [ ] **Bốn chi tiết của ảnh trong bài** (nguồn: review phase-3a #13, Thông tin; 2026-12-16). (a) Bài mới tạo cho ảnh đầu tiên còn lại
  trống khi mọi ảnh bị từ chối: xoá nếu bài do lần này tạo và vẫn trống. (b) Dải ảnh chỉ cập nhật khi thêm xong tất cả: nạp lại sau mỗi
  ảnh. (c) Thông báo "đã dừng thêm ảnh" có thể hiện muộn. (d) Kéo ảnh đã phóng to không có biên (`ui/photos/PhotoViewerScreen.kt`).
  Vùng: `ui/editor/EditorPhotos.kt`, `ui/photos/`. Xong khi: mỗi điểm có test hoặc ghi lý do giữ nguyên.
- [ ] **Sao lưu đọc danh sách ảnh một lần** (nguồn: review phase-3a #14, Thông tin; 2026-12-16). `data/backup/RoomBackupSource.kt` truy
  vấn danh sách ảnh hai lần (manifest và danh sách bài); thêm hay bỏ ảnh giữa hai lần làm bản sao lưu tự động thất bại (an toàn, lần khoá
  sau thử lại). Đọc một lần rồi dùng lại, hoặc ghi giới hạn vào SPEC 7.3. Xong khi: test đổi ảnh giữa hai bước mà bản sao lưu vẫn đúng
  (hoặc SPEC có câu này).
- [ ] **Bổ sung test cho phần ảnh** (nguồn: review phase-3a #16, Thông tin; 2026-12-16). Test cho `RemovePhoto` và `ContentPhotoSource`;
  khoá ngay trong transaction và ngay sau commit khi thêm ảnh; `WipingBufferTest` kiểm mảng cũ bị xoá thật; "hiện một lần" kiểm phần
  hiển thị; khoá của tệp ảnh được xoá sau khi dùng; test không-bản-rõ đi qua `ContentPhotoSource`. Xong khi: các test này có và đạt.
- [ ] **Lời báo "khoá khôi phục mới chưa có hiệu lực" còn sau khi app bị đóng** (nguồn: review phase-3e-1 #9 phần còn lại, Thông tin;
  2026-12-16). Lời báo khi khoá khôi phục mới bị bỏ giữa chừng (`domain/NewRecoveryKey.kt`, hộp báo trong `ui/SecurityGraph.kt`) chỉ nằm
  trong RAM; Android đóng app lúc đang khoá thì người dùng không được báo. Giữ cờ có/không (không có khoá) qua lần khởi động lại, hoặc
  ghi giới hạn vào SPEC 6.3. Xong khi: có test hoặc SPEC có câu giới hạn.
- [ ] **Xuất Markdown: tài liệu rỗng còn lại khi huỷ lúc đang chờ lượt trước dọn xong** (nguồn: review phase-3e-2 #6 phần còn lại,
  Thông tin; 2026-12-16). `domain/ExportMarkdown.kt`: lượt mới chờ lượt cũ dọn xong mà chưa ghi dấu xuất dở; huỷ hay khoá đúng lúc đó để
  lại tài liệu rỗng mà hộp chọn đã tạo (không có nội dung). Ghi dấu trước khi chờ, hoặc ghi giới hạn vào SPEC 4.15. Xong khi: test huỷ
  trong lúc chờ thấy tài liệu rỗng bị xoá, hoặc SPEC có câu giới hạn.
- [ ] **Test cho bước áp dụng cài đặt hiển thị sau khôi phục** (nguồn: review phase-3e-2 #14 phần còn lại, Thông tin; 2026-12-16).
  `di/AppModule.kt` (`showRestoredSettings`): các test khôi phục chỉ dùng hàm giả. Xong khi: test dùng đúng hàm của `AppModule` thấy cài
  đặt hiển thị được nạp lại sau khôi phục Thay thế.
- [ ] **Header bị sửa ở phần bọc khoá thì báo "file hỏng" (phiên bản định dạng sau)** (nguồn: review phase-4a-5a #9, Thấp; 2026-12-04).
  Ở `.pdbak` v1 và `.pdpkg` v1, mọi sửa đổi trong phần bọc khoá của header đều được báo là sai mật khẩu. Ở lần đổi định dạng kế tiếp
  (BREAKING, golden mới, vẫn đọc v1): ràng phần còn lại của header vào dữ liệu xác thực của mục bọc (`shared` `backup/BackupHeader.kt`,
  `transfer/PackageHeader.kt`), cập nhật SPEC 5.4/7.2. Chỉ làm cùng lần đổi định dạng khác. Đụng định dạng: chủ dự án duyệt, review
  đầy đủ. Xong khi: test sửa từng trường của header mới báo "file hỏng", golden v1 và mới đều đọc được. (Cả Desktop 1.1.)
- [ ] **Quyết định một hay hai cặp khoá X25519 cho gói tới điện thoại và cho đồng bộ** (nguồn: review phase-4a-5a #15, Thấp;
  2026-12-04). SPEC 6.2 có một cặp khoá X25519 của điện thoại "dùng cho đồng bộ", trong khi gói kiểu `device` (SPEC 5.4) cũng bọc khoá tới
  khoá công khai đó; dùng chung một khoá cho hai giao thức không phải cách khuyến nghị. Trước khi làm ghép đôi (Giai đoạn 6): chủ dự án
  chọn tách hay dùng chung kèm lý do; ghi vào SPEC 5.4/6.2. Hiện điện thoại chưa sinh cặp khoá nào. Xong khi: SPEC ghi quyết định; nếu tách
  thì có test hai khoá không thay được cho nhau.
- [ ] **Quyết định: có bắt nhập lại mật khẩu trước khi khôi phục không** (nguồn: review phase-4b-3-4b-4 #9, Thông tin; 2026-12-08).
  Khôi phục (Gộp, Thay thế) chỉ cần phiên đang mở và gõ chữ xác nhận (SPEC 7.5), khác các thao tác quan trọng khác vốn bắt nhập lại mật
  khẩu. Vùng: `ui/backup/RestoreScreen.kt`, `domain/Restore.kt`. Xong khi: chủ dự án quyết; nếu làm thì có test (Thay thế không chạy khi
  chưa nhập lại đúng, lần sai được đếm), SPEC 7.5 và 4.2 cập nhật; nếu giữ thì ghi lý do vào SPEC 7.5.
- [ ] **Test chặt hơn cho việc nhập gói chuyển** (nguồn: review phase-5d #5b, #5c, Thông tin; 2026-12-15). `ImportPackageTest`: test
  công thức dung lượng trống kiểm đúng giá trị (đổi một hệ số thì đỏ); thêm test rời màn giữa lượt 2 (rollback, xoá file ảnh mới, gỡ dấu
  thao tác dở) và test khoá ngay sau khi lượt 2 commit. Xong khi: ba test mới đạt.
- [ ] **Cờ "đã commit" đặt đúng lúc trong khôi phục và nhập gói** (nguồn: review phase-5d #6, Thông tin; 2026-12-15).
  `data/backup/RoomRestoreStore.kt` (`inTransaction`), `domain/ImportPackage.kt`, `domain/Restore.kt`: bước báo Room đổi bảng sau khi kết
  thúc transaction không được làm một lần ghi đã commit bị coi là chưa commit (có thể dẫn tới dọn nhầm file ảnh đã commit). Xong khi:
  test giả lập bước sau commit ném lỗi thì file ảnh còn nguyên và kết quả báo thành công.
- [ ] **Back trong lúc đang lưu gói chuyển** (nguồn: review phase-5d #7, Thông tin; 2026-12-15). `ui/transfer/ImportPackageScreen.kt`,
  `ImportPackageViewModel.kt`: ở bước "Đang lưu…" chặn Back (hoặc hỏi trước khi dừng) để kết quả và câu hỏi "Xoá file gói?" không mất.
  Xong khi: test bấm Back lúc đang lưu không rời màn, màn kết quả vẫn hỏi xoá.
- [ ] **Báo riêng khi hết chỗ giữa lúc nhập gói** (nguồn: review phase-5d #8b, Thông tin; 2026-12-15). `domain/ImportPackage.kt`
  (`Failure`), `strings.xml` (vi, en): đĩa đầy trong lượt 2 báo "máy hết chỗ giữa chừng, nhật ký giữ nguyên" thay cho lỗi lưu chung, không
  kèm thông báo "bị dừng" sai. Xong khi: test với store ném lỗi đĩa đầy trả về lý do mới.
- [ ] **Bước đánh dấu "bài đã có" khi mở gói chỉ đọc** (nguồn: review phase-5d #9, Thông tin; 2026-12-15). `domain/ImportPackage.kt`
  (`ready`): đọc không qua transaction ghi, theo lô thay vì từng bài; lượt 2 vẫn kiểm lại trong transaction. Chỉ là tối ưu. Xong khi: test
  xem trước vẫn đánh dấu đúng (kể cả bài trong thùng rác) với gói lớn hơn một lô.
- [ ] **Kiểm lại file gói trước khi xoá (Android)** (nguồn: review phase-5d #10, Thông tin; 2026-12-15). `domain/ImportPackage.kt`
  (`deletePackage`): lưu kích thước file lúc lượt 2, so lại trước khi xoá; khác hay không đọc được thì không xoá và báo kèm tên file (như
  desktop, SPEC 5.4). Xong khi: test file đổi kích thước sau khi nhập thì không bị xoá.
- [ ] **SPEC 5.4: bộ nhớ cho mỗi ảnh khi nhập gói** (nguồn: review phase-5d #11, Thông tin; 2026-12-15). Câu "Mỗi ảnh nằm trọn trong RAM
  khi nhập (tối đa 32 MiB)" sửa thành tối đa hai bản cùng lúc (đọc và ghi), như khôi phục. Có thể sửa luôn trong PR dọn dẹp. Xong khi:
  SPEC ghi đúng.
- [ ] **Sao lưu thủ công: tài liệu rỗng có thể còn khi app khoá ngay sau lúc chọn nơi lưu** (nguồn: review fix-trash-purge-and-picker
  #9, Thông tin; 2026-12-15). Bước nhận tài liệu vừa chọn (`ManualBackup.claim`, gọi từ `BackupViewModel`) có thể bị huỷ trước khi ghi dấu
  "sao lưu dở"; tài liệu 0 byte còn lại, không dấu, không báo. Cho bước ghi dấu chạy trọn dù màn bị huỷ, hoặc ghi vào giới hạn đã biết ở
  SPEC 7.3. Xong khi: test huỷ giữa chừng thấy dấu vẫn được ghi, hoặc SPEC có câu này.
- [ ] **Bản sao lưu không mang bài thùng rác đã quá 30 ngày mà chưa bị dọn** (nguồn: review fix-trash-purge-and-picker #12, Thông tin;
  2026-12-15). `data/backup/RoomBackupSource.kt` và các truy vấn sao lưu trong `Daos.kt` đọc cả bài thùng rác đã quá mốc dọn nhưng vòng
  dọn chưa chạy tới. Lọc các bài đó và ảnh của chúng theo cùng mốc với vòng dọn (manifest và số đếm khớp); xem cùng lúc trường hợp vòng
  dọn hằng giờ xoá ảnh đúng lúc sao lưu đang đọc. Xong khi: test có bài quá hạn chưa dọn thì bản sao lưu không chứa bài và ảnh đó.
- [ ] **Hai khoảng trống test của dọn thùng rác và hộp chọn nơi lưu** (nguồn: review fix-trash-purge-and-picker #13c, #13e, Thông tin;
  2026-12-15). (c) Chưa có test vòng dọn hằng giờ của `DatabaseHolder` (dựng như `di/AppModule.kt`, có thư mục ảnh) xoá file ảnh của bài
  bị dọn. (e) Test JVM của màn Sao lưu không đi qua nhánh hộp "Chọn nơi lưu" cấp Activity (`PickerGate`, `AppPickers`). Xong khi: có hai
  test này.
- [ ] **Chú thích trong `RestoreSink.entry` nói quá phạm vi** (nguồn: review fix-trash-purge-and-picker #14a, Thông tin; 2026-12-15).
  Chú thích nói bài đã xoá hẳn không bao giờ quay lại qua bản sao lưu; code chỉ bỏ bài thùng rác đã quá hạn theo bản sao lưu (Gộp vẫn đưa
  bài còn sống trong bản sao lưu về, đúng quyết định đã có). Xong khi: chú thích khớp code và SPEC 4.11, 7.5.

## Desktop 1.0.1 (dời từ buổi kiểm rc1, chủ dự án 2026-12-18)

Desktop 1.0.0 phát hành từ rc1 (`main` `22bb664`) sau buổi kiểm rút gọn chỉ gồm dữ liệu và bảo mật. Các mục dưới đây đã có
test tự động (trừ khi ghi khác) nhưng chưa ai nhìn bằng mắt trên bản cài; kịch bản: `docs/PENDING-DEVICE.md` (7d-D).

- [ ] K1a: đổi chủ đề rồi mở lại app, màn khoá và thanh tiêu đề không chớp sang chủ đề khác lúc khởi động.
- [ ] Kiểm bằng mắt các sửa giao diện của #155: tiêu điểm ô mật khẩu sau lần sai, giữ phóng to qua khoá/mở khoá, lịch
  tiếng Việt và tuần từ thứ Hai, Tab rời ô nội dung, Esc đóng hộp "Đã xuất", không hỏi "Replace?" và giữ mật khẩu chuyển
  giao, câu báo sai mật khẩu cũ dưới ô, nhãn ngày khi cửa sổ hẹp, không có huy hiệu "0", dải thông báo không che tag,
  đường dẫn OneDrive ngắt dòng đúng.
- [ ] K11: kéo thả ảnh từ Explorer vào khung soạn thảo.
- [ ] K14: rê chuột thật lên dải thông báo thì dải không tự ẩn (chuột ảo của công cụ không tạo sự kiện rê).
- [ ] K13: Win+L khi hộp chọn file đang mở: kéo hộp không để lại vệt; sau khi mở khoá không ảnh nào được thêm.
- [ ] Trình đọc màn hình (NVDA, hoặc `jaccessinspector`; Narrator có thể không đọc được cây trợ năng của Java, và runtime đóng gói
  thiếu module trợ năng của JDK, xem "Desktop 1.1"): đọc tên 5 pha trăng; không đọc ký tự trong ô mật khẩu.
- [ ] Tỉ lệ màn hình 150 % và 200 %: không chữ nào bị cắt hay chồng.
- [ ] K16c trên bản cài: "Đánh dấu đã gửi" có bật ô xoá file gói thì file `.pdpkg` bị xoá (buổi rc1 cố ý không bật để kiểm
  gói; K16c đã đạt trên bản phát triển).
- [ ] **Ghi giới hạn đã biết: đổi mật khẩu không thay khoá dữ liệu** (nguồn: review 7e-D I1, Thông tin, 2026-12-18; review phase-1a #14,
  Thấp/thiết kế, 2026-12-03). Đổi mật khẩu hay tạo khoá khôi phục mới chỉ bọc lại cùng khoá dữ liệu, nên một bản sao cũ của tệp khoá
  cùng mật khẩu cũ vẫn mở được dữ liệu (cả hai app). Ghi vào "Giới hạn đã biết" của SPEC 6.3 (Android) và 6.5 (desktop), và hướng dẫn sử
  dụng: đổi mật khẩu không thu hồi một mật khẩu đã lộ; giảm thiểu bằng mã hoá ổ đĩa. Thay khoá dữ liệu khi đổi mật khẩu là việc riêng
  (đụng định dạng và khoá). Xong khi: SPEC 6.3, 6.5 và hướng dẫn có câu này. (Thay phần "ghi I1" của mục chung.)
- [ ] **Ghi giới hạn đã biết: bản cũ của bản nháp và ảnh đã bỏ trên đĩa** (nguồn: review 7e-D I6, Thông tin; 2026-12-18). Khoá của bản
  nháp không đổi qua các lần lưu, nên bản cũ của tệp bản nháp và ảnh đã bỏ còn trên đĩa vẫn giải mã được bằng khoá hiện tại khi bài còn
  trong outbox. Ghi vào SPEC 5.3 cạnh giới hạn `index.bin` cũ; giảm thiểu bằng mã hoá ổ đĩa. Xong khi: SPEC 5.3 có câu này. (Thay phần
  "ghi I6" của mục chung.)
- [ ] **Chỉ nạp thư viện native từ thư mục app** (nguồn: review 7e-D I14, Thông tin; 2026-12-18). Hai đường lùi của việc nạp thư viện
  native (JNA, Skiko) chưa được khoá tường minh. Thêm cờ tắt đường lùi của JNA vào cờ của bản đóng gói (`desktopApp/build.gradle.kts`),
  cho `NativeLibraries` kiểm cả DLL của Skiko trong thư mục app. Xong khi: có test cho kiểm tra mới, `verifyPortableLauncher` thấy cờ mới,
  và lần kiểm trên laptop (bản cài thử thiếu DLL thì báo và dừng) ghi vào PENDING-DEVICE.
- [ ] **Ghi giới hạn đã biết: dump của Windows Error Reporting** (nguồn: review 7e-D I17, Thông tin; 2026-12-18). Cờ JVM của SPEC 9.2
  không chặn được dump do Windows tạo khi một DLL native lỗi nặng, nếu máy đã cấu hình lưu dump cục bộ. Ghi vào SPEC 9.2 và README (kiểm
  cấu hình đó trên máy dùng thật). Xong khi: SPEC 9.2 và README có câu này.
- [ ] **Script cài và gỡ không đi theo liên kết bên trong thư mục cài khi xoá** (nguồn: review 7e-D, phần để thử trên máy X3; 2026-12-18).
  `desktopApp/packaging/install.ps1`, `uninstall.ps1` chỉ bỏ qua liên kết ở cấp thư mục phiên bản; chưa chắc lệnh xoá đệ quy của PowerShell
  5.1 không đi theo liên kết nằm sâu hơn. Xoá bằng cách duyệt và chỉ gỡ chính liên kết, hoặc thử trên thư mục thử rồi ghi kết quả. Xong
  khi: `InstallScriptTest` có trường hợp liên kết bên trong thư mục cài trỏ ra ngoài và đích còn nguyên.
- [ ] **Test cho các đường còn lại khi bộ đếm lần sai không ghi được** (nguồn: review fix-attempts-file-busy #5, Thấp; 2026-12-08).
  `desktopApp/.../security/DesktopVault.kt`: đã có test cho mở khoá bằng mật khẩu và đổi mật khẩu; còn thiếu mở khoá bằng tài khoản Windows,
  bật mở bằng tài khoản Windows, tạo outbox rỗng (dùng `HeldCounterFile`). Xong khi: ba test khẳng định "bộ đếm bận", phiên vẫn khoá, không
  ghi gì thêm.
- [ ] **Bước lưu lúc khoá ghi chữ trước, rồi mới làm việc huỷ chờ** (nguồn: review fix-lock-pending-ops #1, Thấp; 2026-12-06).
  `ui/MainScreenSlot.saveStep`, `ui/main/MainViewModel` (`Discards`): việc huỷ, bỏ ảnh, xoá gói chờ chạy trước lần ghi chữ, từng bài một,
  trong cùng giới hạn thời gian; đợt "Đánh dấu đã gửi" lớn có thể làm chữ chưa lưu không kịp ghi. Đổi thứ tự (sửa câu ở SPEC 5.2), gộp các
  bài của một lần "Đánh dấu đã gửi" vào một lần ghi chỉ mục, cho việc huỷ trao trễ sau mở khoá áp cùng luật với bài đang mở có chữ chưa
  lưu. (Phần hỏi khi đóng app đã xong ở #150.) Xong khi: test bước lưu quá hạn với đợt huỷ lớn vẫn ghi được chữ; việc huỷ trao trễ không
  huỷ bài đang mở có chữ chưa lưu.
- [ ] **14 mục Thông tin của lần review lại các bản sửa 7e-D (#148–#151)** (2026-12-18): báo cáo chỉ ghi số lượng; chi tiết
  không còn lưu ở đâu. Khi làm Desktop 1.0.1, rà lại bốn PR đó (đọc diff) và ghi mục mới nếu thấy vấn đề. Xong khi: đã rà và ghi kết quả.

## Desktop 1.1

- [ ] Tự khoá khi máy thức dậy (`PBT_APMRESUMEAUTOMATIC`), để app không bao giờ còn mở sau một lần ngủ đông đột ngột (không
  có `PBT_APMSUSPEND`, SPEC 5.5 giới hạn đã biết). Chủ dự án 2026-12-18: không làm cho 1.0.
- [ ] **Bớt bản sao chuỗi của mật khẩu ở giao diện desktop** (nguồn: review 7e-D I2, Thông tin; 2026-12-18). Các ViewModel (`ui/lock`,
  `ui/onboarding`, `ui/settings`, `ui/export`, `OutboxProblemViewModel`) tạo thêm `String` từ ô mật khẩu và giữ qua việc nền; chuyển sang
  byte xoá được ngay trên luồng gọi. Kiểm mật khẩu mới ở `SettingsDialog`, `ExportDialogs` nên `remember` theo nội dung ô như
  `SetupScreen`. Đụng mật khẩu: review theo CONVENTION §5. Xong khi: không còn chuyển ô mật khẩu sang `String` trong ViewModel (test quét
  hoặc test đơn vị).
- [ ] **Bắt mọi lỗi ở ranh giới của hộp Cài đặt và nút tắt tài khoản Windows** (nguồn: review 7e-D I3, Thông tin; 2026-12-18).
  `SettingsViewModel.run` chỉ bắt hai loại lỗi, `LockViewModel.disableWindowsAccount` không bắt gì; lỗi khác để hộp kẹt "bận". Xong khi:
  test với lỗi bất ngờ thấy hộp hết bận và có câu báo.
- [ ] **Bộ đếm rảnh và SPEC 5.5 khớp nhau** (nguồn: review 7e-D I4, Thông tin; 2026-12-18). `AppServices` không tính di chuột, SPEC 5.5
  ghi "mọi sự kiện… chuột". Sửa SPEC hoặc code. Xong khi: SPEC và code khớp; nếu đổi code thì có test.
- [ ] **Xuất gói bỏ qua bài và ảnh đang chờ huỷ** (nguồn: review 7e-D I5, Thông tin; 2026-12-18). `outbox/OutboxExporter` lấy mọi bài Sẵn
  sàng; chỉ giao diện lọc việc đang chờ huỷ hay bỏ ảnh. Truyền tập đang chờ vào exporter hoặc chờ việc huỷ xong trước khi xuất. Xong khi:
  test xuất khi còn việc huỷ chờ thấy gói không có bài, ảnh đó.
- [ ] **Đóng sớm bộ nhớ native khi xử lý ảnh** (nguồn: review 7e-D I7, Thông tin; 2026-12-18). `outbox/ImageNormalizer.kt`,
  `ui/main/Thumbnails.kt`: đóng mọi đối tượng Skia giữ ảnh (dữ liệu nguồn, bộ giải mã, bitmap, surface, ảnh chụp, kết quả) bằng
  `use`/`finally` trên mọi đường, kể cả đường lỗi. Xong khi: mọi đối tượng Skia trong hai file nằm trong `use` hoặc `finally`, test hiện có
  vẫn đạt. (Thay phần "I7" của mục chung.)
- [ ] **"Đánh dấu đã gửi" gắn với đúng outbox** (nguồn: review 7e-D I9 và fix-lock-pending-ops #5, Thông tin; 2026-12-06, 2026-12-18).
  Đường giao diện (`ExportViewModel` → `OutboxExporter.claimMarkSent`) không kiểm outbox của xác nhận như `confirmMarkSent`; việc chờ
  (`PendingDestroy.Draft`) không mang định danh outbox; lỗi xác nhận không khớp bị nuốt im. Gắn định danh outbox vào việc chờ, bỏ tường minh
  việc của outbox khác, báo lỗi thay vì im lặng (SPEC 5.4 "chỉ trên đúng outbox đó"). Xong khi: test việc của outbox cũ không chạy trên
  outbox mới, lỗi xác nhận có câu báo.
- [ ] **Đổi tên file gói bền như outbox** (nguồn: review 7e-D I10, Thông tin; 2026-12-18). `OutboxExporter` đổi tên tệp `.part` thành
  file gói bằng cách thường; trên Windows dùng đổi tên ghi thẳng xuống đĩa như outbox (không đè tệp có sẵn). Xong khi: có test, tệp đích có
  sẵn vẫn không bị đè.
- [ ] **Kiểm OneDrive theo đường dẫn thật ngay lần chạy đầu** (nguồn: review 7e-D I11, Thông tin; 2026-12-18).
  `security/DataDirectory.kt` chỉ so đường dẫn thật khi thư mục dữ liệu đã có; dùng đường dẫn thật của thư mục cha gần nhất đang tồn tại.
  Xong khi: test với thư mục cha là liên kết vào thư mục OneDrive giả thấy cảnh báo ở lần chạy đầu. (Thay phần "I11" của mục chung.)
- [ ] **Nhắc không dùng lại mật khẩu mở app làm mật khẩu chuyển giao** (nguồn: review 7e-D I12, Thông tin; 2026-12-18). Thêm câu nhắc ở
  hộp xuất gói (`ui/export/ExportDialogs.kt`, `strings_*.properties`). Xong khi: câu nhắc hiện (test giao diện).
- [ ] **Kiểm launcher bản portable chặt như MSIX** (nguồn: review 7e-D I15, Thông tin; 2026-12-18). `verifyPortableLauncher`
  (`desktopApp/build.gradle.kts`) kiểm giá trị có hiệu lực của cờ thay vì chuỗi con và so DLL của Skiko với jar như `verifyMsix`;
  `install.ps1` dùng danh sách cờ bắt buộc của SPEC 9.2 viết cứng và kiểm người ký của runtime. Xong khi: test có trường hợp cờ ngược và
  DLL khác jar bị từ chối.
- [ ] **Hộp chọn file dự phòng (AWT) và mục Recent** (nguồn: review 7e-D I16, Thông tin; 2026-12-18). Khi hộp Windows không tạo được,
  `ui/FileDialogs.kt` dùng hộp AWT không có cờ tránh mục Recent; tìm cách tương đương hoặc ghi giới hạn vào SPEC 5.5. Xong khi: SPEC 5.5
  ghi rõ, hoặc có kiểm cho cờ đó.
- [ ] **Không nhả khoá một tiến trình khi dọn dẹp lúc thoát quá hạn** (nguồn: review 7e-D I18, Thông tin; 2026-12-18).
  `ui/AppController.shutDown` luôn nhả khoá; nếu dọn dẹp quá hạn thì để hệ điều hành nhả khi tiến trình thoát. Xong khi: test bước dọn dẹp
  chậm thấy khoá chưa nhả trước khi dọn xong. (Thay phần "I18" của mục chung.)
- [ ] **Thứ tự đóng dịch vụ desktop** (nguồn: review 7e-D I19, Thông tin; 2026-12-18). `AppServices.close` xoá clipboard sau khi đã đóng
  cửa sổ ẩn nên lệnh xoá không có tác dụng; đảo thứ tự. Xong khi: test (clipboard giả) thấy lệnh xoá chạy khi cửa sổ còn.
- [ ] **Khoá khi đăng xuất hay ngắt phiên; trợ năng và bộ gõ trong SPEC 9.2** (nguồn: review 7e-D I20, Thông tin; 2026-12-18).
  `security/windows/WindowsSystemEventSource.kt` chỉ khoá với sự kiện khoá phiên; thêm ngắt phiên (tại chỗ và từ xa) và đăng xuất. Runtime
  đóng gói không có module trợ năng của JDK: quyết định thêm hay ghi giới hạn (ảnh hưởng Narrator/NVDA). SPEC 9.2 thêm mục T4 cho desktop
  (bộ gõ, bàn phím cảm ứng) dạng giới hạn đã biết. Xong khi: test sự kiện mới khoá app; SPEC 9.2 ghi quyết định. (Thay phần "I20" của mục chung.)
- [ ] **"Đánh dấu đã gửi" giữ bài mà không báo** (nguồn: review fix-lock-pending-ops #3, Thông tin; 2026-12-06). `MainViewModel.Discards.markSent`
  giữ bài đang mở theo trạng thái lưu, trong khi chọn lại đúng ngày cũ cũng đánh dấu "chưa lưu" (`EditorState`); thứ tự các việc chờ của cùng
  một bài không cố định. Giữ bài theo thay đổi thật, không đánh dấu "chưa lưu" khi giá trị không đổi, cố định thứ tự. Xong khi: test "Đánh
  dấu đã gửi" với bài mở chưa đổi thật, và test cùng lúc bỏ ảnh và đánh dấu gửi một bài.
- [ ] **Thao tác rơi vào màn vừa bị khoá bỏ** (nguồn: review fix-lock-pending-ops #4, Thông tin; 2026-12-06). Trong khoảng một khung hình
  sau khi khoá bỏ màn chính, cú bấm "Bỏ" ảnh hay xác nhận "Đánh dấu đã gửi" có thể không được làm và không báo (`AttachmentsViewModel.remove`,
  `ExportViewModel.confirmMarkSent`). Chuyển việc sang `MainScreenSlot` hoặc bỏ qua khi màn đã bỏ; ít nhất mở rộng "Giới hạn đã biết" của
  SPEC 5.3 cho hai thao tác này. Xong khi: có test hoặc SPEC đã ghi.
- [ ] **Cập nhật trạng thái màn hình từ luồng ngoài giao diện** (nguồn: review fix-lock-pending-ops #6, Thông tin; 2026-12-06).
  `MainViewModel.onLocked` xoá trạng thái trên luồng khoá, `ScreenModel.background` kiểm "đã bỏ" rồi mới ghi, `MainScreenSlot.handOn` gọi
  `retry` từ luồng lưu; dữ liệu có thể được ghi lại vào màn đã bỏ (chỉ trong RAM). Kiểm "đã bỏ" bên trong phép cập nhật, hoặc đưa phần xoá
  lên luồng giao diện. Xong khi: test kết quả nền tới sau khi khoá không ghi vào màn đã bỏ.
- [ ] **Test còn thiếu cho việc huỷ chờ quanh lúc khoá** (nguồn: review fix-lock-pending-ops #7, Thông tin; 2026-12-06). Thêm test: bước
  lưu quá hạn khi còn đợt huỷ, bỏ ảnh chờ; việc nền và bước lưu lúc khoá cùng làm một việc; "Đánh dấu đã gửi" với bài có trạng thái chưa lưu
  nhưng không đổi; "Đánh dấu đã gửi" cùng "Bỏ" ảnh của một bài. Test xoá gói trong `ExportMarkSentLockTest` dùng thuộc tính chỉ có trên
  Windows: ghi rõ. Có thể làm cùng các mục trên. Xong khi: các test có và xanh.
- [ ] **Test bước lưu lúc khoá với bản nháp cũ quá giới hạn tag** (nguồn: review phase-3f-1 #7 phần còn lại, Thông tin; 2026-12-16).
  Bản nháp lưu từ trước khi có giới hạn 50 tag không lưu được nữa; bước lưu lúc khoá (`ui/main/EditorViewModel`, `saveForLock`) phải giữ
  chữ trong RAM và hiện lại sau khi mở khoá. Xong khi: test khoá với bản nháp 51 tag đang sửa, mở khoá thấy đủ chữ và câu báo.

## Làm trước khi dùng desktop với nhật ký thật

- [x] **Màn hình khoá kẹt ở "Đang mở khoá" khi chương trình khác đang mở `attempts.json`.** Trên Windows không ghi đè
  được file đang có handle khác đọc (`AccessDeniedException`; thử 2000 lần với một luồng đọc: 1195 lần lỗi). Lúc mở
  khoá, vault ghi lại bộ đếm lần sai; nếu phần mềm diệt virus, bộ lập chỉ mục hay OneDrive đang mở file thì lần ghi
  lỗi, `vault.unlock` ném lỗi, `LockViewModel.unlock` không bắt nên nút ở mãi trạng thái "Đang mở khoá" tới khi khởi
  động lại app. Yêu cầu khi sửa: có thời hạn và thử lại; hết số lần thử thì báo rõ cho người dùng (đóng chương trình
  đang mở tệp rồi thử lại); **tuyệt đối không bỏ qua bộ đếm lần sai** (fail-closed: không đếm được thì không chạy
  KDF, như `FailedAttempts.beforeAttempt` hiện nay). Thuộc nhóm mật khẩu/khoá: **review độc lập đầy đủ** theo
  CONVENTION §5. Xong khi: có test giả lập file bị giữ (ghi lỗi tạm thời rồi được, và lỗi mãi), màn hình không bao
  giờ kẹt, bộ đếm không bao giờ bị bỏ qua, và báo cáo review không còn mục Cao/Trung bình. Nguồn: PR #41 (sửa
  `LockUxTest`), quyết định của chủ dự án ngày 2026-12-06.
  **Đã sửa 2026-12-08, nhánh `fix/attempts-file-busy`:** ghi bộ đếm thử lại 8 lần trong khoảng 2 giây (50 → 400 ms)
  khi lỗi là `FileSystemException` (trừ `NoSuchFileException`); hết lượt thì báo "Một chương trình khác đang mở tệp
  của Nhật Ký…", không chạy KDF; đúng mật khẩu mà không đặt lại được bộ đếm thì xoá DEK, không mở khoá. Màn khoá có
  lưới an toàn: lỗi bất ngờ nào cũng kết thúc bằng một câu báo chung, không lộ đường dẫn hay loại lỗi. Review:
  review `fix-attempts-file-busy` (lịch sử git, `623a99b`). Còn kiểm tay trên laptop: `docs/PENDING-DEVICE.md`, mục K28.
- [ ] **Theo dõi: keyfile và outbox cũng ghi qua `AtomicFiles.write`.** `desktop_keyfile.json` và `outbox/index.bin`
  có thể gặp cùng lỗi file bị chương trình khác giữ (Windows không cho thay file đang mở). Chưa thử lại ở đó: chỉ
  sửa nếu gặp thật (ghi lại lúc gặp, file nào, chương trình nào). Nguồn: chủ dự án, 2026-12-08, khi duyệt
  `fix/attempts-file-busy` (chọn chỉ thử lại trong `FailedAttempts`).
  **Đã gặp 2026-12-17 trên CI** (Windows, PR #113, `LockDropsContentTest`): `AccessDeniedException` khi `OutboxStore.list` đọc một file
  `outbox/<id>.bin` đúng lúc bản nháp đó đang được thay (cùng tiến trình); chạy lại thì đạt. Hướng sửa: `AtomicFiles.readBounded` thử lại vài
  lần khi gặp lỗi này, như `FailedAttempts`. **Đã sửa phần đọc 2026-12-18** (`fix/read-bounded-retry`): mọi lần đọc qua
  `readBounded` (bộ đếm, keyfile, outbox, cài đặt) thử lại 8 lần trong khoảng 2 giây khi tệp bị giữ, hết lượt thì ném lỗi như
  trước; test `AtomicFilesReadTest`. Phần ghi keyfile và outbox vẫn chỉ sửa nếu gặp thật.
- [ ] **Kiểm tay K16, K16b, K16c, K16d** (khoá app ngay sau khi huỷ bài, khi hộp "Huỷ bản nháp?" đang mở, sau "Đánh dấu
  đã gửi", sau khi bỏ ảnh) theo `docs/PENDING-DEVICE.md`; ghi kết quả, ngày và máy ở đó. Xong khi cả bốn mục đạt trên
  laptop. Nguồn: PR #36, #40, #42, chủ dự án ngày 2026-12-06.

## Desktop dùng thật

Gắn với **desktop 1.0**, phát hành sau Android 1.0 (chủ dự án, 2026-12-17; SPEC 11.1): xong khi 7d-D và 7e-D đạt.

Smart App Control của Windows chặn DLL chưa ký số của app (`docs/design/desktop-smart-app-control.md`). Bước nền đã xong
(0.5.4: DLL nằm trong thư mục app). Hai đường miễn phí. **Chủ dự án chọn (a), 2026-12-17**: MSIX và hồ sơ Store làm ở 7c (SPEC 11.1, Giai đoạn 7).
Cùng ngày, sau khi tìm hiểu (`docs/design/desktop-store.md`): **không tắt SAC**, kể cả trong buổi kiểm 7d; kiểm bằng bản Store
do Microsoft ký, cài riêng (Private audience). **Thay ngày 2026-12-18 (chủ dự án): đã tắt SAC, desktop 1.0 là bản portable;
Store thành tuỳ chọn** (SPEC 5.6, 11.1):

- [ ] **(a) Đưa lên Microsoft Store (MSIX, Microsoft ký lại gói).** **Tuỳ chọn từ 2026-12-18**, làm khi có tài khoản; không chặn
  desktop 1.0. Tìm hiểu xong 2026-12-17 (`docs/design/desktop-store.md`,
  PR #121); đóng gói MSIX trên CI và hồ sơ Store xong ở 7c (2026-12-17, SPEC 5.6). Còn: chủ dự án làm theo
  `docs/store/partner-center.md`, rồi kiểm bản Private audience ở 7d. Xong khi phần desktop của 7d đạt trên bản Store. Tìm hiểu, kèm nguồn chính thức: tài khoản cá nhân có miễn phí không;
  có đăng ẩn được không (chỉ chủ dự án thấy và cài); cần những gì (tên, chính sách riêng tư, ảnh, duyệt, xác minh danh tính);
  MSIX đổi gì ở nơi lưu dữ liệu, cập nhật, gỡ. Xong khi có bảng trả lời và chủ dự án quyết.
- [x] (2026-12-18, chủ dự án) **(b) Tắt Smart App Control.** Đã tắt trên laptop; kiểm trên máy: khi Off, nút On vẫn chọn được
  (bật lại được). Giữ Defender (thời gian thực, đám mây) và SmartScreen bật. Trước đó: **Không chọn** (chủ dự án, 2026-12-17); chỉ xét lại nếu bản Store vẫn bị chặn
  (`docs/design/desktop-store.md` mục 9). Microsoft ghi là bật lại được mà không cần cài lại Windows (nguồn trong báo cáo trên, đọc 2026-12-17; một
  trang khác của Microsoft vẫn ghi ngược lại). Giảm bảo vệ cho cả máy. Trước khi quyết: xem máy có nút bật lại không.
- [x] (2026-12-17, `fix/desktop-library-error`) **Báo rõ khi thiếu hay bị chặn DLL** (review gộp `fix/desktop-native-libraries` #1, 2026-12-17). Nay thiếu `jnidispatch.dll`
  thì app không mở mà không báo gì; thiếu libsodium thì chỉ báo lỗi lúc mở khoá. Sửa: đầu `main()` nạp JNA và libsodium trước
  mọi việc khác; lỗi thì hiện một hộp thoại (thiếu hay Windows chặn thư viện, cài lại) rồi thoát.

## Giai đoạn 3

- [x] (2026-12-16, `phase-3e-2`) **Backup mang theo sáu cài đặt hiển thị**, gồm cả giao diện và ngôn ngữ: Gộp giữ của máy, Thay thế lấy
  của backup (SPEC 7.1, 7.5).
- [x] (2026-12-16, `fix/review-3d`) **Review gộp 3d và bản sửa 3e-1** (review `phase-3d-and-3e-1-fixes` (lịch sử git, `623a99b`)): #1–#11 và N1 (chạm đúp ←).
- [x] (2026-12-16, `fix/backup-keep-existing-file`; gồm cả các hộp chọn để mở file) **Hộp chọn nơi lưu không mở được thì chưa báo** (review phase-3e-2 #9, 2026-12-16): khi ứng dụng Files của Android bị tắt, màn Sao lưu và
  màn Xuất chỉ quay về bước trước (không còn crash). Xong khi: có câu báo, có test.
- [x] (2026-12-16, `fix/desktop-unsaved-text`) **Desktop: khoá đúng lúc đang chuyển bài** (kiểm lại review phase-3f-1, 2026-12-16): `save()` thấy phiên đã khoá nên không ghi gì, rồi
  `editor.clear()` có thể chạy trước bước lưu lúc khoá; mất vài giây chữ cuối. Rất hẹp. Xong khi: có test khoá giữa `select()`.
- [x] (2026-12-16, `fix/desktop-unsaved-text`) **Desktop: chữ giữ lại có thể ghi đè bản nháp vừa sửa** (Claude, 2026-12-16, khi sửa #11 cho Android): nếu bước lưu lúc khoá kéo
  dài hơn thời hạn và chỉ báo lỗi sau khi người dùng đã mở khoá lại và viết tiếp chính bản nháp đó, `restoreUnsaved`
  (`MainScreenSlot.handOn` → `EditorViewModel.restoreUnsaved`) thay chữ mới bằng chữ cũ. Rất hiếm. Xong khi: desktop tạo "Bản khôi
  phục: ..." như SPEC 4.4/5.2, có test.
- [x] (2026-12-17, `fix/template-recovery`) **Mẫu bài: chữ chờ có thể ghi đè mẫu vừa sửa** (cùng nguồn): quy tắc "Bản khôi phục" chưa áp dụng cho mẫu (chủ dự án quyết cho
  bài viết). Cần lưu lúc khoá thất bại và sửa đúng mẫu đó trước khi thử lại. Xong khi: so nội dung trước khi ghi, có test.
- [x] (2026-12-16, `fix/review-3e-1-low`) **Mục Thấp của review 3e-1 ở mã đã có trên `main`** (review `phase-3e-1` (lịch sử git, `623a99b`), 2026-12-16):
  - #6 (3c): bấm Back rồi khoá trước khi hiệu ứng chuyển màn xong thì ViewModel của màn vừa rời (nội dung bài, chữ đang tìm) ở lại
    RAM tới khi mở lại app; chạm thẻ bài và tab cùng lúc thì trạng thái màn bài bị cất giữ.
  - #10 (#72): lượt lưu lúc khoá bị huỷ sau 2 giây đúng lúc bài mới vừa được chèn thì sau khi mở khoá có thể thành hai bài.
  - #11 (#72): chữ chờ từ lần khoá trước có thể ghi đè phần vừa viết thêm trong cùng bài. Cần chọn cách xử lý khi bài đã đổi.
  - #12: khoá đúng lúc trình soạn hay màn xem bài đang gọi CSDL thì app có thể crash (`SessionLockedException` không được bắt).
  Xong khi: mỗi mục có test tái hiện trước khi sửa.
- [x] (2026-12-16, `phase-3f-2`, SPEC 5.4) **Mở `.pdpkg` trực tiếp từ app khác** (chủ dự án, 2026-12-15): nhận intent `VIEW`/`SEND` cho file gói (từ
  Telegram, Drive, trình quản lý file) và đi thẳng vào màn "Nhập gói chuyển". Khi app đang khoá: chỉ giữ URI trong RAM
  tới khi mở khoá (không ghi ra đĩa, không đọc gói trước khi mở khoá), rồi mở màn nhập; khoá lại hay tiến trình chết
  thì bỏ URI. Xong khi: có test cho cả hai trường hợp (đang mở khoá, đang khoá) và mục kiểm trên máy.

- [x] (2026-12-16, `phase-3f-1`, SPEC 5.4) **Giới hạn số tag trong một gói `.pdpkg`** (review phase-5d #3, 2026-12-15): reader của `shared` chưa giới hạn
  số tag mỗi bài hay tổng số tag; một gói 2 GiB cố ý tạo ra có thể chứa hàng chục triệu tag và làm app hết bộ nhớ ở
  lượt 2 (transaction rollback, không mất dữ liệu). Hướng sửa: thêm giới hạn vào `PackageLimits` (ví dụ 50 tag/bài,
  10 000 tag/gói), kiểm ở cả writer lẫn reader; đổi luật định dạng nên cần review riêng. Xong khi: test cả hai phía.

- [x] (2026-12-17, `fix/backup-error-reason`) **Sao lưu nói rõ ảnh nào hỏng** (review phase-3a #1, 2026-12-16): một file ảnh mất hay hỏng làm mọi bản sao lưu thất
  bại với thông báo chung, có từ 4b. Từ 3a ảnh hỏng đã hiện rõ trong bài, nhưng màn Sao lưu chưa chỉ ra bài nào. Hướng sửa:
  báo ngày và tiêu đề bài có ảnh hỏng (chỉ trên màn hình, không log) để người dùng bỏ ảnh đó. Đụng tới `.pdbak`: cần review.
  Xong khi: test với một file hỏng và một file mất, thông báo chỉ đúng bài.
- [x] (2026-12-19: tách thành các mục riêng ở "Android 1.1"; #17 nằm ở "Android 1.0.1") **Các mục Thông tin của review phase-3a chưa sửa** (review phase-3a #11, #12, #13, #14, #16, #17;
  2026-12-16): đọc ảnh từ nhà cung cấp bị treo không huỷ được; bỏ ảnh rồi rời màn ngay; bài trống còn lại khi mọi ảnh bị từ
  chối, dải ảnh chỉ cập nhật khi thêm xong tất cả, kéo ảnh phóng to không có biên; sao lưu tự động đọc danh sách ảnh hai
  lần; các khoảng trống test; đường xoá tay trong thùng rác. Xong khi từng mục được sửa hoặc ghi rõ là chấp nhận.
- [ ] **Hộp chọn khoảng ngày của màn Tìm kiếm ở cỡ chữ lớn nhất** (2026-12-16): hộp chọn ngày của trình soạn đã giới hạn cỡ
  chữ trong hộp (UI review 2026-12-15), hộp khoảng ngày của 3b thì chưa. Xem lại ở buổi cắm máy rồi áp dụng cùng cách. Xong
  khi mọi nút của hộp còn trên màn hình ở cỡ chữ 200 %.
- [x] (2026-12-16, review `phase-3e-1` (lịch sử git, `623a99b`)) **Review 3e-1 phải gồm bản sửa mất chữ khi khoá lúc đang soạn** (chủ dự án, 2026-12-16): `domain/Autosaver.kt` (`Autosaver`,
  `AutosaveRegistry`), `ui/editor/EntryAutosave.kt`, `EditorViewModel.kt`, `resumeUnsavedText` trong `ui/LockNavigation.kt`, test
  `EditorLockTest`, `AutosaverTest`; SPEC 4.4, 6.6. Câu hỏi cho người review: còn đường nào làm mất chữ hay tạo bài trùng; chữ
  chờ nằm trong RAM khi app đang khoá (ngoại lệ có chủ ý) có bao giờ ra khỏi đó không. "Xoá toàn bộ dữ liệu" (3e-1) phải bỏ cả
  chữ đang chờ này. Xong khi báo cáo 3e-1 có mục này.
- [x] (2026-12-16, review `phase-3e-1` (lịch sử git, `623a99b`)) **Review 3e-1 phải gồm phần xoá trạng thái tab khi khoá của 3c** (chủ dự án, 2026-12-16): `ui/LockNavigation.kt`
  (`leaveProtectedScreens`), `ui/MainTabs.kt` (`openTab`, `restoreHiddenTabs`), `ui/TabsGraph.kt`, test `MainTabsTest`,
  `NavLockInstrumentedTest`, `SearchScreenTest` (chữ và ngày đang tìm không vào saved state); mục 6.6 và 4.7 của SPEC. Câu hỏi
  cho người review: còn đường nào để trạng thái, ViewModel hay saved state của một tab sống qua lần khoá (app ở nền, tiến trình
  bị giết rồi dựng lại, khoá đúng lúc đang chuyển tab)? Xong khi báo cáo 3e-1 có mục này.

- [x] (2026-12-17, `fix/archive-read-limits`) **Gia cố thêm việc đọc gói `.pdpkg` và `.pdbak` lạ:** độ lồng nhau, số phần tử, kích
  thước manifest và tổng kích thước khai báo (SPEC 7.1, 5.4).
- [x] (2026-12-17, `fix/backup-error-reason`; kiểm trên máy ở PENDING-DEVICE) **Nhật ký vượt giới hạn của bản sao lưu thì báo đúng lý do** (review 2026-12-17, mức Thấp; gần như không thể gặp). Hiện báo "thử lại", sao lưu tự
  động lặp ở mỗi lần khoá, và file chọn ghi đè bị mở trước khi manifest được kiểm. Hướng sửa: kiểm manifest trước khi mở
  file đích; lỗi riêng, thuộc nhóm chờ 24 giờ (SPEC 7.3). Xong khi có test cho sao lưu thủ công và tự động.
- [x] (2026-12-17, `fix/tag-name-length`, SPEC 4.10, 7.1) **Độ dài tên tag:** 64 ký tự khi gõ trên Android, 256 ký tự thô trong `.pdbak`.
  Gồm cả tag dài hơn 256 ký tự gõ trước khi có giới hạn (2026-12-17, review gộp `fix/tag-name-length` #6): báo tên tag cần đổi.

## Giai đoạn 7: gia cố và phát hành

- [x] (2026-12-17, `fix/android-password-compare`) **Android: so ô nhập lại mật khẩu hằng thời gian** (review gộp 7a #2, mức Thấp, 2026-12-17). `ui/components/NewPasswordForm.kt`
  so hai ô bằng `==` (SPEC 6.7 cấm); desktop đã dùng `sodium_memcmp` (`sameSecret`). Unit test Android không nạp được libsodium,
  nên cần một chỗ tiêm phép so (fake trong test). Xong khi mục 9.3 "không còn mục cấm 6.7" tick được.
- [x] (2026-12-17, `fix/cross-platform-transfer`: thêm mục loại trừ tường minh) **Android 16: mục `cross-platform-transfer` trong `data_extraction_rules.xml`** (review gộp 7a #13, Thông tin, Nghi ngờ).
  Đối chiếu tài liệu Android 16: thiếu mục này thì chuyển sang iOS lấy gì của app. Nếu cần, thêm mục loại trừ và cập nhật
  `DataExtractionRulesTest`. Dữ liệu vẫn mã hoá bằng khoá Keystore không rời máy.

- [x] (2026-12-16, `phase-3e-2`, SPEC 4.15) **Cảnh báo khi hiện khoá khôi phục mà có dịch vụ trợ năng đang bật (Android).** Màn hiển thị 14 nhóm là chữ
  thường: trình đọc màn hình đọc được (người khiếm thị cần thế để chép), nhưng một dịch vụ trợ năng độc hại cũng đọc
  được (T3). Khi hiện khoá, nếu `AccessibilityManager` cho thấy có dịch vụ trợ năng đang bật thì hiện một cảnh báo ngắn
  (tắt các app trợ năng không tin cậy trước khi chép); không cảnh báo khi không có dịch vụ nào. Không đổi cách hiện
  khoá. Xong khi: test với `AccessibilityManager` bật/tắt, cảnh báo hiện đúng lúc. Nguồn: chủ dự án, 2026-12-15, khi
  duyệt `fix/password-a11y-exposure`. Dùng chung bộ phát hiện dịch vụ trợ năng với mục 9.1 "Phát hiện dịch vụ accessibility bên thứ ba đang bật"
  (cảnh báo trong Cài đặt, mục 4.15), không viết hai cách phát hiện (review fix-password-a11y-exposure #10).

- [ ] **Narrator đọc tên 5 pha trăng (desktop).** Bật Narrator, dùng Tab đi tới từng nút tâm trạng: Narrator đọc
  "Rất tệ", "Không vui", "Bình thường", "Vui", "Rất vui" (`docs/design/desktop-ui.md` mục 5). Nguồn:
  `docs/PENDING-DEVICE.md`, mục "Giao diện mới", dời sang Giai đoạn 7 theo quyết định của chủ dự án ngày 2026-12-06.
- [ ] **Giao diện desktop ở tỉ lệ màn hình 200 %.** Windows Settings → Display → Scale 200 %: màn hình khoá, thiết lập,
  màn hình viết, các hộp thoại, hộp chọn file hiển thị sắc nét, không chữ nào bị cắt. Nguồn: `docs/PENDING-DEVICE.md`,
  mục "Giao diện mới" (100 % và 150 % kiểm ở phase 5c), dời sang Giai đoạn 7 theo quyết định của chủ dự án ngày
  2026-12-06.

- [x] (2026-12-17, `fix/desktop-lock-while-opening`: kiểm phiên và mở màn chính, khoá và bỏ màn chính chạy trọn dưới một khoá; `DesktopSession.awaitCleanup` sửa như Android) **Desktop: khoá đúng lúc màn chính đang mở ra.** Giữa lúc `AppController.showMain` kiểm phiên và lúc `MainScreenSlot.open`
  đặt màn chính có một khe cỡ micro giây. Khoá từ luồng khác chạy trọn trong khe đó thì màn chính mở trên phiên đã khoá,
  và chữ đang chờ mất ở lần khoá sau. Sửa: kiểm lại phiên sau khi đặt, đã khoá thì trả chữ về ô chờ. Nguồn:
  review `fix-desktop-late-text` (lịch sử git, `623a99b`), lượt 2 #5.

## Bảo trì build

- [ ] **`WindowsFileDialogTest` chập chờn trên CI** (2026-12-18): `a save dialog is modal to the app window and Esc-like closing
  cancels it` trượt một lần ở PR #153 (chỉ sửa tài liệu), chạy lại thì đạt:
  https://github.com/itssamuelnguyen-vn/private-diary/actions/runs/50245346772. Chủ dự án: trượt lần thứ hai thì điều tra
  nguyên nhân; **không** thêm cơ chế tự chạy lại để che lỗi. Ghi mỗi lần trượt (ngày, link) vào đây.

- [ ] **Cập nhật JRE đóng gói theo quý (SPEC 9.3).** Đợt bản vá bảo mật (CPU) kế tiếp của Oracle và Adoptium: tháng 1/2027.
  Làm theo quy trình ở SPEC 9.3 (tải, kiểm SHA-256 ba nguồn, đổi phiên bản trong SPEC và `tool/build_portable.ps1`,
  tăng phiên bản app, build lại). Xong khi bản mới đã cài và mục này ghi đợt kế tiếp (tháng 4/2027). Nguồn: rà 7a, 2026-12-17.

- [ ] **Cảnh báo deprecated còn lại** (rà `--warning-mode all`, 2026-12-15; `chore/gradle-deprecations` đã sửa cú pháp
  `by registering`, cờ native access của JVM test và override clipboard). Còn lại, chưa sửa vì đổi hành vi:
  - `createComposeRule()` (11 test desktop) → `androidx.compose.ui.test.junit4.v2.createComposeRule`: bản v2 dùng
    `StandardTestDispatcher`, coroutine xếp hàng thay vì chạy ngay, nên phải xem lại từng test chờ (`waitUntil`).
  - `BasicTextField(value, onValueChange)` ở `desktopApp/.../ui/main/EditorPane.kt:112, 131` → bản `TextFieldState`:
    đổi cách soạn thảo (tự lưu, con trỏ, IME), cần test giao diện và kiểm tay trên laptop.
  - Cảnh báo `tools:node="remove"` không có gì để gỡ khi gộp manifest của unit test (`processFullDebugUnitTestManifest`):
    vô hại; các dòng `remove` là lớp chặn quyền của WorkManager/biometric cho bản thật, phải giữ.
  - `sun.misc.Unsafe::arrayBaseOffset` từ `androidx.datastore` (protobuf): chờ thư viện cập nhật.

- [ ] **Xử lý cảnh báo deprecated trước khi nâng Gradle 10.** Build hiện báo "Deprecated Gradle features were used in
  this build, making it incompatible with Gradle 10" (Gradle 9.9.3, thấy khi chạy `quickCheck` ngày 2026-12-06). Chạy
  `cmd.exe /c gradlew.bat quickCheck --warning-mode all` để liệt kê từng cảnh báo và nguồn của nó (script của repo hay
  plugin), sửa phần của repo, ghi lại phần do plugin. Xong khi `--warning-mode all` không còn cảnh báo nào từ script của
  repo. Làm trước khi nâng wrapper lên Gradle 10. Nguồn: chủ dự án, 2026-12-06.
- [ ] **Kiểm một lần: build release không để lại bí mật ký trên đĩa** (nguồn: review phase-7b-signing-compare-cleanup #4, Thấp, Nghi ngờ;
  2026-12-17). Phần tiến trình nền đã sửa (`tool/build_apk.ps1`); chưa xác nhận thư mục cache và lịch sử của Gradle/AGP không giữ giá trị
  đó. Dùng keystore và mật khẩu thử (không dùng khoá thật): build release qua `tool/build_apk.ps1`, rồi tìm chuỗi mật khẩu thử trong
  `.gradle` của dự án, thư mục build và thư mục Gradle của người dùng. Xong khi: ghi kết quả (không thấy, hoặc cách sửa) vào mục này.
- [ ] **Nâng Navigation: kiểm lại việc bỏ qua Intent từ app khác** (nguồn: review 7e-A, Thông tin; 2026-12-19). Câu "MainActivity không đọc
  Intent của app khác" của SPEC 9.1 dựa vào hành vi của thư viện Navigation hiện dùng. Mỗi lần nâng `navigation` trong
  `gradle/libs.versions.toml`: kiểm lại (changelog, hoặc test instrumented mở `MainActivity` kèm extras từ ngoài thì vẫn ở màn khoá).
  Xong khi: có test đó, hoặc bước này ghi vào quy trình nâng thư viện.
- Thêm vào mục có sẵn "`WindowsFileDialogTest` chập chờn trên CI" (review phase-5c-ui N1, chủ dự án đã quyết không sửa lúc đó): "Cùng
  cách theo dõi cho `LockUxTest` › the fifth wrong password shows the countdown at once (trượt một lần trên CI 2026-12-06, chạy lại đạt)."

## Gia cố tuỳ chọn (từ các review; chủ dự án chọn làm hay bỏ)

- [ ] (Tuỳ chọn, Android 1.0.1) **Gia cố tạo keyfile lần đầu** (nguồn: review 7e-A, phát hiện bị bỏ P2, gợi ý gia cố; 2026-12-19).
  `domain/KeyCrypto.kt`: tạo keyfile lần đầu từ chối khi đã có keyfile; `domain/OnboardingInteractor.kt`: chỉ cho bật vân tay ngay sau thiết
  lập (không nhập lại mật khẩu) khi máy có vân tay mạnh. Đụng keyfile: chủ dự án duyệt. Xong khi: test tạo khi đã có keyfile ném lỗi, file
  không đổi.
- [ ] (Tuỳ chọn, Android 1.1 + Desktop 1.1) **Hàm mã hoá từ chối khoá đã bị xoá** (nguồn: review 7e-D, ghi chú phụ lục; 2026-12-18).
  `shared` `crypto/Aead.kt` (`seal`), `SecretStream.kt` (`encrypt`) không kiểm khoá còn sống như các hàm giải mã; thêm làm lưới an toàn.
  Đụng mã hoá: review theo CONVENTION §5. Xong khi: test mã hoá với khoá đã xoá bị từ chối.
- [ ] (Tuỳ chọn, Android 1.1 + Desktop 1.1) **Bắt thêm lỗi tên mục khi đọc file nén** (nguồn: review 7e-A, phát hiện bị bỏ C5; 2026-12-19).
  `shared` `container/ArchiveSource.kt`: đổi thêm loại lỗi tham số của bộ đọc zip thành "file hỏng" (bản Android cũ chưa kiểm được). Xong
  khi: test với tên mục không hợp lệ báo "file hỏng".
- [ ] (Tuỳ chọn, Android 1.1 + Desktop 1.1) **Che `toString` của các lớp siêu dữ liệu sao lưu và gói** (nguồn: review 7e-A, Thông tin;
  2026-12-19). `BackupManifest`, `PackageManifest`, `PackageSummary`, `VerifiedPackage` như các lớp nội dung đã che. Xong khi: test
  `toString` không có id, ngày, `device_id`.
- [ ] (Tuỳ chọn, Desktop 1.1) **Phía ghi gói tự kiểm giới hạn byte của phía đọc** (nguồn: review 7e-A, phát hiện bị bỏ C4; 2026-12-19).
  `shared` `transfer/PackageWriter.kt`: kiểm giới hạn mỗi dòng và tổng của `PackageLimits` khi ghi (hiện chỉ nhờ giới hạn của bản nháp).
  Xong khi: test ghi một mục vượt giới hạn bị từ chối trước khi tạo file.
- [ ] (Tuỳ chọn, Android 1.1) **Đo bộ nhớ khi mở một bài rất lớn** (nguồn: review 7e-A, phát hiện bị bỏ D1; 2026-12-19). Bài gần giới hạn
  16 MiB: mở, sửa, sao lưu, xuất Markdown trên máy; ghi số đo bộ nhớ. Xong khi: có số đo ở PENDING-DEVICE.
- [ ] (Tuỳ chọn, Android 1.1) **Mẫu bị xoá trước khi trình soạn mẫu đọc xong** (nguồn: review phase-7b-secure-delete-templates #9, Thông
  tin; 2026-12-17; người review ghi "không bắt buộc"). `ui/templates/TemplateAutosave.kt`: lần lưu báo lỗi mãi thay vì thành "Bản khôi phục".
  Xong khi: test mở trình soạn cho mẫu đã bị xoá, gõ chữ, chữ vào một mẫu mới.
- [ ] (Tuỳ chọn, Desktop 1.1) **Đường dẫn cài đặt có ký tự ngoài code page ANSI** (nguồn: review fix-native-libraries-and-tag-length #4,
  Thông tin; 2026-12-17; "ghi nhận, chưa sửa"). Tham số dòng lệnh của shortcut có thể hỏng khi thư mục hồ sơ người dùng có ký tự ngoài code
  page ANSI (app không mở, không nạp nhầm file). Ghi vào README hoặc SPEC 5.6, và cho `verifyPortableLauncher` thử thêm đường dẫn có dấu.
  Xong khi: giới hạn được ghi, hoặc task kiểm đạt với đường dẫn như vậy.

---
