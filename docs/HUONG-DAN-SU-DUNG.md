# Hướng dẫn sử dụng Nhật Ký 1.0

Nhật Ký là app nhật ký riêng tư cho Android, kèm app Windows để viết bằng bàn phím laptop. Mọi thứ được mã hoá ngay trên
máy của bạn. Không tài khoản, không máy chủ, không quảng cáo, không thu thập dữ liệu
([chính sách quyền riêng tư](PRIVACY.md)).

## 1. Ba điều cần nhớ trước tiên

1. **Chép khoá khôi phục ra giấy.** Khi thiết lập, app hiện khoá khôi phục (14 nhóm ký tự) **một lần duy nhất**. Chép tay,
   cất nơi an toàn; không chụp ảnh, không lưu trong điện thoại. Quên mật khẩu thì mở bằng khoá này. Quên mật khẩu **và**
   mất khoá khôi phục là mất nhật ký vĩnh viễn: không ai, kể cả nhà phát triển, lấy lại được.
2. **Sao lưu thường xuyên**, giữ bản sao ở hơn một nơi (mục 3).
3. **Gửi hết bản nháp từ laptop sang điện thoại** trước khi gỡ app desktop hay xoá dữ liệu của nó (mục 5).

## 2. Cài app Android

1. Nhận file `privatediary-1.0.0-<ngày>.apk` và file `.sha256` đi kèm.
2. **Kiểm file trước khi cài.** Trên Windows: `certutil -hashfile privatediary-1.0.0-….apk SHA256`, so với chuỗi trong file
   `.sha256`; phải giống hệt. Trên Linux/macOS: `sha256sum -c privatediary-1.0.0-….apk.sha256` phải báo `OK`. Không khớp thì
   không cài.
3. Chép APK vào điện thoại, mở để cài. Bản mới cài đè lên bản cũ, giữ nguyên dữ liệu.
4. Bản 1.0 không có quyền mạng: app không thể gửi gì ra ngoài.

Mở lần đầu: tạo mật khẩu (tối thiểu 10 ký tự; nên là một cụm vài từ chỉ bạn nghĩ ra), chép khoá khôi phục, gõ lại hai
nhóm để chắc đã chép đúng, rồi bật vân tay nếu muốn. Mã PIN của điện thoại không mở được nhật ký.

App tự khoá khi tắt màn hình hay chuyển sang app khác (sau thời gian bạn chọn), chặn chụp màn hình, và yêu cầu bàn phím
không học chữ bạn gõ.

## 3. Sao lưu và khôi phục (Android)

Cài đặt → **Sao lưu và khôi phục**.

- **Tạo bản sao lưu:** app hỏi lại mật khẩu, rồi cho chọn nơi lưu (bộ nhớ máy, thẻ nhớ, USB, app Google Drive/Dropbox).
  File đã mã hoá, mở được bằng mật khẩu app hoặc khoá khôi phục (hoặc mật khẩu sao lưu riêng nếu bạn đặt). App đọc lại
  toàn bộ file để kiểm trước khi báo xong.
- **Sao lưu tự động:** chọn một thư mục, chu kỳ và số bản giữ lại; app sao lưu ngay sau khi khoá.
- **Quy tắc 3–2–1:** 3 bản sao, trên 2 loại thiết bị, 1 bản ở nơi khác.
- **Khôi phục:** chọn file, nhập mật khẩu hoặc khoá khôi phục. **Gộp** thêm bài còn thiếu; **Thay thế** đưa nhật ký về
  đúng bản sao lưu (phải gõ "THAY THẾ"). Khôi phục bị ngắt giữa chừng thì nhật ký giữ nguyên như trước.
- **Máy mới:** cài app, chọn "Khôi phục từ bản sao lưu" ở màn đầu tiên.

**Xuất Markdown** là văn bản thường, không mã hoá: app cảnh báo và hỏi lại mật khẩu. Chỉ dùng khi thật cần, và xoá file
khi xong.

## 4. App Windows: viết trên laptop, gửi sang điện thoại

App Windows 1.0 phát hành sau bản Android, dạng **file zip portable** dùng cho cá nhân. Laptop chỉ là **hộp thư đi**: giữ bản
nháp đã mã hoá cho tới khi gửi, rồi huỷ.

**Trước khi cài:**

- App **chưa có chữ ký số**, nên **Smart App Control** của Windows chặn nó. Máy phải tắt Smart App Control (Windows Security →
  App & browser control → Smart App Control), hoặc dùng bản có chữ ký. Bị chặn thì app báo tên tệp bị chặn rồi thoát.
- **Giữ các lớp bảo vệ khác của Windows**: Microsoft Defender bật **bảo vệ thời gian thực** và **bảo vệ từ đám mây** (Windows
  Security → Virus & threat protection → Manage settings), và **SmartScreen** (App & browser control → Reputation-based
  protection).
- **Kiểm file zip:** `certutil -hashfile NhatKy-….zip SHA256`, so với chuỗi SHA-256 đi kèm file zip; phải giống hệt. Không khớp
  thì không cài.

**Cài hoặc cập nhật** (không cần quyền admin): giải nén, mở PowerShell trong thư mục đó, chạy
`powershell -NoProfile -ExecutionPolicy Bypass -File install.ps1`, rồi mở "Nhật Ký" trong Start Menu. Dữ liệu ở
`%LOCALAPPDATA%\PrivateDiary`; cài hay cập nhật không bao giờ đụng tới.

**Dùng:**

1. Lần đầu: tạo mật khẩu desktop (riêng với điện thoại). **Desktop không có khoá khôi phục**: quên mật khẩu desktop chỉ mất
   các bản nháp chưa gửi, nhật ký trên điện thoại không sao. Tuỳ chọn "Nhớ mật khẩu trên tài khoản Windows này" mặc định
   tắt: bật thì ai đăng nhập được Windows của bạn cũng mở được app.
2. Viết bài (`Ctrl+N`), đánh dấu **Sẵn sàng gửi** (`Ctrl+Enter`).
3. **Xuất gói sang điện thoại:** đặt mật khẩu chuyển giao, lưu file `.pdpkg`, chép sang điện thoại (cáp USB, thẻ nhớ…).
4. Trên điện thoại: Cài đặt → **Nhập gói chuyển**, chọn file, nhập mật khẩu chuyển giao. Nhập xong có thể xoá file gói.
5. Quay lại laptop, bấm **Đánh dấu đã gửi**: các bài đó bị huỷ trên laptop.

App desktop tự khoá khi bạn khoá Windows, khi máy ngủ, sau thời gian không dùng (`Ctrl+L` để khoá ngay), và chặn chụp
màn hình cửa sổ.

## 5. Gỡ app

- **Android:** gỡ app là xoá nhật ký trên máy. Tạo bản sao lưu trước.
- **Windows:** chạy `uninstall.ps1` trong thư mục bản cài (`%LOCALAPPDATA%\Programs\NhatKy\<phiên bản>\`): script xoá app và
  shortcut, rồi hỏi riêng có xoá dữ liệu không (phải gõ `XOÁ`; Enter là giữ lại). Xuất và nhập hết bản nháp sang điện thoại
  (mục 4) trước khi xoá dữ liệu.
- **Windows bản Store (tuỳ chọn, nếu sau này có): gỡ app là xoá toàn bộ dữ liệu desktop**, gồm cả bản nháp chưa gửi.

## 6. Bảo vệ laptop

- **Khuyến nghị (không bắt buộc):** bật **BitLocker** hoặc **Device encryption**
  ([hướng dẫn của Microsoft](https://support.microsoft.com/help/4502379)). Nó mã hoá cả phần Windows ghi từ bộ nhớ ra đĩa
  (`hiberfil.sys` khi ngủ đông, `pagefile.sys`). Khi Windows báo sắp ngủ hay ngủ đông, app khoá và thường kịp xoá khoá
  (chờ tối đa 1,5 giây); ngủ đông đột ngột (pin cạn) có thể đến trước, và bản sao còn sót trong bộ nhớ vẫn có thể vào các
  file đó.
- **Không dùng BitLocker:** nên tắt "Nhớ mật khẩu trên tài khoản Windows" trong Cài đặt của app, và có thể tắt ngủ đông
  (mở Terminal bằng quyền quản trị, gõ `powercfg /h off`).
- Nếu máy có **Windows Recall**, thêm Nhật Ký vào danh sách lọc của Recall:
  [hướng dẫn của Microsoft](https://support.microsoft.com/en-us/windows/filtering-apps-websites-and-sensitive-information-in-recall-a4c28bee-e200-4a4a-b60d-c0522b404a5b).
- Dùng tài khoản Windows riêng có mật khẩu; không để người khác dùng chung.
- Smart App Control đã tắt cho app này: giữ Defender (thời gian thực, đám mây) và SmartScreen bật, chỉ cài phần mềm từ nguồn tin
  cậy.
