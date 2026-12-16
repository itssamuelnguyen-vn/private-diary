# Review gộp: Giai đoạn 3d (#73) và bản sửa bốn mục Thấp của review 3e-1 (#75)

- Mã đã xem: `origin/main` tại `0ec7431` (bản sao riêng, chỉ đọc)
- Ngày: 2026-12-16
- Phạm vi:
  - **A.** Giai đoạn 3d: `git diff 9942919...bd249d8`
  - **B.** Bản sửa #6, #10, #11, #12: `git diff df2ea08...0ec7431`
- Tham chiếu: `docs/SPEC.md` mục 1.3, 2.4, 3.2, 3.5, 4.4, 4.6, 4.8, 4.9, 4.12, 4.15, 5.2, 6.6, 7.1, 7.3, 9.1; `CLAUDE.md`; `CONVENTION.md` mục 5; `docs/BACKLOG.md`; `docs/reviews/phase-3e-1.md`.
- Người review là một phiên agent mới, không xem quá trình viết mã. Không sửa file nào.

| Viết tắt | Đường dẫn |
|---|---|
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |
| `AT/` | `androidApp/src/test/kotlin/app/privatediary/` |

## Kết luận

**Không có mục Cao. Còn 1 mục Trung bình trong phạm vi (#1).**

- #1 có từ Giai đoạn 2b, không do hai PR này tạo ra. PR #75 sửa đúng các hàm đó nhưng chỉ bắt `SessionLockedException`, nên lỗi còn nguyên.
- Ngoài phạm vi có thêm 1 lỗi cũ, đề xuất mức Trung bình (N1).
- Không tìm thấy đường nào để chữ chờ ghi đè bài gốc.
- Không thấy nội dung nhật ký hay mẫu bài trong saved state, thông báo, WorkManager hoặc log.

## Cách kiểm

- Chỉ đọc mã, không chạy Gradle, app hay điện thoại. **Không phát hiện nào được tái hiện trong app.**
- CI của #73 và #75: `check` và `apk` đều thành công.
- Đã đối chiếu mã nguồn `work-runtime` 2.12.0, `navigation` 2.10.2, `paging-common` 3.5.3, `compose foundation`/`ui-unit` 1.13.0 và phần JNI của `sqlcipher-android` (nhánh master).
- Riêng #4: đã chạy thử SQLite 3.45 trên máy tính, qua đúng hàm `sqlite3_bind_text16` mà SQLCipher dùng.

## Phát hiện

| # | Thuộc | Mức độ | file:dòng | Mô tả | Kịch bản cụ thể | Cách sửa đề xuất |
|---|---|---|---|---|---|---|
| 1 | B (lỗi có từ 2b) | **Trung bình** | `A/ui/editor/EditorViewModel.kt:175-192`; `A/ui/components/LaunchUnlocked.kt:14-20` | `addTag` và `removeTag` không bắt `SQLException`. Lỗi ghi CSDL thoát khỏi `viewModelScope` và làm app crash. | Máy hết chỗ. Trình soạn báo "Chưa lưu được…", chữ chỉ còn trong RAM. Người dùng thêm một tag: `ensureEntry` hoặc `getOrCreate`/`attach` ném `SQLiteFullException`, app tắt. Mất toàn bộ chữ từ lần lưu tốt cuối cùng, có thể nhiều hơn 10 giây. Trái SPEC 4.4 ("trình soạn báo rõ, giữ chữ"). Không phải lỗi tranh chấp thời gian: cứ hết chỗ là xảy ra. | Bắt `SQLException` ở hai hàm này, báo "Chưa thêm được tag", giữ chữ. Làm tương tự cho các màn khác dùng `launchUnlocked` (yêu thích, thùng rác, tag): ở đó cũng crash nhưng không mất chữ. Test: `SQLiteFullException` khi thêm và gỡ tag, chữ vẫn còn. |
| 2 | A | Thấp | `A/ui/templates/TemplateEditorViewModel.kt:105-116`; `A/ui/templates/TemplateAutosave.kt:54-57`; `A/ui/templates/TemplateEditorScreen.kt:38-39`, `:55-72` | `saveAndLeave` không kiểm `loaded`. Rời màn trước khi mẫu nạp xong thì **lưu mẫu rỗng đè lên mẫu thật**. Ô nhập cũng gõ được trước khi nạp xong, và `show()` ghi đè chữ đó. | Mở một mẫu rồi Back khi truy vấn đầu chưa về: `store.save(id, "", "")`. Tên và nội dung mẫu mất, không có thông báo. Khe thường chỉ vài chục mili giây, dài hơn khi máy chậm. | Chưa `loaded` thì rời màn mà không lưu; chỉ hiện ô nhập khi đã nạp. Test: Back khi `store.get` đang chờ. |
| 3 | B | Thấp | `A/ui/editor/EditorViewModel.kt:198-209`; `A/ui/editor/EntryAutosave.kt:101-103`, `:116-124`; `A/ui/editor/EditorScreen.kt:91-92` | Cùng lỗi ở trình soạn bài. Trước #75, đường này ghi bài trống đè lên bài thật. Nay bài gốc an toàn, nhưng tạo oan một "Bản khôi phục". | Mở sửa bài "Đi chợ" rồi Back ngay: `known.content` còn null nên kết quả là `Changed`. App tạo bài "Bản khôi phục: Đi chợ" **trống, đề ngày hôm nay**, và báo "Đã giữ lại chữ chưa lưu". | Như #2: chưa `loaded` thì chỉ gọi `onDone()`. |
| 4 | B | Thấp | `A/data/Stores.kt:24-27`; `A/ui/editor/EntryAutosave.kt:126-138` | So nội dung giả định CSDL trả lại đúng chuỗi đã ghi. Điều này sai khi chuỗi có nửa cặp surrogate (nửa emoji): SQLite đổi nó thành ký tự khác. Đã chạy thử: `ab` + U+D83D đọc lại thành `ab` + U+FFFD. | Dán một đoạn bị app khác cắt giữa emoji. Lần lưu đầu đúng. Từ đó **mỗi lần tự lưu có thay đổi** đều thấy "bài đã bị sửa" và tạo thêm một bài, tiêu đề lồng dần "Bản khôi phục: Bản khôi phục: …", hộp báo hiện lại mỗi lần. Không mất chữ. **Nghi ngờ:** bàn phím gọi `deleteSurroundingText(1, 0)` sau emoji cũng gây ra một bản oan; Compose xoá theo đơn vị UTF-16, không chặn. | Chuẩn hoá chuỗi (thay surrogate lẻ bằng U+FFFD) khi tạo `EntryDraft`, hoặc đọc lại dòng vừa ghi trong cùng transaction và nhớ giá trị đó. Test trên SQLite thật với U+D83D lẻ, lưu hai lần. |
| 5 | A | Thấp | `A/data/reminder/ReminderScheduler.kt:29`; `A/domain/Reminder.kt:84-89`; `A/data/reminder/ReminderWorker.kt:12-16`; `A/data/reminder/ReminderStore.kt:19` | Nhắc nhở có thể **im lặng vĩnh viễn** dù Cài đặt vẫn hiện đang bật. (a) Nếu một lượt chạy hai lần, `APPEND_OR_REPLACE` nối hai việc có cùng hạn. Việc sau chỉ bắt đầu đếm 24 giờ khi việc trước xong, nên luôn trễ 24 giờ, luôn bị bỏ, và lại nối thêm việc mới cũng trễ. (b) `IOException` khi đọc giờ nhắc làm việc chuyển sang FAILED và không đặt ngày kế; ở `ReminderReceiver` thì lỗi này làm tiến trình crash. | (a) Tiến trình bị giết trong vài chục mili giây giữa lúc đặt ngày kế và lúc WorkManager ghi "xong". WorkManager chạy lại lượt đó. Hôm sau còn nhắc, từ hôm kia trở đi không bao giờ nhắc, tới khi khởi động lại máy, đổi giờ hoặc tắt/bật lại. Cơ chế đã xác nhận trong mã WorkManager; xác suất rất thấp. | Xét "đến hạn" theo giờ nhắc của **hôm nay** thay vì hạn ghi trong việc; chỉ nối khi chưa có việc nào chờ. Bắt `IOException` ở worker (`Result.retry()`) và receiver. Khi mở Cài đặt mà nhắc đang bật nhưng không có lịch thì đặt lại. Test `onRun` chạy hai lần trên WorkManager thật. |
| 6 | A | Thấp | `A/ui/settings/ReminderRow.kt:63-66`, `:117-129` | Trạng thái "Android đang chặn" chỉ đọc một lần khi màn vừa hiện, không đọc lại khi app quay về. | Bấm "Mở cài đặt thông báo", cho phép, quay lại trong 30 giây: khung cảnh báo vẫn còn cho tới khi rời tab. Chiều ngược lại: vừa tắt thông báo trong Android rồi quay lại thì không có cảnh báo. | Đọc lại ở `ON_RESUME` (`LifecycleResumeEffect`). Thêm test. |
| 7 | B | Thông tin | `A/ui/editor/EntryAutosave.kt:75`; `A/ui/editor/EditorViewModel.kt:75`, `:103-105` | Hai chi tiết của "Bản khôi phục". (a) `recovering` không đi theo `target` khi trình soạn nhận lại chữ chờ. (b) Khi bài chuyển sang bản mới, tiêu đề trong ô bị thay cả chuỗi. | (a) Bài đã đổi **và** lần ghi bản mới cũng lỗi: trình soạn mở lại, lưu thành bài mới nhưng thiếu tiền tố và không báo. (b) Ký tự gõ vào tiêu đề trong vài mili giây đang lưu bị mất. Cả hai rất hiếm. | (a) Đưa `recovering` vào `EntryTarget`. (b) Chỉ thay tiêu đề khi ô còn đúng giá trị đã lưu. |
| 8 | B | Thông tin | `A/ui/entry/EntryViewModel.kt:50-54`; `A/ui/editor/EditorViewModel.kt:219-224`; `AT/ui/entry/EntryViewModelTest.kt` | `onCleared` chỉ xoá trường của ViewModel. Khi app ở nền, Compose vẫn giữ `EntryEntity` đã truyền vào `EntryBody` cho tới khi app quay lại (SPEC 6.6 có ghi giới hạn này). `EditorViewModel` không xoá ô nhập và lịch sử hoàn tác, trong khi `TemplateEditorViewModel` có. Test chỉ chứng minh trường của ViewModel là null. | Đọc hoặc soạn bài rồi tắt màn hình: chữ còn trong RAM tới khi mở lại app. Chỉ T8 đọc được. | Xoá `title`, `body` và lịch sử hoàn tác trong `EditorViewModel.onCleared`, sau `noteEdit`. Sửa KDoc của `EntryViewModel.onCleared` cho đúng giới hạn. |
| 9 | B (lỗi có từ 2b) | Thông tin | `A/ui/timeline/TimelineViewModel.kt:71` | Sót của #12: `tagStore.tagsOf` trong `page.map` chạy trong coroutine của `cachedIn(viewModelScope)`, không ai bắt `SessionLockedException`. | Khoá đúng lúc dòng thời gian đang lấy tag cho các thẻ (ngay sau khi mở khoá hoặc sau một lần lưu): app có thể crash khi đang khoá. Khe cỡ micro giây cho mỗi truy vấn. Không mất chữ. | Bắt lỗi trong `map` và trả về danh sách tag rỗng. |
| 10 | A | Thông tin | `A/security/SecureUi.kt:137-147` | Nội dung `TimePicker` không qua `AppFontScale`; tiêu đề và nút thì có. Không có ghi chú đây là ngoại lệ. | Chọn cỡ 150 %: các số trong hộp chọn giờ vẫn theo cỡ của máy. | Bọc nội dung, có trần như hộp chọn ngày, hoặc ghi ngoại lệ vào SPEC 4.15. |
| 11 | A | Thông tin | `AT/data/reminder/ReminderAndroidTest.kt`; `AT/domain/ReminderTest.kt`; `AT/ui/DisplaySettingsUiTest.kt` | Khoảng trống test. | `ReminderWorker` và `planAfterThis` chưa chạy trên WorkManager ở test nào; `FakePlan` chỉ giữ một hạn nên che mất #5. "Tắt tâm trạng" chưa có test ở màn xem bài và ở bộ lọc tìm kiếm. | Thêm các ca này. |

Tổng: Cao 0, Trung bình 1 (#1), Thấp 5 (#2 đến #6), Thông tin 5 (#7 đến #11).

### Ngoài phạm vi, thấy khi lần mã

| # | Mức độ đề xuất | file:dòng | Mô tả và kịch bản | Cách sửa đề xuất |
|---|---|---|---|---|
| N1 | Trung bình (lỗi có từ 2b) | `A/ui/AppNavHost.kt:327`, `:346`; `A/ui/AppNavHost.kt:210` | Mọi nút Back gọi `nav.popBackStack()` không điều kiện. Hiệu ứng mặc định của Navigation dài 700 ms và màn đang rời vẫn nhận chạm. Từ Nhật ký mở một bài rồi **chạm đúp nút ←**: lần hai gỡ luôn `Home`, back stack rỗng, màn hình trắng. Khoá rồi mở khoá không cứu được, vì `FollowSession` thoát ngay khi `currentDestination` là null. Phải vuốt app khỏi Gần đây. Không mất dữ liệu. Suy ra từ mã app và mã Navigation, chưa thử trên máy. | Chỉ pop khi entry của màn đó đang `RESUMED`, hoặc không bao giờ pop `Home`. Test: gọi `onBack` hai lần liền từ `[Home, EntryView]`. |

## Bảng kiểm yêu cầu của chủ dự án

### A. Giai đoạn 3d

| Yêu cầu | Kết quả | Bằng chứng |
|---|---|---|
| Thông báo chữ cố định, không ngụ ý đã viết hay chưa | Đạt | `ReminderNotification.build` chỉ có tiêu đề `reminder_text`; `Reminders` không biết gì về bài viết. Có test |
| `VISIBILITY_SECRET` | Đạt | Đặt trên thông báo và trên kênh; có test. Cần xem trên máy thật |
| Bấm chỉ mở app như bấm icon | Đạt | Intent `MAIN`/`LAUNCHER`, không extra, không data, `FLAG_IMMUTABLE`. Có test |
| Chỉ xin quyền thông báo khi bật nhắc | Đạt | Nơi duy nhất là `ReminderRows`. Test `theReminderAsksForThePermissionOnlyWhenTurnedOn` |
| Receiver chỉ đặt lại lịch, không chạm CSDL, tệp khoá hay khoá, có test | Đạt | `ReminderReceiver` chỉ gọi `planAgain()`. Test quét mã nguồn và test chạy chỉ với `reminderModule`. `PrivateDiaryApp.onCreate` có dựng `SessionManager` và `AutoBackupTrigger` khi tiến trình khởi động, nhưng không mở CSDL hay tệp khoá |
| `RECEIVE_BOOT_COMPLETED` chỉ cho nhắc nhở | Đạt | `RescheduleReceiver` bị gỡ khỏi manifest; test xác nhận chỉ một receiver nghe, không export. WorkManager tự bắt lỗi khi thiếu receiver này |
| Chỉ giờ nhắc nằm ngoài CSDL | Đạt | DataStore `reminder` có một khoá, tắt thì xoá. Lịch trong CSDL của WorkManager cũng lộ giờ này, SPEC 3.5 đã ghi |
| Không báo thức chính xác, mỗi lần một ngày, trễ quá 2 giờ thì bỏ | Đạt, trừ #5 | `OneTimeWorkRequest`, `MAX_LATE` 2 giờ. Đổi múi giờ và giờ mùa hè tính đúng, có test |
| Tắt rồi bật nhanh | Đạt | `cancel` và `replace` xếp hàng tuần tự trong WorkManager; lượt cũ thấy giờ null thì dừng |
| Tắt tâm trạng thì ẩn ở mọi nơi, giữ dữ liệu | Đạt | Trình soạn, thẻ, xem bài, lịch (cả TalkBack), thống kê, bộ lọc; bộ lọc đang bật cũng được gỡ. Trình soạn vẫn lưu lại tâm trạng cũ. Thiếu test: #11 |
| Cỡ chữ 85–150 %, nhân với máy, tối đa 200 %, sau khi mở khoá, cả hộp thoại | Đạt, trừ #10 | `AppFontScale`; `DisplaySettingsStore.clear` chạy khi khoá. `Density` vẫn dùng bảng cỡ chữ phi tuyến của Android. Có test nhân, trần và hộp thoại |
| Ngày đầu tuần cho lịch và biểu đồ tuần | Đạt | `MonthGrid`, `MoodPeriod.startOf`. Có test |
| Mẫu bài trong CSDL mã hoá, không vào saved state, rời RAM khi khoá | Đạt, trừ lỗi #2 | Bảng `templates`; saved state chỉ có id. `TemplatesViewModel`, `TemplateEditorViewModel`, `EditorTemplates` đều xoá khi bị huỷ. Có test |
| Chèn tại con trỏ, chỉ cho bài mới | Đạt | `EditorTemplates.insert`; `takeIf { initialId == null }`. Hai test |

### B. Bản sửa bốn mục Thấp

| Yêu cầu | Kết quả | Bằng chứng |
|---|---|---|
| #11: bài đã đổi thì thành một bài mới cùng ngày, đúng tiêu đề | Đạt, trừ trường hợp oan #3, #4 | `saveDraft` đọc và ghi trong một transaction. Test ở `EditorLockTest` và `SaveDraftTest` (SQLite thật) |
| #11: giữ nguyên bài gốc, không bao giờ ghi đè | Đạt | Mọi lần lưu của trình soạn đều truyền `KnownEntry`; khác nội dung hoặc đã vào thùng rác thì không ghi |
| #11: báo một lần, không mở trình soạn bắt chọn | Đạt | `AutosaveRegistry.recovered`, hộp báo chỉ hiện khi đã mở khoá |
| #11: so nội dung thay vì `version` | Đúng chủ đích | Một lần lưu chỉ thay đúng năm trường được so, nên không mất gì. Có test tăng `version` |
| #12: khoá giữa lúc gọi CSDL không crash, không mất chữ | Đạt ở trình soạn, xem bài, tag, thùng rác | `launchUnlocked`. Test ở `EditorViewModelTest`, `EntryViewModelTest`. Sót dòng thời gian: #9. Lỗi CSDL khác vẫn crash: #1 |
| #10: id gán ngay, mọi lần lưu vào cùng một bài | Đạt | `EntryTarget` có id từ đầu; `unsure` nhớ lần ghi bị ngắt. Mẫu bài cũng vậy. Test huỷ sau khi chèn |
| #6: Back rồi khoá ngay thì bỏ nội dung khỏi RAM | Đạt ở mức ViewModel | `leaveProtectedScreens` lấy thêm `visibleEntries`; `MainTabsTest` không chờ hiệu ứng. Phần Compose giữ: #8 |

## Đã soi kỹ, không thấy lỗi

- **Huỷ coroutine giữa lúc ghi:** khi trình soạn còn mở, lượt ghi chạy `NonCancellable` tới khi xong. Lượt lưu lúc khoá vẫn huỷ được ở 2 giây và bản nháp dở vào `unsure`.
- **Chữ chờ và trình soạn cùng mở một bài:** ai ghi sau sẽ tạo "Bản khôi phục"; không bên nào mất chữ.
- **Tạo lại Activity:** chữ chờ chưa xử lý vẫn ở `AutosaveRegistry` và được lưu ở lần vào nền hoặc khoá kế tiếp, nay không còn ghi đè.
- **Tiến trình chết:** saved state chỉ có id và các cờ. Chữ chờ mất, đúng giới hạn đã ghi ở SPEC 4.4.
- **`leaveProtectedScreens` với `visibleEntries`:** entry đã huỷ bị `NavHost` bỏ qua, nên không dựng lại màn trên entry đã chết.
- **`openTab` bỏ qua khi không ở tab:** Back từ bài về tab thì màn hiện tại đã là tab, nên chạm tab ngay sau đó vẫn có tác dụng.

## Không kiểm được (cần điện thoại thật)

- Các mục 3d và `fix/review-3e-1-low` trong `docs/PENDING-DEVICE.md`.
- N1: chạm đúp ← trong một bài mở từ Nhật ký.
- #1: máy gần đầy, trình soạn báo chưa lưu được, rồi thêm tag.
- #4: các bàn phím tiếng Việt đang dùng xoá emoji một lần hay từng nửa.
- Độ trễ thật của nhắc nhở khi Doze và Tiết kiệm pin. **Nghi ngờ:** nhiều ngày không mở app thì Android có thể hoãn việc nền quá 2 giờ và lời nhắc bị bỏ. Nên thử để yên app 3 đến 5 ngày.
- `VISIBILITY_SECRET` trên màn khoá của máy chính, và icon trên thanh trạng thái.
- Cỡ chữ 200 % ở danh sách mẫu bài và hộp chọn giờ; TalkBack trên các nút lên/xuống/xoá mẫu.

## Đã sửa (`fix/review-3d`, 2026-12-16; ghi bởi người sửa)

Chủ dự án duyệt sửa tất cả và không yêu cầu review lại, vì mỗi mục có test đỏ trước khi sửa.

| # | Cách sửa | Test |
|---|---|---|
| 1 | `launchUnlocked` bắt thêm `SQLException` và bắt buộc có cách báo; trình soạn báo "Chưa lưu được tag", giữ chữ | `EditorViewModelTest`, `EntryViewModelTest` |
| 2, 3 | Chưa nạp xong thì rời màn không lưu; mẫu bài chỉ hiện ô nhập khi đã nạp | `TemplatesTest`, `EditorViewModelTest` |
| 4 | Chuẩn hoá surrogate lẻ trước khi lưu và so (`WellFormed.kt`) | `BrokenEmojiTest` (SQLite thật) |
| 5 | Đến hạn tính theo giờ của hôm nay; không nối thêm khi đã có việc chờ; `IOException` thì thử lại; Cài đặt đặt lại lịch đã mất | `ReminderTest`, `ReminderAndroidTest` (WorkManager thật) |
| 6 | Đọc lại mỗi khi app quay về | `SettingsScreenTest` |
| 7 | `recovering` nằm trong `EntryTarget`; tiêu đề đang gõ dở được giữ | `EditorLockTest` |
| 8 | Trình soạn xoá ô nhập và lịch sử hoàn tác khi bị huỷ; sửa KDoc | `EditorViewModelTest` |
| 9 | Thẻ hiện không có tag khi đọc tag bị từ chối | `TimelineViewModelTest` |
| 10 | Hộp chọn giờ theo cỡ chữ của app, trần 130 % như hộp chọn ngày | `DisplaySettingsUiTest` |
| 11 | Thêm các ca còn thiếu | `ReminderAndroidTest`, `DisplaySettingsUiTest` |
| N1 | `NavHostController.back(from)`: mỗi màn chỉ lùi một lần, không gỡ màn cuối; test quét cấm gọi `popBackStack` trực tiếp | `BackTest` |
