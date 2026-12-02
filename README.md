# PrivateDiary (tên tạm)

App nhật ký cá nhân chạy offline, mã hoá toàn bộ dữ liệu. Đặc tả đầy đủ: [docs/SPEC.md](docs/SPEC.md).
Hướng dẫn cho Claude Code: [CLAUDE.md](CLAUDE.md).

Trạng thái: **Giai đoạn 0** (khung dự án). App Android chỉ có màn hình tự kiểm tra thư viện; app desktop là cửa sổ trống.

## Cấu trúc

| Module | Nội dung |
| --- | --- |
| `shared/` | Kotlin Multiplatform (Android + JVM): mã hoá, định dạng backup, giao thức đồng bộ |
| `androidApp/` | App Android, hai flavor: `full` (có đồng bộ LAN) và `offline` (không có quyền mạng) |
| `desktopApp/` | App Windows (Compose Desktop) |

## Build

Mọi lệnh chạy phía Windows (JDK trong `D:\dev\android-sdk\jbr`). Không cần mở Android Studio hay emulator.

- **APK:** trong VS Code bấm **Ctrl+Shift+B** (chạy `tool/build_apk.ps1`). Script build bản release của cả hai
  flavor, kiểm tra căn trang 16 KB, rồi chép vào `build\apk\`:
  - `privatediary-full-<phiên bản>-<yyyyMMdd-HHmm>.apk`: bản thường dùng
  - `privatediary-offline-<phiên bản>-<yyyyMMdd-HHmm>.apk`: bản không có quyền mạng

  Chép một trong hai file sang điện thoại rồi mở để cài (cài đè được lên bản cũ cùng flavor).
- **Kiểm tra:** `powershell -File tool/check.ps1` (tương đương `./gradlew check`: detekt, Android Lint, unit test,
  kiểm tra quyền trong manifest).
- **App desktop:** `.\gradlew.bat :desktopApp:run`.
- **Test trên điện thoại** (chỉ khi cắm máy qua USB): `.\gradlew.bat :androidApp:connectedFullDebugAndroidTest`.

Lần build đầu cần file `local.properties` (không commit) ở gốc repo:

```properties
sdk.dir=C\:\\Users\\Sammy\\AppData\\Local\\Android\\sdk
```

## Chuỗi cung ứng

- Phiên bản mọi thư viện nằm trong `gradle/libs.versions.toml`.
- Gradle kiểm tra checksum từng thư viện theo `gradle/verification-metadata.xml`. Khi thêm/đổi thư viện, chạy lại:
  `.\gradlew.bat --write-verification-metadata sha256 check :androidApp:assembleFullRelease :androidApp:assembleOfflineRelease`
  rồi xem kỹ phần thay đổi của file đó trước khi commit.
