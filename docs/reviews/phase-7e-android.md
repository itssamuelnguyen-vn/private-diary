# Review 7e-A: bảo mật bản Android 1.0

- Commit được review: `c5d65a9` (commit đã kiểm ở 7d-A). Ngày: 2026-12-19.
- Mức review: review C độc lập (SPEC 11.1, bước 7e-A), theo `docs/reviews/7e-android-brief.md`. Người review: một agent mới,
  không viết code và không thấy quá trình viết; làm trong worktree riêng ở đúng commit trên, chỉ đọc, không chạy Gradle.
- Phạm vi: brief mục 2 (mật mã và định dạng file trong `shared`, gồm cả phía ghi `.pdpkg`; nền tảng Android; vòng đời dữ
  liệu). Ngoài phạm vi: `desktopApp/` (7e-D), đồng bộ (1.1).
- Cách làm: ba agent đọc song song ba mảng, rồi một agent thứ tư kiểm lại từng phát hiện trên code (kể cả bytecode của đúng
  phiên bản thư viện), bỏ những gì không tái hiện được và ghi lý do.
- Kết quả: **0 Cao, 1 Trung bình (đã sửa), 9 Thấp (chuyển sang Android 1.0.1).** Không phản bác ngoại lệ nào của brief.
- Báo cáo đầy đủ giữ riêng tới khi các mục Thấp được sửa (repo công khai; brief mục 1 bước 5).

## Mục Trung bình

| # | Phát hiện | Trạng thái |
|---|---|---|
| P1 | Các ô bí mật trên màn không cần mở khoá (màn khoá, "Dùng khoá khôi phục", thiết lập) giữ chữ đã gõ qua lúc app vào nền, tắt màn hình và khoá: người cầm máy mở app lại có thể bấm nút con mắt hoặc "Mở khoá". | Đã sửa (#160, 2026-12-19): mọi ô mật khẩu và khoá khôi phục lấy state từ `rememberSecretFieldState`; chữ giữ qua thay đổi cấu hình, bị xoá khi app rời màn, khi ô rời màn, khi app vào nền và khi màn đóng; không vào Bundle (SPEC 6.6, ngoại lệ ghi 2026-12-19). Kiểm trên máy 2026-12-19 (PENDING-DEVICE). |

## Mục Thấp (chưa sửa, BACKLOG "Android 1.0.1")

Chín mục, ghi chung theo vùng; chi tiết công bố ở đây sau khi sửa:

- Mật mã và định dạng (3 mục): thông điệp lỗi khi đọc file hỏng; đối tượng mật khẩu đã đóng; dọn trạng thái khi ghi lỗi.
- Nền tảng Android (2 mục): kiểu bàn phím của ô khoá khôi phục; cấu hình task của activity chính.
- Vòng đời dữ liệu (4 mục, trong đó 1 đã có ở BACKLOG): thời điểm xoá file ảnh khi xoá hẳn một bài; sao lưu tự động quanh lúc
  xoá toàn bộ; cắt WAL sau khi khôi phục; tên file ảnh.
- Độ bền: thiết lập lần đầu khi gặp lỗi ngoài dự kiến.

## Review bản sửa P1 (#160)

Review đầy đủ, độc lập (CONVENTION §5: mật khẩu), trên `28b5fe4` rồi kiểm lại `c99cd44`: **0 Cao, 0 Trung bình.**

| # | Mức | Phát hiện | Trạng thái |
|---|---|---|---|
| F1 | Thấp | SPEC 6.6 viết "không giữ trong ViewModel", bản sửa giữ chữ đang gõ trong ViewModel của màn. | Chủ dự án thêm ngoại lệ vào SPEC 6.6 (#160) |
| F2 | Thấp | Ô vẽ trước khi xoay máy mà không vẽ lại sau đó giữ chữ tới khi màn đóng. | Đã sửa (#160): rời app xoá mọi ô của màn; thêm theo dõi cả tiến trình vào nền |
| F3 | Thấp | Ở Khôi phục và Kiểm tra file sao lưu, xoay máy làm mất lựa chọn "dùng khoá khôi phục". | Đã sửa (#160) |
| F4 | Thấp | Thiếu mục kiểm trên máy; câu BACKLOG lệch quyết định build lại. | Đã sửa (#160); test trên máy cho màn khoá khôi phục: BACKLOG 1.0.1 |
| F5–F7 | Thông tin | Test Bundle là test chặn hồi quy; bản release qua R8 cần chạy thử; vào chia đôi từ màn Gần đây là rời màn thật. | Ghi nhận; bản release mở tới màn khoá trên máy 2026-12-19; test đường xoá khi cả app vào nền: BACKLOG 1.0.1 |

Kết luận cho SPEC 11.1: không còn mục Cao; Android 1.0.0 phát hành 2026-12-19 (`android-1.0.0`, `e7f3b3d`).
