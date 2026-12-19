# Thiết kế giao diện app Android "Nhật Ký" (v1, đề xuất)

Duyệt 2026-12-14 (cố vấn được chủ dự án uỷ quyền), kèm các quyết định ở §0. Chuyển hệ thiết kế "giấy ấm, đêm tím" của `docs/design/desktop-ui.md` sang
điện thoại theo Material 3. Sau khi duyệt, file này là nguồn sự thật cho giao diện Android; mọi giá trị là bắt buộc trừ
khi ghi "gợi ý". Thuật ngữ: `docs/design/glossary.md`.

Màn hình mục tiêu: điện thoại dọc khoảng 400 dp ngang (máy chính 407 dp). Từ 600 dp (máy gập, tablet, xoay ngang
máy lớn) nội dung đặt giữa, rộng tối đa 640 dp (SPEC 1.5: không khoá xoay).

## 0. Quyết định khi duyệt (2026-12-14)

1. Thuật ngữ đổi trên cả hai app: "khoá khôi phục" (recovery key), "sao lưu / bản sao lưu" (backup); màn khởi động dùng
   "tệp khoá" (keyfile) để không lẫn với khoá khôi phục (`glossary.md`).
2. Lựa chọn Giao diện Theo hệ thống / Sáng / Tối làm trong đợt này (§2).
3. Đổi ngôn ngữ trong app bằng `LocaleManager` (API 33+); API 29–32 theo ngôn ngữ hệ thống (§6).
4. Tab đầu tên "Nhật ký".
5. Thanh điều hướng dưới chỉ hiện các màn đã có. Khi chưa có Lịch/Tìm kiếm/Thống kê (Giai đoạn 3): KHÔNG có thanh điều
   hướng dưới; dòng thời gian dùng top app bar với icon Cài đặt và menu ⋮ (Quản lý tag, Thùng rác); không có icon tìm (§5.3). Nhãn là "Quản lý tag" (không phải "Thẻ"), theo
   `glossary.md`: "thẻ" đã dùng cho thẻ bài trong danh sách.
6. 5 pha trăng dùng đúng path của desktop-ui §5.
7. Hộp chọn ngày không được đóng khi đổi cấu hình (xoay, đổi chủ đề, cỡ chữ): trạng thái mở lưu bằng `rememberSaveable`
   (chỉ cờ mở/đóng, không nội dung bài). Khoá khôi phục vẫn ẩn khi đổi cấu hình (bảo vệ, SPEC 4.1), nhưng không được
   làm mất tiến độ onboarding (vẫn ở bước khoá khôi phục, hiện lại bằng mật khẩu vừa tạo).
8. Lỗi thùng rác giữ bài quá hạn (khảo sát #24) không làm trong đợt này: `docs/BACKLOG.md`.

## 1. Giữ nguyên hành vi

Chỉ đổi giao diện. Giữ nguyên:
- FLAG_SECURE ở bản release, kể cả mọi hộp thoại (`SecureAlertDialog`, `SecureDatePickerDialog`).
- Ảnh trống trong danh sách app gần đây.
- Tắt autofill; bàn phím ẩn danh (`NoPersonalizedLearning`); ô mật khẩu `KeyboardType.Password`, không gợi ý.
- Tự khoá; bộ đếm sai mật khẩu.
- Ẩn recovery key khi app vào nền.
- Không có nội dung bài trong `rememberSaveable`.
- Tự lưu; predictive back lưu bài.

Mọi test hiện có phải xanh. `UiTags` giữ tên; thêm tag mới khi cần.

## 2. Chủ đề và màu

- **Chủ đề:** Theo hệ thống (mặc định, `isSystemInDarkTheme()`, đổi ngay khi người dùng đổi trong Android) / Sáng /
  Tối, chọn trong Cài đặt (SPEC 4.15). Lưu trong DataStore thường (không bí mật, đọc được trước khi mở khoá vì màn khoá
  cũng cần vẽ đúng chủ đề), khoá `theme` của SPEC 3.5, chỉ chứa `system`/`light`/`dark`; giá trị lạ thì dùng `system`.
- **Không dùng màu động (Material You).** Màu của app là bản sắc, giống desktop.
- **Token:** dùng đúng bảng token mục 2 của desktop-ui.md (cùng mã màu sáng/tối). Đặt trong một
  `ui/theme/DiaryColors.kt` (`data class` + `LocalDiaryColors`). Màn hình chỉ đọc token, KHÔNG viết mã màu.

Ánh xạ sang `ColorScheme` của Material 3, để các component mặc định (nút, ô nhập, hộp thoại, date picker) tự đúng màu:

| M3 | Token |
|---|---|
| `primary` / `onPrimary` | `accent` / `onAccent` |
| `primaryContainer` / `onPrimaryContainer` | `accentSoft` / `accentInk` |
| `secondaryContainer` / `onSecondaryContainer` | `selected` / `text` (chỉ báo tab đang chọn, chip đang chọn) |
| `tertiary` / `tertiaryContainer` / `onTertiaryContainer` | `gold` / `goldSoft` / `goldInk` |
| `background`, `surface` | `bg` |
| `surfaceContainerLowest` | `surface` (ô nhập, thẻ nổi) |
| `surfaceContainerLow`, `surfaceContainer` | `side` (thanh điều hướng dưới, nền nhóm) |
| `surfaceContainerHigh` | `surface` (hộp thoại) |
| `surfaceContainerHighest` | `row` |
| `onSurface`, `onBackground` | `text` |
| `onSurfaceVariant` | `muted` |
| `outline` | `muted` (viền ô nhập chưa chọn đủ tương phản 3:1) |
| `outlineVariant` | `border` |
| `error` / `onError` / `errorContainer` / `onErrorContainer` | `danger` / `onDanger` / `dangerSoft` / `danger` |
| `scrim` | `scrim` |

Mọi cặp chữ/nền chính phải đạt ≥ 4,5:1 (desktop đã có test). Android thêm test tương tự trên bảng token.

## 3. Chữ

Font **đóng gói trong app** (`res/font/`), dùng lại đúng file của desktop: cùng SHA-256 ở SPEC 9.3. Tên file đổi
sang chữ thường vì `res/font` bắt buộc (`bevietnampro_regular.ttf`, `lora_semibold.ttf`, …). Giấy phép OFL đặt ở
`res/raw/ofl_bevietnampro.txt`, `res/raw/ofl_lora.txt` (đọc từ "Giấy phép mã nguồn mở" ở màn Giới thiệu sau này).
Test JVM kiểm SHA-256 như `BundledFontsTest` của desktop. Không tải font từ Internet (không dùng Downloadable Fonts).

| Vai trò | M3 TypeScale | Font | Cỡ / dòng / đậm |
|---|---|---|---|
| Tiêu đề lớn màn khoá, onboarding | `displaySmall` | Lora | 32 / 40, 600 |
| Tiêu đề bài trong trình soạn thảo, xem bài | `headlineMedium` | Lora | 28 / 36, 600 (desktop 36: thu cho màn 400 dp) |
| Tiêu đề top app bar | `titleLarge` | Be Vietnam Pro | 20 / 28, 600 |
| Tiêu đề thẻ bài | `titleMedium` | Be Vietnam Pro | 16 / 24, 600 |
| Nội dung bài (soạn và xem) | `bodyLarge` (kiểu riêng `diaryBody`) | Lora | 18 / 30 (≈1.65), 400 |
| Chữ giao diện | `bodyLarge` / `bodyMedium` | Be Vietnam Pro | 16 / 24, 14 / 20, 400 |
| Nút, nhãn | `labelLarge` | Be Vietnam Pro | 14 / 20, 500 |
| Nhãn nhóm viết hoa ("THÁNG 12, 2026") | `labelMedium` | Be Vietnam Pro | 12 / 16, 600, giãn 0.08em |
| Số ngày trên thẻ | kiểu riêng `dayNumber` | Lora | 26 / 28, 600 |
| Chữ phụ (thứ, số từ, "từ laptop") | `labelSmall` / `bodySmall` | Be Vietnam Pro | 12 / 16 |

Mọi cỡ chữ tính bằng sp (theo cỡ chữ hệ thống, tới 200%). Không đặt chiều cao cố định cho phần tử chứa chữ.

## 4. Hình khối, icon, bố cục chung

- **Bo góc:** nút, ô nhập 12 dp; thẻ 16 dp; hộp thoại 28 dp (M3); chip, tag dạng viên thuốc.
- **Vùng bấm:** tối thiểu 48×48 dp cho mọi thứ bấm được (`minimumInteractiveComponentSize`), kể cả chấm màu tag, pha
  trăng, sao.
- **Khoảng cách:** bước 4 dp. Lề màn hình 16 dp (dọc ≈ 400 dp), 24 dp khi rộng ≥ 600 dp.
- **Icon:** vẽ tay thành `ImageVector` trong `ui/theme/DiaryIcons.kt`, nét 1.8 dp kiểu outline, 24 dp. Không thêm thư
  viện icon (material-icons-extended là thư viện ngoài SPEC 2.2). Danh sách cần có: menu/nhật ký, lịch, tìm, thống kê,
  cài đặt, thêm, quay lại, sửa, xoá, thêm nữa (⋮), sao (rỗng/đặc), mắt (hiện/ẩn), hoàn tác, làm lại, đậm, nghiêng,
  tiêu đề, danh sách, checklist, trích dẫn, đường kẻ, ảnh, tag, khiên, vân tay, khoá, lịch nhỏ, 5 pha trăng (dùng
  đúng path của desktop-ui §5). **Không dùng emoji, không dùng ký tự Unicode làm icon.**
- **Mô tả cho TalkBack:** mọi nút chỉ có icon có `contentDescription` từ resource. Pha trăng: "Rất tệ", "Không vui",
  "Bình thường", "Vui", "Rất vui", kèm trạng thái chọn (`selected`).
- **Khung màn hình:** mọi màn (trừ khoá và onboarding) dùng `Scaffold` + `TopAppBar` M3. Có mũi tên back (mô tả
  "Quay lại"), tiêu đề `titleLarge`, hành động bên phải bằng icon. Từ hành động thứ 3 trở đi vào menu ⋮: hàng nút không
  bao giờ tràn ra ngoài màn ở cỡ chữ 200% (khảo sát #1, #2).
- **Edge-to-edge (SPEC 1.5):** `Scaffold` nhận insets; nội dung cuộn có `contentPadding` gồm thanh điều hướng và đệm
  dưới cho FAB (khảo sát #8). Màn có nút ở chân (onboarding, khôi phục) đặt nút trong thanh đáy cố định, có
  `navigationBarsPadding()` và `imePadding()`, nội dung ở trên cuộn (khảo sát #18).
- **Cảnh báo:** khung bo 12 dp, nền `dangerSoft`, chữ `danger`, icon khiên. Lưu ý thường: nền `noteBg`, chữ `noteInk`.
- **Hộp thoại xác nhận:** giữ đúng các hộp hiện có (xoá bài vào thùng rác vẫn hỏi lại). Trạng thái mở của mọi hộp
  thoại lưu bằng `rememberSaveable` (chỉ cờ mở/đóng) để không đóng khi đổi cấu hình (khảo sát #19, #23). Hộp không
  hoàn tác được (xoá vĩnh viễn, xoá tag) dùng nút `danger` như desktop-ui §7.
- **Trạng thái rỗng:** icon 48 dp `muted` + một câu + (nếu có) một nút. Ví dụ dòng thời gian: "Chưa có bài nào. Viết
  dòng đầu tiên?" + nút "Viết bài".
- **Ngày:** luôn định dạng theo ngôn ngữ đang dùng, không bao giờ in ISO. Dài: "Chủ Nhật, 13 tháng 12, 2026" / "Sunday,
  December 13, 2026"; trên thẻ: số ngày + thứ viết tắt ("13" + "CN" / "Sun"); nhóm tháng: "THÁNG 12, 2026" /
  "DECEMBER 2026". Mẫu ngày nằm trong resource (như `DATE_LONG` của desktop), định dạng bằng `DateTimeFormatter` với
  locale của app.

## 5. Bố cục từng màn hình (dọc, ~400 dp)

### 5.1 Khoá

Không có top app bar. Cột giữa rộng tối đa 380 dp, căn giữa theo chiều dọc khi đủ chỗ, cuộn khi không đủ (cỡ chữ lớn):
1. Icon app 72 dp (bo 20 dp).
2. "Nhật Ký" (`displaySmall`, Lora).
3. Dòng phụ "Nhập mật khẩu để mở nhật ký" (`muted`).
4. Ô mật khẩu 56 dp, có nút mắt hiện/ẩn (mô tả "Hiện mật khẩu"/"Ẩn mật khẩu"). Lỗi và đếm ngược ngay dưới, màu
   `danger`.
5. Nút chính "Mở khoá" toàn chiều ngang, cao 48 dp.
6. Nút viền có icon vân tay "Mở bằng vân tay" (chỉ khi có mục `bio`; không tự bật lời nhắc).
7. Nút chữ "Dùng khoá khôi phục", nút chữ "Tắt mở khoá bằng vân tay" (khi có `bio`, SPEC 4.2).
8. Chân: "Mọi bài viết được mã hoá trên máy này" (`muted` 12).

Mở bằng khoá khôi phục: top app bar "Mở bằng khoá khôi phục" + back; ô nhập nhiều dòng chữ đơn cách (monospace) cho 14
nhóm; nhóm "Đặt mật khẩu mới" như 5.2.

### 5.2 Onboarding (5 bước) và màn khởi động

Không có top app bar; trên cùng có chỉ báo bước "Bước 2/5" (`labelMedium`) và back (trừ bước 1). Nội dung cuộn; nút
chính và nút phụ ở thanh đáy cố định (§4).
1. **Giới thiệu:** icon app, "Chào mừng đến Nhật Ký" (Lora), 3 dòng có icon (chỉ trên máy này · luôn mã hoá · không tài
   khoản), khung cảnh báo `dangerSoft` "Quên mật khẩu và mất khoá khôi phục là mất dữ liệu vĩnh viễn". Thanh đáy: "Bắt
   đầu" (chính), "Khôi phục từ bản sao lưu" (viền).
2. **Tạo mật khẩu:** 2 ô có nút mắt; thanh độ mạnh 4 vạch + chữ "Yếu/Trung bình/Mạnh/Rất mạnh"; gợi ý cụm 4–6 từ
   trong khung `noteBg`.
3. **Khoá khôi phục:** khung `surface` viền `border`, lưới 2 cột × 7 hàng chiếm đủ chiều ngang, chữ đơn cách 20 sp, số
   thứ tự `muted` căn phải trong cột cố định (không lệch ở số 10–14). Dưới lưới: khung cảnh báo "Chép tay ra giấy…".
   Thanh đáy: "Tôi đã chép xong". Trạng thái đã ẩn: icon khoá + chữ giải thích + ô mật khẩu + "Hiện lại".
4. **Xác nhận:** "Nhập nhóm số 9" và "Nhập nhóm số 13", ô chữ đơn cách, viết hoa tự động.
5. **Vân tay:** icon vân tay lớn, mô tả, "Bật vân tay" (chính), "Để sau" (chữ).

**Mất khoá, Mất CSDL:** cùng khung. Cảnh báo trong khung `dangerSoft`; ô "Gõ XOÁ để xác nhận"; nút xoá nền `danger`.

### 5.3 Dòng thời gian (tab "Nhật ký")

- **Top app bar:** lớn dần khi cuộn (`LargeTopAppBar` thu thành `TopAppBar`). Tiêu đề "Nhật ký"; phải: menu ⋮ (Quản lý
  tag, Thùng rác). Tìm kiếm và Cài đặt là tab (Giai đoạn 3c).
- **Hàng bộ lọc** cuộn ngang, ngay dưới app bar: `FilterChip` "Yêu thích", "Có ảnh" (icon ảnh), rồi các tag.
- **Thông báo một lần sau khi mở khoá** (Giai đoạn 3a), ngay dưới app bar, khung cảnh báo (§4): hộp chọn bị bỏ dở vì
  app khoá; "Đã dừng thêm ảnh vì app khoá…".
- **Danh sách:** nhãn nhóm tháng (`labelMedium` viết hoa, `muted`, dính đầu khi cuộn). Mỗi thẻ (nền `surface`, viền
  `border`, bo 16, đệm 16/14, cách nhau 8):
  - Cột trái rộng 44 dp: số ngày (Lora 26) + thứ viết tắt (`labelSmall`, `muted`).
  - Cột phải:
    - Hàng 1: tiêu đề (`titleMedium`, 1 dòng, "…"; không có tiêu đề thì dòng đầu của nội dung). Bên phải hàng 1: pha
      trăng 18 dp màu `gold`, rồi sao `gold` nếu yêu thích.
    - Hàng 2: trích đoạn đã bỏ Markdown (`bodyMedium`, `muted`, tối đa 2 dòng).
    - Hàng 3: tag dạng viên nhỏ (`accentSoft`/`accentInk`, tối đa 2, rồi "+N"), "từ laptop" (icon laptop + chữ
      `labelSmall`).
    - Ảnh thu nhỏ đầu tiên (56 dp, bo 12) ở góc phải khi có (Giai đoạn 3a): nền `row` trong lúc giải mã; ảnh hỏng
      hiện biểu tượng cảnh báo. Không có mô tả TalkBack riêng (thẻ đã đọc tiêu đề), trừ khi ảnh hỏng.
- **Thẻ "Ngày này năm xưa"** (Giai đoạn 3c) ở đầu danh sách khi không có bộ lọc, nền `goldSoft`, chữ `goldInk`: mỗi bài một
  dòng (ngày + tiêu đề hoặc trích đoạn), 3 dòng rồi nút chữ "Xem thêm N bài".
- **FAB mở rộng** "Viết bài" có icon bút, góc phải dưới; thu thành FAB tròn khi cuộn xuống. Danh sách có đệm dưới 88 dp.
- **Rỗng:** §4.
- **Thanh điều hướng dưới** (Giai đoạn 3c; chỉ ở 5 màn chính, ẩn khi bàn phím mở)
  (`NavigationBar`, nền `side`): 5 mục icon + nhãn 1 dòng, ngắn: "Nhật ký · Lịch · Tìm ·
  Thống kê · Cài đặt" / "Diary · Calendar · Search · Stats · Settings". Ở cỡ chữ lớn, nhãn không xuống dòng (cắt "…",
  nhãn đầy đủ trong mô tả TalkBack). Rộng ≥ 600 dp: `NavigationRail` bên trái.

### 5.4 Xem bài

- **Top app bar:** back; phải: sao (bật/tắt, `gold`), sửa (bút), ⋮ (Xoá, Xuất bài này — Giai đoạn 3).
- **Nội dung** (rộng tối đa 640 dp, lề 20):
  1. Ngày dài "Chủ Nhật, 13 tháng 12, 2026" (`labelLarge`, `muted`) + pha trăng có chữ ("Vui").
  2. Tiêu đề (Lora `headlineMedium`).
  3. Tag (viên).
  4. Nội dung Markdown Lora 18/30. Checklist hiển thị bằng ô tick (chỉ xem); trích dẫn có vạch trái `accent`; tiêu đề
     `##` bằng Lora 600.
  5. Lưới ảnh (Giai đoạn 3a): 3 cột, ô vuông, cách nhau 4 dp, bo 8; mô tả "Ảnh 1", hành động "Xem ảnh lớn". Bấm mở màn
     xem ảnh (§5.4a). Ảnh hỏng: biểu tượng cảnh báo và "Không mở được ảnh này" (`labelSmall`, `muted`) giữa ô, ở cả dải
     ảnh và màn xem ảnh; ô hẹp hơn 96 dp (nhân với cỡ chữ) chỉ có biểu tượng. Lỗi tạm thời: "Chưa tải
     được ảnh" và nút chữ "Thử lại"; ô hẹp chỉ có nút biểu tượng thử lại ở góc dưới trái.
  6. Chân: "248 từ · Viết từ laptop" (`muted`).
- Xoá → hộp xác nhận (như hiện nay) → về dòng thời gian.

### 5.4a Xem ảnh (Giai đoạn 3a)

Toàn màn hình trong cùng cửa sổ (FLAG_SECURE như mọi màn): top app bar "Ảnh" + back; ảnh vừa khung (`Fit`) trên nền
`row` khi đang giải mã; vuốt ngang chuyển ảnh (`HorizontalPager`), chụm hai ngón phóng to tới 5×, kéo khi đã phóng to;
số thứ tự "2/5" (`labelLarge`, `muted`) ở đáy. Route chỉ mang id bài và vị trí ảnh.

### 5.5 Viết bài

- **Top app bar:** back (lưu rồi thoát; mô tả "Xong"); tiêu đề nhỏ là ngày ngắn "CN, 13/12" bấm được để mở hộp chọn
  ngày; phải: hoàn tác, làm lại, xem trước (mắt), ⋮ (Chế độ tập trung, Yêu thích, Xoá). Dòng "Đã lưu · 248 từ" nằm dưới
  app bar (`labelSmall`, `muted`), không chiếm hàng nút.
- **Vùng viết** (cuộn):
  1. Hàng tâm trạng: 5 pha trăng, nút tròn 40 dp (vùng bấm 48), chọn = viền và màu `gold` + nền `goldSoft`; bấm lại
     để bỏ.
  2. Tiêu đề: ô **không viền**, Lora 28, gợi ý "Tiêu đề".
  3. Tag: viên `accentSoft` có nút × (mô tả "Bỏ tag …"); viên viền đứt "+ Thêm tag" mở ô nhập nhỏ kèm gợi ý tag có sẵn.
  4. Nội dung: ô **không viền**, Lora 18/30, gợi ý "Hôm nay thế nào?", chiếm phần còn lại.
- **Thanh định dạng:** dính đáy, ngay trên bàn phím (`imePadding`); nền `surface`, viền trên `border`; cuộn ngang khi
  không đủ chỗ (không bao giờ bị cắt). Nút icon 48 dp: Đậm · Nghiêng · Tiêu đề | Danh sách · Checklist · Trích dẫn ·
  Đường kẻ | Ảnh (Giai đoạn 3a: mở Photo Picker, mờ khi bài đủ 20 ảnh hoặc đang thêm). Mỗi nút có mô tả.
- **Dải ảnh** (Giai đoạn 3a), giữa tag và nội dung, chỉ khi bài có ảnh hoặc đang thêm: dòng "3/20 ảnh" (`labelSmall`,
  `muted`) kèm vòng xoay nhỏ "Đang thêm ảnh…"; hàng ảnh thu nhỏ 88 dp bo 12 cuộn ngang, mỗi ảnh có nút "×" 48 dp ở góc
  trên phải (nền `surface` mờ, mô tả "Bỏ ảnh 1") → hộp hỏi lại (nút `danger` "Bỏ ảnh"); lý do không thêm được trong
  khung cảnh báo, nút chữ "Đã hiểu" để ẩn.
- **Không lưu được** (SPEC 4.4): khung cảnh báo trên vùng viết, nút chữ "Thử lại"; chế độ tập trung tạm thoát. Back khi đó hỏi
  "Ở lại" / "Bỏ chữ và rời đi" (`danger`).
- **Chế độ tập trung:** ẩn app bar, tâm trạng, tag, thanh định dạng; chỉ còn tiêu đề và nội dung; nút nổi nhỏ "Thoát
  tập trung".
- **Hộp chọn ngày:** `SecureDatePickerDialog`, màu theo token.

### 5.6 Tìm kiếm (Giai đoạn 3b)

- **Thanh trên là ô tìm:** back, ô không viền gợi ý "Tìm trong nhật ký", nút "×" khi có chữ; cao ít nhất 64 dp và cao thêm
  theo cỡ chữ. Mở màn là gõ được ngay. Không dùng `SearchBar` của M3: dạng mở rộng của nó tự mở một cửa sổ riêng, và ô
  của nó không đi qua `ContentTextField` (bàn phím không học, SPEC 9.1). Không lưu lịch sử (SPEC 4.7).
- **Hàng bộ lọc** cuộn ngang, `FilterChip`: Ngày (icon lịch, mở `DateRangePicker` trong `SecureDatePickerDialog`; chip ghi
  "1/12/2026 – 5/12/2026" hoặc "Từ 1/12/2026"), Yêu thích, Có ảnh, Tâm trạng (menu 5 mức kèm pha trăng và "Mọi tâm
  trạng"), rồi các tag.
- **Kết quả** dùng thẻ của 5.3; từ khớp trong tiêu đề và trích đoạn in đậm, nền `goldSoft`. Quá 200 bài: dòng `muted` ở đầu
  danh sách "Chỉ hiện 200 bài đầu. Hãy lọc thêm."
- **Chưa tìm:** "Gõ để tìm, hoặc chọn một bộ lọc." **Rỗng:** "Không tìm thấy bài nào." **Lỗi:** khung cảnh báo "Không tìm
  được. Hãy thử lại."

### 5.7 Lịch (Giai đoạn 3c)

App bar "Lịch", nút chữ "Hôm nay" khi đang ở tháng khác; dưới là hàng ‹ THÁNG 12, 2026 ›. Lưới 7 cột, tuần bắt đầu theo cài đặt
(mặc định Thứ Hai), ô cao ≥ 52 dp; hôm nay có viền `accent`. Ngày có bài: chấm 8 dp dưới số, ruột `gold` đậm/nhạt theo tâm
trạng trung bình, viền `gold` luôn rõ; không có tâm trạng thì `muted`. TalkBack đọc ngày, số bài và tâm trạng. Bấm ngày: tấm dưới (bottom sheet bọc an toàn) liệt
kê bài của ngày + nút "Viết cho ngày này".

### 5.8 Thống kê (Giai đoạn 3c)

Lưới thẻ 2 cột: tổng bài, tổng từ, chuỗi hiện tại, chuỗi dài nhất (số Lora 28). Dưới: biểu đồ tâm trạng theo tuần/tháng
(cột, màu `gold`, có chế độ chuyển tuần/tháng), danh sách tag dùng nhiều nhất (thanh ngang `accentSoft`).
Biểu đồ: 12 cột, mỗi cột rộng ≥ 48 dp (nhân với cỡ chữ), cuộn ngang, mở ở kỳ mới nhất; cột cao theo thang 0–5, bo 4 ở đầu; kỳ
không có tâm trạng không có cột. Dòng chữ phía trên nói kỳ đang chọn và giá trị ("Tuần …: 3,8 · Vui"); bấm cột để chọn.

### 5.9 Cài đặt

Top app bar lớn "Cài đặt". Danh sách nhóm theo SPEC 4.15, mỗi nhóm có nhãn viết hoa (`labelMedium`, `muted`) và mục
`ListItem` (icon trái, tiêu đề, dòng phụ `muted`, mũi tên hoặc công tắc phải):
- **BẢO MẬT:** Khoá ngay · Thời gian tự khoá (dòng phụ "30 giây") · Mở khoá bằng vân tay (công tắc) · Đổi mật khẩu ·
  Tạo khoá khôi phục mới.
  Xoá dữ liệu sau 20 lần sai mật khẩu (công tắc, mở màn nhập mật khẩu). 3e-1: "Ngay lập tức" ở Thời gian tự khoá hỏi lại với
  cảnh báo. Màn "Tạo khoá khôi phục mới": cảnh báo bản sao lưu cũ, mật khẩu, 14 nhóm, gõ lại 2 nhóm, rồi "Sao lưu ngay" / "Để sau".
- **HIỂN THỊ:** Giao diện (Theo hệ thống / Sáng / Tối, hộp chọn) · Ngôn ngữ (API 33+: mở trang "Ngôn ngữ của ứng dụng"
  của Android hoặc chọn qua `LocaleManager`; API 29–32: không hiện, app theo ngôn ngữ hệ thống).
  Cỡ chữ trong app (85/100/115/130/150 %, hộp chọn) · Ngày đầu tuần (hộp chọn).
- **VIẾT (3d):** Mẫu bài · Hiện tâm trạng (công tắc) · Ngày này năm xưa (công tắc).
- **NHẮC NHỞ (3d):** Nhắc viết mỗi ngày (công tắc) · Giờ nhắc (chỉ hiện khi bật; `SecureTimePickerDialog`). Android chặn thông
  báo: khung cảnh báo và nút "Mở cài đặt thông báo".
- **DỮ LIỆU:** Sao lưu và khôi phục (dòng phụ "Lần gần nhất: 14/12, 21:30" hoặc khung nhắc `goldSoft` khi quá 14 ngày /
  chưa có) · Quản lý tag · Thùng rác.
  Cuối nhóm (3e-1): Xoá toàn bộ dữ liệu → màn nói rõ xoá gì, giữ gì, mật khẩu, nút `danger`, hộp hỏi cuối "Xoá tất cả". Trong lúc
  xoá: màn "Đang xoá dữ liệu", không Back được; lỗi thì có "Thử lại".
  "Xuất ra Markdown" (3e-2, dưới Nhập gói chuyển): khung cảnh báo KHÔNG mã hoá, mô tả, mật khẩu, nút `danger` "Tiếp tục", hộp hỏi cuối
  "Xuất không mã hoá?", hộp chọn nơi lưu, vòng quay có "Huỷ", kết quả kèm lời nhắc xoá file. Cùng màn này mở từ ⋮ → "Xuất bài này" ở 5.4.
- **RIÊNG TƯ (3e-2):** mỗi dịch vụ trợ năng của app khác một khung cảnh báo và nút chữ "Tôi tin app này" · Không gian riêng tư (Android 15+,
  hộp hướng dẫn). Không có gì để nói thì cả nhóm ẩn.
- **GIỚI THIỆU (3e-2):** Về app → phiên bản và bản build, ba câu về cách bảo vệ, Giấy phép mã nguồn mở (chạm một mục để mở văn bản).

Không còn nút "Khoá ngay" tô nền nổi bật (khảo sát #15). Mục Giai đoạn 3 chưa có thì chưa hiện.

### 5.9a Mẫu bài (Giai đoạn 3d)

- **Danh sách:** nút "Thêm mẫu" trên cùng; mỗi mẫu một thẻ: tên (trống thì lấy đầu nội dung), 2 dòng nội dung, nút lên, xuống,
  xoá (hỏi lại). Trống: "Chưa có mẫu nào. …".
- **Sửa mẫu:** ô tên và ô nội dung không viền như trình soạn bài; tự lưu, Back là lưu rồi thoát; không lưu được thì cùng khung
  cảnh báo và câu hỏi như 5.5.
- **Trong trình soạn bài mới:** ⋮ → "Chèn mẫu bài" → hộp chọn mẫu.

### 5.10 Quản lý tag

Top app bar "Quản lý tag". Mỗi tag là `ListItem`: chấm màu 24 dp bên trái, tên, ⋮ (Đổi tên, Đổi màu, Gộp vào…, Xoá). Đổi màu
mở hộp thoại lưới 4×2 ô màu 48 dp, ô đang chọn có dấu tick (mô tả "Màu xanh, đang chọn"). Rỗng: "Chưa có tag nào. Thêm
tag khi viết bài."

### 5.11 Thùng rác

Top app bar "Thùng rác"; ⋮: "Dọn sạch thùng rác". Mỗi bài: thẻ như 5.3 (không bấm mở) + "Còn 5 ngày" (`labelSmall`,
`danger` khi ≤ 3 ngày) + hai nút chữ "Khôi phục", "Xoá vĩnh viễn" (`danger`, có hỏi lại). Rỗng: "Thùng rác trống. Bài
đã xoá ở đây 30 ngày."

### 5.12 Sao lưu và khôi phục

Top app bar "Sao lưu và khôi phục". Thẻ, mỗi thẻ một việc:
1. **Trạng thái:** "Lần sao lưu gần nhất: …" hoặc khung nhắc.
2. **Sao lưu ngay:** 2 công tắc ("Mật khẩu sao lưu riêng", "Tên file ngẫu nhiên"), nút chính.
3. **Sao lưu tự động:** công tắc bật/tắt; khi bật: thư mục, tần suất (nút chia đoạn Hằng ngày/Hằng tuần), số bản giữ lại
   (nút chia đoạn 3/7/14/30, mỗi đoạn ≥ 48 dp).
4. **Kiểm tra file sao lưu**, **Khôi phục từ bản sao lưu**: hai `ListItem` mở luồng riêng.
- Khung lưu ý quy tắc 3–2–1 (`noteBg`) ở cuối.

Luồng khôi phục: các bước (chọn file → nhập mật khẩu → tóm tắt → Gộp/Thay thế → kết quả) dùng chung khung onboarding
(nút ở thanh đáy). Tóm tắt dạng bảng nhỏ: số bài, số ảnh, "từ 14/12/2025 đến 14/12/2026".

### 5.14 Nhập gói chuyển (giai đoạn 5d)

Mở từ Cài đặt → Dữ liệu → "Nhập gói chuyển" (cả hai flavor). Cùng khung với "Sao lưu và khôi phục": gợi ý → "Chọn gói
chuyển…" → ô "Mật khẩu chuyển giao" (`PasswordField`) → tóm tắt (số bài, số ảnh, khoảng ngày), danh sách xem trước có
chiều cao giới hạn (tiêu đề, ngày, số tag, số ảnh, "đã có, bỏ qua") → nút "Lưu N bài vào nhật ký" (tắt khi không có bài
mới) → kết quả và câu hỏi "Xoá file gói?" (nút đỏ "Xoá file gói", nút viền "Giữ lại"). Không hiện mã máy gửi.

### 5.13 Hộp thoại

`SecureAlertDialog` theo M3: bo 28, nền `surface`, icon trong ô 40 dp nền `accentSoft` (hoặc `dangerSoft` cho hành động
không hoàn tác được), tiêu đề `titleLarge`, nút phải. Hành động không hoàn tác được: nút xác nhận nền `danger`, tiêu điểm
mặc định ở "Huỷ".

## 6. Ngôn ngữ (bước 2)

- `values/strings.xml` tiếng Việt, `values-en/strings.xml` tiếng Anh đầy đủ. `res/xml/locales_config.xml` (vi, en) và
  `android:localeConfig` trong manifest. Không thêm `appcompat` (ngoài SPEC 2.2). Dùng `LocaleManager` (API 33+, có sẵn trong
  framework); API 29–32 chỉ theo ngôn ngữ hệ thống.
- Thuật ngữ theo `glossary.md`.
- Số nhiều bằng `<plurals>`; ngày bằng mẫu trong resource + locale (§4).
- Lint: `HardcodedText` và `MissingTranslation` là `error` trong `lint.xml`. `HardcodedText` chỉ kiểm XML, nên thêm test
  JVM `NoHardcodedUiTextTest` quét `androidApp/src/main/kotlin`: chặn chuỗi chữ viết thẳng trong `Text(`,
  `contentDescription =`, `label =`, `placeholder =`, `title =` (danh sách ngoại lệ có lý do: magic string, khoá JSON,
  tên file nội bộ).
- Test Compose: đặt locale `en` rồi `vi`, mở các màn chính (khoá, dòng thời gian, xem bài, viết bài, cài đặt), khẳng
  định không còn nút nào mang chữ của ngôn ngữ kia: so với danh sách chuỗi của `values/` khác với `values-en/`.
- Desktop: lựa chọn ngôn ngữ trong Cài đặt (`ui_settings.json`: thêm `language`, mặc định `vi`); khoá số nhiều; test
  khẳng định `strings_vi` và `strings_en` có cùng bộ khoá; mẫu ghép chuỗi (`#%s`, `%1$s (%2$s)`) vào resource.

## 7. Compose UI test sẽ thêm (bước 2)

- Ở cỡ chữ 200% (`fontScale = 2f`), trên màn 400 dp:
  - Mọi hành động của app bar Xem bài và Viết bài đều hiện trên màn hoặc trong menu ⋮.
  - Thanh định dạng cuộn được tới nút cuối.
- Mọi nút chỉ có icon có `contentDescription` (duyệt cây semantics của các màn chính).
- Pha trăng: mô tả đúng, bấm lại bỏ chọn.
- Dòng thời gian: ngày hiển thị theo locale, trích đoạn không còn `**`/`##`, trạng thái rỗng có nút "Viết bài".
- Vùng bấm ≥ 48 dp cho chấm màu tag, pha trăng, sao.
- Token: tương phản ≥ 4,5:1 cho các cặp chính (unit test).
- Đổi ngôn ngữ (§6).

## 8. Chụp lại

Sau bước 2, chụp lại đúng bộ ảnh của khảo sát 2026-12-14 (cùng tên file, thêm hậu tố `-sau`). Có thêm ảnh xoay ngang
(xoay bằng tay) để so trước/sau trong PR.

## Ngôn ngữ (từ khảo sát giao diện 2026-12-14; đã làm ở đợt giao diện)

Quyết định: tiếng Việt là ngôn ngữ mặc định, có bản tiếng Anh đầy đủ. Android dùng `values/` (Việt) và `values-en/`
(Anh), khai báo `locales_config`. Desktop giữ `strings_vi`/`strings_en`, mặc định tiếng Việt.

### Android

| # | Chỗ | Hiện tại | Phải thành |
|---|---|---|---|
| L1 | Ngày trong dòng thời gian, xem bài, nút ngày của trình soạn thảo (`TimelineScreen.kt:126`, `EntryScreen.kt:56`, `EditorScreen.kt:161`) | `entryDate` ISO "2026-12-14" | "Chủ Nhật, 14 tháng 12" / "Sunday, December 14" theo locale đang dùng |
| L2 | Tóm tắt backup / kiểm tra / khôi phục (`backup_done`, `backup_verify_ok`, `restore_summary`) | "từ 2025-12-14 đến 2026-12-14" | ngày định dạng theo locale |
| L3 | Số nhiều | `restore_done`, `backup_done`… viết "%d bài, %d ảnh" bằng `<string>` | `<plurals>` (tiếng Anh: "1 entry / 2 entries"); hiện chỉ có 2 `<plurals>` (số từ, số ngày thùng rác) |
| L4 | Biểu tượng ký tự trong code (`MainScaffold.kt:24–28` "☰ ▦ ⌕ ▥ ⚙", `MarkdownToolbar.kt:23–25` "• ☐ ❝", `TimelineScreen.kt:128` "★", `EditorScreen.kt:52` 5 emoji) | chuỗi viết thẳng, không dịch, không mô tả | icon vẽ (vector) + `contentDescription` lấy từ resource |
| L5 | `contentDescription` | không có ở đâu | mọi nút chỉ có biểu tượng, tâm trạng ("Rất tệ"… "Rất vui"), sao yêu thích, chấm màu tag |
| L6 | Số thứ tự recovery key (`OnboardingScreens.kt:124`) | `Text("${index + 1}.")` | định dạng số qua resource (`%1$d.`) |
| L7 | Thuật ngữ tiếng Anh giữa câu tiếng Việt: "recovery key" (20 chuỗi), "backup" (60 chuỗi), "tag", "Markdown" | trộn | theo `docs/design/glossary.md` |
| L8 | Tiêu đề màn "Recovery key" | tiếng Anh trong giao diện Việt | "Khoá khôi phục" (glossary) |
| L9 | Tên file mặc định (`BackupViewModel.kt:174–176`, `AutoBackupRunner.kt:295`) | `PrivateDiary-yyyyMMdd-HHmm.pdbak` | **Giữ nguyên**: tên nội bộ, không phải chữ hiển thị (SPEC 1) |
| L10 | Ngôn ngữ của app trong Cài đặt Android | không có `locales_config`, không có mục "Ngôn ngữ" trong Cài đặt của app | `res/xml/locales_config.xml` (vi, en) + `android:localeConfig`; Cài đặt có mục "Ngôn ngữ" mở trang hệ thống (API 33+) |
| L11 | Thông báo hệ thống (nhắc backup 14 ngày) | nhắc nằm trong app (dòng ở Cài đặt), chưa có notification | khi có (Giai đoạn 3, nhắc nhở) phải lấy chữ từ resource theo locale |
| L12 | Lỗi | lấy từ resource; mã lỗi (`ErrorCode`) hiện kèm | giữ mã lỗi (không dịch), chữ quanh nó dịch |
| L13 | Hộp chọn ngày (Material) | "10 thg 12, 2026", "tháng 12 năm 2026", "Chọn ngày" theo locale hệ thống | theo locale của app (đúng khi dùng `AppCompatDelegate`/per-app language) |

### Desktop

| # | Chỗ | Hiện tại | Phải thành |
|---|---|---|---|
| D1 | Chọn ngôn ngữ | `Strings.locale` cố định "vi", không có lựa chọn nào trong Cài đặt | mục "Ngôn ngữ: Tiếng Việt / English" trong Cài đặt, lưu ở `ui_settings.json` (cùng `theme`, không nhạy cảm) |
| D2 | Số nhiều | `image_count=%d images`, `export_body=Puts %d Ready drafts…`, `list_subtitle_*`: "1 images", "1 drafts" | khoá số ít/số nhiều (`_one`/`_other`) hoặc `ChoiceFormat` |
| D3 | Thuật ngữ trộn trong `strings_vi`: "+ Thêm tag", "recovery key", "Bỏ tag %s" | trộn | theo glossary |
| D4 | Tag hiển thị "#tên" (`TagEditor.kt:84`), tooltip "$label (Ctrl N)" (`NavigationPane.kt:134`) | ghép chuỗi trong code | mẫu trong resource (`tag_chip=#%s`, `tooltip_with_shortcut=%1$s (%2$s)`) |
| D5 | Ngày (`DateLabels.kt`) | đúng: mẫu `DATE_LONG` lấy từ resource, theo `Strings.locale` | giữ |
| D6 | Tên file `PrivateDiary-….pdpkg` | tên nội bộ | **Giữ nguyên** |
| D7 | Khoá vi/en | đủ cặp (`diff` khoá 2 file: trùng khớp) | thêm test khẳng định cùng bộ khoá |

**Không dịch** (cả hai app): magic string và nhãn của định dạng file (`.pdbak`, `.pdpkg`, `PDAT`), AD của mã hoá, tên khoá
JSON, tiền tố file `PrivateDiary-`, mã lỗi, log kỹ thuật.
