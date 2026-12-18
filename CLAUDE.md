# CLAUDE.md

Đọc docs/SPEC.md trước khi làm bất cứ việc gì. SPEC.md là nguồn sự thật; nếu yêu cầu của tôi mâu thuẫn với SPEC, hỏi lại.

Đọc CONVENTION.md cùng với file này: quy ước bắt buộc cho nhánh, commit, PR, code, test và golden file. Thứ tự ưu tiên khi mâu thuẫn: docs/SPEC.md > CLAUDE.md > CONVENTION.md; gặp mâu thuẫn thì dừng lại hỏi.

## Quy tắc bắt buộc
- Chỉ làm giai đoạn được giao. Trước khi code: liệt kê file sẽ tạo/sửa và chờ tôi duyệt.
- KHÔNG tự viết thuật toán mã hoá. Chỉ dùng libsodium (Lazysodium) và noise-java theo mục 6 và 8 của SPEC.
- Ngoại lệ duy nhất cho quy tắc chỉ dùng libsodium: AES/GCM/NoPadding của Android Keystore cho KEK_bio (SPEC 6.2/6.3), IV do Keystore tự sinh.
- KHÔNG thêm thư viện ngoài danh sách mục 2 khi chưa hỏi. Tuyệt đối không thêm SDK analytics, crash report, quảng cáo, Firebase.
- KHÔNG log nội dung nhật ký, mật khẩu, khoá, token dưới bất kỳ hình thức nào (kể cả bản debug).
- KHÔNG hardcode khoá, salt, nonce. Mọi nonce sinh ngẫu nhiên mới cho mỗi lần mã hoá.
- KHÔNG ghi bản rõ (plaintext) của nhật ký hoặc ảnh ra đĩa, kể cả file tạm, cache.
- Ngoại lệ duy nhất cho quy tắc không ghi bản rõ: tính năng xuất Markdown (SPEC 4.15/4.5) — chỉ ghi vào nơi người dùng tự chọn qua SAF, ghi luồng thẳng, không qua tệp tạm/cache/thư mục app, sau cảnh báo và nhập lại mật khẩu.
- Mọi hàm mã hoá/giải mã phải có unit test: round-trip, sai khoá, dữ liệu bị sửa, dữ liệu bị cắt cụt.
- Máy chính là Android 16 (API 36); app phải chạy đầy đủ trên cả Android 16 và 17 (SPEC mục 1.5). Mọi API của Android 17 phải nằm sau if (Build.VERSION.SDK_INT >= 37). Mọi thư viện native phải căn trang 16 KB.
- Trong lúc làm: mỗi commit phải qua `quickCheck` (`cmd.exe /c gradlew.bat quickCheck`: biên dịch, detekt, unit test mọi module, androidApp chỉ fullDebug, không Android Lint). Test của `shared` và `desktopApp` chạy lại trên máy từ 2026-12-18, khi chủ dự án đã tắt Smart App Control; nếu Windows lại chặn DLL (libsodium, JNA, Skiko) thì dừng và báo, không tìm cách lách. Trước khi push hoặc mở PR chỉ cần `quickCheck` xanh; nếu có sửa `AndroidManifest.xml` hoặc `res/` thì chạy thêm lint trên máy (`cmd.exe /c gradlew.bat :androidApp:lintFullDebug`). `check` đầy đủ để CI chạy: đó là kiểm tra bắt buộc cuối cùng, chỉ merge khi CI xanh.
- KHÔNG BAO GIỜ gửi phím hay chuột ảo vào hệ điều hành trên laptop của chủ dự án: `SendKeys` (kể cả `WScript.Shell`), AutoHotkey, `SendInput`, `keybd_event`, `mouse_event`, nircmd, `java.awt.Robot` hay công cụ tương tự (chủ dự án, 2026-12-18, sau khi phím ảo có thể đã rơi vào cửa sổ khác). Kiểm giao diện desktop chỉ bằng Compose UI test trong tiến trình app (`jvmTest`, `smokeTestInstalledApp`), hoặc để Claude cố vấn điều khiển máy khi chủ dự án cho phép. Hai ngoại lệ duy nhất (chủ dự án xác nhận 2026-12-18): sự kiện giả lập của Compose UI test bên trong tiến trình test; message Win32 mà test gửi tới cửa sổ do chính nó tạo (`SendMessage`, `PostMessage`).
- Điện thoại: được dùng `adb shell input` và `uiautomator` (quy tắc trên không áp dụng), với rào chắn (chủ dự án, 2026-12-18): buổi kiểm bật Không làm phiền (`adb shell cmd notification set_dnd on`, ghi trạng thái cũ và trả lại cuối buổi); trước mỗi chuỗi `input text` hay chạm theo toạ độ, kiểm cửa sổ đang focus (`adb shell dumpsys window | grep mCurrentFocus`) là app Nhật Ký bản debug/benchmark hoặc đúng màn hệ thống dự kiến, sai thì dừng, không gõ; test mới ưu tiên UI Automator chạy trong APK test.
- Kết thúc giai đoạn: báo cáo theo mục "Hoàn thành khi" của giai đoạn đó trong SPEC, liệt kê những gì CHƯA làm.
