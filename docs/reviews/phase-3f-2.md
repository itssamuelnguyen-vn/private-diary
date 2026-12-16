# Review độc lập giai đoạn 3f-2: mở `.pdpkg` từ app khác

- **Ngày:** 2026-12-16
- **Commit:** `435e5fddd3b8bfccb6f4f2306aae1d05057fae47`, một commit trên `origin/main` `d133446`
- **Người review:** một phiên agent mới, không biết code được viết thế nào. Không sửa file nào của dự án, không chạy Gradle, adb hay máy ảo, không commit hay push.
- **Phạm vi:**
  - Toàn bộ diff, kể cả manifest, chuỗi vi/en, tài liệu và bốn file test.
  - `ReceivePackageActivity`, `IncomingPackage`, `FollowIncomingPackage`, `AppNavHost`, `LockNavigation`, `MainTabs`, `MainActivity`, `AppLock`, `SessionManager`, `ImportPackage`, `PickerGate`, `ui/transfer`, `SafBackupDocuments`.
  - Đọc thêm vì liên quan: `Restore`, `RestoreViewModel`, `FollowWipe`.
- **Đối chiếu trong dự án:** CLAUDE.md; SPEC 5.4 và 9.1 (các phần diff sửa), 4.1, 4.2. SPEC 1.3, 6.6 và 7.3 chỉ đối chiếu qua code và chú thích dẫn tới chúng.
- **Mã nguồn công khai đã đọc:**
  - AOSP `android16-release`: `ActivityStarter`, `Task`, `ActivityRecord`, `ActivityTaskSupervisor`, `ActivityClientController`, `UriGrantsManagerService`, `UriPermission`, `BackgroundActivityStartController`, `ActivityThread`, `Intent`, `WindowOrganizerController` (các hàm liên quan).
  - `android14-release`: đối chiếu `ActivityClientController`, `ActivityTaskSupervisor`, `BackgroundActivityStartController` và các điểm gọi trong `ActivityStarter`.
  - `android15-release`: chỉ tìm và so các điểm gọi tương ứng.
  - AndroidX Navigation 2.10.2.

## Kết luận

**Cách dùng Activity trung chuyển hoạt động được theo mã AOSP; không cần chuyển sang `singleTask`.** Không có phát hiện mức Cao. Không tìm thấy cách để app khác đọc file của app này, lấy nội dung nhật ký, hay làm mất chữ đang viết.

**Nên sửa #1 trước khi merge.** Sau khi mở gói lúc app chưa chạy rồi thoát bằng Back, thẻ của app trong Gần đây không mở lại được app. Sửa #1 theo cách đề xuất cũng sửa được phần chính của #2. Các mục còn lại mức Thấp hoặc Thông tin.

## Cách kiểm

Đọc code và lần theo từng luồng, rồi đối chiếu với mã AOSP. Không chạy test, không chạy trên máy thật. Điều chưa xác nhận được ghi "Nghi ngờ" hoặc nằm ở mục kiểm trên điện thoại.

## Phát hiện

| # | Mức độ | file:dòng | Mô tả | Kịch bản cụ thể | Cách sửa đề xuất |
|---|---|---|---|---|---|
| 1 | Trung bình | `ReceivePackageActivity.kt`, `openApp` | Intent có `ClipData` và `FLAG_GRANT_READ_URI_PERMISSION` trở thành Intent gốc của task (`Task.setIntent`, cả khi tạo mới lẫn khi `CLEAR_TOP` gặp `MainActivity` ở gốc task). Khi task không còn Activity nào, Gần đây chạy lại đúng Intent đó dưới UID của app. `checkGrantUriPermissionUnlocked` lúc này ném `SecurityException`, vì quyền đọc đã mất cùng `MainActivity`. Back làm `MainActivity` kết thúc thật, vì Android chỉ đưa task về nền khi Activity được mở từ màn hình chính (`LAUNCH_SOURCE_TYPE_HOME`). | App chưa chạy. Mở gói từ Telegram, nhập xong (hoặc dừng ở màn hình khoá), bấm Back tới khi thoát. Mở Gần đây, chạm thẻ Nhật Ký: app không mở. Bấm icon app thì vẫn mở được. Cũng xảy ra khi tiến trình bị giết mà Activity chưa kịp lưu trạng thái. Phần hiển thị ở launcher là suy luận: `WindowOrganizerController` và `ActivityManagerWrapper` đều nuốt ngoại lệ. | Sau `startActivity(withFile)` (kể cả khi nó ném `SecurityException`), luôn gọi thêm `startActivity(app)` không có clip. Lần thứ hai gặp `MainActivity` ở gốc task nên đặt lại Intent gốc thành Intent sạch, còn quyền đã cấp vẫn gắn với `MainActivity`. Thêm test: Intent cuối cùng không có `clipData`, không có cờ cấp quyền. Phải kiểm trên máy. Không nên thay bằng `grantUriPermission` rồi `revokeUriPermission` cho chính mình: lệnh thu hồi xoá cả quyền đã lưu lâu dài trên cùng URI, nên app khác gửi đúng URI thư mục sao lưu có thể làm app mất thư mục đó. |
| 2 | Thấp | `docs/SPEC.md` 5.4, gạch đầu dòng "Activity trung chuyển" | SPEC ghi "địa chỉ không nằm trong Intent mà Android đưa lại sau khi app bị giết hay khi mở từ Gần đây". Câu này sai với code hiện tại: địa chỉ nằm trong `ClipData` của Intent gốc của task và, khi mở nguội, của `MainActivity`. Không gây rò rỉ: `MainActivity` không đọc nó, và `Intent.saveToXml` không ghi `ClipData` nên địa chỉ không xuống đĩa theo đường này. | Mở gói khi app chưa chạy, để app ở nền cho Android giết, rồi mở lại: Android đưa lại Intent còn địa chỉ. App bỏ qua nó, đúng như mong muốn. | Sửa #1, rồi sửa câu trong SPEC thành: Android có thể giữ địa chỉ trong RAM của hệ thống, app không đọc lại. |
| 3 | Thấp | `AppNavHost.kt:228-229`, `FollowIncomingPackage.kt:28-32`, `LockNavigation.kt`, `resumeUnsavedText` | Khi mở khoá, hai luồng cùng điều hướng: một mở màn nhập, một mở lại trình soạn cho chữ chưa lưu được. Không mất chữ và không lặp vô hạn, nhưng thứ tự màn hình không xác định. | Lần khoá trước không lưu được chữ (ví dụ hết dung lượng), và lưu lại sau khi mở khoá vẫn thất bại. (a) Trình soạn hiện trước khi màn nhập kịp nhận gói: màn nhập thứ hai mở lên trên, Back qua trình soạn lại gặp một màn nhập trống. (b) Trình soạn hiện sau: nó che bước mật khẩu đang gõ, và mật khẩu chuyển giao có thể bị gõ vào bài. | Chỉ mở màn nhập sau khi `resumeUnsavedText` xong, ví dụ bằng một cờ "đã xong sau mở khoá". Thêm test với cả hai luồng. |
| 4 | Thấp | `IncomingPackage.kt:27` (listener khoá), `FollowIncomingPackage.kt:27` | Mọi lần khoá trước khi `MainActivity` RESUMED đều được bỏ qua, không chỉ lần khoá do quá giờ. SPEC ghi khoá lại "kể cả tắt màn hình" thì bỏ địa chỉ. | Mở gói khi app khởi động nguội, tắt màn hình ngay trước khi màn hình khoá của app hiện xong. Bật lại, mở khoá: màn nhập vẫn mở. Chỉ địa chỉ được giữ và vẫn cần mở khoá, nên tác hại nhỏ. | Chỉ miễn cho lần khoá trong `AppLock.onStart` và lần khoá do hẹn giờ nền; khoá do tắt màn hình luôn bỏ địa chỉ. Hoặc ghi giới hạn này vào SPEC. |
| 5 | Thấp | `ReceivePackageActivity.kt`, `received` | Khi nội dung bị từ chối, Activity kết thúc mà không mở app và không báo gì. `EXTRA_STREAM` không phải lúc nào cũng nằm trong `ClipData`: `migrateExtraStreamToClipData` dừng nếu app gửi đã tự đặt `ClipData`, hoặc nếu extras còn ở dạng đóng gói. | Một app chia sẻ gói kèm `ClipData` riêng chỉ có chữ, hoặc có hai mục. Người dùng chọn "Nhập gói chuyển" và không thấy gì xảy ra. | Không cần đọc `EXTRA_STREAM`, vì quyền đọc chỉ đi theo `data` và `ClipData`. Nên mở app bằng Intent sạch và báo "không nhận được file", hoặc ghi vào SPEC là giới hạn đã biết. |
| 6 | Thấp | `ReceivePackageActivityTest.kt:103`, `ImportPackageScreenTest.kt:183` | Vài test hẹp hơn tên của chúng. Test "chỉ hai Activity" chỉ lọc tên bắt đầu bằng `app.privatediary.`, nên không thấy Activity export do thư viện thêm vào, trong khi SPEC 9.1 dẫn test này làm bằng chứng. Test "không phải gói hoặc không đọc được" chỉ thử file không đọc được. Chưa có test cho nhánh `SecurityException`, hay cho `AppNavHost` thật với gói đang chờ. | Một thư viện cập nhật thêm Activity export: test vẫn xanh. | Kiểm manifest đã gộp của bản release, hoặc lọc theo danh sách loại trừ rõ ràng. Thêm ca "đọc được nhưng không có magic `PDPK`" và ca app gửi không cấp quyền. |
| 7 | Thông tin | `AndroidManifest.xml:63-67`, `MainActivity.kt:36` | Hai chú thích chưa đúng. "In a task of its own" chỉ đúng khi app gửi dùng `NEW_TASK`; nếu không, Activity trung chuyển nằm trong task của app gửi (vô hại). `MainActivity` vẫn ghi "The only Activity". | Không có. | Sửa chữ. |
| 8 | Thông tin | `ImportPackage.kt`, `inspect` | App khác có thể đưa địa chỉ của một provider không bao giờ trả lời. Màn nhập đứng ở "đang kiểm", không có nút Huỷ, nhưng Back vẫn dùng được. Lệnh đọc bị kẹt giữ một luồng IO tới khi provider trả lời. | Một app cố tình làm vậy; mỗi lần cần người dùng mở gói lại. | Không bắt buộc. Có thể thêm nút Huỷ ở bước này. |

## Đã kiểm và thấy đúng

**Quyền đọc và cách khởi chạy (AOSP)**

- **Cấp lại quyền cho chính app:** được. `checkGrantUriPermissionUnlocked` chấp nhận người gọi chỉ có quyền tạm, miễn là provider cho phép cấp quyền. Không có quyền thì ném `SecurityException`, và code đã bắt.
- **`MainActivity` đã chạy sẵn:** `deliverNewIntentLocked` cấp quyền cho Activity đó trước khi giao Intent. App không cần xử lý `onNewIntent`.
- **Thời hạn quyền:** quyền gắn với từng `ActivityRecord`. Activity trung chuyển kết thúc chỉ bỏ phần của nó; phần của `MainActivity` sống tới khi Activity đó bị gỡ khỏi task.
- **Cờ khởi chạy:** `NEW_TASK | CLEAR_TOP | SINGLE_TOP` với launch mode standard tìm đúng task cũ, đóng hộp chọn file nằm trên, giữ nguyên `MainActivity` và không tạo bản thứ hai.
- **Icon launcher:** tìm lại đúng task, vì `isSameIntentFilter` không so `ClipData` hay cờ.
- **`Theme.NoDisplay`:** hợp lệ vì `finish()` gọi trong `onCreate`. Activity không qua `onStart`/`onResume`, nên cũng không làm `AppLock` tưởng app đã ra trước. `noHistory` và `excludeFromRecents` không gây hại.
- **Mở Activity từ nền:** luật cho phép UID đang có Activity hiển thị hoặc tiến trình ở phía trước. Trường hợp này có vẻ thoả, nhưng chưa xác nhận hết với Activity không có cửa sổ, nên vẫn cần kiểm trên máy.

**App khác tấn công**

- **Provider của chính app:** bị từ chối, kể cả dạng `0@app.privatediary...`.
- **Mượn quyền thư mục SAF của app:** app khác có thể làm app mở một file trong thư mục đó, nhưng app chỉ đọc để hiện cho người dùng. App không trả gì về, không ghi, và không đề nghị xoá file.
- **Lỗi lạ từ provider:** được `guarded` trong `ImportPackageViewModel` bắt, không làm app crash.
- **Mở thẳng `MainActivity` kèm dữ liệu điều hướng:** Navigation 2.10.2 chỉ tin extras deep link khi người gọi là chính app, và không màn nào khai báo deep link. Activity trung chuyển không chuyển extras của app khác, nên không bị lợi dụng để giả làm người gọi tin cậy.
- **Địa chỉ file:** không vào route, saved state, log hay đĩa.

**Thứ tự và vòng lặp**

- **Khoá do quá giờ khi app quay lại:** không làm mất gói. Khoá sau khi app đã ra trước thì bỏ gói.
- **Hai gói liên tiếp:** gói sau thay gói trước khi đang chờ; bị bỏ qua và có báo khi đang nhập dở.
- **Hộp chọn file đang mở ở màn nhập:** kết quả "đã huỷ" được giao trước `onResume`, nên không ghi đè gói vừa tới.
- **Vòng lặp:** không còn. `arrived()` chỉ đổi giá trị một lần, và màn nhập không mở thêm khi đang ở trên cùng.
- **Thiết lập lần đầu, khôi phục sau thiết lập, thiếu CSDL:** gói chờ tới khi có trang chính. Xoá toàn bộ dữ liệu thì bỏ gói.
- **Khôi phục đang chạy mà màn nhập mở lên trên:** hai việc ghi trong hai giao dịch riêng, và khôi phục chỉ xoá các file ảnh nó đã thay.
- **Đang viết bài:** trình soạn vẫn ở dưới cùng ViewModel của nó, nên Back về đúng bài.

**Quyết định của chủ dự án:** gói từ app khác không bị hỏi xoá; chuỗi vi và en khớp nhau; hai flavor dùng chung khai báo.

## Phải kiểm trên điện thoại

Các mục đã có trong `docs/PENDING-DEVICE.md` là đúng và cần giữ. Thêm hoặc làm rõ:

1. **Cho #1:** app đã vuốt tắt, mở gói từ Telegram, nhập xong, bấm Back tới khi thoát, rồi chạm thẻ trong Gần đây. Làm trước và sau khi sửa, trên Android 16 và 17.
2. Sau khi sửa #1: vẫn đọc được gói trong cả ba trường hợp: app đang mở, đang khoá, đã tắt.
3. Mở gói từ Telegram, Drive và ứng dụng Tệp khi app ở nền đã lâu, để chắc Android không chặn việc mở `MainActivity`.
4. Ở chế độ chia đôi màn hình với Telegram: mở gói khi app đang hiện, cả lúc mở khoá lẫn lúc khoá.
5. Mở gói rồi tắt màn hình ngay khi app đang khởi động (cho #4).
6. Chia sẻ hai file cùng lúc, và chia sẻ từ vài app khác nhau, để biết app nào rơi vào #5.

## Xử lý (2026-12-16, cùng nhánh `phase-3f-2`)

| # | Trạng thái | Cách xử lý |
|---|---|---|
| 1 | Đã sửa, chờ kiểm trên máy | Sau Intent có file, luôn gửi thêm một Intent sạch. Test: Intent cuối không có `clipData`, không có cờ cấp quyền |
| 2 | Đã sửa | Sửa câu trong SPEC 5.4 |
| 3 | Đã sửa | Màn nhập chỉ mở khi bước sau mở khoá đã xong (chữ chưa lưu hiện lại trước). Test ở mức điều hướng |
| 4 | Ghi giới hạn | SPEC 5.4 |
| 5 | Đã sửa | Báo "Không nhận được file này" |
| 6 | Đã sửa một phần | Test Activity export nay xét mọi Activity, trừ hai thư viện chỉ có trong test; vẫn là manifest bản debug. Đổi tên test file không đọc được. Chưa có test cho nhánh `SecurityException` và cho `AppNavHost` thật |
| 7 | Đã sửa | Sửa hai chú thích |
| 8 | Không làm | Back vẫn thoát được |
