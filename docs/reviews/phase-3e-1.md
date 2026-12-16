# Review bảo mật: Giai đoạn 3e-1 (cài đặt bảo mật, xoá toàn bộ dữ liệu), kèm phần xoá tab khi khoá (3c) và bản sửa mất chữ khi khoá (#72)

- PR #74 (`phase-3e-1`, HEAD `55b9a75`), một commit trên `origin/main` (`bd249d8`): `55b9a75` feat(security): add the security settings and delete all data
- Ngày: 2026-12-16
- Tham chiếu: `docs/SPEC.md` (bản trên nhánh) mục 1.3, 3.5, 4.1, 4.2, 4.4, 4.15, 6.2, 6.3, 6.6, 6.7, 7.3, 9.1; `CLAUDE.md`; `CONVENTION.md` mục 5; hai mục "Review 3e-1 phải gồm ..." trong `docs/BACKLOG.md`.
- Phạm vi:
  - **A.** Toàn bộ `git diff origin/main...phase-3e-1`.
  - **B.** Xoá trạng thái mọi tab khi khoá (3c, đã có trên main).
  - **C.** Giữ chữ khi khoá lúc đang soạn (#72 và phần mẫu bài của 3d, đã có trên main).
- Người review là một phiên agent mới, không viết và không xem quá trình viết code này. Không sửa file nào.

| Viết tắt | Đường dẫn (gốc repo: `/mnt/d/dev/customized_apps/private_diary`) |
|---|---|
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |
| `AT/` | `androidApp/src/test/kotlin/app/privatediary/` |
| `AI/` | `androidApp/src/androidTest/kotlin/app/privatediary/` |
| `J/` | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/` |

## Kết luận

**Chưa đạt: còn 1 mục Trung bình (#1).** Không có mục Cao.

- Không tìm thấy đường nào xoá CSDL hay ảnh khi tệp khoá đang còn.
- Không tìm thấy cách lách bộ đếm lần sai hay lách yêu cầu nhập mật khẩu.
- Không thấy khoá hay mật khẩu bị log hoặc ghi ra đĩa.

## Lần chạy kiểm tra

- Chỉ đọc mã. Không chạy Gradle, emulator hay adb, nên **không phát hiện nào được tái hiện bằng cách chạy app**.
- CI của PR #74 trên `55b9a75`: `check` và `apk` đều thành công.
- Đã đối chiếu mã nguồn thư viện, tải bản sources về thư mục tạm ngoài repo:
  - `navigation-runtime` và `navigation-compose` 2.10.2
  - `kotlinx-coroutines-core` 1.11.0
- Chỗ nào dựa vào hiểu biết về AOSP hay SQLite mà chưa xem nguồn thì ghi "nghi ngờ".

## Phát hiện

| # | Mức độ | file:dòng | Mô tả | Kịch bản cụ thể | Cách sửa đề xuất |
|---|---|---|---|---|---|
| 1 | **Trung bình** | `A/ui/SecurityGraph.kt:71-84`; `A/ui/AppNavHost.kt:175-184`, `:204-215`; `A/ui/settings/DeleteAllScreen.kt:62-74` | Xoá xong khi app ở nền rồi tiến trình bị giết thì lần mở sau kẹt ở màn cũ. Navigation khôi phục back stack từ saved state và **bỏ qua** `startDestination` (`NavControllerImpl.onGraphCreated`: chỉ đi tới màn đầu khi `backQueue` rỗng). `FollowWipe` ở `Idle` chỉ làm gì khi `start == Wiping`. `FollowSession` chỉ rời các màn cần mở khoá, mà `Wiping` và `Lock` đều là màn công khai. | Bấm "Xoá tất cả" rồi về màn hình chính ngay (hoặc gõ sai lần 20 rồi tắt màn hình). Saved state giữ `[Wiping]` hoặc `[Lock]`. Việc xoá xong ở nền, nhưng Compose đang dừng nên không ai chuyển màn. Sau đó Android giết tiến trình. Mở lại, `start` là `Intro` nhưng màn được khôi phục là một trong hai: (a) `Wiping`: vòng quay "Đang xoá dữ liệu" mãi mãi, Back bị chặn, không có "Thử lại"; (b) `Lock`: mật khẩu nào cũng báo "Không đọc được tệp khoá của app". Chỉ thoát được bằng cách vuốt app khỏi Gần đây. Trái yêu cầu 4 và SPEC 4.15 bước 7. | Khi dựng `AppNavHost` mà trạng thái xoá là `Idle`, phiên đang khoá và không có thiết lập dở: nếu `startScreen()` không phải `Lock` mà màn hiện tại là `Lock`, `RecoveryUnlock` hoặc `Wiping` thì `goTo(start)`. Thêm test khôi phục saved state `[Wiping]` và `[Lock]` khi không còn tệp khoá. |
| 2 | Thấp | `A/domain/WipeDiary.kt:136-159`; `A/ui/SecurityGraph.kt:78`; `A/security/SessionManager.kt:70-79` | `marker.set()` chạy **trước** khi khoá phiên. Nếu nó lỗi thì trạng thái là `Refused` và màn hình chuyển tới `Lock`, trong khi phiên vẫn `Unlocked`. | Máy hết chỗ, không tạo được `wipe_pending`. Màn khoá hiện ra nhưng DEK còn trong RAM. Gõ đúng mật khẩu hay vân tay đều không có tác dụng: `session.open` gán lại `Unlocked`, `StateFlow` không phát giá trị mới nên `FollowSession` không chạy. Kẹt tới khi tắt màn hình hoặc app tự khoá. Người dùng cũng không xoá được dữ liệu khi máy đầy. | Khoá phiên trước khi ghi dấu, hoặc gọi `session.lock()` trong `refuse`. Khi ghi dấu lỗi, thử dọn cache rồi ghi lại một lần. Thêm test `marker.set` ném lỗi khi phiên đang mở. |
| 3 | Thấp | `A/domain/StartupCheck.kt:49-62`; `A/ui/AppNavHost.kt:179`; `A/domain/WipeDiary.kt:108-111` | `route()` có tác dụng phụ là gỡ dấu, và được gọi mỗi lần Activity dựng lại, kể cả khi lượt xoá đang chạy mà tệp khoá chưa mất. | Xoay máy hoặc đổi sáng/tối trong lúc chờ lưu và đóng CSDL (thường dưới 1 giây, tối đa vài giây): dấu bị gỡ, rồi lượt xoá vẫn chạy tiếp. Nếu tiến trình chết sau đó, lần mở sau không làm nốt mà hiện "Không tìm thấy tệp khoá", hoặc vào Onboarding với cài đặt cũ, việc WorkManager và quyền thư mục còn nguyên. Nếu một bước lỗi, "Thử lại" báo `Finished` dù chưa xoá hết. | Tách việc gỡ dấu khỏi `route()`, chỉ làm một lần lúc tiến trình khởi động. Hoặc `complete()` ghi lại dấu ngay sau khi xoá tệp khoá. Thêm test gọi `route()` giữa bước 1 và bước 2. |
| 4 | Thấp | `A/domain/BiometricInteractor.kt:143-153`; `J/crypto/keyfile/GuardedFileStore.kt:57-74`, `:98-105`; `A/domain/WipeDiary.kt:139-149` | Ghi và xoá tệp khoá không loại trừ nhau. Một lượt đọc-rồi-ghi đang chạy có thể **dựng lại** `keyfile.json` sau khi nó vừa bị xoá. | Người dùng đã thêm vân tay mới nên khoá vân tay bị vô hiệu. Bấm "Xoá tất cả": bước khoá đưa màn `Lock` ra, màn này tự mở vân tay, gặp `KeyInvalidated` và chạy `removeSlot` (đọc rồi ghi). Nếu lượt ghi rơi ngay sau `delete()`, tệp khoá sống lại. Màn xoá báo lỗi, "Thử lại" gỡ dấu và về màn khoá. Nhật ký còn nguyên mà không có lời giải thích. Khe cỡ chục mili giây. | Dùng một khoá chung cho đọc-sửa-ghi và xoá trong `StoreKeyfileGateway`; từ lúc bắt đầu xoá thì từ chối mọi lần ghi. Không tự mở vân tay khi đang xoá. |
| 5 | Thấp | `A/data/AndroidWipe.kt:40`; `A/domain/AutoBackupRunner.kt:100-101` | Kết quả `awaitIdle` bị bỏ qua. Hết 10 giây mà backup chưa dừng thì app vẫn xoá tiếp và báo xong. | Nhà cung cấp lưu trữ treo quá 10 giây. App xoá CSDL và trả quyền thư mục. Khi hết treo, backup dừng và xoá tài liệu dở nhưng không còn quyền, nên tệp dở ở lại. Với nhà cung cấp không đổi tên được, tệp dở mang đúng tên `PrivateDiary-….pdbak` của bản thật. **Nghi ngờ:** kết nối cũ khi đóng xoá `diary.db-wal` theo đường dẫn, có thể chạm vào nhật ký mới nếu thiết lập lại xong trước hạn 60 giây. | `awaitIdle` trả `false` thì ném `IOException` để thành `Unfinished` kèm "Thử lại", hoặc cho môi trường backup hết hạn ngay rồi chờ nó đóng. Chỉ trả quyền thư mục sau khi backup đã dừng. Thêm test cho nhánh hết giờ. |
| 6 | Thấp | `A/ui/LockNavigation.kt:61-69`; `A/ui/MainTabs.kt:112-130` | `leaveProtectedScreens` chỉ xét `backStack`. **(a)** Màn vừa bị Back nhưng chưa xong hiệu ứng đã rời `backStack`, nên `onTransitionComplete` không được gọi cho nó và ViewModel không bị xoá tới khi Compose vẽ lại. **(b)** `openTab` lưu mọi thứ nằm trên `Home`, kể cả màn không phải tab; `restoreHiddenTabs` chỉ khôi phục 5 tab. | (a) Đọc xong một bài (hoặc đang ở tab Tìm kiếm), bấm Back rồi tắt màn hình trước khi hiệu ứng chạy xong. `EntryViewModel` (nội dung bài) hoặc `SearchViewModel` (chữ đang tìm, kết quả) ở lại RAM suốt lúc khoá, tới khi mở lại app. (b) Chạm một thẻ bài và một tab trong cùng khung hình: `[EntryView]` bị cất giữ và không lần khoá nào xoá; cơ chế đã xác nhận trong mã Navigation, khả năng xảy ra rất thấp. Không hiện ra màn hình, chỉ đọc được bằng T8, nhưng trái câu SPEC 6.6 "ViewModel bị xoá ngay cả khi app đang ở nền". | (a) Lấy thêm `nav.visibleEntries.value` (có cả màn đang chuyển cảnh) vào danh sách gọi `onTransitionComplete`. (b) `openTab` chỉ chạy khi màn hiện tại là một tab. Test: Back rồi khoá ngay, không chờ `waitForIdle`. |
| 7 | Thấp | `A/domain/NewRecoveryKey.kt:57-78`, `:80-88`, `:98-113` | App vào nền trong lúc Argon2id đang chạy thì khoá mới không bị ẩn: `hide()` không làm gì vì `pending` còn null, rồi `keep()` đặt `SHOWN`. `reveal()` cũng vậy. | Nhập mật khẩu, bấm "Tạo khoá mới", về màn hình chính ngay. Trong thời gian tự khoá (tối đa 5 phút), người cầm máy mở lại app và thấy đủ 14 nhóm mà không cần mật khẩu. Trái SPEC 6.3. | Ghi một số đếm "lần ẩn" trước KDF; nếu đã đổi thì đặt `HIDDEN`. Thêm test gọi `hide()` trong `duringKdf` cho cả hai hàm. |
| 8 | Thấp | `J/crypto/keyfile/GuardedFileStore.kt:69`; `A/domain/NewRecoveryKey.kt:166-176`, `:144-152`; `A/ui/settings/NewRecoveryKeyViewModel.kt:77-82` | Bước đọc lại `readLimited(main)` nằm ngoài `try`, nên lỗi đọc thoát ra dưới dạng `IOException` thô. `replaceRecoverySlot` chỉ bắt `KeyfileWriteFailed`, không kiểm `isInPlace`. | Lỗi đọc ngay sau khi tệp mới đã vào chỗ: màn hình báo "Không tạo được... Khoá cũ vẫn dùng được", trong khi khoá cũ **đã hết** tác dụng. Người dùng vứt tờ mới và giữ tờ cũ; sau này quên mật khẩu là mất nhật ký. Tương tự, lỗi ngoài `SQLException` ở `keepForBackups` làm app crash sau khi khoá đã đổi. Rất hiếm. | Bọc bước đọc lại thành `KeyfileWriteFailed`. Trong `replaceRecoverySlot` bắt cả `IOException` và kiểm `isInPlace`. `keepForBackups` là việc phụ, bắt mọi lỗi trừ huỷ. |
| 9 | Thấp | `A/domain/NewRecoveryKey.kt:52-54`, `:155-159`; `A/ui/settings/NewRecoveryKeyScreen.kt:50-51` | App khoá giữa chừng thì khoá mới bị bỏ mà không có thông báo nào sau khi mở khoá. Bước gõ lại 2 nhóm cũng không giữ màn hình sáng. | Chép xong 14 nhóm, sang bước gõ lại, màn hình tự tắt hoặc có cuộc gọi. Mở khoá lại thì vào trang chính, không một lời. Người dùng tưởng đã xong, cất tờ mới (chưa bao giờ có hiệu lực) và vứt tờ cũ. | Sau khi mở khoá, báo một lần: "Khoá khôi phục mới chưa có hiệu lực. Tờ vừa chép không dùng được; khoá cũ vẫn dùng được." Giữ màn hình sáng cả ở bước gõ lại. |
| 10 | Thấp | `A/ui/editor/EntryAutosave.kt:76-96`; `A/data/EntryRepository.kt:84-86`; `A/ui/templates/TemplateAutosave.kt:57-64` | Còn một đường tạo bài trùng. Lượt lưu lúc khoá không dùng `NonCancellable`; quá 2 giây thì bị huỷ, lệnh chèn có thể đã ghi nhưng id bị bỏ. | Bài mới chưa lưu lần nào; CSDL bận hoặc bộ nhớ chậm quá 2 giây lúc khoá. Bài đã được chèn nhưng `entryId` vẫn null. Sau khi mở khoá, chữ chờ được lưu thành bài thứ hai. Mẫu bài cũng vậy. | Sinh id một lần trong `EntryAutosave`/`TemplateAutosave` trước khi chèn và dùng lại khi thử lại (chèn hoặc cập nhật theo id). Thêm test: chèn xong rồi mới bị huỷ. |
| 11 | Thấp | `A/ui/AppNavHost.kt:204-215`; `A/ui/LockNavigation.kt:75-90`; `A/domain/Autosaver.kt:152-163` | Chữ chờ có thể ghi đè bản mới hơn. Việc khôi phục chỉ chạy một lần khi rời màn khoá, và lượt lưu lại không so phiên bản của bài. | Lưu lúc khoá thất bại. Mở khoá, lượt thử lại đang chờ CSDL thì (a) người dùng mở chính bài đó, thấy chữ cũ và viết thêm; hoặc (b) Activity dựng lại, lượt thử bị huỷ và không chạy lại, rồi người dùng sửa bài. Lần `flushAll` sau (vào nền hoặc khoá) ghi chữ chờ **sau** chữ mới, nên mất phần vừa viết. | Chưa xử lý xong chữ chờ thì chưa cho vào nhật ký. Chạy `resumeUnsavedText` mỗi khi phiên đang mở và `waiting` không rỗng, không chỉ khi rời màn khoá. Kiểm `version` trước khi ghi chữ chờ; khác thì mở trình soạn để người dùng chọn. |
| 12 | Thấp | `A/ui/editor/EditorViewModel.kt:109-128`, `:130-144`, `:159-176`; `A/ui/entry/EntryViewModel.kt:31-36` | Coroutine gọi CSDL không bắt `SessionLockedException`. Đã xác nhận trong coroutines 1.11: lỗi không phải `CancellationException` vẫn tới trình xử lý dù job đã huỷ, nên app crash. | Gõ chữ, thêm tag rồi bấm nút nguồn ngay, đúng lúc truy vấn tag chưa lấy được CSDL. App crash trong khi luồng dọn dẹp đang lưu chữ cuối, nên có thể mất tới 10 giây chữ. Khe rất hẹp. | Bắt `SessionLockedException` ở các hàm này, như `SearchViewModel` đang làm. Thêm test khoá trong lúc `addTag`. |
| 13 | Thông tin | `AT/domain/WipeDiaryTest.kt:195-201`; `AT/domain/AutoBackupTest.kt:52-55`; `AT/ui/MainTabsTest.kt:111-146` | Ba test chưa chứng minh điều chúng nói hoặc còn thiếu nhánh. | Test "an unlock that ran while the keyfile was deleted" lấy số thế hệ **trước** lần khoá thứ nhất; bỏ lần khoá thứ hai ở bước 3 thì test vẫn qua. `awaitIdle` chỉ được test lúc rảnh. `MainTabsTest` luôn chờ hiệu ứng xong nên không thấy #6. `FollowWipe` chỉ có test trên máy, chưa chạy. | Lấy số thế hệ bên trong `keyfiles.delete()`. Thêm các ca nêu ở #1 đến #6. |
| 14 | Thông tin | `A/data/LockSettings.kt:20-22`; `A/ui/settings/SecurityRows.kt:69`, `:76`, `:132-135`; `A/ui/settings/DeleteAllScreen.kt:45-48` | Các đường lỗi nhỏ. | (a) Một lần lỗi đọc `lock_settings` làm luồng kết thúc; sau đó chọn "Ngay lập tức" vẫn khoá theo 30 giây tới khi app khởi động lại, dù Cài đặt hiện giá trị mới. (b) Đĩa đầy khi đổi hai cài đặt này thì `IOException` làm app crash. (c) Bấm đúp "Xoá tất cả" lúc máy giật: lần hai dùng lại bằng chứng đã tiêu, app crash giữa lúc xoá. | (a) Đọc lại sau lỗi. (b) Bắt `IOException` và báo lỗi. (c) Bỏ qua lần bấm thứ hai thay vì ném lỗi. |
| 15 | Thông tin | `A/data/DatabaseHolder.kt:98-101`; `A/data/AndroidWipe.kt:41` | Dấu vết nhỏ có thể sót lại. | (a) Bị giết giữa lúc xoá `diary.db` và `-wal`/`-shm`: lần sau `exists()` trả `false` nên hai tệp kia không được xoá. Chúng đã mã hoá và khoá đã mất. (b) Nghi ngờ: `workdb` sau `pruneWork` còn mốc thời gian cũ trong trang trống hoặc WAL (T1, cùng loại với giới hạn ở SPEC 3.5). | (a) Luôn gọi `deleteDatabase`, rồi kiểm không còn tệp `diary.db*`. (b) Ghi giới hạn vào SPEC 4.15. |

Tổng: Cao 0, Trung bình 1 (#1), Thấp 11 (#2 đến #12), Thông tin 3 (#13 đến #15).

## Trả lời câu hỏi trong BACKLOG

### Bản sửa mất chữ khi khoá lúc đang soạn (#72, 3d)

- **Còn đường nào làm mất chữ?** Còn hai, đều hiếm: #11 (chữ chờ cũ ghi đè chữ mới) và #12 (crash đúng lúc đang lưu). Ngoài ra là các giới hạn SPEC 4.4 đã ghi. Đường chính đúng:
  - Listener khoá chạy trên luồng chính và xoá màn soạn trước khi bước lưu được xếp hàng, nên phím cuối vẫn vào `pending`.
  - Giá trị chỉ bị bỏ sau khi lưu thành công.
- **Còn đường nào tạo bài trùng?** Còn một: #10. Khi trình soạn còn mở, việc tạo bài dở được hoàn tất nhờ `NonCancellable`, nên không trùng.
- **Chữ chờ có bao giờ ra khỏi RAM?** Không tìm thấy đường nào, ngoài việc lưu vào CSDL mã hoá:
  - Saved state và route chỉ có id và cờ `unsaved`.
  - `toString` không lộ chữ, không có log.
  - Phần chờ không giữ ViewModel, ô nhập hay lịch sử hoàn tác.
- **"Xoá toàn bộ dữ liệu" có bỏ chữ chờ không?** Có: `autosave.discardAll()` chạy sau lần khoá thứ hai, có test.

### Xoá trạng thái tab khi khoá (3c)

- **App ở nền:** năm tab, kể cả tab ẩn, được xoá ngay. **Ngoại lệ:** màn vừa bấm Back mà chưa xong hiệu ứng (#6a).
- **Tiến trình bị giết rồi dựng lại:** không còn ViewModel nào. Saved state chỉ có route (id bài, ngày), cờ bật/tắt và vị trí cuộn. Phiên đang khoá nên `Protected` không vẽ gì, rồi `FollowSession` xoá mọi tab. Lỗ hổng ở đây thuộc luồng xoá dữ liệu (#1), không phải dữ liệu của tab.
- **Khoá đúng lúc đang chuyển tab:** chuyển từ tab này sang tab khác thì đúng, vì bản khôi phục cùng id nên kho ViewModel được xoá. Hai trường hợp còn sót: Back từ một tab về Nhật ký (#6a), và chạm bài cùng lúc chạm tab (#6b).

## Bảng kiểm yêu cầu của chủ dự án

| # | Yêu cầu | Kết quả | Bằng chứng |
|---|---|---|---|
| 1 | Không gia hạn; "Ngay lập tức" khoá cả khi ở hộp chọn; chỉ cảnh báo lúc chọn | Đạt | `AppLock.onStop`/`onStart` không có nhánh nào cho hộp chọn; `LockAtOnceWarning` hiện trước khi lưu. Test: `AppLockTest`, `SettingsScreenTest.theLockTimeIsChosenAndAtOnceWarnsFirst`. Lỗi đọc hiếm: #14a |
| 2 | Mặc định tắt; chỉ lần sai ở màn khoá khi bộ đếm đã tới 20 mới xoá; sai trong app chỉ được đếm | Đạt | `FailureWipe` chỉ được gọi trong `unlockWithPassword`, mà hàm này chỉ `LockViewModel` gọi. Tệp cài đặt hỏng thì tắt. Bật và tắt đều cần mật khẩu. Test: 4 ca trong `UnlockInteractorTest`, `LockSettingsTest` |
| 3 | Có giới hạn trên, không có "Không bao giờ" | Đạt | `TIMEOUTS_SEC = 0, 30, 60, 300`; giá trị khác bị từ chối khi ghi và thành 30 khi đọc. Test: `LockSettingsTest` |
| 4 | Huỷ mọi việc WorkManager, xoá tuỳ chọn ngoài CSDL, app như mới cài, có test | **Chưa đạt trọn** | Đủ 4 DataStore (có test quét mã), `cancelAllWork` và `pruneWork`, cache, quyền thư mục, thông báo, ngôn ngữ. Còn thiếu: #1, và các khe #3, #5. Không có test cho việc xoá ngôn ngữ |
| 5 | Chỉ xoá nốt khi có dấu **và** không còn tệp khoá; còn tệp khoá thì gỡ dấu, vào màn khoá | Đạt | `StartupCheck.route` (tính cả `.prev`), kiểm lại trong `complete()` và `wipeOrphanedData()`. Hai nhánh có test JVM (`StartupCheckTest`, `WipeDiaryTest`) và test trên máy (chưa chạy). Dấu có thể bị gỡ sớm: #3 |
| 6 | Xong khoá khôi phục mới thì gợi ý "Sao lưu ngay" | Đạt | `NewKeyDone`, mở thẳng màn Sao lưu. Test: `SecurityScreensTest.aNewRecoveryKeyIsShownTypedBackAndFollowedByABackup` |

## Đã kiểm tra và thấy đúng

1. **Thứ tự xoá:** tệp khoá bị xoá và thư mục được fsync trước khi đụng CSDL. `.tmp` và `.prev` xoá trước, `keyfile.json` sau cùng.
2. **Mở khoá trong lúc xoá:** số thế hệ khoá được lấy trước khi đọc tệp khoá, cả với mật khẩu lẫn vân tay, và có lần khoá thứ hai sau khi xoá tệp. Không mở lại được CSDL.
3. **Bản sao DEK cho backup tự động:** lần khoá đầu có thể giao một bản sao. `vault.drop()` xoá nó, và lần khoá sau không giao thêm vì `due` đã về `false`.
4. **Khoá khôi phục mới:**
   - Khe mới được mở thử trước khi ghi, và chỉ khe `recovery` trên đĩa bị thay.
   - 2 nhóm được chọn bằng libsodium và so bằng `sodium_memcmp`.
   - KEK và khoá bị xoá ở các đường lỗi đã lần theo.
5. **Danh sách cấm 6.7:** không vi phạm trong diff. `contentEquals` ở `isInPlace` so bản mã, không phải bí mật.

## Không kiểm được (cần điện thoại thật)

- Bốn test của `WipeInstrumentedTest`, `NavLockInstrumentedTest` và các mục 3e-1 trong `docs/PENDING-DEVICE.md`.
- Tái hiện #1: xoá, về màn hình chính ngay, cho Android giết tiến trình, mở lại.
- Tái hiện #6a: Back rồi bấm nguồn ngay.
- "Ngay lập tức" với hộp vân tay, hộp xin quyền và xoay máy trên máy chính.
- Khoá sau 1 và 5 phút khi Android đóng băng app ở nền.
- WorkManager, quyền thư mục và ngôn ngữ app sau khi xoá, trên Android 16 và 17.
- Tốc độ thật của bước khoá và đóng CSDL, tức độ rộng thật của các khe #3 và #4.

## Kiểm lại sau khi sửa (d80f1b1)

Ngày 2026-12-16, cùng người review. Đã đọc `git diff 55b9a75..d80f1b1` và mã nguồn `room-runtime` 2.8.5. Không chạy Gradle, app hay điện thoại. Lúc kiểm, CI của `d80f1b1` **còn đang chạy**, chưa có kết quả.

### Kết luận

**Đạt: không còn mục Cao hay Trung bình.** Điều kiện gộp còn lại là CI xanh. Có một lỗi mới mức Thấp (#16), nên sửa trước khi gộp vì chỉ vài dòng.

### Các mục đã sửa

| # | Kết quả | Bằng chứng |
|---|---|---|
| 1 | Hết | `FollowWipe` ở `Idle` gọi `leaveStaleScreen` (`A/ui/SecurityGraph.kt`). Khôi phục về `Wiping`, `Lock` hay `RecoveryUnlock` mà không còn tệp khoá thì chuyển tới đúng màn. `FollowSession` chạy trước nên các màn cần mở khoá cũng được đưa về `Lock` rồi mới xét. `FollowWipeTest` có test khôi phục saved state bằng Navigation thật |
| 2 | Hết | `begin()` khoá trước, ghi dấu sau; `setMarker()` dọn cache và thử lại một lần (`A/domain/WipeDiary.kt`). Dấu không ghi được thì phiên đã khoá và chưa xoá gì; có test |
| 3 | Hết | `route()` không còn tác dụng phụ; `forgetStaleWipe()` chỉ chạy khi tạo `WipeDiary` và trong `finish()`. Có test gọi `route()` giữa lúc xoá |
| 4 | Hết | Ghi, xoá và tạo tệp khoá dùng chung một khoá; `write` từ chối khi không còn tệp (`A/domain/KeyCrypto.kt`). Màn khoá không tự mở vân tay khi đang xoá. Có test |
| 5 | Hết | `awaitIdle` trả `false` thì ném `IOException`, thành `Unfinished` và giữ quyền thư mục (`A/data/AndroidWipe.kt`). Hệ quả chấp nhận được: nhà cung cấp treo mãi thì phải tắt app rồi mở lại để xoá nốt; tệp khoá lúc đó đã mất |
| 7 | Hết | Số đếm `hides` được so ở cả `keep()` và `reveal()` (`A/domain/NewRecoveryKey.kt`). Có test cho cả hai |
| 8 | Hết | Lỗi đọc lại thành `KeyfileWriteFailed` (`J/crypto/keyfile/GuardedFileStore.kt`), nên `isInPlace` được kiểm. `keepForBackups` không còn làm hỏng kết quả. Phần đọc lại chưa có test riêng |
| 9 | Hết một phần | Có hộp báo sau khi mở khoá hoặc rời màn, và màn hình giữ sáng ở bước gõ lại. Còn lại: lời báo chỉ nằm trong RAM, nên Android giết app khi đang khoá thì không báo (Thông tin). Cách giữ sáng gây ra #16 |
| 13 | Hết phần của 3e-1 | Test mở khoá nay chạy đúng giữa hai lần khoá, và bắt buộc phải có lần khoá thứ hai. Có test backup không dừng kịp và test xoá ngôn ngữ. Ca Back rồi khoá đi cùng #6 |
| 14 | Hết | (a) `retryWhen` đọc lại sau lỗi, có test. (b) `IOException` được bắt ở cả hai cài đặt. (c) Bằng chứng đã dùng thì bỏ qua |
| 15 | Hết | (a) Luôn gọi `deleteDatabase` rồi kiểm không còn `diary.db*`, có test. (b) Đã ghi giới hạn vào SPEC 4.15 |

### Phát hiện mới

| # | Mức độ | file:dòng | Mô tả và kịch bản | Cách sửa đề xuất |
|---|---|---|---|---|
| 16 | Thấp | `A/ui/onboarding/OnboardingScreens.kt:139-145`, `:150`, `:252` | `KeepScreenOn` đặt và gỡ cờ chung của cửa sổ. Trong **thiết lập lần đầu**, màn hiện khoá và màn gõ lại là hai màn Navigation, cùng tồn tại trong lúc chuyển cảnh. Màn cũ bị bỏ **sau** khi màn mới đã đặt cờ, nên gỡ mất cờ. Bấm "Xem lại khoá" từ bước gõ lại: 14 nhóm hiện ra nhưng màn hình không còn giữ sáng, trái SPEC 4.1. Trước bản sửa không có lỗi này. Màn gõ lại cũng không được giữ sáng như ý định. Không mất khoá: thiết lập lần đầu chỉ ẩn khoá, nhập mật khẩu là xem lại được. Màn "Tạo khoá khôi phục mới" không bị, vì hai bước nằm trong cùng một màn. Suy ra từ mã, chưa thử trên máy | Đặt `keepScreenOn` theo từng view thay vì cờ cửa sổ, hoặc đếm số nơi đang cần. Thêm test đi tới rồi quay lại |
| 17 | Thông tin | `A/ui/SecurityGraph.kt` (nhánh `Refused`); `A/ui/lock/LockViewModel.kt:60` | Nếu việc xoá bị từ chối trước khi màn khoá kịp vẽ, màn khoá đầu tiên lấy mất lời báo, rồi `goTo(Lock)` thay nó bằng màn mới không có lời báo. Không xoá gì và vẫn mở khoá được; chỉ thiếu câu "Không có gì bị xoá". Rất hiếm | Ở `Refused`, chỉ gỡ lời báo khi người dùng mở khoá hoặc thử lại |

### Các điểm được yêu cầu soi kỹ, không thấy lỗi

- **`write` từ chối khi không còn tệp khoá:**
  - `exists()` tính cả `.prev`, nên khôi phục từ `.prev` vẫn ghi được.
  - Thiết lập lại sau khi xoá dùng `create`. Trong mã chính, chỉ `OnboardingInteractor` tạo tệp khoá mới.
- **Khoá trước, ghi dấu sau:** tiến trình chết giữa hai bước thì không có dấu và chưa xoá gì; lần mở sau là màn khoá bình thường.
- **`Starting` và `inProgress`:** màn khoá tạo trong lúc này bị vô hiệu vĩnh viễn, nhưng mọi kết cục đều thay nó: `Refused` tạo màn khoá mới, các trạng thái khác sang `Wiping` hoặc màn đầu.
- **`leaveStaleScreen`:** chỉ tác động khi đang ở `Wiping`, `Lock` hoặc `RecoveryUnlock`, nên không đụng các màn thiết lập lần đầu hay `KeyMissing`.
- **`forgetStaleWipe` khi tạo `WipeDiary`:** Koin giữ một bản duy nhất và tạo nó trước khi giao diện chọn màn đầu. Không lượt xoá nào bắt đầu được trước đó.
- **Hộp báo khoá mới bị bỏ:** chỉ hiện khi đã mở khoá, không hiện khi khoá mới đã có hiệu lực, và được xoá khi lượt xoá dữ liệu xong.
- **Kiểm `diary.db*` sau khi xoá:** Room có thể tạo tệp `.lck`, nhưng chỉ khi dùng `SQLiteDriver`. App dùng `openHelperFactory`, nên phép kiểm không làm việc xoá kẹt.

### Bốn mục chưa sửa (#6, #10, #11, #12)

Giữ mức **Thấp** cho cả bốn, không mục nào đáng là Trung bình:

- **#6:** dễ gặp nhất, nhưng chỉ để lại chữ trong RAM của app đang khoá. Không hiện ra màn hình, chỉ T8 đọc được.
- **#10:** tạo bài trùng, không mất chữ. Cần lượt lưu lúc khoá kéo dài quá 2 giây.
- **#11:** có thể mất chữ thật, nên ưu tiên sửa trước. Vẫn là Thấp vì cần đồng thời lưu lúc khoá thất bại **và** người dùng sửa đúng bài đó trước khi chữ chờ được xử lý.
- **#12:** khe chỉ vài mili giây; phần có thể mất là chữ chưa tự lưu, tối đa 10 giây.

### Sau lần kiểm lại (ghi bởi người sửa, chưa kiểm lại lần nữa)

- #16: cờ giữ sáng nay được đếm theo cửa sổ, có test hai màn chồng nhau.
- #17: `Refused` chỉ dựng lại màn khoá khi lời báo chưa được lấy.
