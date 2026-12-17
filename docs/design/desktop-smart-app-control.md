# Smart App Control chặn DLL của app desktop: điều tra và phương án (2026-12-17)

Trạng thái: **chờ chủ dự án duyệt**. Chưa cài gì, chưa sửa code, không đổi thiết lập Windows.

## 1. Chuyện gì xảy ra

- Laptop: Windows 11 26H2, build 26300.10251, Smart App Control (SAC) đang **bật** (`VerifiedAndReputablePolicyState = 1`).
- Event Viewer → Applications and Services Logs → Microsoft → Windows → CodeIntegrity → Operational: ngày 2026-12-17 có hơn 200 sự kiện
  3077 (kèm 3033, 3089, 3118). Tất cả cho **một** file: `libsodium.dll`, tiến trình `java.exe`, chính sách
  `VerifiedAndReputableDesktop` {0283ac0f-fff1-49ae-ada1-8a933130cad6}, mã 0xc0e90002. Nhật ký chỉ giữ 1 MB nên không còn sự kiện của các
  ngày trước.
- File bị chặn là đúng file trong `lazysodium-java-5.2.0.jar` (SHA-256 bắt đầu bằng 19D5A88C94D61FF6). Ngày 2026-12-04 cùng file này chạy
  bình thường, không có sự kiện nào (SPEC 5.6). File không đổi, đánh giá của Microsoft đã đổi.
- **Bản desktop đã cài (0.5.3) chứa đúng file đó**, nên gần như chắc chắn cũng bị chặn. Chưa mở app để thử. Dữ liệu trong
  `%LOCALAPPDATA%\PrivateDiary` không bị ảnh hưởng, nhưng chưa mở khoá được chừng nào file còn bị chặn.
- skiko bị chặn ngày 2026-12-15, hôm nay thì không. Nghĩa là trạng thái này có thể đổi bất cứ lúc nào, theo cả hai chiều.

## 2. DLL nằm đâu, có chữ ký không

| DLL | Nạp từ đâu | Chữ ký (`Get-AuthenticodeSignature`) |
|---|---|---|
| `libsodium.dll` (lazysodium) | giải nén **cả file jar** vào `%TEMP%\resource-loader<số>\` mỗi lần chạy | Không có |
| `jnidispatch.dll` (JNA) | giải nén vào `%TEMP%\jna-<số>\` | Không có |
| `skiko-windows-x64.dll` | bản cài: thư mục `app\`; chạy phát triển: `%USERPROFILE%\.skiko\` | Không có |
| JRE (`java.exe`, `jvm.dll`, …) | thư mục `runtime\` | Hợp lệ, Eclipse Foundation và Microsoft |

Không tìm được bản ký sẵn: bản libsodium ở trang chính thức (1.0.20, MSVC) và gói NuGet `libsodium` cũng không có chữ ký Authenticode.

Phụ: các thư mục `resource-loader*` không tự xoá. Trên laptop có khoảng 1.350 thư mục, 3,6 MB mỗi cái, tổng gần 5 GB, hầu hết do chạy test.

## 3. Tắt rồi bật lại SAC

Microsoft ghi trong trang hỏi đáp: "Recent Windows updates allow Smart App Control to be re-enabled without requiring a clean installation."
([nguồn](https://support.microsoft.com/en-us/windows/smart-app-control-frequently-asked-questions-285ea03d-fa88-4d56-882e-6698afdb7003), đọc
2026-12-17). Các trang khác nói thay đổi này có từ bản cập nhật tháng 4/2026 (KB5083769); máy đang ở bản mới hơn nhiều. Chưa thử trên máy.
Một trang khác của Microsoft vẫn ghi câu cũ, và chế độ "đánh giá" thì không quay lại được. SPEC 5.6 đang nói "không bật lại được nếu không
cài lại Windows": câu này đã cũ.

**Không đề xuất tắt SAC**: nó bảo vệ cả máy, và chủ dự án yêu cầu không giảm bảo mật.

## 4. Các cách cho app desktop

SAC cho chạy khi dịch vụ của Microsoft coi file là an toàn, hoặc khi không đánh giá được mà file **có chữ ký** từ CA trong Trusted Root
Program ([nguồn](https://learn.microsoft.com/en-us/windows/apps/develop/smart-app-control/overview)). Đường dẫn của file không quan trọng.

| Cách | Giải quyết được SAC? | Chi phí | Ghi chú |
|---|---|---|---|
| A. Mua chứng chỉ OV, tự ký 3 DLL, đóng gói chúng trong thư mục app | Có, theo tài liệu Microsoft | 150–300 USD/năm ([nguồn](https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options)), xác minh danh tính, khoá trên thiết bị phần cứng hoặc dịch vụ ký | Phải làm F trước |
| B. Azure Artifact Signing | Có | khoảng 9,99 USD/tháng | Cá nhân chỉ ở Mỹ và Canada |
| C. SignPath Foundation | Không hợp | 0 | Cần giấy phép OSI (repo chưa có) và chỉ ký file tự build từ mã của mình; phải tự build cả ba thư viện ([điều kiện](https://signpath.org/terms)) |
| D. Đưa lên Microsoft Store (MSIX) | Có, Microsoft ký lại cả gói | 0 | Phải làm F, đóng gói MSIX, qua duyệt, có trang trên Store; cần xem lại nơi lưu dữ liệu và cách gỡ |
| E. Dùng thư viện đã ký sẵn | Không có bản nào | | Xem mục 2 |
| F. Đóng gói DLL trong thư mục app thay vì giải nén lúc chạy | **Không**, nếu DLL vẫn không có chữ ký | 0, sửa nhỏ | Hết rác trong `%TEMP%`, đường nạp DLL cố định; là bước nền cho A và D |
| G. Chờ Microsoft đánh giá lại | Có thể, không kiểm soát được | 0 | Cùng file đã từng được cho chạy |

Chứng chỉ tự ký không có tác dụng với SAC.

**Khuyến nghị:** làm F ngay. Chưa mua gì. Khi sắp dùng desktop với nhật ký thật mà file vẫn bị chặn thì chọn A hoặc D. Trước lúc đó, không
viết bài quan trọng trên bản desktop.

## 5. Chạy test trong WSL

**Vì sao được:** SAC chỉ chặn DLL của Windows. Trong WSL, libsodium, JNA và skiko dùng bản `.so` của Linux, đã có sẵn trong cùng các thư viện.
Test gọi API Windows đã có `assumeWindows()` nên tự bỏ qua trên Linux. **Chưa thử**, nên vài test khác có thể cần chỉnh.

**Cần cài (chờ duyệt):**

1. Temurin JDK 25 cho Linux x64, giải nén vào `~/jdk-25` (khoảng 210 MB). Không cần quyền root, không thêm gì vào hệ thống.
2. Một bản sao repo trong ổ của WSL (`~/pd`), vì Gradle chạy trên `/mnt/d` rất chậm và dùng chung thư mục `build` với Windows sẽ hỏng.
   `local.properties` riêng, trỏ tới Android SDK có sẵn ở `/mnt/c/...` (chỉ cần các file jar).
3. Lần đầu Gradle tự tải bản Gradle và thư viện vào `~/.gradle`, khoảng 1,5 GB.
4. Có thể phải tăng bộ nhớ WSL từ 3 GB lên 5 GB (`.wslconfig`, rồi `wsl --shutdown`). Thử với 3 GB trước. Máy có 8 GB nên không chạy Gradle ở hai
   bên cùng lúc.

**Lệnh:**

```sh
rsync -a --delete --exclude build --exclude .gradle --exclude .kotlin --exclude local.properties /mnt/d/dev/customized_apps/private_diary/ ~/pd/
cd ~/pd && JAVA_HOME=~/jdk-25 ./gradlew :shared:jvmTest :desktopApp:jvmTest -Dorg.gradle.jvmargs=-Xmx1g -Pkotlin.daemon.jvmargs=-Xmx1g
```

| Test | Chạy ở đâu |
|---|---|
| `shared` (mã hoá, gói, sao lưu, golden file) | WSL |
| `desktopApp`, phần không gọi Windows | WSL |
| `androidApp` unit test, detekt, lint | Windows như cũ; không dùng libsodium nên không bị chặn. Không cần đưa vào WSL |
| Khoảng 12 lớp test gọi Windows thật: DPAPI, clipboard, hộp chọn file, sự kiện hệ thống, chặn chụp màn hình, theme, ghi đè file, script cài | Windows hoặc CI |
| `smokeTestInstalledApp` và kiểm bản portable | Laptop, khi DLL không bị chặn |
| `check` đầy đủ | CI (máy Windows), vẫn là điều kiện merge |
