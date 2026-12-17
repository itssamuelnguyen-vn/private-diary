# Review gộp ba PR: #104, #107, #108

## Phạm vi
- Xem `git diff origin/main HEAD` trên bản gộp `main` với các nhánh, đọc theo CLAUDE.md, CONVENTION.md và SPEC 5.5, 5.6, 6.6, 9.1.
- Lần theo code liên quan: `AppController`, `MainScreenSlot`, `MainViewModel`, `LockViewModel`, `CloseGuard`, `AutoLock`, `DesktopVault.openInto`, `Strings` và `UnexpectedErrors`.
- Đọc bytecode JNA 5.19.1 và lazysodium-java 5.2.0 bằng `javap` (lấy từ thư mục portable đã build) để xem các loại lỗi có thể ném ra.
- Đọc tài liệu Auto Backup của Android (developer.android.com, mục "Configure Cross-Platform Transfers").
- Không sửa repo, không chạy Gradle, test hay app. CI của #104, #107, #108 đều xanh (`apk` và `check`).

## Kết luận
- Không có mục Cao.
- Có **1 mục Trung bình**: test mới của #107 rất có thể không chứng minh được gì (#1). Bản sửa trong code của #107 thì đúng.
- #104 và #108 chỉ có mục Thấp hoặc Thông tin.

## Phát hiện

| # | PR | Mức độ | file:dòng | Mô tả | Kịch bản | Cách sửa đề xuất |
|---|---|---|---|---|---|---|
| 1 | #107 | Trung bình | `desktopApp/src/jvmTest/.../ui/LockDropsContentTest.kt:83-96` | Test `a lock while the main screen opens…` gần như chắc chắn qua mà không chạm tới cuộc đua cần kiểm. Vì vậy nó vẫn xanh khi bỏ `screenGuard`, trái CONVENTION 4 ("run it to see it fail"). | 1) `typeAndUnlock(wait=false)` bấm Mở khoá. Argon2id và `vault.unlock` chạy trên IO, chưa xong. 2) `app.waitFor(LOCK_SCREEN)` trả về ngay, vì `CenteredPanel(UiTags.LOCK_SCREEN)` của màn khoá cũ vẫn đang hiện (LockScreen.kt:67). 3) `waitUntil { mainScreenModel == null }` đúng ngay, vì đang khoá. 4) `awaitCleanup` trả về true nhờ lượt dọn của `lockAndWait()` trước đó. 5) Dòng 95 đặt lại `beforeMainOpens = {}`, rồi `@AfterTest` gọi `scope.cancel()`, nên `showMain` (và hook) có thể không bao giờ chạy. Không có gì xác nhận hook đã chạy. Thêm vào đó, dù hook có chạy, `Thread.sleep(300)` chỉ bắt được lỗi khi luồng khoá chạy xong trong 300 ms. CI chậm thì test cho kết quả đúng giả (qua nhầm), không phải lỗi giả. | Trong hook: đếm một `CountDownLatch` và giữ lại `Thread` khoá. Thay sleep bằng vòng chờ có hạn cho tới khi `session.state == LOCKED` và luồng khoá ở trạng thái `BLOCKED` hoặc `TERMINATED`. Trong test: `hookRan.await(10 s)`, `lockThread.join()`. Ghi lại `screen.value` trước khi mở khoá rồi chờ `screen.value !== before && screen.value is Screen.Lock && mainScreenModel == null`. Bỏ tạm `synchronized(screenGuard)` để thấy test đỏ (ghi việc này vào báo cáo). |
| 2 | #107 | Thấp | `desktopApp/src/jvmMain/.../security/DesktopSession.kt:89-105` | `lastCleanup` nay được gán trước khi các listener chạy, nhưng `execute(task)` lại chạy sau chúng và không nằm trong `finally`. `runStep` chỉ bắt `Exception`. | Một listener ném `Error` (OOM, StackOverflowError, NoClassDefFoundError) thì `lock()` thoát trước `execute`. `lastCleanup` trỏ tới một FutureTask không bao giờ chạy, nên mọi lần mở khoá sau (`openInto` gọi `awaitCleanup()` không giới hạn, DesktopVault.kt:414) treo mãi. DEK cũ không bị xoá và outbox không đóng. Trước PR, trường hợp này cũng không xoá DEK, nhưng mở khoá vẫn chạy tiếp. Rất hiếm. | `try { lockListeners.forEach { … } } finally { task?.let(cleanupExecutor::execute) }`. |
| 3 | #107 | Thấp (có từ trước, nằm ngay trong khối PR sửa) | `desktopApp/src/jvmMain/.../ui/AppController.kt:226-233` | `mainSlot.drop()` đứng trước `mutableScreen.value = lockScreen(...)`. Nếu `drop()` ném lỗi (`MainViewModel.onLocked()` → `editor/attachments/export.onLocked()`) thì `runStep` nuốt lỗi và màn hình không chuyển sang màn khoá. | Phiên đã LOCKED nhưng `Screen.Main(model)` vẫn hiện danh sách và chữ. Thêm nữa, `leaving` chưa được đặt nên bước lưu không thấy chữ. | Đặt màn khoá trong `finally`, hoặc đặt nó trước `drop()` (cả hai vẫn trong guard). |
| 4 | #107 | Thông tin | `AppController.kt:113-117` và `192, 195` | `screenGuard` và `beforeMainOpens` được khai báo sau khối `init`, mà `init` đã đăng ký `onLocked`. Một lần khoá xảy ra giữa lúc dựng đối tượng sẽ gặp `synchronized(null)`. Hiện không xảy ra được, vì `vault == null` cho tới `start()` nên `onLocked` trả về trước guard. | (dễ vỡ khi sửa sau này) | Đưa hai khai báo lên trên `init`. |
| 5 | #107 | Thông tin | `MainScreenSlot.open` / `MainViewModel.reopen` | Ở nhánh đua (khoá ngay sau `open`), `reopen(id)` chưa kịp chạy nên `saveForLock` trả về `Saved(null)`. Lần mở khoá sau không mở lại bản nháp cũ. Không mất chữ: bản nháp vẫn nằm trong outbox, chỉ mất id. Cũng giống như khi khoá ngay sau một lần mở khoá bình thường. | — | Không cần sửa. Nếu muốn giữ id: khi `editor.state == null`, cho `saveForLock` trả về `opening.itemId`. |
| 6 | #108 | Thấp | `desktopApp/src/jvmMain/.../NativeLibraries.kt:24-31` | Chỉ bắt `LinkageError` và `RuntimeException`. `com.sun.jna.Native.<clinit>` ném `java.lang.Error` trơn khi `jnidispatch.dll` khác phiên bản native (bytecode: `isCompatibleVersion("7.0.4", …)` → `new java/lang/Error`). | `app\\jnidispatch.dll` lấy từ một JNA khác phiên bản (chép tay hoặc trộn bản cài) → `Error` thoát ra khỏi `missing()` → `UnexpectedErrors` chỉ ghi lại → chưa có cửa sổ AWT nào → JVM thoát mà không báo gì, như trước PR. Khó xảy ra, vì `install.ps1` chép trọn cả thư mục phiên bản. | Thêm `catch (e: Error) { if (e is VirtualMachineError) throw e; false }`, hoặc bắt `Throwable` trừ `VirtualMachineError`. Thêm một ca test với `Error("incompatible")`. |
| 7 | #108 | Thông tin | `NativeLibraries.kt:17-22` | `loadSodium` cần JNA (`Native.register`, `Native.POINTER_SIZE` trong `LibraryLoader`). Thiếu riêng `jnidispatch.dll` thì hộp thoại nêu cả "jnidispatch.dll, libsodium.dll". Test chủ động ghi nhận đúng hành vi này (`missing(blocked, blocked)`). | Người dùng tưởng thiếu hai file. Lời khuyên "cài lại" vẫn đúng. | Nếu JNA hỏng thì không thử libsodium nữa, chỉ nêu `jnidispatch.dll`. |
| 8 | #108 | Thông tin | `Main.kt:47-51`, `Strings.kt` | `Strings.use(...)` chỉ chạy trong `AppServices.environment()`, nên hộp thoại luôn bằng tiếng Việt, kể cả khi người dùng đã chọn English. | — | Chấp nhận được. Nếu muốn: đọc `ui_language.json` bằng Java thuần trước khi hiện hộp thoại, hoặc hiện song ngữ. |
| 9 | #108 | Thông tin | `NativeLibraries.kt:34-37` | `JOptionPane.showMessageDialog` được gọi từ luồng `main`, không phải EDT. Trên thực tế vẫn chạy. Hộp thoại không được loại khỏi chụp màn hình (`WindowsDisplayAffinity` cần JNA, nên chưa cài được), nhưng nó chỉ chứa tên file. | — | Không bắt buộc: bọc trong `SwingUtilities.invokeAndWait`. |
| 10 | #108 | Thông tin | `NativeLibrariesMissingTest.kt` | Test chỉ dùng loader giả. Bộ nạp mặc định thật (`Native.POINTER_SIZE`, `Sodium.primitives`) gặp DLL thiếu thật thì chưa được kiểm. | — | Cho `NativeLibrariesProbe` in ra `NativeLibraries.missing()` và trong `NativeLibrariesTest` kiểm tên file được nêu cho từng trường hợp thiếu (chạy trên Windows CI). |
| 11 | #104 | Thông tin (Nghi ngờ) | `androidApp/src/main/res/xml/data_extraction_rules.xml:30-40` | Tài liệu Android ghi `<platform-specific-params bundleId teamId contentVersion/>` là bắt buộc. Tệp không có thẻ này. AOSP công khai (main) chưa có code `cross-platform-transfer`, nên chưa xác nhận được hệ thống làm gì khi thiếu thẻ. | Những gì kiểm được: bản trước QPR2 duyệt cây XML và bỏ qua mọi thẻ không trùng tên mục đang cần, nên không ảnh hưởng `cloud-backup` hay `device-transfer`. Lỗi phân tích chỉ hỏng mục đang được hỏi và kết quả là `isFullBackupEnabled` trả false (đóng an toàn). Trên QPR2: nếu thiếu params làm mục bị bỏ qua, tài liệu nói mục vắng mặt thì "fully enabled". Nhưng không có bundleId/teamId thì không có app iOS nào nhận, và dữ liệu vẫn mã hoá bằng khoá Keystore. Không có đường nào làm hệ thống chuyển nhiều hơn trước. | Kiểm trên máy Android 16 QPR2 (đã có trong buổi 7d): cài bản release, chạy `adb logcat -s BackupManagerService FullBackup BackupScheme`, rồi `adb shell bmgr backupnow <pkg>` (cloud, local transport) và phép thử D2D (`settings put secure backup_local_transport_parameters is_device_transfer=true`). Xác nhận không có "Failed to interpret the backup scheme" và bản sao lưu rỗng. Chưa cần thêm params giả. |
| 12 | #104 | Thông tin | `data_extraction_rules.xml:27`, `docs/SPEC.md` (9.1), `DataExtractionRulesTest.kt:29` | Chú thích XML ghi "Opt-in", còn SPEC 9.1 ghi "theo tài liệu là tự bật". Hai chỗ đọc ngược nhau. Tài liệu Android ghi mục vắng mặt thì "fully enabled", nhưng bắt buộc có params ghép app. Test không kiểm `platform="ios"`: sai thuộc tính thì mục bị bỏ qua, vô hại nhưng không bị bắt. | — | Thống nhất câu chữ: "cần params của app iOS mới chuyển được; app không có nên không chuyển; tệp vẫn loại trừ hết". Thêm `assertEquals("ios", getAttributeValue(null, "platform"))`. |

## Đã kiểm và thấy đúng

### #107
- **Không có deadlock.** Thứ tự khoá luôn là `screenGuard` → monitor của `MainScreenSlot` → `session.guard` (giữ rất ngắn).
  - `handOn` chỉ lấy monitor của slot và không bao giờ lấy `screenGuard`.
  - Listener của session chạy ngoài `session.guard`.
  - `MainViewModel` được tạo trong guard nhưng không chờ gì: `refresh`, `reopen`, `restoreLate` chỉ khởi chạy coroutine; `restore` chạy UNDISPATCHED rồi treo ở `withContext(io)`.
  - `onLocked` từ luồng app-timers (AutoLock), luồng cửa sổ tin nhắn (Win+L, ngủ) hay EDT (Ctrl+L, `shutDown`) chỉ chờ EDT nhả guard. EDT trong `showMain` không chờ luồng nào.
  - `clearIfOurs` chạy trước guard.
  - Các monitor `@Synchronized` của `DesktopVault` (`openInto` → `awaitCleanup()`) không bao giờ được lấy trong `showMain` hay `onLocked`.
- **Cách sửa đúng.** Session chuyển sang LOCKED trước khi listener chạy. Nếu `showMain` đọc UNLOCKED thì `onLocked` của lần khoá đó buộc phải chạy sau khi màn chính mở, rồi bỏ nó đi. Bước lưu (`execute` chạy sau listener) tìm thấy `leaving`.
- **Chữ chờ không mất ở nhánh đua.** `unsaved` được đặt vào editor đồng bộ, `late` vào `editor.late.hold` cũng đồng bộ, và đều được `saveForLock`/`handOn` giữ lại.
- **Chỉ `showMain` đặt `Screen.Main`.** Các chỗ gán khác (`start`, `confirmOneDrive`, `route`, KeyMissing → Setup, `afterUnlock` cho OutboxProblem/KeyfileProblem) không bao giờ đặt màn chính.
- **`DesktopSession`.** Gán `lastCleanup` trong guard trước khi đặt LOCKED là đúng: `CloseGuard`, `shutDown` và `openInto` không còn chờ nhầm lượt dọn cũ. Thứ tự FIFO vẫn giữ được, vì mọi `session.open` đều đi sau `awaitCleanup()`. Với executor đồng bộ trong test, không listener nào của app gọi `awaitCleanup` không giới hạn.
- **`DesktopSessionTest` mới phân biệt được trước và sau bản sửa, và ổn định.** Listener thấy `false` vì task chưa được gửi đi. `awaitCleanup(50)` trả false vì bước lưu bị chặn tới 2 s.

### #108
- `UnsatisfiedLinkError` (thiếu hay bị Smart App Control chặn, cả `Native.register` của libsodium), `NoClassDefFoundError` ở lần thử thứ hai, `ExceptionInInitializerError` (đều là `LinkageError`), `IllegalStateException` (từ `installedSodium` và `sodium_init`) và `LibraryLoadingException`/`ResourceLoaderException` (`RuntimeException`) đều được bắt.
- `Native.POINTER_SIZE` không phải hằng lúc biên dịch, nên truy cập nó thực sự kích hoạt `<clinit>`.
- Gọi `Sodium.primitives` sớm không đổi thứ tự nào nguy hiểm: `lazy` có đồng bộ, khi lỗi thì không lưu kết quả, kết quả `randomBytes` bị bỏ, không ghi log. JNA đọc các thuộc tính `jna.*` y như trước.
- Hộp thoại không chứa nội dung nhật ký. `exitProcess(1)` chạy trước khi lấy InstanceLock hay mở phiên. Key `native_missing` có ở cả hai bundle.

### #104
- Đủ 9 domain, `path="."`, không có `include`.
- Tên thẻ và thuộc tính `platform="ios"` đúng theo tài liệu.
- Test kiểm cả ba mục và phát hiện mục thiếu hay `include` lạc.

## Kết quả xử lý

| # | Kết quả |
|---|---|
| 1 | Đã sửa: test giữ lần mở khoá ở đúng khe cho tới khi luồng khoá chờ guard hoặc đã xong, rồi đòi một màn khoá mới; không có guard thì test đỏ. |
| 2 | Đã sửa: lượt dọn của desktop chạy trong `finally` sau listener. |
| 3 | Đã sửa: màn khoá được đặt trong `finally` sau `drop()`. |
| 4 | Đã sửa: khai báo guard đưa lên trên `init`. |
| 5 | Ghi nhận, không cần sửa. |
| 6, 7 | Đã sửa: bắt mọi `Error` trừ `VirtualMachineError`; JNA hỏng thì chỉ nêu `jnidispatch.dll`; có test. |
| 8 | Ghi nhận: hộp thoại bằng tiếng Việt (mặc định của app). |
| 9 | Đã sửa: hộp thoại mở trên luồng giao diện. |
| 10 | Ghi nhận, chưa thêm. |
| 11 | Thêm mục kiểm trên máy Android 16 QPR2 vào PENDING-DEVICE. |
| 12 | Đã sửa câu chữ và test kiểm `platform="ios"`. |
