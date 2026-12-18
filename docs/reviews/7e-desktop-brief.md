# Brief cho review 7e-D: bảo mật bản desktop 1.0

Soạn 2026-12-18 (SPEC 11.1, Giai đoạn 7, bước 7e-D). Dành cho **phiên review độc lập**: một phiên hay agent mới, không mang
ngữ cảnh của phiên đã viết code, không đọc các review cũ hay lịch sử trò chuyện. Desktop 1.0 là **bản portable cho cá nhân**,
chạy trên laptop đã tắt Smart App Control (chủ dự án, 2026-12-18; SPEC 5.6); Microsoft Store là tuỳ chọn.

## 1. Cách chạy

1. Lấy commit cần review: `main` lúc chạy (hoặc commit đã kiểm ở 7d-D nếu 7d-D xong trước).
2. Tạo bản sao riêng của repo ở đúng commit đó: `git worktree add ../pd-review-7e-d <commit>`.
3. Phiên làm code khởi chạy **một agent mới** (công cụ Agent, loại `general-purpose`): lời giao gồm thư mục làm việc là
   worktree đó, rồi nguyên văn prompt ở mục 6. Không thêm gợi ý, kết luận hay giải thích nào về code. (Hoặc chủ dự án mở
   phiên Claude Code mới trong worktree và dán prompt.)
4. Báo cáo ghi **ngoài repo** (repo công khai). Mỗi lỗi mức Cao hay Trung bình sửa bằng một PR riêng (mô tả chung chung);
   lỗi đụng mã hoá, định dạng file, khoá hay mật khẩu, xoá dữ liệu thì hỏi chủ dự án trước khi sửa. Sau khi merge, báo cáo
   đầy đủ vào `docs/reviews/phase-7e-desktop.md`.
5. Xong khi không còn vấn đề mức Cao (SPEC 11.1). Gỡ bản sao: `git worktree remove ../pd-review-7e-d`.

## 2. Phạm vi

**Trong phạm vi** (đường dẫn tính từ gốc repo):

- `desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/`: toàn bộ, nặng nhất ở:
  - `security/` và `security/windows/`: keyfile desktop, DPAPI, bộ đếm sai mật khẩu, phiên và tự khoá, khoá một tiến trình,
    thư mục dữ liệu và cảnh báo OneDrive, ghi file nguyên tử, chặn chụp màn hình, clipboard, sự kiện Windows (JNA).
  - `outbox/`: outbox mã hoá (`OutboxStore`, `index.bin`, crypto-shredding), ảnh, xuất gói `.pdpkg`, "Đánh dấu đã gửi".
  - `Main.kt`, `AppServices.kt`, `NativeLibraries.kt`: khởi động, nạp thư viện native từ thư mục app.
  - `ui/`: phần ô bí mật (mật khẩu), màn khoá, thiết lập, đổi mật khẩu, xuất gói, khoá giữa chừng, hộp chọn file.
- Phần dùng chung mà desktop gọi: `shared/src/commonMain/kotlin/app/privatediary/shared/crypto/` (cả `keyfile/`),
  `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/crypto/`, `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/transfer/`
  (phía ghi `.pdpkg`), `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/container/`: xem **cách desktop dùng** chúng
  (tham số, vòng đời khoá, xoá bí mật); bản thân định dạng đã review ở 7e-A.
- Đóng gói và chạy: `desktopApp/build.gradle.kts` (cờ JVM của bản phân phối, `portableRuntime`, `verifyPortableLauncher`,
  `smokeTestInstalledApp`, cấu hình MSIX), `desktopApp/packaging/` (`install.ps1`, `uninstall.ps1`, `DOC-TOI.txt`),
  `tool/build_portable.ps1`, `desktopApp/msix/`.

**Ngoài phạm vi:** `androidApp/` (7e-A); `shared/src/commonMain/kotlin/app/privatediary/shared/sync/` (đồng bộ LAN, bản 1.1);
giao diện ngoài các phần nêu trên.

## 3. Đọc trước trong SPEC (`docs/SPEC.md`)

1.3 (mô hình đe doạ, nhất là T1, T2, T3, T7, T8); 5 (toàn bộ: thiết lập, outbox, gói `.pdpkg`, lưu trữ và bảo vệ trên Windows,
đóng gói); 6.1, 6.5, 6.6, 6.7 (primitive, khoá trên desktop, phiên và vệ sinh bộ nhớ, danh sách cấm); 9.2, 9.3 (checklist
Windows và chuỗi cung ứng). Bảng trạng thái: `docs/design/phase-7-audit.md`.

## 4. Ngoại lệ đã chấp nhận

Không báo lại như lỗi mới; được phép **phản bác** nếu thấy lý do sai (ghi rõ vì sao).

- **Desktop không có khoá khôi phục** (SPEC 5.1): quên mật khẩu desktop chỉ mất bản nháp chưa gửi.
- **"Nhớ mật khẩu trên tài khoản Windows này" (DPAPI)**, mặc định tắt, bật thì cảnh báo (SPEC 5.1, 6.5): ai đăng nhập được
  Windows của người dùng cũng mở được app.
- **Bản phân phối không có chữ ký số**; máy chạy app phải tắt Smart App Control hoặc dùng bản ký; README khuyên giữ Defender và
  SmartScreen bật (SPEC 5.6, chủ dự án 2026-12-18).
- **Hộp chọn file của Windows không bị chặn chụp** (SPEC 5.5): chỉ hiện tên file.
- **`DevCapture.printLine`** in ra stderr chỉ ở bản phát triển (`gradlew run`), không bao giờ in nội dung hay đường dẫn (SPEC 9.3).
- **Nội dung nằm trong RAM khi đang mở khoá** (SPEC 6.6): review tìm chỗ giữ lâu hơn cần thiết hoặc không xoá khi khoá.
- **Các mục ghi "Giới hạn đã biết" trong SPEC**: chỉ báo nếu code làm tệ hơn điều đã ghi.

## 5. Kết quả kiểm trên máy (7d-D)

`docs/PENDING-DEVICE.md`, mục "Kịch bản buổi kiểm 7d-D" và kết quả ghi ở đó. Mục nào chưa kiểm được trên máy thật thì review
xem kỹ hơn phần code tương ứng.

## 6. Prompt (giao cho agent hay dán vào phiên mới)

```text
Bạn là chuyên gia review bảo mật ứng dụng desktop Windows (JVM, Compose Desktop, JNA) và mật mã học ứng dụng. Đây là review
độc lập cho bản desktop 1.0 của dự án. Đọc docs/reviews/7e-desktop-brief.md (phạm vi, ngoại lệ đã chấp nhận), rồi các mục
SPEC mà brief liệt kê, và CLAUDE.md. Không đọc các file khác trong docs/reviews/ và không dựa vào lịch sử git để đoán kết luận.
Review đúng phạm vi ở mục 2 của brief; không review androidApp và sync.
Tìm: sai lệch so với SPEC; dùng lại nonce; khoá/mật khẩu bị log, ghi ra đĩa, nằm trong String lâu hoặc không được xoá khi
khoá; dữ liệu được dùng trước khi xác thực xong; so sánh bí mật không hằng thời gian; bộ đếm sai mật khẩu có thể bỏ qua (giết
tiến trình, tệp bị giữ, đồng hồ); bản rõ của bản nháp hay ảnh ra đĩa (%TEMP%, tệp tạm, outbox, index.bin, tệp .tmp sót lại);
crypto-shredding của outbox có thực sự làm bản nháp đã gửi không đọc lại được; ghi file không nguyên tử; parser đọc độ dài không
giới hạn; nạp DLL từ nơi khác thư mục app (DLL hijacking); cờ JVM của bản phân phối (attach, heap dump, crash log) có thể bị bỏ
qua; script cài/gỡ (install.ps1, uninstall.ps1) xoá nhầm hay để lộ dữ liệu; chặn chụp màn hình và clipboard có chỗ hở (cửa sổ
bật lên, hộp thoại); khoá một tiến trình; mọi mục trong danh sách cấm 6.7.
Cách làm: chia ba mảng cho ba agent song song: (1) khoá, mật khẩu, keyfile, DPAPI, bộ đếm, phiên (security/); (2) dữ liệu:
outbox, ảnh, xuất .pdpkg, ghi file, thư mục dữ liệu (outbox/, phần dùng shared/transfer); (3) nền tảng Windows và phân phối:
JNA, chặn chụp, clipboard, sự kiện khoá, nạp DLL, cờ JVM, script cài/gỡ, giao diện ô bí mật. Sau đó một agent khác kiểm lại từng
phát hiện trên code; bỏ phát hiện không tái hiện được bằng lập luận cụ thể trên code, ghi rõ đã bỏ những gì.
Không sửa code, không commit, không push, không chạy Gradle, không chạy app, không gửi phím hay chuột ảo.
Ghi báo cáo vào D:\dev\reviews-private\7e-desktop.md (ngoài repo; tạo thư mục nếu chưa có). Báo cáo: commit đã review; bảng
mức độ (Cao/Trung bình/Thấp/Thông tin), file:dòng, mô tả, kịch bản tấn công, cách sửa đề xuất; các ngoại lệ của brief mà bạn
phản bác và lý do; những gì đã xem mà không thấy vấn đề.
```
