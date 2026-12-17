# Partner Center: các bước chủ dự án tự làm

Theo thứ tự. Nguồn của từng điều: `docs/design/desktop-store.md` (mục và mã nguồn S… ghi trong ngoặc). Claude không làm
bước nào ở đây: các bước cần tài khoản và danh tính của chủ dự án.

## 1. Đăng ký tài khoản cá nhân (miễn phí)

1. Mở **https://storedeveloper.microsoft.com** (lối vào khác dẫn sang luồng cũ có phí) [S1].
2. Chọn **Individual**; đăng nhập bằng **tài khoản Microsoft cá nhân** (không dùng tài khoản công ty, trường học). Không đổi
   được từ cá nhân sang công ty về sau [S1].
3. Xác minh danh tính: giấy tờ do nhà nước cấp và ảnh chụp mặt [S2]. Không mất phí [S1, S2].
4. Khi tài khoản đã sẵn sàng: xem trong Partner Center tài khoản cá nhân có tạo được app desktop (MSIX) không; chưa có
   nguồn nào nói chắc điều này (mục 1). Không được thì dừng và báo lại.

## 2. Đặt tên app và lấy danh tính gói

1. Apps and games → New product → **MSIX or PWA app** → đặt tên **Nhật Ký** (đã có người dùng thì "Nhật Ký riêng tư";
   xem `docs/store/listing.md`).
2. Mở **Product identity** (Product management → Product identity), chép ba giá trị gửi cho Claude: `Package/Identity/Name`,
   `Package/Identity/Publisher` (dạng `CN=…`), `Package/Properties/PublisherDisplayName`. Gói MSIX phải mang đúng ba giá trị
   này mới nộp được. Đây là giá trị công khai, không phải bí mật.

## 3. Nhóm người thử riêng

1. Customers → **Known user groups** (Customer groups) → nhóm mới, ví dụ "Nhật Ký – thử".
2. Thêm **đúng một email**: email tài khoản Microsoft cá nhân mà anh dùng trên laptop [S19].

## 4. Bài nộp đầu (1.0.0), ở chế độ riêng

1. **Pricing and availability:**
   - Audience: **Private audience**, chọn nhóm ở bước 3 [S18]. Đây là bài nộp đầu: nộp Public rồi thì không quay về Private
     được nữa [S18].
   - Giá: Free. Thị trường: tuỳ anh (ví dụ Việt Nam).
2. **Properties:** danh mục Productivity; Privacy policy URL:
   `https://github.com/itssamuelnguyen-vn/private-diary/blob/main/docs/PRIVACY.md` (app Win32 luôn cần [S5]).
3. **Age ratings:** trả lời bảng hỏi IARC theo `docs/store/listing.md` [S5, S6].
4. **Packages:** tải lên file `.msix` do Claude đưa (artifact của workflow `msix.yml`, giữ 1 ngày; build từ CI, chưa ký: Store
   ký khi nộp [S12]).
5. **Store listing:** tiếng Việt và tiếng Anh, chép từ `docs/store/listing.md`; 4 ảnh chụp dữ liệu thử [S7].
6. **Submission options:**
   - Publishing: **"Don't publish this submission until I select Publish now"** [S4].
   - Restricted capabilities, ô giải trình cho `runFullTrust` [S3, S4], chép nguyên:

     > Nhật Ký is a desktop (Win32) Java application packaged as MSIX. runFullTrust is required to run its launcher and
     > Java runtime. It works fully offline and makes no network connections.

7. Submit to the Store. Chờ chứng nhận (chưa có nguồn nói mất bao lâu).

## 5. Cài bản riêng và kiểm (laptop giữ Smart App Control bật)

1. Qua chứng nhận thì bấm **Publish now**.
2. Lấy **liên kết Private audience** (hiện khi chọn Private audience, cũng có ở trang App identity), **không** dùng URL trang
   Store thường [S18]. Mở liên kết trên laptop, đăng nhập Microsoft Store bằng đúng tài khoản trong nhóm, cài.
3. Chạy phần desktop của buổi 7d theo `docs/PENDING-DEVICE.md` (mục 8 của kịch bản 7d). Bị Smart App Control chặn thì dừng,
   ghi lại, quyết theo `docs/design/desktop-store.md` mục 9.

## 6. Công khai (chỉ sau khi bước 5 đạt)

1. Tạo bài nộp mới, đổi Audience sang **Public audience** [S18]; có thể phải qua chứng nhận thêm.
2. Các bản sau: dùng package flights cho nhóm ở bước 3 để thử trước [S20].
