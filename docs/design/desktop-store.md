# Desktop lên Microsoft Store: tìm hiểu trước khi làm 7c

Soạn 2026-12-17 (Giai đoạn 7, bước 7c, mục 1). Mọi điều dưới đây lấy từ trang chính thức của Microsoft hoặc Oracle, đọc ngày
2026-12-17; ngày trong ngoặc là ngày cập nhật ghi trên trang. Điều nào trang không nói thì ghi "chưa có nguồn", không đoán.
Bảng nguồn ở cuối.

> **Cập nhật 2026-12-18 (chủ dự án): đã tắt Smart App Control trên laptop.** Chủ dự án kiểm trên máy: khi đang Off, nút On vẫn
> chọn được, tức là bật lại được (khớp [S17], khác câu "one-way operation" của [S14]). **Desktop 1.0 phát hành dạng portable
> cho cá nhân** (SPEC 5.6); **Microsoft Store thành tuỳ chọn**, làm khi có tài khoản Partner Center. Phần dưới giữ nguyên làm
> tư liệu cho lúc đó; các quyết định ở mục 8 được thay như ghi ở đó.

## 1. Tài khoản Partner Center cá nhân

- Miễn phí ở luồng đăng ký mới: "there are no registration fees for either account type" [S1]; "The $19 registration fee is
  waived in the new flow" [S2]. Phải bắt đầu từ `https://storedeveloper.microsoft.com`; lối vào khác dẫn sang luồng cũ [S1].
- Xác minh danh tính bằng giấy tờ do nhà nước cấp và ảnh chụp mặt [S2]. Phải dùng tài khoản Microsoft cá nhân; không chuyển
  được từ cá nhân sang công ty [S1].
- **Chưa có nguồn:** tài khoản cá nhân có nộp được gói Win32 dạng MSIX khai báo `runFullTrust` không. Chủ dự án kiểm khi đăng ký.

## 2. Quyền `runFullTrust`

- Là quyền hạn chế (restricted capability); app desktop đóng gói cần khai báo nó [S3].
- App khai báo quyền hạn chế phải giải trình khi nộp: "For each capability, tell us why your app needs to declare the
  capability and how it is used" (trang Submission options) [S4]. Không được duyệt thì bài nộp trượt chứng nhận; đã duyệt thì
  thường giữ cho các bản sau nếu không thêm quyền mới [S3]. Cài thử ngoài Store (sideload) thì không cần duyệt [S3].
- Lời giải trình dự kiến (tiếng Anh, chép vào Partner Center): "Nhật Ký is a desktop (Win32) Java application packaged as MSIX.
  runFullTrust is required to run its launcher and Java runtime. It works fully offline and makes no network connections."

## 3. Hồ sơ nộp bài

- **Chính sách quyền riêng tư:** chính sách Store 10.5.1: "Product types that inherently have access to Personal Information
  must always have privacy policies", với ví dụ "Desktop Bridge and Win32 products" [S5]. Trang tạo bài nộp ghi lỏng hơn
  ("Required if your app collects/transmits personal information") [S6]; làm theo chính sách, tức là có URL chính sách
  (`docs/PRIVACY.md` trên GitHub).
- **Xếp hạng độ tuổi:** trả lời bảng hỏi IARC khi nộp [S5, S6].
- **Ảnh chụp:** ít nhất 1, nên từ 4; PNG, desktop từ 1366 × 768 trở lên, tối đa 10 ảnh [S7]. Chỉ dùng dữ liệu thử.
- **Mô tả:** tối đa 10.000 ký tự văn bản thường [S8]. Bắt buộc: danh mục, thị trường, đối tượng, giá [S6].
- **Phát hành:** chọn "Don't publish this submission until I select Publish now" để tự bấm phát hành sau khi qua chứng nhận [S4].

## 4. Dữ liệu của app khi chạy trong MSIX

- Từ Windows 10 1903, tệp mới ghi vào AppData (gồm `Local`) được "written to a private per-user, per-app location; but merged
  at runtime to appear in the real AppData location" [S9]. App đọc lại ở đường dẫn thường; "Files in the virtualized location
  are visible only to the app" [S10]. Khi gỡ gói, các ghi chuyển hướng này bị xoá [S9]. Đường dẫn thật của nơi lưu: **chưa có
  nguồn** (trang không ghi).
- Tắt ảo hoá (dữ liệu nằm ở `%LOCALAPPDATA%` thật, còn lại sau khi gỡ) cần quyền hạn chế `unvirtualizedResources`
  (`desktop6:FileSystemWriteVirtualization`), hoặc trên Windows 11 khai báo `virtualization:ExcludedDirectories` cho từng thư
  mục trong AppData [S10]. Đổi lại, tệp thấy được với tiến trình khác.
- `PreserveApplicationData` (blog MSIX, 2026-12-01) là tuỳ chọn của API gỡ gói, chỉ giữ kho ApplicationData; ghi chuyển hướng
  vẫn bị xoá [S11]. Không dựa vào nó.
- **Đã quyết (2026-12-17):** giữ ảo hoá mặc định; README và hướng dẫn cảnh báo: gỡ app bản Store là xoá dữ liệu desktop, xuất
  gói hết bản nháp trước khi gỡ. Không xin thêm quyền hạn chế thứ hai. `DataDirectory` không cần đổi đường dẫn; 7d kiểm: thư mục dữ liệu,
  cảnh báo OneDrive, DPAPI, chặn chụp màn hình, DLL trong gói.

## 5. Ký số và Smart App Control: rủi ro chính

- Gói nộp lên Store được Store ký, miễn phí: bảng lựa chọn ký ghi "Signed by the Store on submission" [S12]; trang các cách
  ký: "code signing is free and handled for you automatically" [S27].
- Smart App Control chặn mã chưa ký: "unknown, unsigned code are blocked by default" [S13]; cho chạy mã ký bằng chứng chỉ của CA
  trong Trusted Root Program [S13]. **Không trang nào nói SAC cho chạy app cài từ Store hay gói do Store ký.** Trang kiểm thử
  của SAC còn ghi yêu cầu chữ ký CA tin cậy "also applies when publishing through the Microsoft Store" [S14].
  - Hệ quả có thể xảy ra: gói do Store ký vẫn có thể bị SAC chặn các tệp chưa ký bên trong (`jnidispatch.dll`, `libsodium.dll`,
    DLL của Skiko, launcher của jpackage): chính các tệp đã bị chặn ở bản portable. **Phải thử trên máy bật SAC trước khi công
    khai** (mục 6).
  - Nếu bị chặn, cách Microsoft khuyên là ký từng tệp bằng chứng chỉ tin cậy, ưu tiên Artifact Signing [S15], một dịch vụ trả
    phí: cần chủ dự án quyết, chưa làm gì.
- Gói chưa ký từ CI: chỉ cài được trên Windows 11 bằng `Add-AppxPackage -AllowUnsigned`, Publisher phải có OID đặc biệt
  (`OID.2.25.311729368913984317654407730594956997722=1`), cần quyền admin khi gói có tệp chạy được, và Microsoft dặn không phát
  tán rộng [S16]. Trang không nói gì về SAC; theo [S13] tệp chưa ký sẽ bị chặn, nên gói này không chạy trên laptop đang bật SAC.
- **Bật lại SAC sau khi tắt:** trang cho nhà phát triển ghi "Configuring Smart App Control to Off or On (enforcement) is a
  one-way operation"; cách bật lại bằng registry chỉ "for testing purposes only", làm trong môi trường khôi phục và phải tạm
  tắt BitLocker [S14]. Trang hỗ trợ lại ghi "Recent Windows updates allow Smart App Control to be re‑enabled without requiring
  a clean installation", không nêu bản nào [S17]. Hai nguồn chưa khớp nhau.
  - **Đã quyết (2026-12-17):** không tắt SAC. Kiểm desktop bằng bản Store đã ký, qua nhóm người dùng riêng (mục 6, 8).
    **Thay ngày 2026-12-18:** chủ dự án đã tắt SAC; trên laptop, khi đang Off nút On vẫn chọn được (bật lại được).

## 6. Cài bản Store đã ký để kiểm trước khi công khai

- **Private audience:** "the app will not be discoverable or available to anyone other than people in the group(s) you
  specify", kể cả khi gõ URL trang Store [S18]. Người thử phải dùng liên kết riêng hiện khi chọn Private audience (cũng có ở
  trang App identity), đăng nhập tài khoản Microsoft cá nhân có trong nhóm [S18]. Nhóm khai báo theo email tài khoản Microsoft,
  tối đa 10.000 địa chỉ [S19].
- Bài nộp đầu để Private, sau đó nộp bài mới đổi sang Public được; chiều ngược lại thì không: nộp Public rồi không quay về
  Private được [S18]. Đổi sang Public có thể qua chứng nhận thêm [S18].
- "Make this product available but not discoverable" không phải là riêng tư: "does not prevent it from being found or
  downloaded" [S18]. Không dùng.
- **Package flights:** gửi gói riêng cho nhóm người thử, có qua chứng nhận; chỉ tạo được sau khi đã phát hành một bài nộp;
  dùng được cùng Private audience [S20, S18]. Máy desktop trong nhóm tự nhận bản cập nhật [S20]. Dùng cho các bản sau 1.0.
- Thời gian chứng nhận: **chưa có nguồn**.
- **Kế hoạch:** bài nộp đầu (1.0.0) để Private audience, nhóm chỉ có tài khoản của chủ dự án; cài từ liên kết riêng trên laptop
  đang bật SAC; chạy phần "Desktop — cần ngồi trước laptop" của PENDING-DEVICE; đạt thì nộp bài mới chuyển Public.

## 7. Đóng gói

- jpackage tạo launcher và tệp `<tên app>.cfg` trong thư mục `app/` của bản đóng gói; mục `[JavaOptions]` chứa các
  `--java-options`; macro `$APPDIR` dùng được [S21]. `--win-console` tạo launcher dạng console [S22]; không có cờ này thì
  (suy ra, trang không nói thẳng) là launcher giao diện. Dự kiến: MSIX chạy launcher của jpackage, 6 cờ `-XX:` của bản
  portable chuyển vào `--java-options`, task kiểm tệp `.cfg` như `verifyPortableLauncher`.
- Runner `windows-2025` có Windows SDK 10.0.26100.0 [S23]; trang không ghi có `makeappx.exe`. Đường dẫn thường gặp
  `C:\Program Files (x86)\Windows Kits\10\bin\<bản>\x64\makeappx.exe` [S24]. Workflow tìm `makeappx.exe` và báo lỗi rõ khi
  không thấy. Lệnh: `MakeAppx pack /d <thư mục> /p <tên>.msix`; "Packages built by MakeAppx.exe are not guaranteed to be
  installable" [S24]; ký là việc của Store.

## 8. Quyết định của chủ dự án (2026-12-17)

1. **Không tắt Smart App Control** (thay quyết định C cũ; **đã thay ngày 2026-12-18 bằng mục 4**). Desktop kiểm ở 7d bằng bản 1.0.0 do Store ký, cài từ liên kết
   Private audience, nhóm chỉ có tài khoản của chủ dự án; laptop giữ SAC bật.
2. **Nếu bản Store vẫn bị SAC chặn:** quyết sau khi thử; các lựa chọn ở mục 9, chưa làm gì.
3. **Giữ ảo hoá AppData mặc định**; cảnh báo trong README và hướng dẫn: gỡ app bản Store sẽ xoá dữ liệu desktop, xuất hết bản
   nháp trước. Vẫn áp dụng nếu sau này làm bản Store.
4. **(2026-12-18) Tắt SAC trên laptop; desktop 1.0 là bản portable cho cá nhân.** Laptop giữ Microsoft Defender (bảo vệ thời
   gian thực, bảo vệ từ đám mây) và SmartScreen bật. Buổi kiểm 7d-D chạy trên bản portable 1.0.0 cài bằng `install.ps1`.
   Microsoft Store (MSIX, mục 1–7) là tuỳ chọn, làm khi có tài khoản; khi đó kiểm lại phần MSIX (thư mục dữ liệu ảo hoá,
   DLL trong gói) trên bản Store.

## 9. Nếu bản Store vẫn bị SAC chặn: các lựa chọn còn lại (chưa làm gì)

Bảng phương án đầy đủ hơn (gồm SignPath Foundation, chờ Microsoft đánh giá lại) ở `docs/design/desktop-smart-app-control.md`
mục 4.

| Lựa chọn | Điều kiện, chi phí | Nguồn |
|---|---|---|
| **Tắt SAC trên laptop** (**đã chọn 2026-12-18**; bật lại được trên máy này) | Giảm bảo vệ cho cả máy. Bật lại có thể là một chiều: trang cho nhà phát triển ghi "one-way operation", cách bật lại bằng registry chỉ để thử, làm trong môi trường khôi phục và phải tạm tắt BitLocker; trang hỗ trợ lại ghi các bản cập nhật gần đây cho bật lại được, không nêu bản nào | S14, S17 |
| **Ký trả phí: Azure Artifact Signing** | **Không dùng được:** "Individual developers must be located in the United States or Canada"; Việt Nam không có trong danh sách, kể cả cho tổ chức. Cần thêm gói Azure trả tiền (không nhận gói miễn phí hay dùng thử), tính phí ngay khi tạo tài khoản | S25, S26 |
| **Ký trả phí: chứng chỉ OV/IV của một CA** | Microsoft ghi khoảng 150–300 USD/năm, cho mọi nơi; dùng khi không dùng được Artifact Signing. Ví dụ SSL.com cấp chứng chỉ IV cho cá nhân, 129 USD/năm (gói 1 năm), cần giấy tờ do nhà nước cấp, xác minh 3–5 ngày. Từ 2023-06-01 khoá phải nằm trên thiết bị phần cứng (YubiKey, thêm 379 USD) hoặc dịch vụ ký trên mây (eSigner, thuê bao, ký được từ CI). **Không trang nào nói Việt Nam được hay không**: hỏi CA trước khi mua. Phải ký các tệp bị chặn: `jnidispatch.dll`, `libsodium.dll`, DLL của Skiko, launcher | S27, S28, S29 |
| **Dùng desktop trên máy khác** | Một máy Windows không bật SAC: bản portable hiện có chạy được. Không cần ký; máy đó phải được bảo vệ như laptop (BitLocker, tài khoản riêng) | SPEC 5.6, mục 9.2 |

## Nguồn

| | Trang | Cập nhật |
|---|---|---|
| S1 | https://learn.microsoft.com/en-us/windows/apps/get-started/sign-up | 2026-10-29 |
| S2 | https://learn.microsoft.com/en-us/windows/apps/publish/whats-new-individual-developer | 2026-04-18 |
| S3 | https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/app-capability-declarations | 2026-12-03 |
| S4 | https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/manage-submission-options | 2026-08-17 |
| S5 | https://learn.microsoft.com/en-us/windows/apps/publish/store-policies | bản 7.20, hiệu lực 2026-10-22 |
| S6 | https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/create-app-submission | 2026-08-24 |
| S7 | https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/screenshots-and-images | 2026-08-24 |
| S8 | https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/add-and-edit-store-listing-info | 2026-08-24 |
| S9 | https://learn.microsoft.com/en-us/windows/msix/desktop/desktop-to-uwp-behind-the-scenes | 2026-10-12 |
| S10 | https://learn.microsoft.com/en-us/windows/msix/desktop/flexible-virtualization | 2026-01-28 |
| S11 | https://devblogs.microsoft.com/insidemsix/preserveapplicationdata-msix-package-removal/ | 2026-12-01 |
| S12 | https://learn.microsoft.com/en-us/windows/msix/package/signing-package-overview | 2026-10-12 |
| S13 | https://learn.microsoft.com/en-us/windows/apps/develop/smart-app-control/overview | 2026-10-06 |
| S14 | https://learn.microsoft.com/en-us/windows/apps/develop/smart-app-control/test-your-app-with-smart-app-control | 2026-09-21 |
| S15 | https://learn.microsoft.com/en-us/windows/apps/develop/smart-app-control/code-signing-for-smart-app-control | 2026-09-28 |
| S16 | https://learn.microsoft.com/en-us/windows/msix/package/unsigned-package | 2026-04-15 |
| S17 | https://support.microsoft.com/en-us/topic/what-is-smart-app-control-285ea03d-fa88-4d56-882e-6698afdb7003 | không ghi |
| S18 | https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/visibility-options | 2026-08-28 |
| S19 | https://learn.microsoft.com/en-us/windows/apps/publish/create-customer-groups | 2025-08-21 |
| S20 | https://learn.microsoft.com/en-us/windows/apps/publish/package-flights | 2026-08-24 |
| S21 | https://docs.oracle.com/en/java/javase/25/jpackage/support-application-features.html | không ghi |
| S22 | https://docs.oracle.com/en/java/javase/25/docs/specs/man/jpackage.html | không ghi |
| S23 | https://github.com/actions/runner-images/blob/main/images/windows/Windows2025-Readme.md | image 20261207.357.1 |
| S24 | https://learn.microsoft.com/en-us/windows/msix/package/create-app-package-with-makeappx-tool | 2025-06-10 |
| S25 | https://learn.microsoft.com/azure/artifact-signing/quickstart | 2026-11-20 |
| S26 | https://learn.microsoft.com/azure/artifact-signing/faq | 2026-11-20 |
| S27 | https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options | 2026-11-10 |
| S28 | https://www.ssl.com/faqs/which-code-signing-certificate-do-i-need-ev-ov/ | 2026-08-25 |
| S29 | https://www.ssl.com/products/software-integrity/code-signing/iv/ | không ghi |
