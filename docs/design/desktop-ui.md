# Thiết kế giao diện app desktop "Nhật Ký" (v1)

Nguồn: bản vẽ đã duyệt ngày 2026-12-05 — 3 màn hình (Viết bài, Màn hình khoá, Xuất gói), mỗi màn hình có giao diện sáng và tối.
Hướng thiết kế: "giấy ấm, đêm tím" — gọn, nhiều khoảng trắng, chữ bài viết có chân như một cuốn sổ. Lấy cảm hứng bố cục từ các app nhật ký hiện đại (ngày nổi bật, vùng viết hẹp ở giữa), KHÔNG sao chép giao diện của app nào.

File này là nguồn sự thật cho giao diện desktop. Mọi giá trị dưới đây là bắt buộc trừ khi ghi "gợi ý".

---

## 1. Chủ đề sáng / tối

- Ba lựa chọn trong Cài đặt: **Theo Windows** (mặc định) · Sáng · Tối. Lưu trong cài đặt không nhạy cảm (đọc được trước khi mở khoá, vì màn hình khoá cũng cần vẽ đúng chủ đề): file bản rõ `ui_settings.json` trong thư mục dữ liệu, chỉ có hai trường `version` và `theme` (`system`/`light`/`dark`); giá trị lạ hoặc file hỏng thì dùng `system` (SPEC 5.5).
- "Theo Windows": đọc chế độ ứng dụng của Windows (`AppsUseLightTheme`) và đổi ngay khi người dùng đổi trong Windows, không cần khởi động lại app.
- Thanh tiêu đề cửa sổ Windows đổi theo chủ đề: `DwmSetWindowAttribute(DWMWA_USE_IMMERSIVE_DARK_MODE)` qua JNA (jna-platform đã được duyệt).
- Mọi màu lấy từ bảng token mục 2 qua một `ColorScheme`/theme duy nhất. KHÔNG viết mã màu trực tiếp trong màn hình.

## 2. Token màu

| Token | Sáng | Tối | Dùng cho |
|---|---|---|---|
| `bg` | `#FBF8F3` | `#17141F` | Nền vùng viết, nền màn hình khoá |
| `side` | `#F4EFE7` | `#1C1826` | Nền thanh điều hướng, nền nhóm nút chia đoạn |
| `surface` | `#FFFFFF` | `#241F31` | Ô nhập, hộp thoại, thanh định dạng nổi, nút phụ |
| `row` | `#FBF8F3` | `#2A2438` | Dòng trong danh sách bên trong hộp thoại |
| `text` | `#221E2B` | `#F1ECE3` | Chữ chính |
| `muted` | `#655E70` | `#ABA3B8` | Chữ phụ, nhãn, biểu tượng phụ (đạt tương phản 4.5:1 trên `bg`) |
| `border` | `#E6DFD3` | `#352E45` | Viền, đường kẻ |
| `accent` | `#4A3F7A` | `#B7A6F2` | Nút chính, viền ô đang chọn |
| `onAccent` | `#FFFFFF` | `#17141F` | Chữ trên nút chính |
| `accentSoft` | `#ECE7F6` | `#2E2742` | Nền tag, nền biểu tượng hộp thoại |
| `accentInk` | `#46397A` | `#D3C8FB` | Chữ trên `accentSoft` |
| `selected` | `#E9E3F3` | `#2A2438` | Mục đang chọn trong thanh điều hướng và danh sách |
| `ring` | `rgba(74,63,122,.12)` | `rgba(183,166,242,.18)` | Quầng 4 px quanh ô đang nhập |
| `gold` | `#C08A1E` | `#F2C46D` | Sao yêu thích, pha trăng tâm trạng đang chọn |
| `goldSoft` | `#F6E7C4` | `#3D3420` | Nền tâm trạng đang chọn, nền huy hiệu đếm |
| `goldInk` | `#7A5410` | `#F2C46D` | Chữ trên `goldSoft` |
| `chipDraft` / `chipDraftInk` | `#EFEAE2` / `#57505F` | `#2D2738` / `#CFC7D9` | Nhãn "Nháp" |
| `chipReady` / `chipReadyInk` | `#E2F1E6` / `#1E6A39` | `#1D3326` / `#93D9A9` | Nhãn "Sẵn sàng" |
| `good` / `goodInk` / `track` | `#2E8B57` / `#1E6A39` / `#E6DFD3` | `#7FCF98` / `#93D9A9` / `#352E45` | Thanh độ mạnh mật khẩu |
| `noteBg` / `noteInk` | `#F3EFFA` / `#3D3366` | `#2B2540` / `#E4DCF5` | Khung lưu ý trong hộp thoại |
| `scrim` | `rgba(34,30,43,.38)` | `rgba(8,6,14,.62)` | Lớp phủ sau hộp thoại |
| `danger` | `#B3261E` | `#F2B8B5` | Thông báo lỗi (sai mật khẩu, đếm ngược khoá); nền nút xác nhận của hộp thoại không hoàn tác được (mục 7) |
| `onDanger` | `#FFFFFF` | `#17141F` | Chữ trên nút `danger`; đạt 6,54:1 (sáng) và 10,64:1 (tối) |
| `dangerSoft` | `#F9EEED` | `#413443` | Nền khung cảnh báo (không có recovery key), nhãn "Bị hỏng"; chữ `danger` trên nền này đạt 5,8:1 (sáng) và 6,8:1 (tối) |
| `devBanner` | `#B3261E` nền, chữ trắng | giống bên sáng | Dải "BẢN PHÁT TRIỂN" — CHỈ có ở bản phát triển |

Mọi cặp chữ/nền chính (`text`, `muted`, `accentInk`, `goldInk`, `chipDraftInk`, `chipReadyInk`, `noteInk`, `onAccent`, `onDanger`, `danger` trên nền của chúng) phải đạt tương phản ≥ 4,5:1; có test kiểm.

Bóng đổ: thanh định dạng nổi `0 1px 2px` + `0 10px 30px` (sáng: màu `#221E2B` 6% và 10%; tối: đen 40% và 35%). Hộp thoại `0 24px 60px` (sáng 22%, tối 55%). Không dùng gradient.

## 3. Chữ

| Vai trò | Font | Cỡ / dòng / độ đậm |
|---|---|---|
| Giao diện (nút, nhãn, danh sách) | **Be Vietnam Pro** | 13–15 px, đậm 400/500/600 |
| Nhãn nhóm viết hoa ("HỘP THƯ ĐI") | Be Vietnam Pro | 11 px, 600, giãn chữ 0.08em |
| Tiêu đề bài trong trình soạn thảo | **Lora** | 36 px, dòng 1.2, đậm 600 |
| Nội dung bài | Lora | 18 px, dòng 1.75 |
| Số ngày trong danh sách | Lora | 26 px, 600 |
| Tiêu đề màn hình khoá | Lora | 32 px, 600 |
| Tiêu đề hộp thoại | Be Vietnam Pro | 20 px, 600 |

- Font **đóng gói trong app** (thư mục resources), KHÔNG tải từ Internet lúc chạy. Cả hai font dùng giấy phép SIL OFL: commit file font kèm file giấy phép OFL. Ghi nguồn và SHA-256 của file font vào SPEC 9.3.
- Chỉ đóng gói các độ đậm dùng tới (Be Vietnam Pro 400/500/600/700; Lora 400/600/400 nghiêng).

## 4. Hình khối chung

- Bo góc: nút và ô nhập 10–12 px; thẻ trong danh sách 12 px; hộp thoại 18 px; nhãn trạng thái và tag dạng viên thuốc (999 px).
- Chiều cao: nút chính 42–48 px; ô nhập 46–48 px; nút biểu tượng 36×36 px.
- Đơn vị: mọi "px" trong file này là dp (kích thước) hoặc sp (cỡ chữ), tỉ lệ 1:1; Windows tự co giãn theo tỉ lệ màn hình.
- Khoảng cách theo bước 4 px (4, 8, 12, 14, 18, 22, 28, 32, 40).
- Biểu tượng: nét mảnh 1.8 px, kiểu outline, cỡ 16–22 px. Không dùng emoji.
- Mọi nút chỉ có biểu tượng phải có mô tả cho trình đọc màn hình.
- Icon tự vẽ (không dùng thư viện icon). Không dùng logo hay nhãn hiệu của bên thứ ba (kể cả logo Windows).
- Nút chỉ hiện khi rê chuột ("Bỏ" trên ảnh, × trên tag) vẫn luôn có trong cây giao diện và nhận được tiêu điểm bằng Tab; khi có tiêu điểm thì hiện ra với viền tiêu điểm rõ (2 dp `accent`).

## 5. Màn hình Viết bài (cửa sổ tối thiểu 960×600 dp)

Ba cột ngang: thanh điều hướng 232 px · danh sách 320 px · vùng viết chiếm phần còn lại. Cửa sổ hẹp hơn 1100 dp: thanh điều hướng thu thành dải biểu tượng 64 dp (bắt buộc).

**Thanh điều hướng** (nền `side`, viền phải `border`, đệm 20/14 px):
1. Logo (icon trăng + sổ, 30 px, bo 26%) + chữ "Nhật Ký" 17 px 600.
2. Nút chính toàn chiều ngang "+ Bài mới", bên phải ghi mờ "Ctrl N".
3. Nhãn nhóm "HỘP THƯ ĐI"; mục "Tất cả bản nháp" (số lượng bên phải), "Sẵn sàng gửi" (số lượng). Hai mục là hai bộ lọc của danh sách (mọi bài / chỉ bài Sẵn sàng); tiêu đề danh sách đổi theo bộ lọc. Mục đang chọn nền `selected`.
4. Khoảng trống co giãn.
5. Nút viền "Xuất gói" có biểu tượng điện thoại và huy hiệu số bài sẵn sàng (nền `goldSoft`, chữ `goldInk`); tên đầy đủ "Xuất gói sang điện thoại (N)" ở chú thích khi rê chuột và cho trình đọc màn hình (nhãn dài không vừa cột 232 px). Mờ đi khi số = 0. Ngay dưới: nút viền "Đánh dấu đã gửi", chỉ hiện khi phiên đang có biên nhận của lần xuất gói (SPEC 5.4).
6. Đường kẻ; "Cài đặt"; "Khoá" (ghi mờ "Ctrl L").

**Danh sách** (viền phải `border`, đệm 24/14 px):
- Tiêu đề "Bản nháp" 20 px 600, dòng phụ "N bài chưa gửi sang điện thoại".
- Nhóm theo tháng: nhãn "THÁNG 12, 2026".
- Mỗi thẻ (đệm 14/12, bo 12): cột ngày rộng 40 px (số ngày Lora 26 px; thứ viết tắt "T7" 11 px `muted`) · tiêu đề 15 px 600 một dòng (cắt "…") · trích đoạn 13 px `muted` tối đa 2 dòng · hàng cuối: nhãn trạng thái + thông tin phụ ("2 ảnh · #biển").
- Thẻ đang mở: nền `selected`. Rê chuột: nền `selected` nhạt hơn (gợi ý: độ mờ 60%).

**Thanh trên của vùng viết** (cao ~64 px, viền dưới `border`, đệm ngang 28):
- Nút ngày có biểu tượng lịch: "Thứ Bảy, 5 tháng 12, 2026" → mở hộp chọn ngày (SecureDatePickerDialog). Nút ngày và nhóm "Nháp | Sẵn sàng gửi" chiếm hết phần trống bên trái; khi chỗ đó không đủ cho ngày dài thì nút hiện dạng ngắn "T7, 5/12", chỉ cắt "…" khi cả dạng ngắn cũng không vừa.
- Nhóm nút chia đoạn "Nháp | Sẵn sàng gửi" (nền `side`, nút đang chọn nền `surface` có bóng nhẹ). Thay cho nút bấm chuyển trạng thái hiện tại; Ctrl+Enter vẫn chuyển qua lại.
- Bên phải: "✓ Đã lưu · 248 từ" (`muted`, 12 px), nút sao yêu thích (màu `gold` khi bật), nút xem trước (con mắt), nút "…" mở menu chứa "Huỷ bản nháp" (thay cho liên kết chữ hiện tại; vẫn hỏi xác nhận).

**Vùng viết** (cột giữa rộng tối đa 720 px, căn giữa, đệm 40/32, đệm dưới 120 để chừa chỗ thanh định dạng):
1. Tâm trạng: nhãn "Tâm trạng" + **5 pha trăng** (nút tròn 34 px): trăng non (chỉ viền) → lưỡi liềm → bán nguyệt → trăng khuyết lồi → trăng tròn, tương ứng mức 1–5. Mức đang chọn: viền và màu `gold`, nền `goldSoft`; còn lại màu `muted`. Mô tả cho trình đọc màn hình: "Rất tệ", "Không vui", "Bình thường", "Vui", "Rất vui". Bấm lại mức đang chọn để bỏ chọn. Hình pha trăng (khung 22×22, vòng tròn r=9 tâm 11,11):
   - mức 2: `M11 2 A9 9 0 0 1 11 20 A5 9 0 0 0 11 2 Z`
   - mức 3: `M11 2 A9 9 0 0 1 11 20 Z`
   - mức 4: `M11 2 A9 9 0 0 1 11 20 A5 9 0 0 1 11 2 Z`
   - mức 5: hình tròn đặc r=9
2. Tiêu đề bài: ô nhập không viền, Lora 36 px, chữ gợi ý "Tiêu đề".
3. Nội dung: Lora 18 px / 1.75, chữ gợi ý "Hôm nay thế nào?". Giữ nguyên cách soạn Markdown hiện có; khi xem trước thì hiển thị theo đúng cỡ chữ này (đậm, nghiêng, danh sách).
4. Ảnh: ô 168×116 bo 12, cạnh nhau, xuống dòng khi hết chỗ; ô cuối "Thêm ảnh" viền đứt 1.5 px. Rê chuột lên ảnh hiện nút "Bỏ" ở góc.
5. Tag: viên thuốc nền `accentSoft`, chữ `accentInk`, có nút × khi rê chuột; nút "+ Thêm tag" viền đứt.

**Thanh định dạng nổi** (giữa đáy vùng viết, cách đáy 24 px, nền `surface`, viền `border`, bo 14, bóng đổ): Đậm (B) · Nghiêng (I) · Tiêu đề (H) | Danh sách · Danh sách việc · Trích dẫn | Thêm ảnh. Mỗi nút 36×36, có chú thích khi rê chuột (tên nút, kèm phím tắt nếu có: chỉ Ctrl+B, Ctrl+I; không thêm phím tắt mới).
- H, Danh sách, Danh sách việc, Trích dẫn bật tiền tố đầu dòng cho mọi dòng được chọn: `## `, `- `, `- [ ] `, `> `. Nếu mọi dòng được chọn đã có tiền tố đó thì bấm lần nữa gỡ tiền tố.

**Chế độ tập trung (F11), theo SPEC 5.2:** toàn màn hình, chỉ còn tiêu đề và nội dung (ẩn thanh điều hướng, danh sách, thanh trên của vùng viết, tâm trạng, ảnh, tag và thanh định dạng); vùng viết giữ nguyên độ rộng tối đa 720 px; Esc hoặc F11 để thoát.

## 6. Màn hình khoá

- Nền `bg`, nội dung căn giữa, cột rộng tối đa 380 px.
- Icon app 76 px (bo 20 px, bóng đổ), tiêu đề "Nhật Ký" (Lora 32), dòng phụ "Nhập mật khẩu để tiếp tục viết" (`muted` 14).
- Nhãn "Mật khẩu" (13 px 500) + ô nhập cao 48, có nút con mắt hiện/ẩn mật khẩu ở bên phải. Ô có tiêu điểm khi mở màn hình.
- Nút chính "Mở khoá" toàn chiều ngang, cao 48.
- Đường kẻ có chữ "hoặc" ở giữa, rồi nút phụ "Mở bằng tài khoản Windows" (biểu tượng người kèm khiên, không dùng logo Windows) — CHỈ hiện khi DPAPI đang bật. Không bao giờ tự mở.
- Lỗi và đếm ngược hiện ngay dưới ô nhập, màu `danger`, ví dụ "Sai mật khẩu." hoặc "Sai quá nhiều lần. Thử lại sau 0:27". Khi đang khoá tạm: ô nhập và nút "Mở khoá" bị vô hiệu.
- Chân trang (`muted` 12, căn giữa): "Tự khoá sau 5 phút không dùng · Ctrl+L để khoá ngay" / "Mọi bản nháp được mã hoá trên máy này".
- Màn hình thiết lập lần đầu dùng cùng bố cục cột 380 px này (tiêu đề "Thiết lập Nhật Ký", cảnh báo không có recovery key trong khung nền `dangerSoft`, chữ `danger`).

## 7. Hộp thoại (mẫu: Xuất gói)

- Lớp phủ `scrim` toàn cửa sổ; hộp thoại rộng tối đa 520 px, nền `surface`, viền `border`, bo 18, đệm 28, khoảng cách giữa các phần 18.
- Đầu hộp thoại: ô biểu tượng 44×44 (nền `accentSoft`, chữ `accentInk`, bo 12) + tiêu đề 20 px 600 + mô tả 14 px `muted`.
- Xuất gói gồm:
  1. Khung danh sách bài sẽ gửi (viền `border`, bo 12): mỗi dòng có ngày (Lora 20), tiêu đề, "248 từ · 2 ảnh", nhãn "Sẵn sàng".
  2. "Mật khẩu chuyển giao" + thanh độ mạnh 4 vạch (màu `good`/`track`) + chữ "Yếu/Trung bình/Mạnh/Rất mạnh".
  3. "Nhập lại mật khẩu".
  4. Khung lưu ý (nền `noteBg`, biểu tượng khiên): "Gói gửi qua USB, Drive hay Telegram đều an toàn khi mật khẩu đủ mạnh. Đừng gửi mật khẩu cùng chỗ với gói."
  5. Chân hộp thoại căn phải: "Huỷ" (nút viền) · "Chọn nơi lưu…" (nút chính, biểu tượng tải xuống). Nút chính vô hiệu cho tới khi mật khẩu đạt yêu cầu và khớp.
- Mọi hộp thoại khác (Cài đặt, Đánh dấu đã gửi, xác nhận huỷ bản nháp, kết quả xuất gói, lỗi) dùng đúng khung này. Esc = Huỷ.
- Enter (và Enter của bàn phím số) = nút chính khi được phép, nhưng chỉ chạy khi **nhả** phím, và chỉ cho lần nhấn bắt đầu bên trong chính hộp thoại đó: phím lặp khi giữ và phím đang giữ từ màn hình trước khi hộp thoại hiện không bao giờ xác nhận. Nút đang có tiêu điểm giữ phím Enter cho nó (Tab tới "Huỷ" rồi Enter là huỷ).
- Hộp thoại có hành động không hoàn tác được ("Huỷ bản nháp"; "Đánh dấu đã gửi" khi bật xoá file gói): Enter **không** xác nhận, tiêu điểm mặc định ở nút "Huỷ". Chỉ bấm chuột (hoặc Tab tới nút xác nhận rồi Enter/Space) mới xác nhận. Nút xác nhận của các hộp này tô nền `danger`, chữ `onDanger` (thay cho `accent`/`onAccent`), ở cả hai chủ đề; "Đánh dấu đã gửi" đổi màu nút theo ô xoá file gói.

## 8. Cửa sổ hệ thống và thông báo lỗi

- Hộp chọn ảnh và hộp chọn nơi lưu: dùng hộp thoại **gốc của Windows 11**, không dùng giao diện Swing (JFileChooser kiểu cũ). KHÔNG được làm tái xuất hiện lỗi "Can't get drawing surface lock"; thử trên cả bản phát triển (JBR) và bản portable (Temurin).
- Hộp chọn file mới là Common Item Dialog của Windows (`IFileOpenDialog`/`IFileSaveDialog` qua JNA, SPEC 5.5). Không tạo được thì quay về `FileDialog` của AWT.
- Lỗi: KHÔNG dùng hộp thoại lỗi của Java (JOptionPane). Lỗi nhỏ (ảnh, hộp chọn file) hiện thành dải thông báo ở đáy vùng viết: tự ẩn sau 6 giây, dừng đếm khi rê chuột vào dải, có nút đóng. Lỗi không mong muốn (SPEC 5.5) dùng cùng dải nhưng ở lại cho tới khi người dùng đóng. Ở màn hình không có vùng viết, dải nằm ở đáy cửa sổ. Lỗi cần quyết định dùng khung hộp thoại mục 7.
- Dải "BẢN PHÁT TRIỂN" giữ nguyên ở đầu cửa sổ, chỉ ở bản phát triển.

## 9. Giữ nguyên hành vi

Thiết kế lại chỉ đổi giao diện. Mọi hành vi và lớp bảo vệ hiện có phải giữ nguyên: chặn chụp màn hình, tắt autofill, chặn copy và hoàn tác ở ô mật khẩu, clipboard tự xoá, tự khoá, khoá tạm sau nhiều lần sai, DPAPI không tự mở, ảnh Internet không tải, phím tắt.
