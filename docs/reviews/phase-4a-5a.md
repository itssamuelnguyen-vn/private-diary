# Review bảo mật: Giai đoạn 4a (`.pdbak`) và 5a (`.pdpkg`) cùng lớp vỏ dùng chung

- Commit được review (trên `main` = `4fcc7f7`):
  - `5e6f1ee` feat(backup): add the .pdbak backup file format (4a)
  - `8ec6c0d` refactor(container): extract the encrypted envelope shared with .pdpkg (5a)
  - `58276f2` feat(package): add .pdpkg transfer package writer and reader (5a)
- Ngày: 2026-12-04
- Tham chiếu: `docs/SPEC.md` mục 1.3, 5.3, 5.4, 6.1, 6.2, 6.7, 7.1, 7.2, 7.4, 10.1 (nhóm Backup); `CLAUDE.md`; `CONVENTION.md`;
  `docs/reviews/phase-1a.md` (lõi mã hoá đã review, không review lại ở đây).
- Phạm vi: `shared/container/**`, `shared/backup/**`, `shared/transfer/**`, các model `shared/model/Backup*`, `OutboxItem`,
  `Package*`, toàn bộ test của chúng, ba golden file và phần Gradle sinh golden / chạy test bộ nhớ.
- Review này **không sửa file code nào**.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `S/` | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/` |
| `M/` | `shared/src/commonMain/kotlin/app/privatediary/shared/model/` |
| `T/` | `shared/src/jvmTest/kotlin/app/privatediary/shared/` |

## Lần chạy kiểm tra

- `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat check :shared:jvmTest --rerun"`: **BUILD SUCCESSFUL**.
  `:shared:jvmTest` chạy thật (không UP-TO-DATE): 31 lớp, **187 test, 0 lỗi, 0 bỏ qua**. Trong phạm vi review: 6 lớp
  backup (31 test) và 7 lớp package (50 test), timestamp XML của lượt chạy này.
- `jvmBackupMemoryTest` bị Gradle coi là UP-TO-DATE trong lệnh trên, nên chạy lại riêng bằng
  `gradlew.bat :shared:jvmBackupMemoryTest --rerun` (heap 128 MiB): **3 test, 0 lỗi**.
- Hành vi của `java.util.zip.ZipInputStream` trên JBR (`D:\dev\android-sdk\jbr`) được thử bằng một chương trình Java nhỏ
  ngoài repo (không commit): tên entry UTF-8 hỏng → `ZipException` ở `getNextEntry`; dữ liệu deflate hỏng, sai CRC →
  `ZipException` ở `read()`; ZIP bị cắt giữa entry → `EOFException` ở `read()` (dùng cho phát hiện #4).

## Phát hiện

Không có phát hiện mức Cao: định dạng, AD, bọc khoá, hai lượt đọc và các giới hạn chống file độc đều đúng SPEC (xem
phần cuối). Các phát hiện dưới đây chủ yếu là lỗ hổng ở hợp đồng API mà giai đoạn 4b/5b sẽ dựa vào.

| # | Mức độ | file:dòng | Mô tả | Kịch bản tấn công / hậu quả | Cách sửa đề xuất |
|---|---|---|---|---|---|
| 1 | Trung bình | `S/transfer/PackageReader.kt:54-66`, `S/transfer/PackageSummary.kt:7-14`, `S/transfer/PackageSink.kt:15-30` | SPEC 5.4 lấy việc **bắt buộc xem trước danh sách bài** làm biện pháp giảm thiểu cho giới hạn "sealed box không xác thực bên gửi". Nhưng `verify` chỉ trả `PackageSummary` (số bài, số ảnh, khoảng ngày, `deviceId`), không có tiêu đề hay danh sách bài. Cách duy nhất lấy nội dung bài là `read()`, mà `read()` đẩy bài vào sink **trước** khi gặp `TAG_FINAL` và tự gọi `commit()` ở cuối lượt, tức là trước khi người dùng kịp bấm xác nhận. | Giai đoạn 5b buộc phải chọn một trong hai cách sai: (a) hiện cho người dùng xem dữ liệu chưa xác thực xong (lấy từ sink trước `commit`), vi phạm SPEC 6.7 "dùng dữ liệu chưa xác thực xong"; hoặc (b) cho `read()` commit rồi mới hỏi, khiến bước xác nhận vô nghĩa. Khi đó gói giả (ai có khoá công khai của điện thoại đều tạo được) vào thẳng nhật ký. | Cho `verify` thu một bản xem trước có giới hạn (ví dụ `item_id`, `entry_date`, tiêu đề cắt ngắn, số tag, số ảnh; tổng dung lượng có trần) giữ trong RAM và **chỉ trả về sau `TAG_FINAL`, không byte thừa và mọi kiểm tra đạt**, nằm trong `VerifiedPackage`. Ghi vào SPEC 5.4: danh sách xác nhận lấy từ lượt 1; `read()` chỉ chạy sau khi người dùng bấm xác nhận. Thêm test: gói bị cắt thì `verify` ném lỗi và không có bản xem trước nào lọt ra. |
| 2 | Trung bình | `S/backup/BackupReader.kt:132-179` (nhất là `onEntries` 168-179, `onManifest` 149-166) | Reader `.pdbak` không kiểm tra nội dung, chỉ kiểm tra tên file, id ảnh trong manifest, kích thước/SHA-256 và `counts`. Không kiểm tra: `id` của bài, tag, mẫu bài và `entry_id` của ảnh có phải UUID chữ thường không; trùng `id` (bài, tag) hay trùng tên tag (SPEC 3.2: `UNIQUE COLLATE NOCASE`); `entry_date` có phải ngày có thật; `mood` 1–5; `origin` thuộc `android/desktop/import`; `tag_ids`/`attachment_ids` của bài có trong `tags.json`/manifest và khớp `entry_id`; `kind`/`mime` của ảnh, định dạng `sha256`, `size ≥ 0`. `firstDate`/`lastDate` của bản tóm tắt so sánh chuỗi thô (dòng 175-176). | "Kiểm tra file backup" (SPEC 7.4) báo hợp lệ cho một file mà lúc khôi phục (4b) Room sẽ từ chối vì vi phạm ràng buộc, hoặc tệ hơn là ghi được dữ liệu sai vào CSDL (mood 9, ngày `2026-02-31`, ảnh `text/html`, ảnh của bài không tồn tại). Bản tóm tắt hiện khoảng ngày vô nghĩa (ví dụ `lastDate = "zzzz"`). Người dùng tin vào kết quả kiểm tra rồi xoá dữ liệu trên máy cũ. | Tạo `BackupRules` dùng chung cho writer và reader như `PackageRules` (UUID, ngày thật bằng `LocalDate`, mood, origin, tag không trùng theo NFC + không phân biệt hoa thường, liên kết bài ↔ tag ↔ ảnh, mime `image/jpeg`/`image/webp`, kind `image`, định dạng sha256). Thêm test cho từng luật, cả ở reader lẫn writer. |
| 3 | Trung bình | `M/BackupModel.kt:50`, `S/backup/BackupWriter.kt:39`, `S/backup/BackupReader.kt:143-144` | SPEC 7.1: `settings.json` "chỉ các cài đặt hiển thị/viết; KHÔNG có khoá, KHÔNG có thiết bị đã ghép đôi". `BackupSettings` là `Map<String, String>` tự do; cả writer lẫn reader nhận mọi khoá, mọi giá trị, không có danh sách cho phép. | (a) Nếu nguồn ở 4b lỡ đổ cả `settings_secure` (SPEC 6.2, 7.3: ở đó có `KEK_pass`, `KEK_rec`, khoá bí mật X25519), những khoá đó sẽ âm thầm vào **mọi** backup, ngược với SPEC 7.1. (b) Khôi phục một backup do người khác tạo có thể ghi khoá tuỳ ý vào cài đặt của điện thoại (ví dụ `biometric_enabled`, `failed_attempts`, `lock_timeout_sec`, cài đặt backup tự động) nếu sink ghi thẳng map vào cài đặt. | Định nghĩa danh sách khoá cho phép (kèm định dạng giá trị) trong `shared`. Writer ném lỗi khi gặp khoá ngoài danh sách; reader từ chối (hoặc bỏ qua có ghi nhận) khoá lạ. Test: writer từ chối khoá `kek_pass`/khoá lạ; reader từ chối `settings.json` có khoá lạ. |
| 4 | Thấp | `S/backup/BackupReader.kt:84-92`, `S/transfer/PackageReader.kt:93-100` (cùng các lời gọi `readBounded`/`LineReader` đọc từ `zip`) | Chỉ `zip.nextEntry` được bọc để đổi `ZipException` thành `BadArchive`. `ZipException` ("invalid entry CRC", "invalid entry size") và `EOFException` ("Unexpected end of ZLIB input stream") ném ra từ `zip.read()` **bên trong** một entry thoát ra dưới dạng `IOException` thô (đã thử thực tế trên JBR). KDoc của `PackageReader.verify` hứa chỉ ném `PackageException`. | Người biết mật khẩu backup, hay với gói `device` thì **bất kỳ ai có khoá công khai của điện thoại**, tạo được luồng đã xác thực chứa deflate hỏng. Màn hình 4b/5b chỉ bắt `BackupException`/`PackageException` sẽ crash. Không ảnh hưởng toàn vẹn dữ liệu (lượt 2 vẫn `abort`). | Bọc toàn bộ vòng đọc archive: `ZipException`/`EOFException` phát sinh từ lớp ZIP → `BadArchive`/`Corrupted` (giữ `cause`). Cần phân biệt với lỗi I/O thật của nguồn, ví dụ bọc `input` để đánh dấu lỗi I/O gốc. Test với deflate hỏng, sai CRC, ZIP bị cắt giữa entry. |
| 5 | Thấp | `S/backup/BackupReader.kt:190-192`, `S/transfer/PackageReader.kt:176-178`; KDoc `S/backup/BackupApi.kt:46-47`, `S/transfer/PackageSink.kt:22-23` | Sink nhận `ByteArrayInputStream` bọc chính mảng `bytes`, và mảng này bị `wipe()` ngay khi `attachment()` trả về. KDoc không nói sink phải đọc hết luồng trước khi trả về. | Một sink 4b/5b giữ luồng lại để chỉ ghi ảnh sau `commit` (cách làm tự nhiên với dữ liệu "tạm") sẽ đọc toàn số 0: mọi ảnh bị thay bằng số 0 một cách âm thầm, trong khi SHA-256 đã được kiểm là khớp. Mất dữ liệu ảnh. | Ghi rõ trong KDoc của cả hai sink: "phải đọc hết `data` trước khi trả về; sau đó bộ đệm bị xoá". Có thể thêm cách phòng thủ: trả về luồng tự báo lỗi nếu bị đọc sau khi `attachment()` đã trả về. Thêm test cho hợp đồng này. |
| 6 | Thấp | `S/transfer/PackageSummary.kt:13` (`deviceId`), `S/transfer/PackageReader.kt:195-198`; `M/OutboxItem.kt` (`itemId`) | `device_id` trong manifest và `item_id` hoàn toàn do bên gửi chọn. Với gói `device`, ai có khoá công khai của điện thoại cũng ghi được `device_id` của laptop đã ghép đôi. SPEC 5.4 đã ghi giới hạn "không xác thực bên gửi" (xác nhận: có ghi), nhưng chưa nói `deviceId` trông giống danh tính người gửi, cũng chưa nói nhập gói xử lý thế nào khi `item_id` đã có trên máy. | Kẻ tấn công gửi gói qua Telegram/USB với `device_id` của laptop thật: màn hình xác nhận hiện "từ laptop của bạn", người dùng tin và nhập. Nếu 5b nhập kiểu upsert theo `item_id` = `entries.id`, người nào biết id của một bài sẽ **ghi đè** được bài đó. | KDoc của `PackageSummary.deviceId`: "nhãn do bên gửi tự khai, chưa xác thực". Bổ sung SPEC 5.4: giao diện không được trình bày `device_id` như bằng chứng về người gửi; nhập gói chỉ **thêm mới** (bỏ qua `item_id` đã tồn tại, không bao giờ ghi đè) cho tới khi chuyển sang `crypto_box` ở giai đoạn 6. |
| 7 | Thấp | `S/transfer/PackageArchive.kt:101`, `:108` | Luật tên tag chỉ chặn loại `Cc` (ký tự điều khiển C0/C1). Ký tự định dạng `Cf` (U+200B–U+200F, U+202A–U+202E đảo chiều bidi, U+2066–U+2069, U+FEFF) và `Zl`/`Zp` (U+2028/U+2029) vẫn qua. Khi gộp tag, khoá so sánh là `NFC(name).lowercase(Locale.ROOT)`, nhưng tên lưu lại giữ nguyên dạng gốc (có thể là NFD, test `keeps Vietnamese tag names…` xác nhận điều này). Trong khi đó SPEC 3.2 `tags.name … COLLATE NOCASE` chỉ gộp chữ hoa/thường ASCII. | Tag `"Gia đình\u200B"` khác `"Gia đình"` nhưng trông giống hệt; tag có U+202E hiển thị đảo ngược. Trên điện thoại (5b), nếu khớp tag bằng SQL `NOCASE` thì `"Đà Lạt"`/`"đà lạt"` và bản NFC/NFD bị coi là khác nhau, sinh ra tag trùng nhau. | Từ chối thêm `Cf`, `Zl`, `Zp` (hoặc mọi ký tự không in được). Quyết định trong SPEC 5.4: lưu tên tag dạng NFC, hoặc 5b khớp tag bằng đúng hàm khoá dùng chung (NFC + chuyển chữ thường) thay vì `COLLATE NOCASE`. Thêm test cho U+200B và U+202E. |
| 8 | Thấp | `S/transfer/PackageArchive.kt:65-74`, `:81-86`; `.pdbak`: không có kiểm tra nào | Không kiểm tra miền giá trị: `width`/`height` (null hoặc 1…cận trên), `position ≥ 0`, `created_at`/`updated_at`, `tz_offset_min` (±1080 phút). | Gói có `width = 0` hoặc `height = Int.MAX_VALUE` đi thẳng tới phần giao diện 5b (tính tỉ lệ khung ảnh): chia cho 0, bố cục khổng lồ, crash. `tz_offset_min` vô lý làm sai ngày hiển thị. | Thêm miền giá trị vào `PackageRules` (và `BackupRules` ở #2), hoặc ghi trong SPEC rằng điện thoại tự lấy kích thước bằng cách giải mã ảnh khi nhập và bỏ qua giá trị khai báo. |
| 9 | Thấp | `S/backup/BackupHeader.kt:151-176`, `S/transfer/PackageHeader.kt:155-171` | Sửa `salt`, `ops`/`mem` (vẫn trong giới hạn), `nonce` hoặc `ct` của mục bọc khiến KEK hoặc phép mở bọc sai, nên lỗi báo là `WrongPassword`/`WrongRecoveryKey`, không phải `Corrupted`. AD của mục bọc chỉ là nhãn (`pd-backup-v1|pass`, `PDPK|1|pass`); việc header là AD của chunk đầu chỉ được kiểm **sau** khi mở bọc thành công. | T6: nơi lưu trữ sửa 1 byte trong `salt`. Người dùng gõ đúng mật khẩu nhưng app báo "sai mật khẩu" (với `.pdbak` thì cả recovery key cũng "sai" nếu hai mục bọc đều bị sửa). Họ nghĩ mình quên mật khẩu, hoặc bỏ đi một backup có thể cứu được. Không ảnh hưởng tính bí mật; SPEC 10.1 "từ chối" vẫn đạt. | Trước mắt: thông báo giao diện "Sai mật khẩu hoặc file đã bị sửa". Ở phiên bản định dạng sau (BREAKING CHANGE, golden mới): đưa giá trị băm của header (bỏ phần `ct` đang bọc) vào AD của mục bọc, để header bị sửa báo `Corrupted`. |
| 10 | Thấp | `S/container/EncryptedContainer.kt:76` | Mọi `version` khác 1, kể cả 0, đều báo `NewerVersion` ("File from a newer version of the app"). | File hỏng có version 0 khiến người dùng được khuyên cập nhật app, một việc vô ích. | Version < 1 → `notThisFormat()`/`corrupted`; chỉ version > 1 mới là `newerVersion`. Thêm test version 0. |
| 11 | Thấp | `S/transfer/PackageHeader.kt:38-43`, `:59-62`, `:77-93` | Header `.pdpkg` chấp nhận `null` tường minh cho trường của cách bọc kia (`{"wrap":"device","wrap_device":{…},"kdf":null,"wrap_pass":null}`), vì trường nullable nhận `null`. SPEC 5.4: "Header chỉ có các trường của cách bọc đã chọn; trường … của cách bọc kia … bị từ chối". | Header là AD nên kẻ thứ ba không sửa được. Đây chỉ là chỗ lỏng hơn SPEC: một writer khác (desktop bản sau) có thể tạo header mà SPEC coi là sai, nhưng reader vẫn nhận. | Parse thành `JsonObject` và kiểm đúng tập khoá theo `wrap` trước khi decode. Thêm test với `"kdf":null`. |
| 12 | Thấp | (a) `S/container/EncryptedContainer.kt:101-157`, `S/backup/BackupWriter.kt:91-95`, `S/transfer/PackageWriter.kt:86-89`; (b) `S/container/ArchiveIo.kt:53-66`, `:101`; `S/backup/BackupReader.kt:150`, `:210-214`; `S/transfer/PackageReader.kt:146`; (c) `zip` trong hai reader và hai writer | Vệ sinh bộ nhớ (SPEC 6.6) còn hở: (a) khi `payload` ném lỗi, `EncryptingOutputStream` không bao giờ `finish()`/đóng, nên trạng thái secretstream (chứa khoá dẫn xuất từ BK/PK) và tới 64 KiB bản rõ trong bộ đệm không được xoá; (b) `readBounded` không xoá block đang đọc dở khi gặp `IOException`; mảng trả về cho `manifest`/`tags`/`templates`/`settings` không bao giờ bị xoá; bộ đệm dòng của `LineReader` cũng không; (c) `ZipInputStream`/`ZipOutputStream` không bao giờ đóng, nên cửa sổ bản rõ trong bộ nhớ native của `Inflater`/`Deflater` chỉ được giải phóng khi GC chạy. | Chỉ liên quan T8 (đọc RAM, ngoài phạm vi), nhưng SPEC 6.6 yêu cầu xoá "ngay khi không dùng". Trường hợp (c) còn giữ bộ nhớ native qua nhiều lần kiểm tra backup trên Android. | `try/finally` trong `writePayload`: luôn đóng bộ mã hoá (thêm `close()` xoá trạng thái và bộ đệm). `readBounded` xoá `block` trong `finally`. Các reader xoá `bytes` sau khi decode. Đóng `zip` (hoặc `end()` inflater/deflater) bằng `use`, đồng thời đảm bảo việc đóng không làm hỏng bước `drain`. |
| 13 | Thấp | `S/backup/BackupReader.kt:26`; `S/backup/BackupApi.kt:55-76`; `S/transfer/PackageSecret.kt:13-16`; `S/transfer/PackageWrap.kt:12`; `S/backup/BackupHeader.kt:114-116`, `:149` | CONVENTION §3.3: mọi lớp giữ bí mật PHẢI che `toString()`. `BackupKey`, `BackupWrapKeys.FromPassword/FromKeks`, `BackupSecret.*`, `PackageSecret.*`, `PackageWrap.TransferPassword` không override (riêng `PackageKey` đã làm đúng). `private data class PassKek` là `data class` chứa KEK. KDoc của `recoveryKek()` không ghi "caller must wipe"; `BackupWrapKeys` không nói ai xoá `passKek`/`recoveryKek`; `BackupReader.verify/read` không có KDoc về lỗi ném ra và việc đóng `BackupKey` (CONVENTION §3.2). | Hiện tại không lộ gì: `Object.toString` chỉ in mã băm, và `ByteArray.toString` của `PassKek` cũng chỉ in mã băm. Rủi ro nằm ở bản sau: thêm trường kiểu `String`, hoặc đổi sang `data class`, là lộ khoá qua log hay thông báo crash. Thiếu KDoc làm 4b dễ quên xoá KEK_rec. (4a được viết trước khi có CONVENTION.) | Override `toString()` = `"BackupKey(***)"` v.v.; đổi `PassKek` thành class thường (hoặc bỏ hẳn). Bổ sung KDoc về quyền sở hữu khoá và các lỗi ném ra. Cân nhắc cho `Verified`/`VerifiedPackage` implement `AutoCloseable`. |
| 14 | Thấp | `S/backup/BackupReader.kt:124-146`, `S/transfer/PackageReader.kt:131-142` | Sau `manifest.json`, thứ tự các file là tuỳ ý: `entries.jsonl` có thể đứng trước `tags.json`, ảnh có thể đứng trước `entries.jsonl`/`items.jsonl`. Writer luôn ghi theo thứ tự manifest → tag → mẫu → cài đặt → bài → ảnh. | Sink Room ở 4b/5b có khoá ngoại (SPEC 3.2: `entry_tags → tags`, `attachments → entries`) sẽ lỗi ở lượt 2 với một file mà lượt 1 đã báo hợp lệ, trừ khi sink tự hoãn kiểm khoá ngoại. | Bắt buộc đúng thứ tự writer ghi, hoặc ghi rõ trong KDoc của sink rằng dữ liệu đến theo thứ tự bất kỳ và khoá ngoại phải được hoãn (`PRAGMA defer_foreign_keys`). Thêm test cho thứ tự đảo. |
| 15 | Thấp | `S/transfer/PackageWrap.kt:18`, `S/transfer/PackageSecret.kt:16`; SPEC 5.4, 6.2 | Gói `device` dùng cặp khoá X25519 của điện thoại. Theo SPEC 6.2, cặp khoá này cũng là khoá tĩnh Noise dùng cho đồng bộ (mục 8). Cùng một khoá dùng trong hai giao thức (DH của Noise XX và `crypto_box_seal`). SPEC không nói rõ là một khoá hay hai. | Hiện chưa có tấn công thực tế nào được biết với X25519 (scalar được clamp, libsodium từ chối điểm bậc thấp), nhưng dùng chéo một khoá cho hai giao thức không phải cách làm khuyến nghị: lỗi ở một bên có thể ảnh hưởng bên kia. | Quyết định trong SPEC 5.4/6.2: dùng một cặp khoá box riêng trong `settings_secure` (khoá công khai trao qua bước ghép đôi), hoặc ghi rõ việc chấp nhận dùng chung kèm lý do. |
| 16 | Thấp | `S/transfer/PackageHeader.kt:110-114` | Header `.pdpkg` chấp nhận `mem` tới 1 GiB (cận trên SPEC 6.1), trong khi desktop luôn ghi 256 MiB. | Gói độc với `mem = 1 GiB`, `ops = 10` làm điện thoại cố cấp phát 1 GiB cho Argon2id: bị hệ điều hành giết hoặc treo lâu (DoS trên một file người dùng tự chọn mở). | Đặt cận trên riêng cho `.pdpkg` (ví dụ ≤ 256 MiB) trong SPEC 5.4 và trong code, kiểm trước KDF như hiện nay. |
| 17 | Thấp | Test: `T/backup/BackupZipTest.kt`, `T/backup/BackupHeaderTest.kt`, `T/backup/BackupTamperTest.kt`, `T/transfer/*` | Thiếu test cho: `.pdbak` lệch `counts` của bài/tag/mẫu (`BackupReader.kt:202-204` chưa test nhánh nào); giới hạn `manifest.json` 64 MiB và `entries.jsonl` 2 GiB của `.pdbak` (chỉ `.pdpkg` có); header đúng 64 KiB vẫn được nhận (biên); version 0; lỗi ZIP bên trong entry (#4); hợp đồng sink (#5); byte thừa sau `TAG_FINAL` ở **lượt 2** (chỉ test ở lượt 1); `.pdbak` có id ảnh trùng trong manifest; manifest `format` lạ (cả hai định dạng); tag chứa `Cf` (#7); `"kdf":null` (#11). | Các nhánh kiểm tra đó đúng khi đọc code, nhưng không có gì chặn hồi quy. | Thêm các test trên, mỗi test assert đúng loại lỗi. |
| 18 | Thấp | `T/transfer/PackageZipTest.kt:119-140`; `T/backup/BackupZipTest.kt:168-188`; `T/transfer/PackageZipTest.kt:87-117`; `T/backup/BackupCredentialTest.kt:23-29`; `S/backup/BackupReader.kt:125-126`, `S/transfer/PackageReader.kt:132-133` | Test yếu hoặc tên gây hiểu lầm: (a) `rejects a 33 MiB attachment while reading` với `declared = 33 MiB` bị chặn ngay ở bước kiểm manifest (`PackageArchive.kt:73`), không phải "while reading", nên nửa vòng lặp không test đúng điều tên test nói; (b) `TooLarge` không có trường `what`, nên các test giới hạn không phân biệt được giới hạn nào đã bật; (c) `wrongCheckGroupIsATypoBeforeAnyKeyDerivation` chỉ gọi `RecoveryKey.parse`, không đụng tới backup, cũng không đếm số lần chạy KDF; (d) nhánh `seen.size < maxFiles` không bao giờ chạy được (ảnh phải có trong manifest, mà manifest đã bị giới hạn), và test `maxAttachments = 1` thực ra chạm vào kiểm tra của manifest. | Tạo cảm giác đã được bảo vệ. Ví dụ: nếu giới hạn 32 MiB đang đọc bị hỏng ở `.pdpkg` thì nhánh `declared = 1000` vẫn bắt được, nhưng nếu ai đó bỏ kiểm tra `info.size` trong manifest thì không test nào phát hiện. | Thêm `val what` (hoặc lớp con) vào `TooLarge`, assert đúng giá trị. Tách test 33 MiB thành hai test có tên đúng. Đổi tên hoặc chuyển test check group sang chỗ test crypto, hoặc test qua `verifyWith` kèm `CountingSodium`. Xoá nhánh chết hoặc ghi chú nó là lớp phòng thủ thừa. |
| 19 | Thấp | `T/backup/BackupGoldenTest.kt:67-71` | CONVENTION §3.5: fixture có mật khẩu/khoá viết cứng PHẢI có chú thích `// TEST FIXTURE ONLY — not a real secret`. `PASSWORD` và recovery key (byte 0..31) của golden `.pdbak` chỉ có KDoc "PUBLIC TEST FIXTURE" (`PackageGoldenTest` đã làm đúng). 4a được viết trước khi có CONVENTION. | Chỉ là quy ước: công cụ quét bí mật hoặc người review có thể báo nhầm hoặc bỏ sót. | Thêm đúng dòng chú thích. Không đổi giá trị nào (golden file bất biến). |

### Độ phủ SPEC 10.1 (các nhóm thuộc phạm vi)

| Dòng SPEC 10.1 | Test |
|---|---|
| Argon2id: tham số dưới ngưỡng / quá lớn trong header → từ chối trước KDF | `BackupHeaderTest.argon2ParametersOutOfRangeAreRejectedBeforeTheKdf`, `PackageHeaderTest.rejects out-of-range Argon2id parameters before running the KDF` (đếm bằng `CountingSodium`, 4 trường hợp mỗi định dạng) |
| Secretstream: bỏ chunk cuối; đảo thứ tự; nhân đôi | `BackupTamperTest.lastChunkDropped/chunksSwapped/chunkDuplicated`; `PackageTamperTest` (thêm bị cắt giữa chunk, byte thừa sau `TAG_FINAL`) |
| Backup: tạo → mở bằng mật khẩu; tạo → mở bằng recovery key; đúng SHA-256 ảnh | `BackupRoundTripTest.openWithThePassword`, `openWithTheRecoveryKeyTypedLowercaseWithDashes` (so từng byte và SHA-256) |
| Backup: golden `fixtures/backup-v1.pdbak` | `BackupGoldenTest.formatVersion1StaysReadable` (cả mật khẩu và recovery key, so toàn bộ nội dung) |
| Backup: sửa 1 byte trong header JSON → từ chối | `BackupTamperTest.oneByteOfTheHeaderJson` (`Corrupted`); `PackageTamperTest.rejects a modified header JSON` (cả `pass` và `device`) |

Mọi dòng thuộc nhóm Backup, Argon2id và Secretstream (áp vào lớp vỏ) đều có test. Phần còn thiếu nằm ở #17.

## Những gì đã kiểm tra và thấy ĐÚNG

1. **Lớp vỏ (SPEC 7.2, 5.4):** `magic` 4 B (`PDBK`/`PDPK`) | `version` u16 big-endian = 1 | `hdr_len` u32 big-endian |
   header JSON | secretstream header 24 B | các chunk ≤ 64 KiB + 17 B, chunk cuối `TAG_FINAL`. Toàn bộ phần đầu (magic …
   header JSON) là AD của **chunk đầu tiên** và chỉ chunk đó (`EncryptedContainer.kt:49-58`, `166-219`). Writer cắt
   chunk đúng 64 KiB, chunk cuối có thể rỗng. Refactor `8ec6c0d` không đổi hành vi: diff chỉ thêm tham số
   `ContainerErrors`, test chỉ đổi import, golden `.pdbak` giữ nguyên.
2. **Header `.pdbak`:** đúng 4 trường `created_at`, `kdf`, `wrap_pass`, `wrap_recovery`. Trường lạ và `null` bị từ chối
   (`ignoreUnknownKeys = false`, mọi trường bắt buộc). `alg` phải là `argon2id13`. `salt` 16 B, `nonce` 24 B, `ct` 48 B
   được kiểm sau khi giải Base64. AD bọc là `pd-backup-v1|pass` / `pd-backup-v1|recovery`. KEK_rec =
   `kdf(recovery key, 1, "pdrecov_")`, đúng khoá của keyfile (SPEC 7.3).
3. **Header `.pdpkg`:** `wrap` ∈ {`pass`, `device`}. Trường lạ bị từ chối; trường của cách bọc kia (có giá trị) bị từ
   chối; thiếu trường bị từ chối (ngoại lệ `null` tường minh, xem #11). `pass`: AD `PDPK|1|pass`, `salt` 16, `nonce` 24,
   `ct` 48. `device`: `ct` đúng 80 B. Header không chứa số bài, ngày, tên thiết bị hay khoá công khai (có test).
   Dùng sai loại bí mật bị từ chối bằng `WrongSecretKind` **trước** mọi KDF (test đếm số lần gọi Argon2id = 0).
4. **Header ≤ 64 KiB, kiểm trước khi đọc:** `hdr_len` được so với giới hạn trước khi cấp phát hay đọc. `version` được
   kiểm trước `hdr_len`. Magic sai → `NotABackup`/`NotAPackage`; hai định dạng không bao giờ mở lẫn nhau (có test).
5. **Tham số Argon2id từ file:** `KdfParams.of` (ops ∈ [2, 10], mem ∈ [32 MiB, 1 GiB]) chạy trong lúc decode header, trước
   mọi KDF, ở cả hai định dạng. `Argon2id.deriveKey` kiểm lại lần nữa.
6. **NFC ở mọi đường:** bốn lối vào mật khẩu (`BackupSecret.WithPassword`, `BackupWrapKeys.FromPassword`,
   `PackageWrap.TransferPassword`, `PackageSecret.TransferPassword`) đều nhận kiểu `Password`. Kiểu này có constructor
   `internal`, lối tạo công khai duy nhất là `Password.fromChars` (NFC, không trim). Có test mật khẩu dựng sẵn và tổ hợp
   mở được cùng file, ở cả hai định dạng. `FromKeks` nhận KEK đã dẫn xuất qua đường keyfile, vốn cũng dùng `Password`.
7. **Bọc khoá và số ngẫu nhiên:** BK/PK 32 B mới cho mỗi file (`randombytes_buf`). Salt mới cho mỗi backup thủ công và
   mỗi gói (có test hai gói khác salt và khác secretstream header). Nonce AEAD ngẫu nhiên bên trong `Aead.seal`, không có
   API nhận nonce từ ngoài. Không có khoá, salt hay nonce viết cứng trong code chính.
8. **Kiểu bọc `device`:** `crypto_box_seal(PK, pk_phone)`, mở bằng `crypto_box_seal_open` với cặp khoá điện thoại.
   Khoá của máy khác → `NotForThisDevice` (có test). Khoá công khai bậc thấp hoặc sai độ dài bị từ chối khi ghi (có test).
   Đổi `wrap` trong header → `MalformedHeader` (có test). Thay cả header bằng header hợp lệ của gói khác → chunk đầu
   không xác thực được → `Corrupted` (có test). Không có đường nào mở được gói bằng sai khoá, hay đổi kiểu bọc mà không
   bị phát hiện. Giới hạn "không xác thực bên gửi" **đã được ghi** trong SPEC 5.4 ("Giới hạn đã biết"), trong KDoc
   `PackageWrap.ToDevice`, `SealedBox` và trong commit message (xem #1 và #6 về những gì 5b cần thêm).
9. **Hai lượt thật sự tách rời:** `verify` không gọi sink. `read` cần một `BackupKey`/`PackageKey` mà chỉ `verify` thành
   công mới tạo được (constructor `internal`). `read` so khớp từng byte phần đầu với lượt 1, chạy lại mọi kiểm tra, và chỉ
   `commit` sau khi archive đọc xong, `drain` tới `TAG_FINAL` và hết input. Mọi `Throwable` → `abort` rồi ném lại. Có test
   lượt 2 gặp file bị cắt hoặc file khác: không commit, có abort. Dữ liệu tới sink trước `TAG_FINAL` là thiết kế đã ghi
   trong KDoc của sink và SPEC 7.2 (xem #1 về bản xem trước).
10. **File bị cắt / đảo / nhân đôi / rác phía sau:** thiếu chunk cuối → "Truncated: no final chunk"; chunk bị sửa, đảo hay
    nhân đôi → lỗi xác thực; byte sau chunk `TAG_FINAL` → `Corrupted`; `TAG_PUSH`/`REKEY` bị từ chối (lõi 1a). Phần
    central directory của ZIP cũng được đọc hết và xác thực (`drain`).
11. **Không ghi bản rõ ra đĩa:** code chính không có `File`, file tạm hay cache. ZIP được tạo và đọc hoàn toàn trong luồng.
    Chỉ có test bộ nhớ ghi file **đã mã hoá** ra một file tạm.
12. **Không nạp cả file vào RAM:** mỗi ảnh ≤ 32 MiB, đếm trên số byte thật sự đọc được (`readBounded`, không dùng kích
    thước khai báo); mỗi dòng JSON ≤ 16 MiB; bài/item đọc theo dòng. Đã chứng minh 300 MB ảnh chạy qua heap 128 MiB
    (`jvmBackupMemoryTest`, chạy lại trong review này). Ảnh 33 MiB bị dừng ngay trong lúc đọc, ở cả reader và writer.
13. **Quy tắc ZIP (SPEC 7.1):** tên khớp chính xác với danh sách cho phép; `..`, `.`, đường dẫn tuyệt đối, `\`, `:` bị từ
    chối; tên trùng bị từ chối; `manifest.json` phải đứng đầu; đủ các file bắt buộc; `attachments/<uuid chữ thường>` phải
    có trong manifest; kích thước và SHA-256 (`crypto_hash_sha256`) phải khớp; `counts` khớp. Không giới hạn nào dựa trên
    số liệu file tự khai (`ZipEntry.size` không dùng; `hdr_len` bị chặn trước khi dùng; `size` trong manifest không dùng để
    cấp phát). Tổng giải nén ≤ 32 GiB tính cả phần `drain`.
14. **Kiểm tra item `.pdpkg` (SPEC 5.4):** `item_id` là UUID chữ thường, không trùng. `entry_date` khớp regex
    `YYYY-MM-DD` và `LocalDate.parse` (từ chối `2026-02-31`, `2026-02-29`). `mood` null hoặc 1–5. Tag: trim, từ chối rỗng,
    > 64 ký tự sau NFC, ký tự `Cc`; gộp không phân biệt hoa thường và dạng Unicode, giữ cách viết đầu tiên. Ảnh: `kind =
    image`, `mime` jpeg/webp, mỗi ảnh thuộc đúng một item, không thừa ảnh, không tham chiếu hai lần. `device_id` không
    rỗng và không có ký tự điều khiển. Writer dùng đúng bộ kiểm tra đó (test `refusedItem` kiểm cả hai phía).
15. **Khoá trong RAM:** KEK (mật khẩu, recovery) được xoá trong `finally`. BK/PK được xoá trong `finally` của writer, trong
    `catch` của `verify`, và qua `close()` của `BackupKey`/`PackageKey`. PK sai độ dài bị xoá trước khi ném lỗi. Chunk đã
    giải mã bị xoá khi sang chunk mới và khi đóng. Ảnh được xoá sau khi giao cho sink. Khoá không bao giờ nằm trong
    `String`, log hay message của exception: message chỉ chứa tên trường, tên giới hạn hoặc UUID ảnh. Model chứa nội dung
    nhật ký (`BackupEntry`, `BackupTag`, `BackupTemplate`, `OutboxItem`) che `toString`. `PackageKey` che `toString`.
16. **Golden file:** `backup-v1.pdbak`, `pdpkg-v1-pass.pdpkg`, `pdpkg-v1-device.pdpkg` trùng từng byte với commit đầu
    tiên thêm chúng (`git log --follow`: mỗi file chỉ có đúng một commit; blob `fc20259…`, `a55890c…`, `29ed5b9…`; SHA-256
    `4e20840a…9bd1`, `084ca6e7…8ac2`, `1b14aefa…d460`). Công cụ sinh chỉ chạy khi có `-PregenerateGolden` /
    `-PregeneratePackageGolden`, kiểm **mọi** file đích trước khi ghi (`refuseExisting`), rồi ghi bằng `CREATE_NEW`: không
    bao giờ ghi đè. Golden test so toàn bộ nội dung và dùng tham số KDF tối thiểu hợp lệ.
17. **Danh sách cấm SPEC 6.7:** không AES/ECB, AES/CBC, `java.util.Random`/`kotlin.random`, `MessageDigest`, PBKDF2;
    không nonce cố định hay nonce đếm tay; không khoá/salt/mật khẩu viết cứng trong code chính (fixture trong test có
    nhãn, trừ #19). Không so sánh bí mật bằng `==`/`contentEquals`: chỉ có so phần đầu công khai, magic, và chuỗi hex
    SHA-256 của dữ liệu đã nằm trong luồng xác thực (không phải bí mật). Không tự ghép encrypt-then-MAC hay handshake.
    Không bắt lỗi giải mã rồi bỏ qua: mọi `catch` đều ném lại lỗi miền kèm `cause`. Không dùng dữ liệu chưa xác thực xong,
    ngoài luồng gửi vào sink đã ghi trong tài liệu (commit chỉ ở cuối).
18. **Khác:** không có `Log`/`println`/`printStackTrace`; không thêm thư viện ngoài SPEC 2.2 (chỉ dùng
    kotlinx.serialization và `java.util.zip` của JDK); không dùng API Android 17; module `shared` không có mã native mới.
