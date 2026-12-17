# Privacy policy / Chính sách quyền riêng tư: Nhật Ký

Effective 2026-12-17 · Có hiệu lực từ 2026-12-17

This policy covers the Nhật Ký apps: the Android app and the Windows desktop app (including the Microsoft Store
version). Bản tiếng Việt ở bên dưới.

## English

**Nhật Ký collects no data.** It has no account, no server, no analytics, no advertising, no crash reporting and no
third-party SDK.

- Everything you write stays on your own device, encrypted (libsodium, SQLCipher). Nobody else, including the
  developer, can read it or recover it.
- Release 1.0 makes no network connections. The Android app does not even ask for the network permission; the
  desktop app has no network feature.
- What leaves your device leaves only when you ask for it, and only encrypted: a backup file you save where you
  choose, or a transfer package (`.pdpkg`) you move from the laptop to the phone yourself. The only exception is a
  Markdown export, which is plain text by nature: the app warns you, asks for your password again, and writes only
  where you choose.
- The apps block screenshots and screen recording of their windows, keep their data out of the operating system's
  cloud backups, and ask the keyboard not to learn what you type.
- If you install from the Microsoft Store, Microsoft handles the download and updates under its own privacy
  statement; the app itself sends nothing to Microsoft or anyone else.

Questions: open an issue at https://github.com/itssamuelnguyen-vn/private-diary/issues (never paste diary content
there).

Changes to this policy are published in this file, with a new date, in the app's public repository.

## Tiếng Việt

**Nhật Ký không thu thập dữ liệu nào.** Không có tài khoản, máy chủ, phân tích sử dụng, quảng cáo, báo lỗi tự động hay
SDK của bên thứ ba.

- Mọi thứ bạn viết chỉ nằm trên thiết bị của bạn và đã được mã hoá (libsodium, SQLCipher). Không ai khác, kể cả nhà
  phát triển, đọc hay khôi phục được.
- Bản 1.0 không kết nối mạng. App Android không xin cả quyền mạng; app desktop không có tính năng mạng nào.
- Dữ liệu chỉ rời thiết bị khi bạn yêu cầu, và luôn đã mã hoá: file sao lưu lưu ở nơi bạn chọn, hoặc gói chuyển
  (`.pdpkg`) bạn tự mang từ laptop sang điện thoại. Ngoại lệ duy nhất là xuất Markdown, vốn là văn bản thường: app cảnh
  báo, hỏi lại mật khẩu, và chỉ ghi vào nơi bạn chọn.
- App chặn chụp và quay màn hình cửa sổ của nó, không để hệ điều hành sao lưu dữ liệu lên đám mây, và yêu cầu bàn phím
  không học chữ bạn gõ.
- Nếu cài từ Microsoft Store, Microsoft lo việc tải và cập nhật theo tuyên bố quyền riêng tư của Microsoft; bản thân app
  không gửi gì cho Microsoft hay bất kỳ ai.

Câu hỏi: mở issue tại https://github.com/itssamuelnguyen-vn/private-diary/issues (đừng dán nội dung nhật ký vào đó).

Mọi thay đổi của chính sách này được đăng trong chính file này, kèm ngày mới, trong kho mã công khai của app.
