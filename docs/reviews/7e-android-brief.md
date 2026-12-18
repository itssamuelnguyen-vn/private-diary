# Brief cho review 7e-A: bảo mật bản Android 1.0

Soạn 2026-12-17 (SPEC 11.1, Giai đoạn 7, bước 7e-A). Dành cho **phiên review độc lập**: một phiên Claude Code mới, không
mang ngữ cảnh của phiên đã viết code. Chạy **sau** buổi kiểm điện thoại 7d-A, trên đúng commit đã kiểm.

## 1. Cách chạy (chủ dự án)

1. Lấy commit đã kiểm ở 7d-A: ghi trong `docs/PENDING-DEVICE.md`, mục kết quả 7d-A (dòng "Code: `main` …"), cùng SHA-256 của
   APK đã cài.
2. Tạo một bản sao riêng của repo ở đúng commit đó, để review không đụng vào thư mục đang làm việc:
   `git worktree add ..\pd-review-7e <commit>`
3. Mở **phiên Claude Code mới** trong `..\pd-review-7e`. Không dùng `--continue` hay `--resume`.
4. Dán nguyên prompt ở mục 6.
5. Báo cáo được ghi **ngoài repo** (repo công khai: chi tiết lỗ hổng chỉ công bố sau khi đã sửa). Đưa đường dẫn file báo
   cáo cho phiên làm code. Mỗi lỗi mức Cao hay Trung bình được sửa bằng một PR riêng (mô tả chung chung); sau khi merge, báo
   cáo đầy đủ vào `docs/reviews/phase-7e-android.md`.
6. Xong khi không còn vấn đề mức Cao (SPEC 11.1). Gỡ bản sao: `git worktree remove ..\pd-review-7e`.

## 2. Phạm vi

**Trong phạm vi** (đường dẫn tính từ gốc repo):

- `shared/src/commonMain/kotlin/app/privatediary/shared/crypto/` (cả `keyfile/`): Argon2id, AEAD, KDF, bọc khoá, khoá khôi
  phục, bản sao KEK, `sameSecret`, SecretStream, SealedBox.
- `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/crypto/`, `shared/src/androidMain/kotlin/app/privatediary/shared/crypto/`:
  chuẩn hoá mật khẩu, keyfile, cầu nối libsodium trên Android.
- `shared/src/commonMain/kotlin/app/privatediary/shared/attachment/`: định dạng file ảnh mã hoá (SPEC 6.4).
- `shared/src/commonMain/kotlin/app/privatediary/shared/backup/`, `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/backup/`:
  định dạng `.pdbak`, đọc và ghi (SPEC 7).
- `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/container/`: lớp container chung (giới hạn độ dài, JSON, tên tag).
- `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/transfer/`: gói `.pdpkg`, **cả phía đọc lẫn phía ghi**
  (`PackageReader`, `PackageWriter`, `PackageArchive`, `PackageKey`, `PackageWrap`…), để định dạng được review trọn một lần
  (chủ dự án, 2026-12-17). Phía ghi chạy trên desktop, nhưng định dạng chốt cùng Android 1.0.
- `shared/src/commonMain/kotlin/app/privatediary/shared/model/`: dữ liệu đi vào các định dạng trên.
- `androidApp/src/main/kotlin/app/privatediary/security/`: phiên và khoá, vân tay và Keystore (KEK_bio), bộ đếm sai, cửa sổ,
  clipboard, cảnh báo trợ năng và root.
- `androidApp/src/main/kotlin/app/privatediary/data/`: khoá SQLCipher, mở và đóng CSDL, dọn thùng rác và xoá hẳn
  (`secure_delete`, FTS5), file ảnh, sao lưu, khôi phục, nhập gói, xuất Markdown, xoá toàn bộ dữ liệu.
- `androidApp/src/main/kotlin/app/privatediary/domain/`: các luồng mật khẩu, khoá khôi phục, mở khoá, sao lưu tự động, nhập
  gói, xuất Markdown.
- `androidApp/src/main/kotlin/app/privatediary/ReceivePackageActivity.kt`, `MainActivity.kt`, `PrivateDiaryApp.kt`,
  `androidApp/src/main/kotlin/app/privatediary/ui/` (chỉ phần ô bí mật, khoá màn hình và điều hướng khi khoá).
- `androidApp/src/main/AndroidManifest.xml`, `androidApp/src/main/res/xml/data_extraction_rules.xml`,
  `androidApp/proguard-rules.pro`, `androidApp/build.gradle.kts` (bản release: ký, minify, flavor `offline`).

**Ngoài phạm vi:** `desktopApp/` (review 7e-D, sau khi kiểm desktop); `shared/src/commonMain/kotlin/app/privatediary/shared/sync/`
và flavor `full` (đồng bộ LAN, bản 1.1); giao diện ngoài các phần nêu trên.

## 3. Đọc trước trong SPEC (`docs/SPEC.md`)

1.3 (mô hình đe doạ); 2.4 (flavor, quyền); 3 (CSDL, FTS5, file ảnh, dữ liệu ngoài CSDL); 4.1, 4.2 (thiết lập, màn khoá); 4.13,
4.15 (sao lưu, cài đặt: xuất Markdown, xoá toàn bộ dữ liệu); 5.4 (định dạng `.pdpkg`); 6 (mọi mục, kể cả 6.7 danh sách cấm;
6.5 chỉ phần liên quan gói chuyển); 7 (sao lưu và khôi phục); 9.1, 9.3 (checklist Android và chuỗi cung ứng). Bảng trạng thái:
`docs/design/phase-7-audit.md`.

## 4. Ngoại lệ đã chấp nhận

Không báo lại như lỗi mới; được phép **phản bác** nếu thấy lý do sai (ghi rõ vì sao).

- **AES/GCM/NoPadding của Android Keystore cho KEK_bio** (SPEC 6.2, 6.3), IV do Keystore sinh: ngoại lệ duy nhất cho quy tắc
  chỉ dùng libsodium.
- **AES/CBC/PKCS7 trong `androidx.biometric`** (`CryptoObjectUtils`): đối tượng mã hoá giả của thư viện, app không dùng để
  mã hoá dữ liệu (`docs/reviews/mobsf-2026-12-17.md`).
- **Xuất Markdown là bản rõ** (SPEC 4.15, 4.5): chỉ ghi vào nơi người dùng chọn qua SAF, ghi luồng thẳng, không qua tệp tạm,
  sau cảnh báo và nhập lại mật khẩu. Kiểm xem code có đúng như vậy không vẫn thuộc phạm vi.
- **Nội dung nằm trong RAM khi đang mở khoá** (SPEC 6.6): giới hạn của nền tảng; review tìm chỗ giữ lâu hơn cần thiết hoặc
  không xoá khi khoá.
- **Các mục ghi "Giới hạn đã biết" trong SPEC**: đã cân nhắc và ghi rõ; chỉ báo nếu code làm tệ hơn điều đã ghi.
- **Bản build của CI không ký** (`-PunsignedRelease=true`, chỉ khi `CI=true`); bản phát hành ký khoá release riêng.

## 5. Kết quả kiểm trên máy (7d-A)

`docs/PENDING-DEVICE.md`: các mục "Buổi kiểm 7d, phần điện thoại" và kết quả 7d-A. Mục nào chưa kiểm được trên máy thật thì
review xem kỹ hơn phần code tương ứng.

## 6. Prompt (dán vào phiên mới)

```text
Bạn là chuyên gia review bảo mật ứng dụng di động và mật mã học ứng dụng. Đây là review độc lập cho bản Android 1.0 của dự án.
Đọc docs/reviews/7e-android-brief.md (phạm vi, ngoại lệ đã chấp nhận), rồi các mục SPEC mà brief liệt kê, và CLAUDE.md.
Review đúng phạm vi ở mục 2 của brief (gồm cả phía ghi gói .pdpkg trong shared/transfer); không review desktopApp và sync.
Tìm: sai lệch so với SPEC; dùng lại nonce; khoá/mật khẩu bị log, ghi ra đĩa hoặc nằm trong String lâu; dữ liệu được dùng
trước khi xác thực xong; so sánh bí mật không hằng thời gian; kiểm tra khoá tĩnh/token bị thiếu hoặc có thể bỏ qua; parser
đọc độ dài không giới hạn; bản rõ của nhật ký hay ảnh ra đĩa (kể cả tệp tạm, cache, WAL, FTS5); dữ liệu còn lại sau khi xoá
hẳn, sau khi khôi phục hay nhập gói bị ngắt; component export và Intent nhận từ ngoài; cấu hình release; mọi mục trong danh
sách cấm 6.7.
Cách làm: chia ba mảng cho ba agent song song: (1) mật mã và định dạng file (shared); (2) nền tảng Android (manifest, cửa
sổ, IME, clipboard, Keystore, vân tay, Intent); (3) vòng đời dữ liệu (CSDL, xoá, dọn, sao lưu, khôi phục, nhập gói, ảnh,
xuất Markdown). Sau đó một agent khác kiểm lại từng phát hiện trên code; bỏ phát hiện không tái hiện được bằng lập luận cụ
thể trên code, ghi rõ đã bỏ những gì.
Không sửa code, không commit, không push, không chạy Gradle.
Ghi báo cáo vào D:\dev\reviews-private\7e-android.md (ngoài repo; tạo thư mục nếu chưa có). Báo cáo: commit đã review; bảng
mức độ (Cao/Trung bình/Thấp), file:dòng, mô tả, kịch bản tấn công, cách sửa đề xuất; các ngoại lệ của brief mà bạn phản
bác và lý do; những gì đã xem mà không thấy vấn đề.
```

## 7. Claude tự khởi chạy (chủ dự án, 2026-12-18)

Thay cho bước 3–4 của mục 1 khi chủ dự án không có thời gian mở phiên mới. Phiên làm code:

1. Tạo worktree như bước 2, ở đúng commit đã kiểm ở 7d-A.
2. Khởi chạy **một agent mới** (công cụ Agent, loại `general-purpose`): agent không mang ngữ cảnh của phiên làm code. Lời giao
   gồm: thư mục làm việc là worktree đó (đọc và tìm trong worktree, không đụng thư mục chính), rồi nguyên văn prompt ở mục 6.
   Không thêm gợi ý, kết luận hay lời giải thích nào về code.
3. Không đọc báo cáo trước khi agent xong. Khi xong: kiểm báo cáo có ghi đúng commit đã review, rồi sửa theo bước 5 của mục 1.

Giới hạn: agent con vẫn dùng cùng mô hình với phiên làm code; độc lập ở chỗ không thấy quá trình viết code và lời giải thích
của phiên đó. Nếu agent không chạy được ba agent song song như prompt yêu cầu thì nó tự review tuần tự ba mảng.
