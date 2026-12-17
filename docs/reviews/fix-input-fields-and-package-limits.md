# Review độc lập: che giá trị autofill ở ô nhập và giới hạn danh sách thô của gói `.pdpkg`

## Phạm vi

- Đã xem `git diff origin/main HEAD` tại `437e623` (17 file), đọc trong worktree riêng.
- **Cách kiểm:** đọc mã và lần theo đường gọi. Tôi đối chiếu bytecode Compose ui và foundation 1.13.0, kotlinx-serialization-json 1.13.0, và mã nguồn Android 37 trong SDK.
- **Chưa kiểm:** không chạy Gradle, test hay máy thật, không xem CI. Mã phía `system_server` không có trong SDK, nên điều gì dựa vào nó được ghi Nghi ngờ.

Viết tắt: `A/` = `androidApp/src/main/kotlin/app/privatediary/`, `AT/` = `androidApp/src/test/kotlin/app/privatediary/security/`, `AI/` = `androidApp/src/androidTest/kotlin/app/privatediary/security/`, `SH/` = `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/`.

## Kết luận

- **Phần 1 (autofill): không có mục Cao hay Trung bình.** Bản sửa chặn đúng đường đã nêu. Còn 4 mục Thấp và 1 mục Thông tin. Đáng sửa nhất trước khi merge là #1 và #2.
- **Phần 2 (gói `.pdpkg`): không có mục Cao hay Trung bình.** Giới hạn 1.000 hoạt động đúng như đã duyệt. Còn 1 mục Thấp và 1 mục Thông tin.

## Phát hiện

| # | Phần | Mức độ | file:dòng | Mô tả | Kịch bản | Cách sửa đề xuất |
|---|---|---|---|---|---|---|
| 1 | 1 | Thấp | `A/ui/components/Inputs.kt:179`, `:197` | Ô viết bài vẫn có `contentDataType = Text` (Compose tự đặt), nên còn một đường thứ hai ngoài `fillableData`. Khi chữ đổi, `AndroidAutofillManager.notifyAutofillManager` gửi **chữ thật** (`InputText`) qua `notifyValueChanged`. `AutofillManager` của Android không xét `importantForAutofill` ở bước này. Ngay sau đó Compose gửi tiếp giá trị rỗng, chỉ vì `AndroidFillableData` không có `equals` nên luôn bị coi là đã đổi. | 1. Chạm ô nội dung, Compose báo `notifyViewEntered` và phiên autofill mở (BACKLOG đã ghi nhận yêu cầu khi chạm ô). 2. Gõ chữ khi phiên còn mở. 3. Cả bài đi sang `system_server`, rồi bị ghi đè bằng rỗng. Tôi không thấy đường nào để dịch vụ của app khác nhận được chữ này. Nhưng nếu Compose thêm `equals` hoặc đổi thứ tự, chữ thật ở lại trong phiên và có thể tới dịch vụ khi lưu (**Nghi ngờ**). Ô mật khẩu và khoá khôi phục không bị, vì đã có `ContentDataType.None`. | Đưa `contentDataType = ContentDataType.None` vào `noValueForAutofill()`. Khi đó hàm trên dừng sớm và chạm ô cũng không mở phiên. |
| 2 | 1 | Thấp | `AI/AutofillExposureInstrumentedTest.kt:95-118` | Test trên máy chỉ thử ô mật khẩu màn khoá, là ô **không phân biệt được** có bản sửa hay không. Compose đánh dấu ô này nhạy cảm, nên Android tự bỏ giá trị và chữ khi gửi yêu cầu điền. Ô viết bài được đánh dấu không nhạy cảm, nên trước bản sửa giá trị đi nguyên, nhưng không được thử. | Ai đó bỏ `noValueForAutofill` ở `ContentTextField`: test trên máy vẫn xanh, trong khi "Tự động điền" ở ô nội dung gửi cả bài cho dịch vụ. Chỉ test JVM bắt được. | Thêm ca cho ô nội dung bài và một ô trong hộp thoại, có yêu cầu thủ công. Chỉ đòi `values=0`, không đòi `texts=0`: nhãn của ô không nhạy cảm được gửi nguyên. |
| 3 | 1 | Thấp | `AT/AutofillStructureTest.kt:71-93` | Test chỉ khẳng định "không thấy chữ đã gõ", không khẳng định cấu trúc có chứa các ô. Hiện nay không xanh giả: ở `6a2b658`, hai test chính bị `@Ignore` với lý do "Fails: the typed text of every field is sent". Test cũng không thấy đường ở #1. | Bản Compose hoặc Robolectric sau không còn dựng nút ảo: danh sách rỗng, cả ba test vẫn xanh. | Ở hai test sau, kiểm trước rằng có đủ 4 nút `EditText` và `autofillValue` của mỗi nút là chuỗi rỗng. |
| 4 | 1 | Thấp | `AI/AutofillExposureInstrumentedTest.kt:43-57` | Dịch vụ autofill của người dùng có thể mất sau một lần chạy bị ngắt. `@After` không chạy khi tiến trình chết, và lần chạy sau đọc chính dịch vụ giả làm "dịch vụ cũ". PENDING-DEVICE đã dặn ghi lại giá trị trước, nên còn đường cứu bằng tay. | 1. Lần chạy đầu bị ngắt, cài đặt còn là dịch vụ giả. 2. Chạy lại: `chosenBefore` bằng `PROBE`. 3. `@After` "trả lại" `PROBE`. Gỡ APK test thì máy không còn dịch vụ autofill. | Nếu `chosenBefore == PROBE` thì dừng test và báo phải đặt lại bằng tay. |
| 5 | 1 | Thấp | `AT/SecureFieldsOnlyThroughWrappersTest.kt:39-53` | Phép quét có lỗ hổng: (a) hai file ngoại lệ được miễn **cả file**, không giới hạn số ô; (b) không thấy `import … as`, `EditText`, `AndroidView`; (c) chỉ so tổng số ô với tổng số lần có chuỗi bảo vệ, kể cả chuỗi nằm trong chú thích. | Thêm một `OutlinedTextField` thường để nhập khoá khôi phục vào `RestoreScreen.kt`: cả bốn test vẫn xanh. | Đòi đúng một ô thô ở mỗi file ngoại lệ. Cấm import `TextField`, `OutlinedTextField`, `BasicTextField` bằng detekt `ForbiddenImport`, như đã làm với hộp thoại. |
| 6 | 1 | Thông tin | `A/ui/components/Inputs.kt:234`; `A/ui/editor/EditorScreen.kt:447`; `A/ui/search/SearchFilters.kt:187` | KDoc nói "no field of the app has a value…", nhưng chế độ gõ ngày của `DatePicker` và `DateRangePicker` dùng ô riêng của Material, cùng hai ô gõ từ xác nhận, vẫn có giá trị. Chỉ lộ ngày hoặc từ cố định, không có bí mật hay nội dung bài. | Chọn gõ ngày trong bộ chọn, rồi chọn "Tự động điền": dịch vụ nhận ngày đang gõ. | Sửa câu chữ KDoc, hoặc tắt chế độ gõ (`showModeToggle = false`). |
| 7 | 2 | Thấp (có từ trước); **Nghi ngờ** | (không ghi ở đây) | Một điểm gia cố thêm khi đọc gói lạ, **chưa sửa**. Repo công khai nên chi tiết chỉ báo cho chủ dự án; sẽ ghi đủ sau khi sửa. | Không mất dữ liệu: chưa ghi gì ở bước đó. | Ghi BACKLOG, sửa câu trong SPEC 5.4. |
| 8 | 2 | Thông tin | `docs/SPEC.md`, mục 5.4, "Số ảnh mỗi bài" | Câu "nhận đúng như gói (reader không chặn 20 ảnh/bài…)" chưa nhắc trần mới 1.000 ảnh. | Người đọc SPEC thấy hai chỗ nói khác nhau. | Thêm "tối đa 1.000 ảnh mỗi bài". |

Tổng: Cao 0, Trung bình 0, Thấp 6, Thông tin 2.

## Đã kiểm và thấy đúng

**Phần 1**
- **Giá trị rỗng thắng:** Compose ghi `editableText` trước rồi `fillableData` sau, nên giá trị rỗng là giá trị cuối. Chỉ `Inputs.kt` đặt `fillableData`, và không nơi gọi nào truyền semantics riêng.
- **Ô bị disabled và semantics gộp:** Compose vẫn đặt `fillableData` ở ô disabled và wrapper vẫn đè lên. Giá trị lấy từ semantics chưa gộp, nên việc gộp không ảnh hưởng.
- **Chữ ngoài ô nhập:** cấu trúc autofill chỉ gồm nút liên quan tới autofill. Bài đang xem, khoá khôi phục đang hiển thị và mục menu không nằm trong đó.
- **Hộp thoại và bottom sheet** đều đặt `NO_EXCLUDE_DESCENDANTS`. `SecureDropdownMenu` không đặt, nhưng không có ô nhập nào bên trong.
- **Assist, augmented autofill, content capture:** `FLAG_SECURE` chặn assist và việc đọc nút của augmented autofill; theo tài liệu Android, nó cũng tắt content capture. Ngoại lệ là bản debug có tệp đánh dấu.
- **Trợ năng:** Compose không đưa `InputText` vào nút trợ năng, kể cả ở API 37. Ô bí mật vẫn chỉ cho thấy dấu chấm.
- **Hai ô thô** ở `KeyMissingScreen` và `RestoreScreen` chỉ nhận từ xác nhận cố định.
- **Tác dụng phụ:** giá trị rỗng không ghi ngược vào ô. TalkBack không dùng `fillableData`.
- **`AutofillProbeService`:** chỉ ghi loại yêu cầu và số đếm. Nó chỉ nằm trong `androidTest` nên không vào APK phát hành. Viết bằng Java là hợp lý vì chạy trong tiến trình của APK test. Khi test kết thúc bình thường hoặc thất bại, cài đặt được trả lại trước các bước dọn khác.

**Phần 2**
- **Dừng trong lúc đọc:** phần tử thứ 1.001 bị từ chối trước khi giải mã. Mảng lồng nhau và `null` trong danh sách bị từ chối như trước.
- **Khoá lặp lại:** mỗi lần tạo danh sách mới tối đa 1.000 phần tử, không cộng dồn. Chuỗi dài bị chặn bởi trần 16 MiB của dòng.
- **`decodeSequentially`:** bỏ qua nó không ảnh hưởng JSON, vốn luôn đi qua `decodeElementIndex`.
- **Ngoại lệ:** `TooManyStringsException` được bắt trước `SerializationException`, ở cả hai lượt. Android báo file hỏng; lỗi ở lượt 2 thì rollback và xoá ảnh mới. Desktop đổi thành `InvalidDraft` khi lưu và thành lỗi xuất khi xuất gói.
- **Xoá byte:** byte của dòng vẫn được xoá trong `finally`, kể cả khi vượt giới hạn.
- **Bản nháp desktop cũ:** dùng lớp `StoredDraft` riêng, không đi qua serializer mới, nên vẫn mở được.
- **Gói cũ:** gói do desktop tạo có tối đa 20 ảnh mỗi bài, và tag đã gộp trước khi ghi, nên không bị từ chối oan bởi luật mới.
- **JSON ghi ra:** không đổi, vì dùng lại `ListSerializer` và descriptor cũ. Khoá thiếu vẫn nhận danh sách rỗng. Diff không đụng file nào trong `fixtures`.
- **Writer và reader** dùng chung `normalizeItem` và cho cùng loại lỗi.
- **Test:** các test mới kiểm đúng điều tên test nói. Phần JSON hỏng đặt sau danh sách chứng minh reader dừng sớm, vì nếu đọc hết thì lỗi sẽ là `BadArchive`.

## Xử lý (2026-12-17, PR #85 và #86)

| # | Trạng thái | Cách xử lý |
|---|---|---|
| 1 | Đã sửa | `noValueForAutofill` đặt cả `ContentDataType.None`: ô không còn là ô autofill |
| 2 | Đã sửa | Thêm ca ô viết bài và ô trong hộp thoại; chỉ đòi `values=0`. Chưa chạy trên máy |
| 3 | Đã sửa | Test đòi đủ 4 ô có trong cấu trúc, mỗi ô rỗng và không phải ô autofill |
| 4 | Đã sửa | Dịch vụ cũ là dịch vụ giả thì test dừng và báo đặt lại bằng tay |
| 5 | Đã sửa phần chính | Mỗi file ngoại lệ đúng một ô; chặn `import … as`, `EditText`, `AndroidView`. Không thêm luật detekt |
| 6 | Đã sửa | Sửa câu chữ KDoc |
| 7 | Ghi BACKLOG | Luật đọc mới, chờ chủ dự án |
| 8 | Đã sửa | SPEC 5.4 nêu trần 1 000 ảnh |
