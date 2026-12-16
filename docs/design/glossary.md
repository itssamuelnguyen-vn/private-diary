# Bảng thuật ngữ Việt – Anh (Android và desktop)

Duyệt 2026-12-14 (cố vấn được chủ dự án uỷ quyền). Từ nay, mọi chuỗi giao diện của hai app (`values/strings.xml`,
`values-en/strings.xml`, `strings_vi.properties`, `strings_en.properties`) dùng đúng các từ dưới đây.

Nguyên tắc:
- Tiếng Việt thuần khi có từ tự nhiên, ngắn, người dùng phổ thông hiểu ngay. Giữ từ mượn chỉ khi từ Việt dài hoặc lạ
  hơn (cột "Ghi chú" nói lý do).
- Viết hoa: chỉ chữ đầu câu/nhãn ("Sao lưu và khôi phục"), trừ tên app "Nhật Ký".
- Dấu thanh kiểu cũ như phần còn lại của repo: "khoá", "hoá", "xoá", "huỷ".
- Tiếng Anh: sentence case ("Back up now"), động từ "back up" (hai từ) và danh từ "backup".

## 1. Nội dung nhật ký

| Tiếng Việt | English | Ghi chú |
|---|---|---|
| Nhật Ký (tên app) | Nhật Ký | Tên riêng, không dịch (SPEC 1) |
| nhật ký (toàn bộ dữ liệu) | diary | "Nhật ký trống" / "Empty diary" |
| bài, bài viết | entry | Không dùng "post", "note". "14 bài" / "14 entries" |
| bản nháp (desktop) | draft | |
| Nháp / Sẵn sàng gửi (trạng thái) | Draft / Ready to send | |
| tiêu đề | title | |
| nội dung | body (nhãn: "Write here" cho gợi ý) | Gợi ý ô nhập: "Hôm nay thế nào?" / "How was today?" |
| tâm trạng | mood | 5 mức: Rất tệ, Không vui, Bình thường, Vui, Rất vui / Awful, Down, Okay, Good, Great |
| yêu thích | favorite | |
| tag | tag | **Giữ "tag"**: "thẻ" trùng nghĩa với thẻ bài trong danh sách, "nhãn" dễ lẫn với nhãn trạng thái. Viết thường giữa câu |
| ảnh | photo | Không dùng "hình", "image" |
| mẫu bài | template | Ngắn gọn "mẫu" khi đã rõ: "Thêm mẫu" / "Add a template" |
| nhắc viết, giờ nhắc | reminder, reminder time | Câu thông báo cố định: "Đến giờ viết nhật ký" / "Time to write in your diary" |
| cỡ chữ | text size | |
| ngày đầu tuần | first day of the week | |
| dòng thời gian | timeline | Tiêu đề màn và nhãn tab: "Nhật ký" / "Diary" (đã duyệt) |
| lịch | calendar | |
| tìm kiếm | search | |
| thống kê | stats | |
| thùng rác | trash | "Còn 5 ngày" / "5 days left" |
| xoá (vào thùng rác) / xoá vĩnh viễn | delete / delete forever | |
| khôi phục (từ thùng rác) | restore | Cùng động từ với khôi phục backup; ngữ cảnh đủ rõ |
| ngày này năm xưa | on this day | |
| số từ | word count | "248 từ" / "248 words" |
| chế độ tập trung | focus mode | |
| xem / sửa | preview / edit (trình soạn thảo); view (màn xem bài) | |

## 2. Bảo mật

| Tiếng Việt | English | Ghi chú |
|---|---|---|
| mật khẩu | password | |
| mật khẩu mới / nhập lại mật khẩu | new password / repeat password | |
| khoá (động từ, trạng thái) | lock | "Khoá ngay" / "Lock now" |
| mở khoá | unlock | |
| tự khoá | auto-lock | |
| **khoá khôi phục** | recovery key | Đã duyệt, thay cho "recovery key" trên cả hai app. Lần đầu xuất hiện (onboarding) ghi kèm: "Khoá khôi phục (recovery key)" |
| nhóm (của khoá khôi phục) | group | "Nhóm số 9" / "Group 9" |
| vân tay, mở khoá bằng vân tay | fingerprint, fingerprint unlock | SPEC dùng "vân tay" cho mọi sinh trắc mạnh; giữ |
| khoá tạm (sau nhiều lần sai) | locked out | "Sai quá nhiều lần. Thử lại sau 0:27" |
| độ mạnh mật khẩu: Yếu / Trung bình / Mạnh / Rất mạnh | Weak / Fair / Strong / Very strong | |
| mã hoá | encrypted | |
| **tệp khoá**; "Không tìm thấy tệp khoá" (màn khởi động) | keyfile; "Keyfile not found" | Đã duyệt: luôn nói "tệp khoá" để không lẫn với khoá khôi phục |
| chặn chụp màn hình | screenshot blocking | |
| tài khoản Windows (DPAPI) | Windows account | |

## 3. Sao lưu và chuyển bài

| Tiếng Việt | English | Ghi chú |
|---|---|---|
| **sao lưu** (động từ), **bản sao lưu** (danh từ) | back up / backup | Đã duyệt, thay cho "backup" trên cả hai app. Tiêu đề màn: "Sao lưu và khôi phục". Nút: "Sao lưu ngay". Danh sách: "Bản sao lưu gần nhất" |
| file sao lưu (.pdbak) | backup file | Đuôi file giữ nguyên |
| sao lưu tự động | automatic backup | |
| khôi phục (từ bản sao lưu) | restore | |
| Gộp / Thay thế toàn bộ | Merge / Replace all | Chữ xác nhận phải gõ "THAY THẾ" giữ nguyên ở cả hai ngôn ngữ? → **Đề xuất:** tiếng Anh gõ "REPLACE"; app chấp nhận cả hai |
| kiểm tra file sao lưu | check a backup file | |
| mật khẩu sao lưu riêng | separate backup password | |
| **gói chuyển** (.pdpkg) | transfer package | Desktop đang dùng "gói" — giữ, thêm "chuyển" khi đứng một mình |
| mật khẩu chuyển giao | transfer password | |
| xuất gói / nhập gói | export package / import package | |
| đánh dấu đã gửi | mark as sent | |
| hộp thư đi (desktop) | outbox | |
| ghép đôi / thiết bị đã ghép đôi | pair / paired devices | Giai đoạn 6 |
| đồng bộ | sync | Giai đoạn 6 |
| từ laptop (dấu trên thẻ bài) | from laptop | |

## 4. Chung

| Tiếng Việt | English |
|---|---|
| Tiếp tục | Continue |
| Xác nhận | Confirm |
| Huỷ | Cancel |
| Quay lại (mô tả nút back) | Back |
| Xong | Done |
| Cài đặt | Settings |
| Giao diện: Theo hệ thống / Sáng / Tối | Theme: System / Light / Dark |
| Ngôn ngữ | Language |
| Đổi tên / Gộp / Xoá (tag) | Rename / Merge / Delete |
| Chọn file… / Chọn nơi lưu… | Choose file… / Choose where to save… |

## 5. Không dịch

Tên app "Nhật Ký"; tiền tố file `PrivateDiary-`; đuôi `.pdbak`, `.pdpkg`; magic string, nhãn định dạng, AD, khoá JSON;
mã lỗi (`E-KS-…` và tương tự); log kỹ thuật; tên phím (Ctrl, Enter, F11).
