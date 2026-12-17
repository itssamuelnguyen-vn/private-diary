# Sao lưu chậm: số đo và phương án (2026-12-17)

Trạng thái: chủ dự án duyệt đề xuất 1 ngày 2026-12-17 (làm bằng ZIP `STORED`, cùng tốc độ với mức nén 0). Đề xuất 2 chỉ làm nếu đo
lại trên điện thoại vẫn quá 45 giây.

## Vấn đề

SPEC 10.4: 1.000 bài và 500 ảnh phải dưới 60 giây. Đo trên Xiaomi 23078PND5G, bản `benchmark`, nhật ký thử 877 MB (ảnh khoảng
1,75 MB): khoảng **110 giây**. Đọc kiểm riêng một file như vậy (bước đầu của khôi phục) mất 31 giây, nên bước ghi chiếm khoảng
79 giây. Sao lưu tự động có hạn cứng 60 giây sau khi khoá (SPEC 7.3) nên nhật ký cỡ này không bao giờ xong.

## Đo từng bước trên JVM

Laptop, 8 ảnh JPEG (36,9 MB), trung vị 5 lần. Con số tuyệt đối khác điện thoại; tỉ lệ giữa các bước mới đáng xem.

| Bước | ms | MB/s | Phần trong tổng |
|---|---|---|---|
| Ghi: giải mã file ảnh | 112 | 330 | 4 % |
| Ghi: SHA-256 | 257 | 144 | 10 % |
| Ghi: chép và xoá bộ đệm | 29 | 1.262 | 1 % |
| **Ghi: ZIP nén lại ảnh** | **1.563** | **24** | **60 %** |
| Ghi: mã hoá luồng | 77 | 479 | 3 % |
| Kiểm: giải mã luồng | 88 | 421 | 3 % |
| **Kiểm: giải nén ảnh** | **200** | 185 | **8 %** |
| Kiểm: SHA-256 | 257 | 144 | 10 % |
| Cả lần sao lưu (ghi 2.011 + kiểm 603) | 2.614 | 14 | 100 % |

1.000 bài không ảnh: 13 ms. KDF không chạy lúc sao lưu (dùng bản sao KEK), chỉ chạy một lần khi nhập lại mật khẩu.

## Chỗ thừa

- **Nén lại thứ đã nén.** JPEG và WebP đã nén; nén thêm chỉ giảm 0,9 % dung lượng (36,88 → 36,56 MB) mà tốn 60 % thời gian.
- **Không có ảnh nào bị đọc hai lần từ bộ nhớ máy.** Lần đọc thứ hai là đọc lại chính bản sao lưu để kiểm; SPEC 7.3 yêu cầu, nên
  giữ.
- SHA-256 tính hai lần (khi ghi và khi kiểm). Bỏ lần khi ghi bớt khoảng 10 %, nhưng phát hiện ảnh sai muộn hơn. Chưa cần.

## Đề xuất 1: không nén ảnh (nên làm)

Trong `BackupWriter`, đặt mức nén 0 cho các mục ảnh; `entries.jsonl` và các file JSON vẫn nén.

- Đo: nén 1.563 → 19 ms, giải nén 200 → 25 ms. Cả lần sao lưu còn khoảng 895 ms, tức **nhanh gấp khoảng 2,9 lần**.
- Nếu điện thoại có cùng tỉ lệ thì 110 giây còn khoảng **40 giây**. Đây là suy ra, phải đo lại trên máy.
- Mục ảnh vẫn là DEFLATE hợp lệ, nên không đổi định dạng: bản app cũ vẫn đọc được bản sao lưu mới và ngược lại.
- File to thêm khoảng 1 %. Khoảng 5 dòng code và test (đọc bằng reader hiện tại, golden file cũ vẫn mở được).
- `PackageWriter` (gói từ laptop) và `MarkdownZip` (xuất Markdown) có cùng chỗ thừa; nên sửa luôn.

## Đề xuất 2: sao lưu tự động khi app còn mở khoá (dự phòng)

Khi mở khoá mà đã đến hạn, chạy sao lưu ở nền bằng phiên đang mở. Khoá thì dừng ngay, xoá file dở. Đường sao lưu sau khi khoá
(60 giây) giữ nguyên cho nhật ký nhỏ. **Hạn 60 giây giữ DEK không đổi.**

| Ưu | Nhược |
|---|---|
| DEK không ra ngoài phiên thêm giây nào | Chỉ xong nếu app mở khoá đủ lâu; mở app 20 giây để viết nhanh thì không kịp |
| Không có giới hạn 60 giây, nhật ký lớn vẫn xong | Ra nền quá thời gian tự khoá là phải làm lại từ đầu |
| Dùng lại phần kiểm phiên và bản sao KEK của sao lưu thủ công | Chạy cùng lúc người dùng viết: tốn pin, có thể giật |
| | Bài hoặc ảnh thay đổi giữa chừng làm số đếm lệch manifest, sao lưu báo lỗi; cần đọc từ một ảnh chụp CSDL hoặc thử lại |
| | Thêm một đường chạy phải review và thử trên máy |

Nếu làm: mỗi lần mở khoá chỉ thử một lần; chỉ chọn đường này khi lần sao lưu trước quá khoảng 45 giây hoặc đã bị dừng vì hết giờ.

## Khuyến nghị

Làm đề xuất 1, đo lại trên điện thoại. Chỉ làm đề xuất 2 nếu vẫn quá khoảng 45 giây (chừa khoảng an toàn dưới 60). Không nới hạn 60 giây.
