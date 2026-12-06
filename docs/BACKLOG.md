# Việc tồn (backlog)

Các việc đã quyết là làm, nhưng chưa thuộc giai đoạn đang làm. Mỗi mục ghi: giai đoạn sẽ làm, nguồn (từ đâu ra, ngày quyết
định) và cách biết là xong. Khi làm xong: đánh dấu `[x]`, ghi ngày và commit/PR. Việc kiểm trên máy thật vẫn ghi ở
`docs/PENDING-DEVICE.md`; ở đây chỉ ghi việc đã dời khỏi đó hoặc việc không thuộc giai đoạn nào.

## Giai đoạn 7: gia cố và phát hành

- [ ] **Narrator đọc tên 5 pha trăng (desktop).** Bật Narrator, dùng Tab đi tới từng nút tâm trạng: Narrator đọc
  "Rất tệ", "Không vui", "Bình thường", "Vui", "Rất vui" (`docs/design/desktop-ui.md` mục 5). Nguồn:
  `docs/PENDING-DEVICE.md`, mục "Giao diện mới", dời sang Giai đoạn 7 theo quyết định của chủ dự án ngày 2026-12-06.
- [ ] **Giao diện desktop ở tỉ lệ màn hình 200 %.** Windows Settings → Display → Scale 200 %: màn hình khoá, thiết lập,
  màn hình viết, các hộp thoại, hộp chọn file hiển thị sắc nét, không chữ nào bị cắt. Nguồn: `docs/PENDING-DEVICE.md`,
  mục "Giao diện mới" (100 % và 150 % kiểm ở phase 5c), dời sang Giai đoạn 7 theo quyết định của chủ dự án ngày
  2026-12-06.

## Bảo trì build

- [ ] **Xử lý cảnh báo deprecated trước khi nâng Gradle 10.** Build hiện báo "Deprecated Gradle features were used in
  this build, making it incompatible with Gradle 10" (Gradle 9.9.3, thấy khi chạy `quickCheck` ngày 2026-12-06). Chạy
  `cmd.exe /c gradlew.bat quickCheck --warning-mode all` để liệt kê từng cảnh báo và nguồn của nó (script của repo hay
  plugin), sửa phần của repo, ghi lại phần do plugin. Xong khi `--warning-mode all` không còn cảnh báo nào từ script của
  repo. Làm trước khi nâng wrapper lên Gradle 10. Nguồn: chủ dự án, 2026-12-06.
