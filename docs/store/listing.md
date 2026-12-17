# Trang Microsoft Store của app desktop

Nội dung chép vào Partner Center (Store listing), cho hai ngôn ngữ app có: tiếng Việt và tiếng Anh. Giới hạn và nguồn:
`docs/design/desktop-store.md` mục 3. Ảnh chụp **chỉ dùng dữ liệu thử**.

## Thông tin chung

- Tên: **Nhật Ký** (đặt tên trước trong Partner Center; nếu đã có người dùng thì dùng "Nhật Ký riêng tư").
- Danh mục: Productivity.
- Giá: miễn phí. Không mua trong app, không quảng cáo.
- Chính sách quyền riêng tư: https://github.com/itssamuelnguyen-vn/private-diary/blob/main/docs/PRIVACY.md
- Hỗ trợ: https://github.com/itssamuelnguyen-vn/private-diary/issues
- Yêu cầu: Windows 10 1903 trở lên hoặc Windows 11, x64.

## Mô tả: tiếng Việt

Nhật Ký cho laptop: viết bài bằng bàn phím, rồi chuyển sang app Nhật Ký trên điện thoại Android. Laptop chỉ là hộp thư
đi: bản nháp được giữ đã mã hoá cho đến khi bạn gửi, sau đó bị huỷ, nên laptop không bao giờ giữ lịch sử nhật ký của bạn.

- Mã hoá mọi bản nháp và ảnh trên máy; mở bằng mật khẩu riêng.
- Viết Markdown, tâm trạng, tag, ảnh (tự xoá thông tin vị trí và EXIF).
- Gửi sang điện thoại bằng gói `.pdpkg` đã mã hoá bằng mật khẩu chuyển giao.
- Tự khoá khi rời máy, khi khoá Windows, sau thời gian không dùng; chặn chụp màn hình cửa sổ app.
- Không tài khoản, không máy chủ, không kết nối mạng, không quảng cáo, không thu thập dữ liệu.

Lưu ý: gỡ app sẽ xoá các bản nháp chưa gửi. Hãy gửi hết sang điện thoại trước khi gỡ.

## Description: English

Nhật Ký for your laptop: write with a real keyboard, then move your entries to the Nhật Ký app on your Android phone.
The laptop is only an outbox: drafts stay encrypted until you send them, then they are destroyed, so your laptop never
keeps your diary's history.

- Every draft and photo encrypted on disk, opened with its own password.
- Markdown, mood, tags, photos (location and EXIF data removed).
- Send to the phone as a `.pdpkg` package encrypted with a transfer password.
- Locks itself when you leave, when Windows locks and after a while unused; its window cannot be captured.
- No account, no server, no network connection, no ads, no data collection.

Note: uninstalling the app deletes unsent drafts. Send them all to your phone first.

## Ảnh chụp (PNG, từ 1366 × 768, 4 ảnh)

Dữ liệu thử, máy thử, không có tên thật hay nội dung thật. Chụp bằng công cụ của bản phát triển (bản Store chặn chụp màn hình).

1. Danh sách outbox và trình soạn có một bài thử (giao diện sáng).
2. Cùng màn đó, giao diện tối.
3. Hộp "Xuất gói chuyển" (mật khẩu chuyển giao, không có mật khẩu thật).
4. Màn khoá.

## Xếp hạng độ tuổi (IARC)

App không có nội dung do người khác tạo, không chat, không chia sẻ vị trí, không mua bán, không kết nối mạng: trả lời
"không" cho các câu hỏi về những việc đó. Nội dung do chính người dùng viết và chỉ họ thấy.
