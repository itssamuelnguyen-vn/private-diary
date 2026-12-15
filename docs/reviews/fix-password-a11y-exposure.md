# Review bảo mật: ẩn chữ của ô bí mật khỏi trợ năng (`fix/password-a11y-exposure`)

- PR được review: #60 (`fix/password-a11y-exposure`). Nhánh có 1 commit: `778c183` (`fix(security): hide the text of secret fields from accessibility`). So với `main`, merge-base là `f8caae9`.
- Ngày: 2026-12-15
- Tham chiếu: `docs/SPEC.md` mục 1.3 (T3), 4.16, 5.1, 6.6, 9.1, 9.2; `CLAUDE.md`; `CONVENTION.md` §5. Thay đổi đụng tới mật khẩu và khoá khôi phục, nên theo §5 phải có review độc lập đầy đủ.
- Phạm vi: diff `git diff main...origin/fix/password-a11y-exposure` (12 file). Code: `Inputs.kt` (Android), `PasswordFields.kt` (desktop). Test: `SecretFieldsAccessibilityTest`, `SecureFieldsOnlyThroughWrappersTest`, `PasswordAccessibilityTest`, `SecureFieldsOnlyThroughWrapperTest`, cùng phần sửa ở `ComposeApp.kt`, `LockUxTest`, `LockScreenTest`. Tài liệu: phần thêm vào `docs/SPEC.md` 9.1, `docs/BACKLOG.md`, `docs/PENDING-DEVICE.md`. Review trả lời 4 câu hỏi được giao: (1) mặt nạ có che mọi đường; (2) có sót ô bí mật nào không; (3) hồi quy và bản sao bí mật; (4) câu chữ SPEC 9.1.
- Review này **không sửa file nào** trong repo. Người review không viết code này và không xem quá trình viết ra nó.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `A/` | `androidApp/src/main/kotlin/app/privatediary/` |
| `AT/` | `androidApp/src/test/kotlin/app/privatediary/` |
| `D/` | `desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/` |
| `DT/` | `desktopApp/src/jvmTest/kotlin/app/privatediary/desktop/` |

## Lần chạy kiểm tra

- Đọc code bằng `git fetch`, `git diff`, `git show origin/fix/password-a11y-exposure:<file>`. Không checkout nhánh nào, working tree không bị đụng tới.
- Không chạy Gradle và không chạy test. CI của PR #60 lúc review: job `check` và job `apk` **đang chạy**. Mọi kết luận "test sẽ bắt được" bên dưới đều **chưa được CI xác nhận**.
- Hành vi của thư viện được kiểm bằng bytecode của đúng phiên bản mà dự án dùng, không dựa vào trí nhớ. Các bản đó lấy từ Gradle cache `D:\dev\.gradle` và đọc bằng `javap.exe` của JBR (`D:\dev\android-sdk\jbr\bin`), giải nén vào scratchpad, không vào repo:
  - `androidx.compose.foundation:foundation-android:1.13.0`
  - `androidx.compose.ui:ui-android:1.13.0`
  - `androidx.compose.material3:material3-android:1.5.0`
  - `org.jetbrains.compose.ui:ui-desktop:1.13.0`
  - `org.jetbrains.compose.foundation:foundation-desktop:1.13.0`

  Bảng dẫn chứng bằng tên lớp, tên hàm và offset bytecode, vì không có file nguồn.
- Một điểm dựa trên hiểu biết về nền tảng, chưa thử: Windows Narrator và Accessibility Insights không đọc cây trợ năng Java qua Java Access Bridge. Bảng ghi rõ ở #6.

## Trả lời 4 câu hỏi

**(1) Mặt nạ có thay đúng cái trợ năng thấy không: đạt trên mọi đường trợ năng đã kiểm. Đường autofill thì không được che (#4).**

- **Nguyên nhân gốc mà PR nêu là đúng.** `TextFieldDecoratorModifierNode.applySemantics` (foundation-android 1.13.0, offset 13–52) đặt hai thuộc tính từ chữ thật:
  - `InputText = getUntransformedText().toString()`;
  - `EditableText = getOutputText().toString()`.

  Việc che bằng dấu chấm của ô bảo mật là một `CodepointTransformation`, chỉ áp vào lúc dàn chữ (layout), không áp vào hai thuộc tính trên. Vì vậy nút trợ năng mang nguyên văn chữ.
- **Thứ tự gộp semantics: modifier ngoài cùng thắng.**
  - `LayoutNode.calculateSemanticsConfiguration` duyệt từ `NodeChain.getTail` (modifier trong cùng) ra ngoài.
  - `SemanticsConfiguration.set` ghi đè giá trị cũ (trừ action).
  - Modifier của người gọi nằm trên **cùng một nút layout** với `TextFieldDecoratorModifier` và ở ngoài nó:
    - `OutlinedSecureTextField` (material3 1.5.0, `SecureTextFieldKt`) truyền `modifier` → `topPaddingForLabelCutout` → `defaultErrorSemantics` → `defaultMinSize` vào `BasicSecureTextField`;
    - `BasicSecureTextField` nối `modifier.semantics { contentType = Password; password(mode != Visible) }.onPreviewKeyEvent…`;
    - `BasicTextField` ghép `modifier.then(TextFieldDecoratorModifier(…))` trên cùng một `Layout`.

  Kết quả: `secretForAccessibility` (`A/ui/components/Inputs.kt:91`, `:132`, `:213-218`) thắng `EditableText` của decorator. Không có nút con nào giữ `EditableText` thật. Không nơi gọi nào truyền modifier có semantics (đã đọc mọi nơi gọi).
- **Mọi đường lấy chữ của `AndroidComposeViewAccessibilityDelegateCompat` (ui-android 1.13.0) đều đọc `EditableText`, không đọc `InputText`:**
  - `getInfoText` (`info.text`): `EditableText`, nếu không có thì `Text`;
  - `getTextForTextField`: `beforeText` và `text` của `TYPE_VIEW_TEXT_CHANGED` trong `sendSemanticsPropertyChangeEvents`, offset 1226–1715;
  - `getIterableTextForAccessibility`: duyệt theo granularity và sự kiện đổi vùng chọn.

  Thêm vào đó:
  - `InputText` và `EditableText` không có `accessibilityExtraKey`, nên không vào `info.extras`;
  - `hasExtraDataRenderingInfo` của API 37 chỉ đọc màu;
  - content capture (`AndroidContentCaptureManager`) cũng đọc `EditableText`, nên cũng nhận chuỗi đã che.
- **Cờ mật khẩu.** Delegate đặt `isPassword = contains(Password) && IsPasswordObfuscated != false`, ở `populateAccessibilityNodeInfoProperties`, offset 1178–1221. Khi chữ đang hiện (bấm con mắt, hoặc ô khoá khôi phục luôn `Visible`), `BasicSecureTextField` đặt `password(false)`. `password()` của PR tương đương `password(true)` (bytecode của `SemanticsPropertiesKt.password`) và nằm ngoài cùng, nên nút vẫn là mật khẩu.
- **Desktop.** Ở `ComposeAccessible` (ui-desktop 1.13.0):
  - `getText()` đọc `EditableText` (không có thì `Text`);
  - mọi hàm `AccessibleText` (`getAtIndex`, `getSelectedText`, `getTextRange`, `getCharCount`, BreakIterator) đều lấy từ `getText()`;
  - các sự kiện `firePropertyChange` cũng dùng `EditableText`;
  - tên đọc ra là `contentDescription`, tức nhãn ô.

  `isPassword` chỉ xét có khoá `Password` hay không, và `BasicSecureTextField` luôn đặt khoá này. Vì vậy desktop không cần gọi `password()`.
- **Còn hở:**
  - `GetTextLayoutResult` vẫn còn: hộp bao của từng ký tự lấy theo chữ hiển thị (#7, mức Thông tin);
  - `InputText` và `FillableData` vẫn mang chữ thật trong semantics và được autofill của Compose đọc (#4);
  - test chưa phủ sự kiện và đường con mắt (#2).

**(2) Có sót ô bí mật nào không: không sót hôm nay. Test quét mã nguồn thì dễ vượt (#1).**

- Android: mọi chỗ gõ mật khẩu hay khoá khôi phục đều đi qua `PasswordField` hoặc `RecoveryKeyField`:
  - `ui/lock/LockScreen.kt:74`, `ui/lock/RecoveryUnlockScreen.kt:83`;
  - `ui/onboarding/OnboardingScreens.kt:191`, `:225`, `:231`;
  - `ui/components/NewPasswordForm.kt:47`, `:60`;
  - `ui/settings/ChangePasswordScreen.kt:103`, `ui/settings/EnableBiometricScreen.kt:168`;
  - `ui/backup/BackupScreen.kt:147`, `:165`; `AutoBackupSection.kt:117`, `:135`; `RestoreScreen.kt:107`, `:109`; `VerifyBackupSection.kt:56`, `:58`.

  Hai `OutlinedTextField` còn lại chỉ nhận từ xác nhận, không phải bí mật: `RestoreScreen.kt:156` và `KeyMissingScreen.kt:51` (chữ XOÁ).
- Desktop: mọi ô mật khẩu đều qua `PasswordInput`:
  - màn khoá, `StartupScreens.kt:103`;
  - thiết lập và đổi mật khẩu, qua `NewPasswordForm`;
  - DPAPI, `SettingsDialog.kt:250`;
  - mật khẩu chuyển giao, `export/ExportDialogs.kt:115` qua `NewPasswordForm`.

  `AppTextField` chỉ dùng cho tên máy và từ xác nhận xoá. Desktop không có khoá khôi phục (SPEC 5.1).
- Màn **hiển thị** khoá khôi phục (`KeyGroup`, `OnboardingScreens.kt` khoảng dòng 160–175) cố ý vẫn đọc được. SPEC ghi đây là giới hạn đã biết.

**(3) Hồi quy và bản sao bí mật: không thấy hồi quy chức năng. PR không tạo thêm bản sao `String` nào của bí mật.**

- Gõ, xoá, dán vẫn được. `secretForAccessibility` chỉ đặt thuộc tính, không đặt action, nên các action của decorator vẫn còn nguyên: `SetText`, `InsertTextAtCursor`, `SetSelection`, `PasteText` (khi `enabled && !readOnly`).
- `CopyText` và `CutText` không có, vì `BasicSecureTextField` truyền `isPassword = true` cho `BasicTextField` (giống trước PR).
- Mặt nạ dài đúng `state.text.length`, tức số đơn vị UTF-16, nên chỉ số vùng chọn khớp với chữ thật.
- `state.text.length` không chép chuỗi. `"•".repeat(n)` không chứa bí mật.
- Tuy vậy, mặt nạ **không** ngăn Compose tự tạo hai `String` mỗi lần tính lại semantics (`toString()` ở trên), và `InputText` vẫn nằm trong cấu hình semantics (#8).
- Có vài hệ quả nhỏ cho người dùng trình đọc màn hình (#9).

**(4) Câu chữ SPEC 9.1: đúng về nguyên nhân và về giới hạn chính, nhưng có ba chỗ chưa chính xác hoặc chưa đủ (#1, #4, #5).**

## Phát hiện

Không có phát hiện mức Cao hay Trung bình. Bản sửa che đúng mọi đường mà một dịch vụ trợ năng (Android) hay cầu nối trợ năng Java (desktop) đọc chữ. Các mục dưới là test còn yếu, các đường liền kề chưa được che, và câu chữ tài liệu.

| # | Mức độ | file:dòng | Mô tả | Kịch bản / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Thấp | `AT/security/SecureFieldsOnlyThroughWrappersTest.kt:13-14`, `:29-32`; `DT/ui/SecureFieldsOnlyThroughWrapperTest.kt:12-13`; `docs/SPEC.md:1119-1120` | Test quét mã nguồn chỉ tìm tên `(Basic\|Outlined)?SecureTextField`, và chỉ trong `src/main` (Android) hoặc `src/jvmMain` (desktop). Không bắt được một bí mật gõ vào ô thường: `OutlinedTextField`/`BasicTextField` với `KeyboardType.Password`, `PasswordVisualTransformation` (API cũ theo `value`), hay `OutputTransformation` tự che. Không quét source set khác (`src/full`, `src/debug`). Test thứ hai chỉ đếm `OutlinedSecureTextField(`, nên một `SecureTextField(` hay `BasicSecureTextField(` thêm ngay trong `Inputs.kt` vẫn qua mà không có mặt nạ. Ở desktop, `walkTopDown()` trên một thư mục không tồn tại (thư mục làm việc khác) cho dãy rỗng, nên test qua mà không kiểm gì; Android còn có test thứ hai đọc thẳng `Inputs.kt` để báo lỗi trong trường hợp này. | Một ô mật khẩu mới viết bằng ô thường (ví dụ ô nhập mật khẩu gói chuyển giao trên Android sau này) sẽ lộ nguyên văn cho trợ năng, mà CI vẫn xanh. SPEC lại ghi "test quét mã nguồn chặn chỗ khác", nghe như đã chặn hết. | Mở rộng regex ngoài file wrapper: `KeyboardType\.(Password\|NumberPassword)`, `PasswordVisualTransformation`, `TextObfuscationMode`, `password\(\)`. Quét mọi `src/*/kotlin` thay cho riêng `main`. Ở test thứ hai, đếm `\b(?:Basic\|Outlined)?SecureTextField\(`. Ở cả hai test, khẳng định đã thấy file wrapper (`assertTrue(files.any { it.endsWith("PasswordFields.kt") })`) để không bao giờ qua mà không kiểm gì. Sửa câu SPEC cho đúng phạm vi thật. | |
| 2 | Thấp | `AT/security/SecretFieldsAccessibilityTest.kt:61-62`, `:78-79`, `:84-90`; `DT/ui/PasswordAccessibilityTest.kt:35-46` | Test Android dùng đúng `AccessibilityNodeProvider` thật (tốt), nhưng: (a) không kiểm `TYPE_VIEW_TEXT_CHANGED` / `TYPE_VIEW_TEXT_SELECTION_CHANGED` (`beforeText`, `text`); (b) test con mắt không kiểm con mắt đã thật sự bật (một cú bấm hụt vẫn qua), không kiểm `isPassword` và không kiểm đúng chuỗi "•…"; (c) chỉ đọc mặt nạ một lần, không kiểm mặt nạ được cập nhật sau khi xoá hay gõ thêm (desktop có, qua `LockUxTest`); (d) chú thích dòng 79 nói "SetText action", nhưng `performTextInput` gửi `InsertTextAtCursor` thẳng qua semantics trong tiến trình, không qua `performAction` của provider, nên không chứng minh một dịch vụ thật gõ được. | Hôm nay code đúng (đã kiểm bytecode ở câu 1). Nhưng một bản Compose sau tính `beforeText` từ `InputText`, hay đổi cách xử lý ô khi `Visible`, sẽ không bị test bắt. | (a) Bật `ShadowAccessibilityManager`, gõ, rồi đọc `sentAccessibilityEvents`: không event nào có chữ thật trong `text`/`beforeText`. (b) Sau khi bấm con mắt, kiểm mô tả con mắt đổi sang "Ẩn mật khẩu", rồi `isPassword` và `text == "•"×22`. (c) Xoá 2 ký tự, kiểm `text` dài 20. (d) Gọi `provider.performAction(id, ACTION_SET_TEXT, bundle)` và kiểm `state.text`. Sửa chú thích. | |
| 3 | Thấp | `A/ui/components/Inputs.kt:213-218` | Thiếu một lớp phòng thủ có sẵn: Compose 1.13 có `isSensitiveData` (`SemanticsPropertiesKt.setSensitiveData`). Delegate đổi thuộc tính này thành `setAccessibilityDataSensitive(true)` (API 34+). `createAccessibilityNodeInfo` (offset 57–101) còn trả **nút rỗng** cho mọi yêu cầu không đến từ dịch vụ khai báo `isAccessibilityTool`. Sự kiện cũng được đánh dấu (`createEvent`, offset 144–157). | Với mặt nạ hiện tại, dịch vụ trợ năng của app khác vẫn thấy ô, nhãn và độ dài mật khẩu. Có cờ này, mọi dịch vụ không phải công cụ trợ năng (app tự động hoá, launcher, "trình quản lý mật khẩu" dùng trợ năng) không thấy gì. TalkBack là công cụ trợ năng nên vẫn hoạt động. Giới hạn: cờ `isAccessibilityTool` do dịch vụ tự khai báo; Play kiểm, còn app sideload độc hại có thể khai gian. Vì vậy đây chỉ là gia cố, không thay mặt nạ. | Thêm `isSensitiveData = true` vào `secretForAccessibility`. Ghi vào SPEC 9.1 cùng dòng. Test Robolectric: yêu cầu không từ công cụ trợ năng thì nhận nút rỗng (nếu shadow hỗ trợ; không thì để vào `PENDING-DEVICE.md`). | |
| 4 | Thấp (chưa kiểm chứng) | `A/ui/components/Inputs.kt:213-218`; `A/security/SecureUi.kt:66-68`; `docs/SPEC.md:1115-1121` | Mặt nạ không che đường autofill. Decorator vẫn đặt `InputText` (chữ chưa biến đổi) và `FillableData` (chữ thật). `AndroidAutofillManager` (ui-android 1.13.0) đọc `InputText` trong `onSemanticsChanged` (offset 143–187) rồi gọi `PlatformAutofillManager.notifyValueChanged`. Hàm dựng của nó còn đặt `AndroidComposeView.setImportantForAutofill(YES)` (offset 43–48). Lớp chặn duy nhất là `IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS` trên `decorView` (mục 9.1 đã có). Review chưa xác nhận được framework có tôn trọng cờ của tổ tiên khi `notifyViewEntered`/`notifyValueChanged` gửi cho **nút ảo** hay không. `isAutofillable` của Compose chỉ xét `ContentDataType != None`. Việc này có từ trước PR; ghi ở đây vì câu hỏi (1) hỏi đường autofill. | Nếu cờ trên `decorView` không chặn được nút ảo: một dịch vụ autofill bên thứ ba nhận mật khẩu nhật ký (T3, đúng điều 9.1 muốn tránh). SPEC 9.1 dòng mới nói ô bí mật "không đưa chữ cho trợ năng", không nhắc autofill vẫn đi đường riêng. | Rẻ và chắc: thêm `contentDataType = ContentDataType.None` vào `secretForAccessibility` (modifier ngoài cùng thắng, nên `isAutofillable` trả `false` và Compose bỏ qua ô). Test Robolectric: cấu hình semantics của ô có `ContentDataType.None`. Trên máy: bật một dịch vụ autofill bên thứ ba, gõ ở màn khoá, xem `adb shell dumpsys autofill` không có phiên hay giá trị nào của app (thêm vào `PENDING-DEVICE.md`). | |
| 5 | Thấp | `docs/SPEC.md:1115-1121`; `D/ui/PasswordFields.kt:107` | Câu chữ SPEC: (a) yêu cầu cho ô **desktop** được viết trong 9.1 (Android), trong khi checklist Windows là 9.2 và 9.2 không có dòng nào. Chú thích code desktop dẫn "SPEC 9.1, 9.2", trỏ vào chỗ không có. (b) "test quét mã nguồn chặn chỗ khác" nói quá phạm vi (#1). (c) Không ghi rằng autofill không được mặt nạ che (#4). (d) Không ghi rằng trợ năng vẫn biết độ dài (số đơn vị UTF-16, nên ký tự ngoài BMP như emoji tính là 2), giống màn hình và ô `EditText` của Android. | Người tick checklist 9.2 trước khi phát hành sẽ không thấy yêu cầu desktop. Người đọc tưởng mọi kiểu ô mật khẩu mới đều bị test chặn. | Tách phần desktop thành một dòng ở 9.2 (Narrator / cầu nối trợ năng Java, T3/T7). Sửa (b) theo #1. Thêm (c), (d) vào "Giới hạn đã biết". | |
| 6 | Thấp (theo hiểu biết, chưa thử) | `docs/PENDING-DEVICE.md:427-428` | Bước kiểm trên laptop dùng "Narrator (hoặc Accessibility Insights for Windows)". Compose Desktop đưa trợ năng qua Java Accessibility API, ra Windows qua **Java Access Bridge** (`ComposeAccessible` cài `javax.accessibility.*`). Narrator và Accessibility Insights dùng UI Automation và, theo hiểu biết của review, không đọc cây JAB. | Có thể Narrator không đọc được gì cả, và bước "không đọc ra nguyên văn" vẫn được tick mà không chứng minh điều gì. | Bật JAB (`jabswitch -enable`) rồi kiểm bằng `jaccessinspector.exe` hoặc `jaccesswalker.exe` (có sẵn trong `D:\dev\android-sdk\jbr\bin`): nút của ô có `PASSWORD_TEXT` và `AccessibleText` chỉ là "•". Hoặc dùng NVDA (đọc JAB). Ghi rõ công cụ trong `PENDING-DEVICE.md`. | |
| 7 | Thông tin | `A/ui/components/Inputs.kt:213-218`; `D/ui/PasswordFields.kt:105-111` | Action `GetTextLayoutResult` vẫn còn. Nhờ nó, Android trả `EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY` (hộp bao từng ký tự) và desktop trả `getCharacterBounds`/`getIndexAtPoint`, đều theo **chữ đang hiển thị**. Khi chữ hiện (con mắt, hoặc ký tự vừa gõ ở chế độ `RevealLastTyped`), độ rộng glyph của font không đều có thể gợi ý ký tự. | Kênh phụ rất yếu. Ô khoá khôi phục dùng font monospace nên không lộ gì. Ở chế độ che, layout là dấu chấm. | Chấp nhận. Nếu muốn kín hẳn, khi thêm #3 thì dịch vụ không phải công cụ trợ năng không lấy được cả nút. | |
| 8 | Thông tin | `A/ui/components/Inputs.kt:217`; `docs/SPEC.md` 6.6 | PR không tạo bản sao bí mật nào: đọc `state.text.length` không chép chuỗi. Nhưng mỗi lần semantics được tính lại (mỗi phím gõ), Compose 1.13 vẫn tạo hai `String` của bí mật (`getUntransformedText().toString()`, `getOutputText().toString()`). `InputText` thật vẫn nằm trong cấu hình semantics; việc ghi đè `EditableText` chỉ thay giá trị cuối. | Nằm trong giới hạn SPEC 6.6 đã chấp nhận ("`String` không xoá được"), nhưng số bản sao tăng theo số phím gõ, không phải một bản. | Ghi một câu vào SPEC 6.6 (giới hạn đã biết của Compose). Không cần sửa code. | |
| 9 | Thông tin | `A/ui/components/Inputs.kt:217`; `DT/ui/LockUxTest.kt:102`; `DT/ui/lock/LockScreenTest.kt:108` | Hệ quả nhỏ của mặt nạ. (a) `TYPE_VIEW_TEXT_CHANGED` tính `fromIndex`/`addedCount` bằng cách so chuỗi cũ và mới; chuỗi toàn dấu chấm giống nhau nên một lần sửa ở giữa được báo như sửa ở cuối. (b) Duyệt theo từ trong ô khoá khôi phục mất ranh giới nhóm (dấu cách thành "•"). (c) Hai test desktop giờ chỉ so độ dài, nên yếu hơn trước, nhưng vẫn bắt được hoàn tác hay cắt chữ. | Chỉ ảnh hưởng người dùng trình đọc màn hình, vốn đã không nghe được nội dung (giới hạn SPEC đã ghi). | Chấp nhận. Nếu muốn test (c) chặt hơn, so `state.text` ở chỗ test giữ được `state`. | |
| 10 | Thông tin | `docs/BACKLOG.md:43-48`; `docs/SPEC.md:1136`, `:428` | Việc mới trong BACKLOG (cảnh báo khi hiện khoá khôi phục mà có dịch vụ trợ năng đang bật) trùng một phần với mục 9.1 đã có: "Phát hiện dịch vụ accessibility bên thứ ba đang bật → hiện cảnh báo một lần trong Cài đặt" (cũng là mục 4.15). | Hai việc có thể được làm riêng, với hai cách phát hiện khác nhau. | Ghi trong mục BACKLOG rằng dùng chung bộ phát hiện với 9.1 dòng 1136. | |

Tổng: Cao 0, Trung bình 0, Thấp 6 (#1–#6), Thông tin 4 (#7–#10). Không mục nào chặn merge về mặt lộ mật khẩu qua trợ năng. Nên sửa #1, #2 (test chống hồi quy) và #4 (một dòng `contentDataType`) trước Giai đoạn 7. #3 là gia cố rẻ, nên làm cùng #4.

## Chi tiết

### #1 Test quét mã nguồn dễ vượt

Hai test quét chỉ khẳng định: "nếu có ai dùng một composable tên `*SecureTextField` thì chỉ trong file wrapper".

Bí mật gõ vào một ô thường thì không qua decorator của ô bảo mật. Chữ của nó luôn nằm nguyên văn trong `EditableText` (`TextFieldDecoratorModifierNode.applySemantics`, offset 37–52), nên lộ y hệt lỗi mà PR sửa, có khi tệ hơn: không có `Password`, nên TalkBack đọc thành tiếng.

Đó là kiểu lỗi dễ xảy ra nhất khi thêm màn hình mới. Ví dụ màn nhập mật khẩu gói `.pdpkg` trên Android ở các giai đoạn sau, nếu ai đó dùng `ContentTextField` cho nhanh.

Mẫu bổ sung cho regex: `KeyboardType\.(Password|NumberPassword)|PasswordVisualTransformation|TextObfuscationMode|\bpassword\(\)`, xét ngoài `Inputs.kt` / `PasswordFields.kt`.

Ở desktop, test nên khẳng định đã duyệt ít nhất một file, vì `File.walkTopDown()` trên thư mục không tồn tại cho dãy rỗng và test qua mà không kiểm gì.

### #2 Test chưa phủ sự kiện và con mắt

Điểm mạnh: `SecretFieldsAccessibilityTest` gọi `createAccessibilityNodeInfo` của provider thật, nên đúng là thứ một dịch vụ nhận.

Nhưng dịch vụ trợ năng (nhất là loại ghi phím) thường đọc **sự kiện** chứ không đọc nút. Bytecode hôm nay cho thấy `beforeText` và `text` của `TYPE_VIEW_TEXT_CHANGED` lấy từ `getTextForTextField` (tức `EditableText`), nên đã được che. Một test trên `ShadowAccessibilityManager.getSentAccessibilityEvents()` sẽ giữ đúng điều đó qua các lần nâng Compose; Compose gửi sự kiện sau khoảng 100 ms gom thay đổi, nên cần `mainClock.advanceTimeBy` hoặc `waitForIdle`.

Test con mắt cần chứng minh cú bấm đã có tác dụng. Nếu không, test chỉ lặp lại test thứ nhất.

### #3 `isSensitiveData`

Trong ui-android 1.13.0, `createAccessibilityNodeInfo` đọc `IsSensitiveData` trên cấu hình đã gộp. Nếu cờ bật và yêu cầu không đến từ công cụ trợ năng (`isRequestFromAccessibilityTool()`), hàm trả một `AccessibilityNodeInfoCompat` rỗng có `setAccessibilityDataSensitive(true)`.

Đây là cơ chế chính thức của Android 14+ cho đúng tình huống T3. App chạy trên Android 16/17, nên luôn có hiệu lực. Đặt cờ trong `secretForAccessibility` để áp cho cả `PasswordField` lẫn `RecoveryKeyField`.

### #4 Autofill

Câu hỏi còn mở: framework có bỏ qua `notifyViewEntered(view, virtualId, bounds)` khi một tổ tiên có `NO_EXCLUDE_DESCENDANTS` hay không. `AndroidComposeView` lại tự đặt `IMPORTANT_FOR_AUTOFILL_YES`, và `SecureWindowInstrumentedTest` chỉ kiểm giá trị cờ trên `decorView`, không kiểm hành vi.

Thêm `contentDataType = ContentDataType.None` vào modifier ngoài cùng là lớp chặn không phụ thuộc framework: `isAutofillable` (bytecode `AndroidAutofillManager_androidKt`) chỉ là `ContentDataType != None`. Việc này cũng làm `InputText`/`FillableData` không bao giờ rời tiến trình qua đường này.

### #6 Narrator và Java Access Bridge

`ComposeAccessible` là `java.awt.Component` cài `javax.accessibility.Accessible`. Trên Windows, cây này chỉ ra ngoài qua Java Access Bridge, theo hiểu biết của review (chưa thử trên laptop).

Công cụ kiểm có sẵn trong JBR (`jaccessinspector.exe`, `jaccesswalker.exe`, `jabswitch.exe`, đã thấy trong `D:\dev\android-sdk\jbr\bin`). Kiểm bằng chúng là trực tiếp nhất.

## Đã kiểm và thấy ổn

- **Nguyên nhân gốc.** `EditableText` lấy từ `getOutputText()`, không qua phép che. PR mô tả đúng.
- **Thứ tự modifier.** `secretForAccessibility` đứng ngoài cùng, trên cùng nút với decorator: Android ở `Inputs.kt:91`, `:132`; desktop ở `PasswordFields.kt:105-111`, nằm trong `modifier` truyền cho `BasicSecureTextField`. Modifier ngoài thắng (duyệt từ tail, `set` ghi đè). Không nơi gọi nào truyền semantics làm lệch thứ tự.
- **Mọi đường chữ của trợ năng đều qua `EditableText`:**
  - Android: `info.text`, sự kiện đổi chữ, sự kiện đổi vùng chọn, duyệt theo granularity, content capture;
  - desktop: `AccessibleText`, `AccessibleEditableText`, sự kiện thay đổi thuộc tính.

  `contentDescription`, `hintText`, `stateDescription` không mang chữ của ô. Nhãn là chữ công khai.
- **Cờ mật khẩu.** Vẫn đặt khi chữ hiện:
  - Android: `password()` bằng `password(true)`, đè `password(false)` của `BasicSecureTextField`;
  - desktop: `isPassword` chỉ xét có khoá `Password` hay không.
- **Không sót ô.** Mọi ô nhập mật khẩu, khoá khôi phục và mật khẩu chuyển giao của hai app đều qua wrapper (danh sách ở câu 2).
- **Chức năng soạn chữ còn nguyên.** Các action soạn chữ còn đủ. Copy và Cut không có, Dán vẫn có (đúng SPEC 6.6). Độ dài mặt nạ tính theo UTF-16, khớp chỉ số vùng chọn. Các test hiện có đọc `EditableText` của ô bí mật vẫn đúng:
  - `SecretInputsInstrumentedTest` so độ dài;
  - `LockUxTest`, `LockScreenTest`, `AppFlowTest`, `ScreensTest` so rỗng hoặc dùng `masked()`.
- **Không bản sao mới, không log.** Không có bản sao `String` mới của bí mật và không có log. Fixture test ghi chú `TEST FIXTURE ONLY` (SPEC 6.7).
- **Không thư viện mới.** Không thêm thư viện. Chỉ dùng API `semantics` có sẵn trong Compose.
