# Khảo sát giao diện app Android (2026-12-14)

Máy: Xiaomi 23078PND5G, Android 16 (API 36), 1220×2712 px, mật độ 480 (≈ 407 dp ngang). Code: nhánh
`chore/android-ui-audit` (bản debug `fullDebug`, có cờ chụp màn hình của SPEC 9.1). Dữ liệu: nhật ký thử 14 bài tiếng
Việt, 5 tag, khôi phục từ một file `.pdbak` thử (tạo ngoài repo, đã xoá khỏi máy).

Ảnh ở `D:\dev\private_diary-ui-audit\` (ngoài repo, không commit), tên `<màn>-<sáng|tối>-<cỡ chữ>.png`. Dải đỏ "BẢN
DEBUG" ở đầu mỗi ảnh chỉ có ở bản debug khi bật cờ; nó đẩy nội dung xuống khoảng 24 dp (48 dp ở cỡ chữ 2.0).

So sánh với: `docs/design/desktop-ui.md` (token, chữ, hình khối), Material 3, SPEC 1.5 (edge-to-edge), 4.3–4.16.

## 0. Phạm vi đã chụp

| Màn | Ảnh | Ghi chú |
|---|---|---|
| Onboarding: giới thiệu | `onboarding-intro-*` | sáng/tối × 1.0/2.0 |
| Onboarding: tạo mật khẩu | `onboarding-password-*`, `onboarding-password-filled-tối-1.0` | |
| Onboarding: recovery key (hiện / đã ẩn) | `onboarding-recovery-key-*`, `onboarding-recovery-hidden-*` | key của bản cài thử, đã bị xoá |
| Onboarding: xác nhận key | `onboarding-confirm-key-*` | |
| Onboarding: vân tay | `onboarding-biometric-*` | |
| Khoá | `lock-*` (1.0/1.3/2.0), `lock-error-*` | |
| Mở bằng recovery key | `recovery-unlock-*` | |
| Mất khoá | `key-missing-*` | |
| Dòng thời gian | `timeline-*` (1.0/1.3/2.0), `timeline-empty-*` | |
| Xem bài | `entry-*` (1.0/1.3/2.0) | |
| Viết bài | `editor-*` (1.0/1.3/2.0), `editor-keyboard-tối-1.0` | |
| Hộp chọn ngày | `dialog-datepicker-*` | |
| Cài đặt | `settings-*` (1.0/1.3/2.0) | |
| Quản lý tag, Thùng rác | `tags-*`, `trash-*` | |
| Đổi mật khẩu, Bật vân tay (từ Cài đặt) | `change-password-*`, `settings-biometric-*` | |
| Backup | `backup-*`, `backup-bottom-tối-1.0` | |
| Khôi phục | `restore-start-*`, `restore-password-tối-1.0`, `restore-summary-tối-1.0`, `restore-done-tối-1.0` | |

**Chưa chụp được:**
- **Ảnh xoay ngang.** Trên MIUI, `user_rotation` qua adb không xoay app khi tắt xoay tự động; `wm set-user-rotation` không có. Lần sau xoay bằng tay.
- **Tìm kiếm, Lịch, Thống kê:** chưa có (Giai đoạn 3); thanh điều hướng có tab nhưng chưa có màn.
- **Mất CSDL, hộp thoại xoá tag/gộp tag, hộp thoại xác nhận "Xoá vĩnh viễn", màn tạo backup đang chạy:** không kịp chụp (phải trả máy).
- Hộp xác nhận "Xoá" ở màn Xem bài: bị đóng khi đổi chủ đề nên không có ảnh (xem #19).

Mức nặng: **Cao** = mất chức năng, sai SPEC hoặc trình đọc màn hình không dùng được; **TB** = khó dùng hoặc lệch hệ
thiết kế rõ; **Thấp** = thẩm mỹ, nhất quán nhỏ.

## 1. Bảng vấn đề

| # | Màn hình | Vấn đề | Mức | Ảnh | So với |
|---|---|---|---|---|---|
| 1 | Xem bài | Hàng nút chữ "Quay lại · Sửa · Bỏ yêu thích · Xoá" không xuống dòng: ở cỡ chữ 2.0 nút **Xoá bị đẩy ra ngoài màn hình**, không bấm được | Cao | `entry-sáng-2.0` | M3: top app bar có icon + menu tràn; SPEC 4.16 cỡ chữ lớn |
| 2 | Viết bài | Hàng "Xong · Hoàn tác · Làm lại · Xem · Tập trung · N từ": cỡ 1.0 đã cắt "28 t", cỡ 1.3 cắt "Tập trung", cỡ 2.0 **mất cả Xem, Tập trung và số từ** | Cao | `editor-sáng-1.0`, `editor-sáng-2.0` | như trên |
| 3 | Toàn app | Không có hệ thiết kế: màu tím mặc định của Material (`lightColorScheme()`), chữ Roboto; không dùng token, Be Vietnam Pro, Lora của desktop | Cao | mọi ảnh | desktop-ui §1–3 |
| 4 | Toàn app | Không có `contentDescription` nào trong code: TalkBack đọc ký tự "☰ ▦ ⌕ ▥ ⚙", "★", emoji, "•", "☐", "❝" hoặc không đọc gì | Cao | `timeline-*`, `editor-*` | SPEC 4.16 (TalkBack); desktop-ui §4 |
| 5 | Dòng thời gian, Viết bài, Tâm trạng | Biểu tượng là ký tự Unicode và **emoji** (thanh điều hướng, sao yêu thích, thanh định dạng, 5 mặt cười); hiển thị khác nhau giữa các máy, không đổi màu theo chủ đề | Cao | `timeline-*`, `editor-*` | desktop-ui §4 "không dùng emoji", §5 5 pha trăng |
| 6 | Dòng thời gian, Xem bài, Viết bài, Khôi phục | Ngày dạng ISO "2026-12-14", "từ 2025-12-14 đến 2026-12-14": không định dạng theo ngôn ngữ | Cao | `timeline-*`, `entry-*`, `restore-summary-tối-1.0` | desktop: "Thứ Bảy, 5 tháng 12, 2026" |
| 7 | Dòng thời gian | Trích đoạn hiện Markdown thô ("Hôm nay \*\*trời đẹp\*\*", "## Việc cần làm") | TB | `timeline-sáng-1.0` | desktop `DraftExcerpt` bỏ ký hiệu Markdown |
| 8 | Dòng thời gian | Nút nổi "Viết bài" che chữ thẻ cuối; danh sách không chừa đệm dưới cho FAB | TB | `timeline-sáng-1.0`, `timeline-sáng-2.0` | M3 FAB |
| 9 | Thanh điều hướng dưới | Nhãn "Dòng thời gian" xuống 2 dòng ở 1.0, 3 dòng ở 2.0; 3/5 tab là chỗ trống "Sắp có" | TB | `timeline-*`, `settings-*-2.0` | M3 Navigation bar: nhãn 1 dòng, ngắn |
| 10 | Dòng thời gian | Trạng thái rỗng là trang trắng (chỉ có chip "Yêu thích"), không có lời mời viết bài | TB | `timeline-empty-*` | M3 empty state |
| 11 | Mọi màn phụ | Không có top app bar: tiêu đề `headlineSmall` + nút chữ "Quay lại"; không có mũi tên back | TB | `tags-*`, `trash-*`, `settings-biometric-*` | M3 top app bar |
| 12 | Viết bài | Tiêu đề và nội dung là ô nhập có viền vuông 4 dp; nội dung không phải Lora; ô "Thêm tag" chiếm cả hàng | TB | `editor-*` | desktop-ui §5: ô không viền, Lora 36/18 |
| 13 | Viết bài | Thanh định dạng: nút cuối bị cắt ở mép phải, nút ký tự nhỏ, không có tooltip/mô tả | TB | `editor-sáng-1.0` | desktop-ui §5 thanh định dạng |
| 14 | Xem bài | Nội dung chữ không chân, cỡ ~14 sp; checklist hiện "[x]"/"[ ]" thô; tag là chuỗi nối bằng "·"; ở 2.0 có khoảng trắng lớn trên tiêu đề | TB | `entry-*` | desktop-ui §5 Lora 18 / 1.75 |
| 15 | Cài đặt | Danh sách nút viền giống hệt nhau, "Khoá ngay" tô nền nổi bật nhất; không chia nhóm như SPEC 4.15; dòng "Chưa có backup nào" màu lỗi | TB | `settings-*` | SPEC 4.15 (nhóm); M3 list item |
| 16 | Quản lý tag | Chấm màu ~25 dp, khoảng cách ~4 dp: vùng bấm < 48 dp; "Đổi tên · Gộp · Xoá" là nút chữ nhỏ dưới mỗi tag | TB | `tags-sáng-1.0` | SPEC 4.16 vùng bấm 48 dp |
| 17 | Onboarding, Mất khoá, Khôi phục | Cảnh báo quan trọng là chữ đỏ trơn (màu `error`), không có khung; đoạn chữ dài liền nhau | TB | `onboarding-intro-*`, `key-missing-*`, `restore-start-*` | desktop-ui §6 khung `dangerSoft` |
| 18 | Onboarding, Khôi phục, Mất khoá | Ở cỡ chữ 2.0, nút chính nằm sát/đè vùng thanh cử chỉ và nút thứ hai ở dưới mép; không có dấu hiệu cuộn | TB | `restore-start-sáng-2.0`, `onboarding-intro-sáng-2.0` | SPEC 1.5 edge-to-edge |
| 19 | Xem bài | Hộp xác nhận "Xoá" (có trong `EntryScreen.kt`) bị đóng khi đổi cấu hình (trạng thái mở dùng `remember`), giống hộp chọn ngày (#23). Lúc khảo sát, đổi chủ đề làm hộp đóng nên không chụp được; bản đầu của tài liệu này ghi nhầm là "không xác nhận" | TB | — | SPEC 1.5 |
| 20 | Khoá | Không có logo, tiêu đề "Nhật Ký" nhỏ, không có nút hiện/ẩn mật khẩu; "Dùng recovery key" là nút chữ nhỏ | TB | `lock-*` | desktop-ui §6 |
| 21 | Tạo / đổi mật khẩu | Thanh độ mạnh không có chữ "Yếu/Trung bình/Mạnh/Rất mạnh"; gợi ý cỡ 12 sp; không có nút con mắt | Thấp | `onboarding-password-*` | desktop-ui §7 |
| 22 | Recovery key | 14 nhóm xếp 2 cột chỉ dùng nửa trái; cột lệch khi số thứ tự có 2 chữ số; không có khung | Thấp | `onboarding-recovery-key-*` | — |
| 23 | Mọi đổi cấu hình (đổi sáng/tối, cỡ chữ, xoay máy) | Recovery key bị ẩn và đòi mật khẩu lại; hộp chọn ngày đóng mất | Thấp (hành vi) | `onboarding-recovery-hidden-*`, `dialog-datepicker-sáng-1.0` | SPEC 1.5 không khoá xoay. Ẩn key là chủ ý (4.1); ghi lại để xét có muốn giữ key khi chỉ xoay máy không. **Không sửa trong đợt giao diện** |
| 24 | Thùng rác | Bài hiện "Còn 0 ngày" (bài xoá 43 ngày trước, lẽ ra đã bị dọn) | Thấp (hành vi) | `trash-sáng-1.0` | SPEC 4.11. **Ngoài phạm vi giao diện**, cần xem riêng |
| 25 | Toàn app | Dải đỏ của bản debug xuống 2 dòng ở cỡ 2.0 | Thấp | mọi ảnh 2.0 | Chỉ bản debug, chấp nhận |

**Đã đạt:**
- Edge-to-edge: không màn nào bị thanh trạng thái che; thanh điều hướng dưới tự chừa thanh cử chỉ.
- Tương phản: chữ chính, chữ phụ và nút chính đều rõ ở cả hai chủ đề (bảng màu mặc định của Material 3 đạt 4,5:1).
- Chữ không bị cắt giữa dòng ở cỡ 2.0 trong các đoạn văn: các màn dạng cột đều cuộn được.

Vấn đề lớn chỉ ở các **hàng nút ngang** (#1, #2, #13) và ở **thanh điều hướng** (#9).

## 2. Ngôn ngữ

Quyết định: tiếng Việt là ngôn ngữ mặc định, có bản tiếng Anh đầy đủ. Android dùng `values/` (Việt) và `values-en/`
(Anh), khai báo `locales_config`. Desktop giữ `strings_vi`/`strings_en`, mặc định tiếng Việt.

### 2.1 Android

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

### 2.2 Desktop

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

## 3. Đề xuất các màn sẽ sửa ở bước 2

Theo `docs/design/android-ui.md`, mỗi nhóm một commit:
1. Nền: theme, token, font, icon, khung màn hình (top app bar), ngôn ngữ (`locales_config`, định dạng ngày, plurals, Lint).
2. Dòng thời gian + thanh điều hướng.
3. Xem bài.
4. Viết bài (+ hộp chọn ngày).
5. Khoá, mở bằng recovery key, onboarding (5 bước), mất khoá, mất CSDL.
6. Cài đặt, quản lý tag, thùng rác, đổi mật khẩu, bật vân tay.
7. Backup, khôi phục, kiểm tra file.
8. Desktop: ngôn ngữ (D1–D4, test khoá).

Không sửa ở đợt này: #23, #24 (hành vi), các màn chưa có (Tìm kiếm, Lịch, Thống kê; chỉ mô tả bố cục).
