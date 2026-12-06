# Review bảo mật: Giai đoạn 4b-1 (file ảnh `PDAT` và bản sao KEK_pass/KEK_rec)

- PR #46 (`phase-4b-1`, HEAD `faede12`), ba commit trên `origin/main`:
  - `020babd` feat(attachments): add the phone's encrypted attachment file format
  - `cc204a6` feat(crypto): seal copies of KEK_pass and KEK_rec for backups
  - `faede12` docs: record the phase 4b plan and its order exception
- Ngày: 2026-12-06
- Tham chiếu: `docs/SPEC.md` (bản trên nhánh) mục 1.3, 2.2, 3.2, 3.4, 6.1, 6.2, 6.3, 6.4, 6.6, 6.7, 7.1–7.3, 10.1;
  `CLAUDE.md`; `CONVENTION.md` §3, §5; `docs/reviews/phase-1a.md` (lõi `shared/crypto` đã review, ở đây không review
  lại, chỉ xem code mới dùng nó thế nào); `docs/reviews/phase-4a-5a.md` (dùng làm mẫu báo cáo).
- Phạm vi: review đầy đủ theo `CONVENTION.md` §5 (khoá, định dạng file): `AttachmentCipher.kt`, `KekCopies.kt`, phần
  sửa trong `CryptoException.kt`, `Kdf.kt`; bốn lớp test mới; golden `attachment-v1.pdat`, `kekcopy-v1-pass.json`,
  `kekcopy-v1-recovery.json`; cờ `-PregenerateCryptoGolden` trong `shared/build.gradle.kts`; phần SPEC mà PR thêm
  (6.2, 6.4, 7.3, kế hoạch 4b ở 11.1).
- Review này không sửa file code nào. Người review (một phiên agent mới) không viết code này và không xem quá trình
  viết ra nó; phiên viết code chỉ giao phạm vi và câu hỏi, không giao kết luận.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `S/` | `shared/src/commonMain/kotlin/app/privatediary/shared/` |
| `J/` | `shared/src/jvmSharedMain/kotlin/app/privatediary/shared/` |
| `T/` | `shared/src/jvmTest/kotlin/app/privatediary/shared/` |

## Lần chạy kiểm tra

- Không chạy Gradle (tránh ghi thư mục build vào repo). Code đọc bằng `git show origin/phase-4b-1:<path>`. Working
  tree không bị đụng tới.
- `gh pr checks 46` (một lần): `check` pass, `apk` pass trên `faede12`.
- Thử hành vi thư viện bằng một chương trình Java nhỏ đặt ngoài repo, chạy bằng JBR `D:\dev\android-sdk\jbr` với
  `kotlin-stdlib-2.5.0` và `kotlinx-serialization-json/core-jvm-1.13.0` lấy từ cache Gradle (đúng phiên bản trong
  `libs.versions.toml`). Kết quả:
  - `kotlin.io.encoding.Base64.Default` là chặt: từ chối khi thiếu padding, pad bits khác 0, ký tự `-`, xuống dòng,
    dấu cách sau `=`.
  - `Json.parseToJsonElement` gặp khoá trùng thì giá trị sau thắng (`{"v":1,"v":2}` → `{"v":2}`).
  - Với trường `Long`, nhận `"3"` (số trong ngoặc kép), `03`, `3e0`, `-0`; từ chối `3.0`, `+3`, `true`.
  - `"v":01` có `isString = false`, `intOrNull = 1`.
- Kiểm golden độc lập bằng Python (`-I`, ngoài repo): `hashlib.blake2b` cho `crypto_kdf_derive_from_key`, HChaCha20 tự
  viết cộng với `ChaCha20Poly1305`/`ChaCha20`/`Poly1305` của `cryptography` 41.0.7. Không dùng code của dự án.
  - `kekcopy-v1-pass.json` và `kekcopy-v1-recovery.json` mở được bằng kdf(DEK fixture, id 2, `"pdbackup"`), đúng AD
    như SPEC 7.3 viết, ra đúng KEK và salt fixture. DEK thô không mở được.
  - `attachment-v1.pdat`: viết lại secretstream pull theo libsodium. File mở được với AD chunk đầu = id
    `…a7c1`, ra đúng mẫu 70 000 byte, có `TAG_FINAL`, không còn byte thừa. Thử AD là id khác, hoặc
    `"PDAT|1|<id>"`, đều bị từ chối.
  - Kết luận: SPEC 6.4/7.3 khớp từng byte với golden.
- SHA-256 của golden: `attachment-v1.pdat` `7b4f19ea…c116`, `kekcopy-v1-pass.json` `fa5bc24c…4f79`,
  `kekcopy-v1-recovery.json` `22cf3acf…d319`. Cả ba file đều mới trong PR (`git diff origin/main...` chỉ có thêm
  file, không sửa golden cũ nào).

## Phát hiện

Không có phát hiện mức Cao hay Trung bình. Hai định dạng, AD, dẫn xuất khoá, tính mới của nonce/header và các kiểm tra
trước khi giải mã đều đúng SPEC (đã kiểm độc lập trên golden). Các phát hiện bên dưới chủ yếu là hợp đồng API và quyết
định thiết kế mà 4b-2/4b-4 sẽ dựa vào, cùng một số lỗ hổng trong test.

| # | Mức độ | file:dòng | Mô tả | Kịch bản tấn công / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Thấp | `S/crypto/KekCopies.kt:53-78`; `docs/SPEC.md:811-819`, `:821` | Bản sao không mang gì để kiểm nó còn khớp với `keyfile.json` hiện tại hay không. AD chỉ có nhãn slot, salt và tham số; API không có cách đối chiếu. Keyfile nằm ngoài CSDL, bản sao nằm trong `settings_secure`, nên đổi mật khẩu hay tạo recovery key mới không thể cập nhật cả hai một cách nguyên tử. Bản sao cũ vẫn mở được bình thường. Bước "kiểm tra lại bằng cách giải mã toàn bộ" (7.3) dùng BK đang có trong RAM, nên không phát hiện được KEK sai. | Có ba đường dẫn tới bản sao cũ: tiến trình chết giữa lúc ghi keyfile và lúc ghi CSDL; lỗi ở 4b-2 (quên cập nhật một trong hai bản sao); hạ phiên bản app. Khi đó backup tự động âm thầm bọc BK bằng KEK cũ: file chỉ mở được bằng mật khẩu cũ hoặc recovery key cũ, trong khi SPEC 6.3 bảo người dùng rằng key cũ "hết tác dụng" nên họ có thể đã bỏ nó. Hậu quả là mất quyền truy cập backup đúng lúc cần. Khả năng thấp (cửa sổ crash hẹp, hoặc cần lỗi ở 4b-2), hậu quả nặng. | Ghi vào SPEC 7.3 (cùng PR 4b-2): trước mỗi lần dùng bản sao để bọc BK, thử mở slot `pass` và `recovery` của keyfile hiện tại bằng KEK trong bản sao (mỗi slot một phép AEAD, không chạy Argon2id), và so `salt`/`kdf` của bản sao với keyfile. Không khớp thì bỏ lượt backup tự động, báo cho người dùng, rồi làm mới bản sao ở lần nhập mật khẩu hoặc recovery key kế tiếp. Có thể thêm helper trong `shared`, kèm test. Cách khác: đưa băm của slot keyfile tương ứng vào AD. Vì định dạng chưa merge nên đổi lúc này vẫn chưa tốn golden mới. | Quyết định (chủ dự án, 2026-12-06): kiểm lúc dùng, định dạng giữ nguyên — `76e7bf9` ghi luật vào SPEC 7.3; code và test làm ở 4b-2 |
| 2 | Thấp | `S/crypto/KekCopies.kt:14-18`, `:38-41`, `:63-65`; `J/backup/BackupApi.kt:81-88` | Dùng được `PassKekCopy` sau `close()`: không có cờ `closed`, `kek` đã thành 32 byte 0. `sealPass`/`sealRecovery` chỉ kiểm độ dài, nên niêm phong được một KEK toàn số 0 (hoặc một DEK toàn số 0). `openRecovery` trả về một mảng mà caller phải xoá; xoá xong mà vẫn dùng tiếp thì cũng thành khoá 0. `BackupWrapKeys.FromKeks` cũng không kiểm điều này. | Một lỗi thứ tự thông thường ở 4b-2/4b-4 (`use { }` đóng trước khi niêm phong hay bọc BK) tạo ra bản sao chứa KEK = 0³², hoặc backup có `wrap_pass`/`wrap_recovery` bọc bằng khoá 0. Ai có file backup (T6: Drive, USB) cũng mở được BK mà không cần biết gì. Không có lỗi nào báo ra. Cần một lỗi lập trình mới xảy ra, nhưng khi xảy ra thì mất hết tính bí mật của backup. | Thêm cờ `closed` vào `PassKekCopy`; đọc `kek` hoặc niêm phong sau `close` thì ném `IllegalStateException` (như `Password.codePointCount`). `sealPass`, `sealRecovery` và `FromKeks`/writer backup từ chối khoá 32 B toàn số 0 (`InvalidInput`). Phép kiểm này không lộ gì về khoá thật. Thêm test cho cả hai trường hợp. | Đã sửa — `787d5a7`: `PassKekCopy` ném `IllegalStateException` khi đọc khoá sau `close`; `sealPass`, `sealRecovery`, `buildHeader` (cả `FromKeks` lẫn `FromPassword`) từ chối khoá hoặc DEK toàn số 0. Test fail trước khi sửa |
| 3 | Thấp | `docs/SPEC.md:623` và `:599`, `:811-819` | SPEC tự mâu thuẫn. 6.2 viết: "Recovery key không bao giờ được lưu (kể cả dạng mã hoá)". 7.3 (và cây khoá mà PR này sửa ở dòng 599) lại lưu `KEK_rec`. Trong app, `KEK_rec` = kdf(recovery key) có đúng quyền của recovery key: mở slot `recovery` của keyfile (ra DEK) và `wrap_recovery` của mọi backup. Tương tự, bản sao `KEK_pass` có quyền ngang mật khẩu đối với keyfile và mọi backup tự động (cùng `salt_pass`). Theo `CLAUDE.md`, mâu thuẫn trong SPEC phải hỏi chủ dự án. | Hệ quả: lộ DEK giờ kéo theo lộ `KEK_rec`, tức mở được **mọi backup từng tạo bằng recovery key đó** ở mọi nơi lưu, kể cả bài đã xoá khỏi máy nhưng còn trong backup cũ và backup thủ công đặt mật khẩu riêng. Trước đây lộ DEK chỉ lộ dữ liệu hiện có trên máy. Với T1–T7, không đối tượng nào lấy được DEK mà không có mật khẩu hay vân tay (chỉ T8, ngoài phạm vi), nên khả năng thực tế thấp. Vấn đề chính là quyết định chưa được ghi nhất quán. | Chủ dự án xác nhận. Sửa câu ở 6.2 thành "recovery key không bao giờ được lưu; chỉ `KEK_rec` dẫn xuất từ nó được giữ, bọc bằng khoá con của DEK (mục 7.3)". Ghi vào 7.3 hệ quả "lộ DEK ⇒ lộ mọi backup bọc bằng `KEK_rec` hiện tại" và mối đe doạ (T8) mà quyết định này chấp nhận. | Đã sửa (chủ dự án quyết định giữ `KEK_rec`, 2026-12-06) — `76e7bf9`: SPEC 6.2 sửa câu, 7.3 ghi hệ quả đã chấp nhận |
| 4 | Thấp | `T/crypto/KekCopiesTest.kt:89-100`, `:135-146`, `:148-176`; `T/attachment/AttachmentCipherTest.kt:106-125` | Thiếu các ca test bắt buộc (`CLAUDE.md`: round-trip, sai khoá, dữ liệu bị sửa, dữ liệu bị cắt cụt; SPEC 10.1: đổi 1 bit bản mã). (a) `openRecovery` không có test lật bit trong `nonce`/`ct`. (b) Test "truncated" của recovery (`rec.dropLast(1)`) chỉ bỏ dấu `}` nên dừng ở bước parse JSON, chưa bao giờ chạm tới kiểm độ dài `ct`. (c) Mọi ca "malformed" (trường lạ, `v` = 2, sai kích thước, `kdf` trong bản sao recovery) chỉ chạy qua `openPass`. (d) Tham số Argon2id chỉ test phía quá lớn (`mem` 2 GiB), không test phía hạ cấp (`ops` 1, `mem` 16 MiB), là phía có ý nghĩa bảo mật của SPEC 6.1. (e) Không có test khoá hành vi Base64 chặt (thiếu padding, pad bits ≠ 0), dù hiện tại thư viện đã chặt (đã thử). (f) `AttachmentCipherTest` dòng 110-124 chỉ assert `CryptoException` chung, trái CONVENTION §3.5 (phải assert đúng loại lỗi). | Đọc code thì các nhánh đó hiện đúng, nhưng không có gì chặn hồi quy. Ví dụ: đổi `RECOVERY_AD` hay bỏ `unb64(..., size)` ở nhánh recovery thì không test nào báo đỏ, ngoài golden (mà golden chỉ thử bản sao hợp lệ). | Thêm các test trên, mỗi test assert đúng loại lỗi: `AuthenticationFailed` cho lật bit, `MalformedKekCopy` cho `ct` 47 B với JSON hợp lệ, `KdfParamsOutOfRange` cho tham số dưới ngưỡng. Với (f): ghi rõ loại lỗi mong đợi (đọc code: cắt giữa chunk ra `AuthenticationFailed`, thêm 1 byte cũng ra `AuthenticationFailed` vì byte đó nhập vào khung cuối). | Đã sửa — `33de075`: các ca (a)–(f), mỗi ca assert đúng loại lỗi |
| 5 | Thông tin | `S/crypto/KekCopies.kt:80-88`; `docs/SPEC.md:599`, `:811` | Có một vòng khoá: DEK → kdf(id 2) → bọc `KEK_pass`/`KEK_rec`, trong khi `KEK_pass`/`KEK_rec` lại bọc DEK trong keyfile. Bảo mật chuẩn của AEAD (IND-CCA) không bao phủ trường hợp mã hoá phụ thuộc khoá (KDM, key cycle). | Không biết tấn công thực tế nào với XChaCha20-Poly1305 dùng khoá con BLAKE2b. Bản mã của bản sao còn nằm trong trang SQLCipher (khoá cũng từ DEK), nên T1 không thấy trực tiếp. Chỉ là điểm nằm ngoài các chứng minh bảo mật thông thường. | Ghi vào SPEC 7.3 rằng vòng khoá này được chấp nhận và vì sao (khoá con qua KDF, lớp SQLCipher bên ngoài, chưa có tấn công đã biết). Không cần đổi code. | Đã sửa (SPEC) — `76e7bf9`: 7.3 ghi vòng khoá và lý do chấp nhận |
| 6 | Thông tin | `S/crypto/KekCopies.kt:90-91`, `:97-118`, `:141-146` | JSON đọc vào không bị ép về dạng chuẩn. Khoá trùng: giá trị sau thắng (`{"v":2,…,"v":1}` được nhận là v1). `ops`/`mem` nhận `"3"`, `03`, `3e0`, trong khi `"v":"1"` lại bị từ chối (không nhất quán). `"v":01` được nhận. Vì AD dựng từ giá trị đã parse, AEAD vẫn ràng buộc đúng ngữ nghĩa, và code không có chênh lệch giữa hai lần parse (kiểm `v` và decode cùng dùng một cây). SPEC 7.3 cũng không nói `<ops>`/`<mem>` trong AD là số thập phân ASCII không có số 0 đứng đầu. | Văn bản lưu trữ có thể bị sửa (dạng khác, cùng nghĩa) mà không bị phát hiện. Người sửa được `settings_secure` đã cần có DEK, nên tác động thực tế không đáng kể. Rủi ro chính: một bản hiện thực khác (đọc SPEC) dựng AD khác. | Sau khi decode, so `json.encodeToString(dto)` với chuỗi đã lưu và từ chối nếu khác. Một dòng code, loại được mọi dạng không chuẩn kể cả khoá trùng. Thêm vào SPEC 7.3: `<ops>`, `<mem>` là số thập phân ASCII dạng chuẩn. | Đã sửa — `ad1b458`: decode xong ghi lại và phải trùng chuỗi đã lưu; SPEC 7.3 ghi dạng chuẩn. Test fail trước khi sửa |
| 7 | Thông tin | `S/attachment/AttachmentCipher.kt:24-27`, `:50-53`; `docs/SPEC.md:638-653`, `:689` | `magic` và `version` không nằm trong AD (đúng SPEC 6.4, PR có ghi). Như vậy byte version không được xác thực, khác với `PDOA` của desktop (AD `"PDOA|1|…"`). `attachmentId` chỉ kiểm là không rỗng. | Hiện chỉ có v1 nên không khai thác được gì. Nếu sau này có v2 giữ nguyên bố cục luồng mà đổi ngữ nghĩa (ví dụ nén), người ghi được file (root, T8) đổi byte 4 là hạ hoặc nâng phiên bản được. `file_key` ngẫu nhiên riêng từng file nên không có nhầm lẫn giữa các định dạng, miễn là không bao giờ dùng lại khoá. | Ghi luật vào SPEC 6.4 ngay bây giờ: mọi phiên bản sau dùng AD `"PDAT|<v>|<id>"`; `file_key` mới, ngẫu nhiên cho mỗi file ghi ra (kể cả khi khôi phục từ backup ở 4b-3 và khi nhập ảnh đồng bộ), không bao giờ dùng cho việc khác. | Đã sửa (SPEC) — `76e7bf9`: 6.4 ghi AD `"PDAT|<v>|<id>"` cho phiên bản sau và `file_key` mới cho mỗi file ghi ra |
| 8 | Thông tin | `S/attachment/AttachmentCipher.kt:27`, `:35-39`, `:66-69` | API nhận và trả cả file trong RAM. `decrypt` sao chép thêm toàn bộ bản mã (`copyOfRange`), nên đỉnh bộ nhớ khoảng 3 × kích thước file (≈ 96 MiB với ảnh 32 MiB). `encrypt` khoảng 2 × bản mã + bản rõ. Việc chặn kích thước chỉ diễn ra sau khi caller đã đọc cả file vào RAM. `maxFileBytes()` cho dư 17 B (tính 513 chunk, trong khi tối đa chỉ có 512). | Ảnh thật thường dưới 10 MB nên khó gặp OOM. Nếu 4b đọc `att/*.bin` vào RAM mà không kiểm độ dài trước, một file lớn bất thường sẽ gây OOM trước khi bị từ chối (cần quyền ghi bộ nhớ app, T8). 17 B dư vô hại. | KDoc của `decrypt`: caller phải kiểm `length ≤ maxFileBytes()` trước khi đọc file. Cân nhắc cho `SecretStreamCipher.decrypt` nhận offset (bỏ bản sao) và ghi prefix vào bộ đệm cấp sẵn khi mã hoá. | Sửa một phần — `1142706`: KDoc `decrypt` yêu cầu caller kiểm độ dài trước khi đọc file; không đổi cách cấp bộ nhớ (ảnh thật nhỏ hơn nhiều so với giới hạn) |
| 9 | Thông tin | `T/crypto/KekCopyGoldenTest.kt:29`, `:42`; `T/attachment/AttachmentGoldenTest.kt:26-33`; `T/crypto/KekCopyGoldenTest.kt:35-45` | (a) Golden test so tham số đọc được với `KdfParams.ANDROID_DEFAULT`, một hằng số sản phẩm có thể chỉnh sau này. Đổi mặc định (ví dụ lên 128 MiB) sẽ làm golden test đỏ dù file vẫn đúng, dễ dẫn tới việc "sửa" golden. (b) Golden không bị ghim bằng băm. Xoá file rồi chạy `-PregenerateCryptoGolden` sinh ra file khác (nonce/header ngẫu nhiên) mà mọi test vẫn xanh; chỉ quy trình CONVENTION §3.6 (đưa `git diff` vào PR) chặn được. Cơ chế `refuseExisting` + `CREATE_NEW` thì đúng: không bao giờ ghi đè. | (a) Dễ gãy khi bảo trì. (b) Golden đã được tạo lại khó bị nhận ra, nhất là với PR lớn. | (a) Dùng giá trị cụ thể `KdfParams.of(3, 64 MiB)` ở cả hai dòng. (b) Ghim SHA-256 của từng golden trong test (giá trị ở phần "Lần chạy kiểm tra"). Khi đó tạo lại golden buộc phải sửa cả test, lộ rõ trong diff. | Đã sửa — `be5a0c2`: ghim SHA-256 của ba golden; tham số viết rõ `KdfParams.of(3, 64 MiB)` |
| 10 | Thông tin | `S/crypto/KekCopies.kt:14`, `:38`, `:63`; `S/attachment/AttachmentCipher.kt:23-24` | CONVENTION §3.2: API công khai phải có KDoc nêu lỗi ném ra và yêu cầu bảo mật. `sealPass`/`sealRecovery` không có KDoc (lỗi `InvalidInput`; không xoá `dek`/`kek`; caller giữ quyền sở hữu). Constructor `PassKekCopy` dùng chung mảng `kek` của caller, nên `close()` xoá luôn mảng gốc; điều này chưa được ghi. KDoc `encrypt` không nêu `InvalidInput` (quá 32 MiB, sai khoá, id rỗng) và không nói `fileKey`/`plaintext` không bị xoá. | Người viết 4b-2 dễ hiểu sai ai xoá khoá, dẫn tới xoá hai lần (thành khoá 0, xem #2) hoặc quên xoá. | Bổ sung KDoc về quyền sở hữu khoá và các lỗi ném ra. | Đã sửa — `1142706`: KDoc về quyền sở hữu, việc xoá khoá và lỗi ném ra |

Tổng: Cao 0, Trung bình 0, Thấp 4 (#1–#4), Thông tin 6 (#5–#10).

### Trạng thái sau khi sửa

Các mục được sửa trên nhánh `fix/review-4b-1` (từ `phase-4b-1`, PR #48 vào nhánh đó), mỗi mục một commit, footer
`Review: docs/reviews/phase-4b-1.md #N`. Tổng: Thấp 3/4 đã sửa (#2, #3, #4), #1 đã quyết định và làm ở 4b-2; Thông tin
5/6 đã sửa (#5, #6, #7, #9, #10), #8 sửa một phần (KDoc). Golden file không đổi byte nào. Theo `CONVENTION.md` §5, bản
sửa cho mục Thấp/Thông tin không cần review độc lập lại.

### Đã kiểm tra và thấy đúng

1. **Định dạng `PDAT` (SPEC 6.4):** `"PDAT"` | `0x01` | header secretstream 24 B | các chunk 64 KiB + 17 B, chunk cuối
   `TAG_FINAL`, AD chunk đầu = id UTF-8. Kiểm độc lập trên golden: 70 063 B = 5 + 24 + 70 000 + 2 × 17. Magic,
   version và kích thước tối đa được kiểm trước khi giải mã. Id rỗng bị từ chối. Ảnh trên 32 MiB bị từ chối khi ghi.
2. **Không trả dữ liệu chưa xác thực:** `SecretStreamCipher.decrypt` chỉ trả bản rõ sau `finish()` (`TAG_FINAL`) và
   khi không còn byte nào; bộ đệm ra bị xoá trên mọi đường lỗi; từng chunk bản rõ bị xoá sau khi chép; `TAG_PUSH`/
   `REKEY` bị từ chối. Cắt cụt, thêm byte, sai khoá, sai id, lật bit ở header hay chunk đều ném lỗi (đọc code và
   test). Bộ đệm ra cấp theo kích thước file đã bị chặn ở 32 MiB.
3. **Header secretstream mới cho mỗi lần ghi** (`crypto_secretstream_*_init_push`), có test hai lần mã hoá cho hai
   file khác nhau. Không có API nhận header hay nonce từ ngoài.
4. **Bản sao KEK (SPEC 7.3):** khoá niêm phong = `crypto_kdf_derive_from_key(DEK, id 2, "pdbackup")`, không bao giờ
   dùng DEK thô (test và kiểm độc lập). Khoá con bị xoá trong `finally`. Context/id không trùng với SQLCipher
   (`pdsqlcph`, id 1) hay `KEK_rec` (`pdrecov_`, khoá gốc khác). `KdfContext.BACKUP` chỉ được dùng ở `KekCopies`.
   Vector KDF đã được ghim sẵn trong `KdfTest`.
5. **AD và ràng buộc:** `"pd-kekcopy-v1|recovery"`; `"pd-kekcopy-v1|pass|argon2id13|<ops>|<mem>|"` + 16 B salt. Cách
   ghép là đơn ánh (số thập phân ngăn bởi `|`, salt độ dài cố định ở cuối). Đổi slot, đổi salt, đổi `ops`/`mem` trong
   giới hạn đều ra `AuthenticationFailed` (có test). Tiền tố khác với `pd-keywrap-v1|…` và `pd-backup-v1|…`, nên
   không mở chéo được với keyfile hay backup.
6. **Nonce AEAD ngẫu nhiên 24 B** mỗi lần niêm phong, sinh bên trong `Aead.seal` (có test 100 nonce khác nhau).
7. **Đọc dữ liệu không tin cậy:** giới hạn 4 096 ký tự trước khi parse; `v` phải là số 1 (không nhận chuỗi);
   `ignoreUnknownKeys = false` (cả trong `kdf`); `alg` phải là `argon2id13`; `KdfParams.of` (ops 2–10, mem 32 MiB–1 GiB)
   chạy trước khi giải mã; `salt` 16, `nonce` 24, `ct` 48 B được kiểm trước khi giải mã; Base64 chặt và chuẩn (đã thử
   với Kotlin 2.5.0). JSON lồng sâu bị chặn bởi giới hạn kích thước. Mọi lỗi parse (kể cả
   `SerializationException`, `NumberFormatException`) đổi thành `MalformedKekCopy` có giữ `cause`.
8. **Vệ sinh bộ nhớ và chuỗi:** khoá chỉ nằm trong `ByteArray`. `PassKekCopy` che `toString()` và không phải
   `data class`. Message của exception chỉ chứa mô tả cố định; `cause` có thể mang trích đoạn JSON đã lưu, nhưng đó chỉ
   là salt, nonce và bản mã, không phải bí mật. `KekCopies`/`AttachmentCipher` không giữ bí mật làm trường của lớp.
9. **Danh sách cấm SPEC 6.7:** không AES/ECB/CBC, `java.util.Random`, `MessageDigest`, PBKDF2; không nonce cố định
   hay đếm tay; không khoá, salt hay nonce viết cứng trong code chính. Fixture trong test có dòng
   `// TEST FIXTURE ONLY — not a real secret` (§3.5). `contentEquals` chỉ dùng cho magic công khai. Không bắt lỗi giải
   mã rồi bỏ qua. Chỉ dùng libsodium (qua `SodiumPrimitives`) và kotlinx.serialization, không thêm thư viện. Không
   có log hay `println`. Không dùng API Android 17. Không có mã native mới.
10. **Golden file và cờ sinh lại:** ba file đều mới, mỗi file chỉ có đúng một commit (`020babd` cho `.pdat`,
    `cc204a6` cho hai file JSON). Chỉ sinh khi có `-PregenerateCryptoGolden`; `refuseExisting` kiểm mọi file đích
    trước khi ghi, rồi ghi bằng `CREATE_NEW`, nên không bao giờ ghi đè. Golden test giải mã và so toàn bộ nội dung.
    `.gitattributes` (`text=auto`) nhận `.pdat` là nhị phân (git diff hiện `Bin`). Hai file JSON không có ký tự xuống
    dòng nên chuẩn hoá EOL không đổi gì.
11. **SPEC:** đoạn PR thêm ở 6.4 và 7.3 khớp code và golden từng byte (kiểm độc lập), trừ các điểm ghi ở #3 và #6.
    Kế hoạch 4b và ngoại lệ thứ tự được ghi trong 11.1, có ngày chủ dự án duyệt.
