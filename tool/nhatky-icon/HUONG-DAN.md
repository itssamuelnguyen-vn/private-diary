# Icon và tên app "Nhật Ký" (hướng B: sổ mở dưới trăng)

## Nội dung gói

```text
android/res/drawable/ic_launcher_background.xml   lớp nền (màu #2B2540)
android/res/drawable/ic_launcher_foreground.xml   lớp hình: trăng khuyết + sổ mở
android/res/drawable/ic_launcher_monochrome.xml   bản đơn sắc cho themed icon (Android 13+)
android/res/mipmap-anydpi-v26/ic_launcher.xml     adaptive icon
android/res/mipmap-anydpi-v26/ic_launcher_round.xml
desktop/icon.ico                                  icon Windows (16–256 px)
desktop/icon.png                                  512 px, dùng cho cửa sổ app desktop
desktop/icon.svg                                  bản gốc dạng vector
preview/                                          ảnh xem trước (không đưa vào app)
```

Toàn bộ là vector, nên không cần các file PNG theo từng mật độ màn hình (minSdk 29 đã hỗ trợ adaptive icon).

## Cách dùng

1. Giải nén gói này vào `private_diary/tool/nhatky-icon/` (thư mục `tool/` đã có trong repo).
2. Mở phiên Claude Code mới trong thư mục dự án và gửi prompt dưới đây.

## Prompt cho Claude Code

```text
Đọc CLAUDE.md. Việc nhỏ, ngoài các giai đoạn: thay icon app và đổi tên hiển thị thành "Nhật Ký". Không làm việc của Giai đoạn 1.
File icon đã có sẵn ở tool/nhatky-icon/ (đọc HUONG-DAN.md trong đó). KHÔNG vẽ lại hay chỉnh sửa hình.

Android (androidApp):
1. Xoá toàn bộ icon launcher cũ (mọi file ic_launcher* trong res/mipmap-*/ và res/drawable*/, kể cả PNG/WebP).
2. Chép 3 file trong tool/nhatky-icon/android/res/drawable/ và 2 file trong mipmap-anydpi-v26/ vào đúng thư mục res tương ứng.
3. Manifest: android:icon="@mipmap/ic_launcher", android:roundIcon="@mipmap/ic_launcher_round".
4. Tên app: app_name = "Nhật Ký" trong res/values/strings.xml, đánh dấu translatable="false", và xoá app_name khỏi các file strings ngôn ngữ khác (tên giữ nguyên ở mọi ngôn ngữ).
5. KHÔNG đổi applicationId, namespace hay tên package Kotlin.

Desktop (desktopApp):
6. Chép icon.ico và icon.png vào desktopApp (icon.png vào thư mục resources để dùng painterResource).
7. Cửa sổ: title = "Nhật Ký", icon = icon.png.
8. nativeDistributions: windows.iconFile trỏ tới icon.ico. Thử đặt tên hiển thị của bộ cài và shortcut là "Nhật Ký"; nếu jpackage/WiX lỗi với ký tự tiếng Việt thì dùng packageName = "NhatKy" (chỉ ASCII) và báo lại tôi.

SPEC:
9. Trong docs/SPEC.md mục 1: thay "PrivateDiary (tên tạm)" bằng tên hiển thị "Nhật Ký"; ghi rằng tên nội bộ (package, thư mục dữ liệu, tiền tố file) vẫn giữ nguyên.

Kiểm tra:
10. Chạy `cmd.exe /c gradlew.bat check` đến khi xanh (không tắt quy tắc Lint nào).
11. Cài APK lên điện thoại qua adb. Báo tôi để tôi tự xem icon trên màn hình chính.
12. Chưa commit cho đến khi tôi xác nhận icon hiển thị đúng.
```

## Tự kiểm tra trên điện thoại Android 16

- Icon hiện đúng ở màn hình chính và ngăn kéo ứng dụng, tên là "Nhật Ký".
- Bật Themed icons (giữ màn hình chính → Hình nền và kiểu → Biểu tượng theo chủ đề): icon chuyển sang bản đơn sắc theo màu hình nền.
- Nếu launcher cắt icon theo hình tròn hoặc hình vuông bo góc, trăng và sổ vẫn nằm trọn bên trong.
