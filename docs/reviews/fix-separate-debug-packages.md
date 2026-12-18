# Review gộp: tách gói debug/benchmark khỏi gói release (PR #142)

- Commit được review: `9f4a587` (merge của PR #142). Ngày: 2026-12-18.
- Mức review: gộp (CONVENTION §5, nhóm xoá dữ liệu), chạy riêng theo yêu cầu của chủ dự án vì là điều kiện trước khi dùng nhật
  ký thật (`docs/PENDING-DEVICE.md`, "Kịch bản 7d-A tối thiểu").
- Người review: một agent mới, không viết code này và không xem quá trình viết; chỉ được giao phạm vi và câu hỏi. Làm trong
  worktree riêng, chỉ đọc; chạy `tool/adb_guard.ps1 -DryRun` 15 lần, không chạy Gradle, không đụng điện thoại.
- Câu hỏi: còn đường nào (test, script, lệnh trong tài liệu, task Gradle, workflow) gỡ, xoá, ghi đè hay đọc dữ liệu của gói
  release `app.privatediary`; có lách được `adb_guard.ps1`, `GuardedTestRunner`, kiểm tên gói của Gradle không; bản release
  có đổi gì không.
- Kết quả: **0 Cao, 3 Trung bình, 5 Thấp, 4 Thông tin.** Mọi mục Trung bình và Thấp đã sửa ở PR #144 (merge 2026-12-18).

| # | Mức | Phát hiện | Trạng thái |
|---|---|---|---|
| 1 | Trung bình | AGP tạo `uninstallOfflineRelease`, `uninstallFullRelease` và `uninstallAll` cho bản release; chạy chúng là gỡ app release, mất nhật ký thật. | Đã sửa (#144): mọi task `uninstall*Release` thất bại trước khi chạy, nên `uninstallAll` cũng dừng. |
| 2 | Trung bình | `adb_guard.ps1` chỉ nhận ra tên gói release khi nó đứng riêng; trong lệnh ghép (`;`, `&&`, ngoặc kép) nó lọt qua cùng một gói được phép. | Đã sửa (#144): từ chối mọi lệnh nêu gói release trừ vài lệnh chỉ đọc; từ chối ký tự ghép lệnh trong lệnh xoá hay lệnh nêu gói release; test `AdbGuardTest`. |
| 3 | Trung bình | `adb_guard.ps1` không biết `cmd package clear` (cùng tác dụng `pm clear`). | Đã sửa (#144): thêm `cmd package clear/uninstall`, `rm`; quy tắc ở #2 chặn mọi lệnh khác nêu gói release. |
| 4 | Thấp | `-PtestBuildType=release` được chấp nhận; một lượt test có thể gỡ app release sau khi chạy (chỉ khi có mật khẩu khoá ký trong môi trường). | Đã sửa (#144): chỉ nhận `debug` hoặc `benchmark`. |
| 5 | Thấp | `AutofillExposureInstrumentedTest` còn trỏ dịch vụ dò của APK test cũ; một lệnh trong PENDING-DEVICE còn tên cũ. | Đã sửa (#144). |
| 6 | Thấp | APK test cũ `app.privatediary.test` (đích là gói release) có thể còn trên máy, script rào chắn không cho gỡ. | Đã sửa (#144): cho gỡ (chỉ gỡ) qua `adb_guard.ps1`; bước 1 của 7d-A kiểm `pm list instrumentation`. |
| 7 | Thấp | Mục "Nhập gói chuyển" (mở bằng, chia sẻ) của bản thử trùng tên với bản release: dễ nhập gói thật vào bản thử. | Đã sửa (#144): "Nhập gói chuyển (thử)" / "(benchmark)". |
| 8 | Thấp | Vài mục còn mở của PENDING-DEVICE ghi "gỡ app" hay `run-as app.privatediary` không nêu gói debug. | Đã sửa (#144), kèm ghi chú chung ở đầu file. |
| 9 | Thông tin | `quickCheck` chỉ kiểm tên gói của bản debug. | Đã làm (#144): thêm bản release và benchmark. |
| 10 | Thông tin | Phép quét của `AdbGuardTest` chỉ xem `tool/*.ps1`. | Đã làm (#144): thêm workflow và test trên điện thoại. |
| 11 | Thông tin | Khi bật icon theo chủ đề (Android 13+), ba icon giống nhau; chỉ còn tên để phân biệt. | Chấp nhận: tên trên màn hình chính và dải "BẢN THỬ" (#143) đã phân biệt. |
| 12 | Thông tin | Vài chú thích còn ghi gói release; một KDoc đặt sai chỗ trong `build.gradle.kts`. | Đã sửa (#144). |

**Đã xem, không thấy vấn đề:** bản release không đổi (manifest, tài nguyên, nhãn, icon, R8, ký); kiểm tên gói chạy cho mọi biến
thể trong `check`; `GuardedTestRunner` đọc đúng gói của app được test và chạy trước mọi test; khoá Keystore, WorkManager, kênh
thông báo, DataStore tách theo gói; `connected*AndroidTest` với build type mặc định hay benchmark chỉ cài và gỡ gói thử;
`run-as` vào bản release bị Android từ chối (bản release không debuggable); các trường hợp `pm clear --user`, chữ hoa, nhiều
khoảng trắng, `app.privatediary.debugx` đều bị từ chối.

**Còn lại:** bước 1 của 7d-A trên máy (cài bản debug cạnh bản release, dữ liệu release không đổi).
