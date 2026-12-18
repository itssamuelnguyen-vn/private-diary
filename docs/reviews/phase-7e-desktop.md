# Review 7e-D: bảo mật bản desktop 1.0

- Commit được review: `0e67505` (`main` ngày 2026-12-18, kèm brief). Brief: `docs/reviews/7e-desktop-brief.md`.
- Người review: một agent mới, không viết code và không đọc review cũ hay lịch sử trò chuyện; ba agent con review song song ba
  mảng (khoá và mật khẩu; dữ liệu và outbox; nền tảng Windows và phân phối), rồi một agent khác kiểm lại từng phát hiện trên
  code. Chỉ đọc code: không chạy Gradle, không chạy app.
- Kết quả: **0 Cao, 1 Trung bình, 9 Thấp, 22 Thông tin.** Điều kiện xong của SPEC 11.1 (không còn mức Cao) đạt.
- Các bản sửa (M1, L1, L4, L8) được một agent độc lập khác review lại (đầy đủ cho #148, #149; gộp cho #150, #151): 0 Cao,
  0 Trung bình, 6 Thấp, 14 Thông tin; mọi mục Thấp đã sửa (#148, #149, #152) và được kiểm lại.

## Trung bình

| # | Phát hiện | Trạng thái |
| --- | --- | --- |
| M1 | Trên Windows, cơ chế "tệp bộ đếm sai mật khẩu bị chương trình khác giữ" (SPEC 6.5) không bao giờ chạy: bước đổi tên báo lỗi chung nên app không thử lại, màn khoá báo lỗi chung ngay. Vẫn an toàn (không đếm được thì không chạy KDF). Test không thấy vì đồ giả ném đúng loại lỗi mà code thật không ném. | Đã sửa (#148): mã lỗi Win32 đổi sang đúng loại ngoại lệ (5, 32, 33, 1224 → `AccessDeniedException`; 2, 3 → `NoSuchFileException`); test giữ file thật trên Windows. Chủ dự án duyệt trước khi sửa. |

## Thấp

| # | Phát hiện | Trạng thái |
| --- | --- | --- |
| L1 | Đổi mật khẩu có thể bị đảo ngược qua `.prev`: một lỗi đọc tạm thời ở keyfile chính làm app lùi về `.prev` (mật khẩu cũ) rồi đổi tên `.prev` đè lên keyfile mới. Cần hai lỗi tạm trùng nhau. | Đã sửa (#149, chủ dự án duyệt): `.prev` chỉ dùng khi keyfile chính mất hoặc nội dung hỏng; tệp còn đó mà tạm không đọc được thì đọc lại rồi báo lỗi riêng `KeyfileUnavailable` (desktop: câu "chương trình khác đang mở tệp" ở màn khoá, không tính lần thử, không KDF); kiểm bản mới hơn trên cùng dữ liệu; đọc lại sau khi ghi có thử lại. Dùng chung Android và desktop. |
| L2 | Khi máy ngủ đông, DEK và khoá bản nháp có thể còn trong RAM lúc Windows ghi `hiberfil.sys` (bước xoá chạy sau). | Chưa sửa: `docs/BACKLOG.md` "Sửa trước desktop 1.0". |
| L3 | Cài đặt (đổi mật khẩu, bật tài khoản Windows) không hiện đếm lùi và không vô hiệu ô/nút khi vừa bị khoá do sai nhiều lần (lõi vẫn chặn trước KDF). | Chưa sửa: BACKLOG. |
| L4 | Việc xoá đã xác nhận mà chưa xong (huỷ bài, "Đánh dấu đã gửi", bỏ ảnh, xoá file gói) chỉ nằm trong RAM; đóng app thì mất mà không báo, kể cả file gói. | Đã sửa (#150, #152, chủ dự án duyệt): đóng cửa sổ thì hỏi, nêu số việc và đường dẫn file gói; file gói xoá không được thì giữ trong danh sách chờ, thử lại ở lần khoá sau, thông báo ghi đường dẫn. |
| L5 | Lỗi ở bước dọn dẹp khi mở outbox để lại store chưa đóng (khoá không bị xoá) và chặn mở khoá chừng nào tệp còn bị giữ. | Chưa sửa: BACKLOG. |
| L6 | Copy lỗi giữa chừng để lại bản rõ trên clipboard mà không có cờ loại khỏi lịch sử/đám mây và không hẹn giờ xoá. | Chưa sửa: BACKLOG. |
| L7 | Ba lớp bảo vệ Windows (chặn chụp, sự kiện khoá, cờ loại khỏi lịch sử clipboard) tắt im lặng khi lỗi. | Chưa sửa: BACKLOG. |
| L8 | `install.ps1`/`uninstall.ps1` không kiểm các đường dẫn bị xoá đệ quy (`version.txt` lạ, `-InstallRoot` gõ nhầm). | Đã sửa (#151, #152, chủ dự án duyệt): phiên bản `x.y.z` (chữ số ASCII), thư mục cài phải tên `NhatKy`, chỉ xoá thư mục bản cài, bỏ qua junction/symlink, gỡ chỉ xoá thư mục cài khi trống. |
| L9 | Biến môi trường `_JAVA_OPTIONS` ghi đè được các cờ JVM của bản phân phối (ví dụ bật heap dump). | Chưa sửa: BACKLOG. |

## Thông tin (22 mục; tóm tắt)

Ghi vào BACKLOG để sửa hoặc ghi thành giới hạn: đổi mật khẩu giữ DEK nên bản sao keyfile cũ cùng mật khẩu cũ vẫn mở được
outbox (I1, giới hạn đã biết); bản cũ của file bản nháp và ảnh đã bỏ còn trên SSD hay Shadow Copy vẫn giải mã được bằng khoá
hiện tại (I6, giới hạn); bộ nhớ native của Skia chứa ảnh rõ không được đóng sớm (I7); ô mật khẩu chuyển giao không bị xoá khi
huỷ hộp hay khi khoá (I8); kiểm OneDrive ở lần chạy đầu chỉ so theo chữ (I11); thoát app nhả khoá một tiến trình dù dọn dẹp
quá hạn (I18); đăng xuất hay ngắt Remote Desktop không khoá app (I20). Các mục còn lại là độ bền, kiểm thêm trên máy, hoặc đã
được sửa cùng L1 (I21, I22).

**Phản bác ngoại lệ của brief** (kết luận vẫn chấp nhận): nội dung trong RAM có thể xuống đĩa qua `pagefile.sys`/`hiberfil.sys`
(T7, không chỉ T8); hộp chọn ảnh hiện cả ảnh thu nhỏ, không chỉ tên file. Ghi vào SPEC như giới hạn đã biết khi sửa L2.

**Đã xem, không thấy vấn đề** (chi tiết trong báo cáo gốc, giữ ngoài repo): nonce không dùng lại; KDF và bọc khoá đúng SPEC 6.5;
so sánh mật khẩu hằng thời gian; bộ đếm sai tính trước KDF; crypto-shredding của outbox; ghi file nguyên tử; giới hạn độ dài khi
đọc; DLL nạp đúng thư mục app; không log nội dung.
