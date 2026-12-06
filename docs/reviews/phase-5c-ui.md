# Review bảo mật: Giai đoạn 5c, giao diện desktop (`phase-5c-ui`)

- PR được review: #31 (`phase-5c-ui`, đầu nhánh `73ca760`), 8 commit từ `85b61b2` (`docs: add the approved desktop UI
  design`) tới `73ca760` (`feat(desktop): open the Windows 11 file dialogs and show notice strips`), so với `main` =
  `2c4ced1` (cũng là merge-base).
- Ngày: 2026-12-05
- Tham chiếu: `docs/SPEC.md` mục 5.2, 5.5, 6.6, 6.7, 9.2, 9.3; `docs/design/desktop-ui.md` mục 1, 8, 9; `CLAUDE.md`;
  `CONVENTION.md`; `docs/reviews/phase-5b.md` (lõi desktop đã review, không review lại ở đây).
- Phạm vi: **chỉ bảo mật**, theo 5 câu hỏi của yêu cầu: (1) mã COM `IFileOpenDialog`/`IFileSaveDialog` qua JNA,
  (2) `DraftSummary` và trích đoạn, (3) `ui_settings.json`, (4) font đóng gói và request mạng, (5) các lớp bảo vệ của
  `desktop-ui.md` mục 9. Không review bố cục, màu, chữ hay độ tương phản.
- Review này **không sửa file code nào**. Người review không viết code này và không xem quá trình viết ra nó.

Viết tắt đường dẫn trong bảng:

| Viết tắt | Đường dẫn |
|---|---|
| `D/` | `desktopApp/src/jvmMain/kotlin/app/privatediary/desktop/` |
| `DT/` | `desktopApp/src/jvmTest/kotlin/app/privatediary/desktop/` |

## Lần chạy kiểm tra

- CI của PR #31: job `check` **pass** (3m32s), job `apk` **pass**.
- Chạy lại trên JVM Windows (JBR), nhánh `phase-5c-ui`:
  `cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :desktopApp:jvmTest --tests *WindowsFileDialogTest
  --tests *WindowsThemeTest --tests *ThemePreferenceStoreTest --tests *DraftExcerptTest --tests *OutboxStoreTest
  --tests *BundledFontsTest --tests *AttachmentsViewModelTest --tests *ExportFlowTest --tests *LockScreenTest
  --tests *SettingsThemeTest --rerun"`: **BUILD SUCCESSFUL**. Đếm từ XML của lượt chạy này: 10 lớp, **61 test, 0 lỗi,
  0 bỏ qua** (`WindowsFileDialogTest` 4, `WindowsThemeTest` 3, `ThemePreferenceStoreTest` 11, `DraftExcerptTest` 7,
  `OutboxStoreTest` 18, `BundledFontsTest` 3, `AttachmentsViewModelTest` 5, `ExportFlowTest` 3, `LockScreenTest` 6,
  `SettingsThemeTest` 1). `WindowsFileDialogTest` mở hộp thoại thật qua COM rồi đóng.
- SHA-256 font: tính bằng `sha256sum` trên cả file trong cây làm việc lẫn blob trong git (`git cat-file -p HEAD:…`).
- Hành vi `JsonPrimitive.intOrNull` (phát hiện #2): kiểm bằng `javap -c` trên `kotlinx-serialization-json-jvm-1.13.0`
  (đúng phiên bản trong `gradle/libs.versions.toml`): `intOrNull` → `parseLongImpl` → đọc `getContent()`, không xét
  `isString`.
- Phát hiện #1, #3, #4 rút ra từ đọc code; không viết test tái hiện vì review không được sửa code.
- Không kiểm bằng mắt trên máy thật (hộp thoại Windows 11, chặn chụp màn hình): các mục đó vẫn ở
  `docs/PENDING-DEVICE.md`.

## Phát hiện

Không có phát hiện mức Cao. Mã COM đúng từng chỉ số vtable, GUID và cờ; font khớp SPEC 9.3 từng byte; mọi lớp bảo vệ
cũ còn nguyên. Mục nặng nhất là #3: giữ Enter có thể xác nhận hộp thoại huỷ dữ liệu (chủ repo nâng từ Thấp lên Trung
bình ngày 2026-12-06, vì hậu quả là mất dữ liệu không hoàn tác được).

| # | Mức độ | file:dòng | Mô tả | Kịch bản tấn công / hậu quả | Cách sửa đề xuất | Trạng thái |
|---|---|---|---|---|---|---|
| 1 | Thấp | `D/ui/AppController.kt:100`, `:189-192`, `:196-204`; `D/ui/main/MainViewModel.kt:153`; `D/ui/main/EditorViewModel.kt:166-169` | SPEC 5.2 (dòng mới của PR) nói trích đoạn, tag và số từ "chỉ nằm trong RAM và **bị bỏ khi khoá**". Thực tế khi khoá, `AppController.onLocked` chỉ đổi màn hình và gọi `MainViewModel.onLocked()`, mà hàm này chỉ đóng editor (`closed = true`, huỷ autosave). `AppController.main` **không bao giờ** được gán lại `null`, nên `MainViewModel` cũ vẫn được tham chiếu mạnh suốt thời gian khoá, cùng với `MainUiState.drafts` (tiêu đề, **trích đoạn 160 ký tự đầu nội dung**, tag), `ExportUiState.ready` và `EditorState` (tiêu đề và toàn bộ nội dung bài đang mở). Chỉ tới lần mở khoá sau, `main` mới trỏ sang model mới. Phần tiêu đề và editor đã có từ trước PR này; PR mở rộng nó sang trích đoạn và tag, và ghi vào SPEC một khẳng định không đúng. | T8 (đọc RAM) nằm ngoài mô hình đe doạ, và cờ JVM đã chặn attach, heap dump, hs_err. Nhưng app khoá (rảnh 5 phút, Win+L, nắp máy) rồi để qua đêm: các chuỗi này vẫn sống trong heap, có thể bị ghi ra `pagefile.sys` hoặc `hiberfil.sys` khi máy ngủ đông, thay vì đã được GC thu hồi. Đây đúng là thứ SPEC 5.5 "xoá nội dung trên màn hình" muốn tránh. `String` không xoá được, nên "bỏ" chỉ có nghĩa là không còn tham chiếu. | Trong `MainViewModel.onLocked()`: xoá danh sách (`mutableState.value = MainUiState()`), `export.close()`, bỏ `markSent`, vì bước lưu khi khoá (`saveForLock`) chỉ cần editor. Sau khi bước lưu chạy xong trên luồng dọn dẹp: bỏ `EditorState` và gán `AppController.main = null` (ví dụ trong save step, sau `saveForLock`, hoặc một listener "cleanup xong" của session). Test: sau `onLocked()` thì `state.value.drafts` rỗng, `export.state.value.ready` rỗng; sau `awaitCleanup()` thì `editor.state.value == null`. | Đã sửa — `e81f2a6`: `MainScreenSlot` bỏ màn hình chính ngay trong lock listener (danh sách, hộp thoại, ảnh thu nhỏ, biên nhận xuất gói); kết quả công việc nền đến muộn bị bỏ (`ScreenModel.dropped`); editor giữ chữ tới khi bước lưu lúc khoá ghi xong (mã hoá) rồi bỏ; chỉ `item_id` được giữ để mở lại sau khi mở khoá, bài không còn thì không mở gì. Lưu lúc khoá thất bại: chữ giữ trong RAM, thử lưu lại khi mở khoá, vẫn lỗi thì ở lại trong editor kèm dải thông báo không tự ẩn. Test `LockDropsContentTest` (luồng dọn dẹp bất đồng bộ thật, giả lập ghi lỗi), `MainViewModelReopenTest`. SPEC 5.2 |
| 2 | Thấp | `D/ui/theme/ThemePreferenceStore.kt:31-35`; `DT/ui/theme/ThemePreferenceStoreTest.kt:46-50` | Parse `ui_settings.json` chưa chặt như SPEC 5.5 ("đúng hai trường `{"version":1,"theme":…}`, không gì khác; … phiên bản hay giá trị lạ đều đọc thành `system`"). (a) Trường lạ được bỏ qua: `{"version":1,"theme":"dark","x":"…"}` đọc thành `dark`. (b) `version` kiểu chuỗi được nhận: `intOrNull` của kotlinx.serialization 1.13.0 parse `content` mà không xét `isString`, nên `{"version":"1","theme":"dark"}` đọc thành `dark`. Phía ghi thì đúng (chỉ hai trường, `version` là số); test "holds exactly version and theme" chỉ kiểm phía ghi. Phần còn lại đúng: thiếu file, JSON hỏng, gốc không phải object, `theme` không phải chuỗi hay giá trị lạ, `version` ≠ 1, file > 4 KiB đều thành `system`; lỗi I/O không ném ra. | Không lộ gì về nhật ký: file chỉ chứa lựa chọn chủ đề và không bao giờ được ghi thêm gì. Rủi ro là hợp đồng định dạng: một file bản rõ trong thư mục dữ liệu được chấp nhận với nội dung tuỳ ý bên cạnh hai trường, và một bản app sau thêm trường vào `version` 1 thì bản này vẫn đọc nó thay vì coi là lạ. | Từ chối (đọc thành `system`) khi `root.keys != setOf("version", "theme")`, khi `version` là chuỗi (`isString`) hoặc không phải đúng số nguyên 1. Thêm test cho trường lạ, `"version":"1"`, `"version":1.0`, `"version":null`, khoá trùng. | Đã sửa — `dcec52d`: kiểm trên `JsonObject`: đúng hai khoá, `version` là số nguyên JSON 1 (không nhận `"1"`, `1.0`, `1e0`), `theme` thuộc {system, light, dark}; sai thì `system`. Test cho cả hai ví dụ của review và các biến thể. SPEC 5.5 |
| 3 | Trung bình (review đề xuất Thấp; chủ repo nâng lên, 2026-12-06) | `D/ui/SecureUi.kt:137`, `:155`, `:177-195`; `D/ui/export/ExportDialogs.kt:91`, `:219-231`; `D/ui/main/MainScreen.kt:106-113`; `D/ui/export/ExportViewModel.kt:130` | Khung hộp thoại mới gắn Enter = nút chính, xử lý ở **KeyDown**, và lấy tiêu điểm ngay khi hộp thoại hiện. Hai hộp thoại có nút chính phá huỷ không hoàn tác được: "Huỷ bản nháp" (`confirmDiscard`, `confirmEnabled = true`) và "Đánh dấu đã gửi" (huỷ bài bằng crypto-shredding, và ô "Xoá luôn file gói" mặc định bật). Hộp thoại xuất ở trạng thái "đã xuất" cũng gắn Enter = "Đánh dấu đã gửi". Windows gửi KeyDown lặp lại (autorepeat) khi giữ phím mà không có KeyUp ở giữa, nên **một lần giữ Enter** quá độ trễ lặp phím (mặc định khoảng 0,5 s) có thể đi hết chuỗi: Enter thứ nhất mở hộp "Đánh dấu đã gửi", các KeyDown lặp sau đó (hộp mới đã lấy tiêu điểm, `canConfirm` đúng ngay khi hộp hiện) bấm xác nhận. Bản 5b dùng `AlertDialog` của Material, không gắn Enter. Chưa tái hiện, rút ra từ đọc code. | Không lộ dữ liệu, nhưng mất dữ liệu không hoàn tác: bài Sẵn sàng bị huỷ (khoá rời `index.bin`) và file `.pdpkg` vừa xuất bị xoá, trong khi người dùng chưa thấy danh sách bài sẽ huỷ. Nếu file gói chưa được chép sang điện thoại thì các bài đó mất hẳn. | Ở hộp thoại phá huỷ (Huỷ bản nháp, Đánh dấu đã gửi): không gắn Enter, hoặc chỉ nhận Enter khi đã thấy KeyDown **và** KeyUp của chính phím đó bên trong hộp thoại (bỏ qua KeyDown lặp và phím đang giữ từ trước khi hộp hiện). Hướng dẫn của Windows cũng không để nút phá huỷ làm nút mặc định. Test: gửi KeyDown Enter hai lần liên tiếp không có KeyUp → không có gì bị huỷ. | Đã sửa — `4b14ef0`: Enter và Enter bàn phím số chỉ xác nhận khi **nhả**, cho lần nhấn bắt đầu trong hộp thoại (`EnterGate`); phím lặp và phím giữ từ trước bị bỏ qua (`KeyTracker` do màn hình và hộp thoại cùng ghi, xoá khi cửa sổ mất tiêu điểm); nút đang có tiêu điểm giữ Enter cho nó. Hộp không hoàn tác được ("Huỷ bản nháp", "Đánh dấu đã gửi" khi bật xoá file gói): Enter không xác nhận, tiêu điểm ở "Huỷ". Test `EnterGateTest`, `DialogFrameTest`, `ExportFlowTest` (giữ Enter qua chuỗi hộp thoại), `ScreensTest`. SPEC 5.4, `desktop-ui.md` mục 7 |
| 4 | Thông tin | `D/security/windows/WindowsFileDialog.kt:78-92`, `:127-136`, `:195-213` | `FilterSpec.of` cấp bộ nhớ native (`Structure` và hai `WString`) mà JNA giải phóng khi GC thu hồi đối tượng. Sau `setUp` thì `filter` không còn được dùng, nên JIT có thể coi nó đã chết trong lúc `Show` đang chạy. Code đúng **nếu** `IFileDialog::SetFileTypes` chép bộ lọc (cách các wrapper phổ biến vẫn dùng: truyền mảng tạm rồi giải phóng ngay sau lời gọi), nhưng tài liệu Microsoft không nói rõ điều đó. `SetTitle`, `SetFileName`, `SetDefaultExtension` nhận `WString` tạm theo cùng cách. Chưa kiểm được trên máy thật; `WindowsFileDialogTest` không bắt được lỗi này vì không có GC giữa hai bước. | Nếu hộp thoại đọc lại bộ lọc từ bộ nhớ đã giải phóng (ví dụ khi người dùng đổi loại file): đọc bộ nhớ rác hoặc app bị crash. Không có đường nào cho kẻ tấn công điều khiển nội dung. | Giữ `filter` sống tới hết `Show`: `java.lang.ref.Reference.reachabilityFence(filter)` sau `IMODALWINDOW_SHOW` trong `open` và `save`. Rẻ, và không phải dựa vào hành vi không có trong tài liệu. | Đã sửa — `7f36cd2`: mọi bộ nhớ native đưa cho hộp thoại (chuỗi, bảng `COMDLG_FILTERSPEC`, tham số ra) do `NativeArgs` tự cấp; sau khi hộp thoại đã `Release`: `Reference.reachabilityFence` rồi giải phóng tường minh (`Memory.close`) trong `finally`. Test: GC giữa lúc cấu hình và đọc lại; bố cục bảng bộ lọc; `free()` giải phóng thật. SPEC 5.5 |
| 5 | Thông tin | `DT/ui/theme/BundledFontsTest.kt:43-49`; `DT/ui/ExportFlowTest.kt`; `DT/ui/main/EditorViewModelTest.kt` | Test còn thiếu (code hiện đúng, nhưng không gì chặn hồi quy): (a) `BundledFontsTest` kiểm SHA-256 của 9 file font nhưng không kiểm hai file `OFL-*.txt`, dù SPEC 9.3 có ghi hash của chúng; (b) không test nào kiểm rằng nơi lưu gói được chọn **sau khi app khoá** bị bỏ (hiện dựa vào `rememberCoroutineScope` của hộp thoại xuất bị huỷ khi màn hình đổi, và session đã khoá thì `export` thất bại; ảnh thì đã có test `images picked after the app locked are dropped`); (c) không test nào cho #1 và #2. | Không có hậu quả hôm nay. | (a) thêm hai hash OFL vào `expectedSha256`; (b) test giống test ảnh: `choosePackageTarget` treo trên một `CompletableDeferred`, khoá app, trả về một đường dẫn, assert không có file `.pdpkg` hay `.part` nào được tạo; (c) xem cột "Cách sửa" của #1, #2. | Đã sửa — `539453a` (hash 2 file OFL; nơi lưu gói chọn sau khi khoá không tạo `.pdpkg` hay `.part`); test của #1 và #2 nằm trong commit của từng mục |

### Trạng thái sau khi sửa

Các mục được sửa trên nhánh `fix/review-5c-ui` (tạo từ `phase-5c-ui` theo CONVENTION §1.1, PR vào `phase-5c-ui`), mỗi
mục một commit, footer `Review: docs/reviews/phase-5c-ui.md #N`. Tổng: Cao 0; Trung bình 1/1 đã sửa (#3); Thấp 2/2 đã
sửa (#1, #2); Thông tin 2/2 đã sửa (#4, #5). Không đổi định dạng file nào (`ui_settings.json` ghi y như cũ, chỉ đọc chặt
hơn), không thêm thư viện. Ngoài yêu cầu, có thêm: lưu bản nháp gặp `IOException` giờ báo "chưa lưu" thay vì thành lỗi
không mong muốn (cần cho #1); mục thử tay mới trong `docs/PENDING-DEVICE.md` cho #1 và #3. Test giả lập phím lặp dùng
`KeyEvent(key, type)`, một API `@InternalComposeUiApi` của Compose 1.13.0 (chỉ trong test): bộ tiêm phím của test không
gửi được phím lặp như AWT.

## Trả lời từng câu hỏi của yêu cầu review

1. **Mã COM `IFileOpenDialog`/`IFileSaveDialog` qua JNA** (`D/security/windows/WindowsFileDialog.kt`,
   `ComObject.kt`, `D/ui/FileDialogs.kt`).
   - **Chỉ số vtable:** đối chiếu với thứ tự khai báo trong `ShObjIdl_core.h`: tất cả đều đúng.
     `IUnknown` 0–2 (QueryInterface, AddRef, **Release = 2**). `IModalWindow::Show` = 3. `IFileDialog`:
     SetFileTypes 4, SetFileTypeIndex 5, GetFileTypeIndex 6, Advise 7, Unadvise 8, **SetOptions 9, GetOptions 10**,
     SetDefaultFolder 11, SetFolder 12, GetFolder 13, GetCurrentSelection 14, **SetFileName 15, GetFileName 16,
     SetTitle 17**, SetOkButtonLabel 18, SetFileNameLabel 19, **GetResult 20**, AddPlace 21,
     **SetDefaultExtension 22**, Close 23, SetClientGuid 24, ClearClientData 25, SetFilter 26.
     `IFileOpenDialog::GetResults` = **27** (method đầu tiên sau `IFileDialog`). `IShellItem`: BindToHandler 3,
     GetParent 4, **GetDisplayName 5**. `IShellItemArray`: BindToHandler 3, GetPropertyStore 4,
     GetPropertyDescriptionList 5, GetAttributes 6, **GetCount 7, GetItemAt 8**. Không dùng method nào riêng của
     `IFileSaveDialog`, nên vtable của nó (27 trở đi) không liên quan. Kiểu tham số khớp chữ ký C (DWORD/UINT → `Int`,
     `HWND`, `LPCWSTR` → `WString`, con trỏ ra → `PointerByReference`/`IntByReference`, `COMDLG_FILTERSPEC*` →
     `Structure.pointer` đã `write()`).
   - **GUID và hằng số:** `CLSID_FileOpenDialog` `DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7`, `CLSID_FileSaveDialog`
     `C0B4E2F3-BA21-4773-8DBA-335EC946EB8B`, `IID_IFileOpenDialog` `D57C7288-D4AD-4768-BE02-9D969532D960`,
     `IID_IFileSaveDialog` `84BCCD23-5FDE-4CDB-AEA4-AF64B83D78AB`: đúng. `FOS_OVERWRITEPROMPT` 0x2, `FOS_NOCHANGEDIR`
     0x8, `FOS_FORCEFILESYSTEM` 0x40, `FOS_ALLOWMULTISELECT` 0x200, `FOS_PATHMUSTEXIST` 0x800, `FOS_FILEMUSTEXIST`
     0x1000, `FOS_DONTADDTORECENT` 0x2000000, `SIGDN_FILESYSPATH` 0x80058000, `COINIT_APARTMENTTHREADED` 0x2,
     `COINIT_DISABLE_OLE1DDE` 0x4, `CLSCTX_INPROC_SERVER` 0x1, `HRESULT_FROM_WIN32(ERROR_CANCELLED)` 0x800704C7: đúng.
     Cờ được OR vào cờ sẵn có của hộp thoại (`GetOptions` trước `SetOptions`), đúng SPEC 5.5; test đọc lại bằng
     `GetOptions` trên hộp thoại thật.
   - **Release trong finally:** mọi interface đều nằm trong `ComObject(...).use { }`: hộp thoại (cả `open`, `save`,
     `withConfiguredDialog`), `IShellItemArray`, từng `IShellItem` trong vòng lặp (item đã lấy được release ngay cả
     khi item sau lỗi), `IShellItem` của hộp lưu. Không có interface nào được bọc khi HRESULT báo lỗi (khi đó con trỏ
     ra là `null`), nên không có `Release` trên con trỏ rỗng. Không có `AddRef` hay `QueryInterface` nào.
   - **CoTaskMemFree:** chuỗi của `GetDisplayName` (`path`) và `GetFileName` (`fileNameOf`, chỉ dùng trong test) được
     giải phóng trong `finally`, kể cả khi `Path.of` ném lỗi; không giải phóng khi lời gọi thất bại (khi đó không có
     chuỗi nào được cấp).
   - **CoInitializeEx/CoUninitialize:** cùng một luồng. `ThreadFactory` của executor một luồng bọc **toàn bộ** vòng đời
     worker: `CoInitializeEx(STA | DISABLE_OLE1DDE)` lúc bắt đầu, `CoUninitialize` trong `finally` lúc luồng kết thúc,
     và chỉ khi `CoInitializeEx` thành công (`S_OK`/`S_FALSE`). Mọi lời gọi COM (`pickFiles`, `chooseSaveTarget`,
     `withConfiguredDialog`) chạy qua `withContext(comThread)`; `ComObject` không bao giờ rời luồng đó. Luồng là daemon
     nên lúc thoát app không chạy `CoUninitialize`, điều này vô hại. Nếu `CoInitializeEx` lỗi thì `CoCreateInstance` trả
     lỗi → `Unavailable` → hộp thoại AWT.
   - **Không log đường dẫn:** stderr chỉ nhận `"IFileDialog unavailable: 0x%08X"` (`FileDialogs.reportUnavailable`).
     `FileDialogException` chỉ mang HRESULT; `Outcome.Picked.toString()` chỉ in số file; `UnexpectedErrors` chỉ in tên
     lớp và stack frame, không in message. Không có log nào khác trong các file mới.
   - **Quay về hộp thoại cũ:** `CoCreateInstance` lỗi hoặc một bước cấu hình lỗi (GetOptions, SetOptions,
     SetFileTypes, SetTitle, SetFileName, SetDefaultExtension; dừng ở bước lỗi đầu tiên vì `sequence` chạy lười) →
     `Unavailable(hr)` → `FileDialog` của AWT trên EDT, mà listener chặn chụp đã bỏ qua từ bản sửa 2026-12-05. Lỗi
     **sau khi** hộp đã mở (`Show` với HRESULT khác "huỷ", `GetResult(s)`, `GetDisplayName`) không quay về hộp cũ mà
     báo lỗi: ảnh thì ở dải thông báo (`AttachmentProblem.PICKER_FAILED`), xuất gói thì trong hộp thoại xuất
     (`ExportError.PICKER_FAILED`). Đúng SPEC 5.5. Mọi `Throwable` khác (trừ `VirtualMachineError`) đều bị chặn ở ranh
     giới, nên không thể tái hiện lỗi "Can't get drawing surface lock" làm tắt app.
   - **Kết quả sau khi khoá:** ảnh chọn sau khi khoá bị bỏ (`editor.isLocked`, có test); nơi lưu gói chọn sau khi khoá
     bị bỏ vì scope của hộp thoại xuất bị huỷ, và nếu lọt qua thì `export` cũng thất bại vì session đã khoá (chưa có
     test, #5 b). Còn #4 (thời gian sống của bộ nhớ bộ lọc).
2. **`DraftSummary` và trích đoạn.** Trích đoạn được tính trong `OutboxStore.list()` từ nội dung **vốn đã giải mã**
   để liệt kê (`DraftExcerpt.of`, chỉ xét 4 096 ký tự đầu, regex không có backtracking nguy hiểm trên giới hạn đó), và
   chỉ nằm trong các `StateFlow`. Không có đường ghi nào: không file, không `ui_settings.json`, không log. Tiêu đề cửa
   sổ là chuỗi cố định `S.APP_TITLE`. Tooltip và `contentDescription` chỉ chứa nhãn nút, số đếm và tên tag (tên tag
   vốn đã hiện trong cửa sổ được chặn chụp). `DraftSummary.toString()` chỉ in `itemId`, `state`, `damaged` (có test
   `a summary never prints its title, excerpt or tags`). `ExportUiState` và `MainUiState` là `data class` chứa
   `List<DraftSummary>`, nên `toString` của chúng cũng chỉ in phần đã che. **Không đạt** ở ý "bị bỏ khi khoá": xem #1.
3. **`ui_settings.json`.** Phía ghi đúng: đúng hai trường `version` (số 1) và `theme` (`system|light|dark`), ghi atomic
   (`AtomicFiles.write`: `.tmp` → fsync → `WindowsFileOps.rename` = `MoveFileExW(REPLACE_EXISTING | WRITE_THROUGH)`),
   chỉ ghi từ Cài đặt, tức là sau khi mở khoá và khi đang giữ `instance.lock`. Không có thư mục dữ liệu thì không đọc
   ghi gì. Đọc tối đa 4 KiB, kiểm trước và trong lúc đọc. Giá trị lạ thì dùng `system`. **Chưa chặt** với trường lạ và
   `version` kiểu chuỗi: xem #2. File `.tmp` sót lại sau crash không được ai dọn (vô hại: lần ghi sau cắt cụt nó).
4. **Font.** 9 file `.ttf` và 2 file `OFL-*.txt` trong `desktopApp/src/jvmMain/resources/fonts/` có SHA-256 **khớp
   từng hash** trong SPEC 9.3, cả trong cây làm việc lẫn blob git ở `73ca760`. `.gitattributes` đánh dấu `*.ttf binary`;
   hai file OFL theo `text=auto eol=lf` chung của repo, và hash trong SPEC là hash của bản LF đang có trong repo.
   `BundledFontsTest` kiểm hash của 9 font (không kiểm OFL, #5 a). Font được đọc bằng `getResourceAsStream` từ
   classpath và nạp bằng `Font(name, bytes, …)`; không có Google Fonts, không có downloadable font, không có tài nguyên
   tải lúc chạy. Grep toàn bộ `desktopApp/src/jvmMain` theo `http`, `URL(`, `URI(`, `openConnection`, `browse(`: lối
   ra mạng duy nhất vẫn là liên kết http(s) trong xem trước Markdown, chỉ mở khi người dùng bấm (không đổi so với 5b).
   Icon app cũng đọc từ classpath (`AppIconImage`).
5. **Mục 9 của `desktop-ui.md`: các lớp bảo vệ cũ.** Còn nguyên:
   - **Chặn chụp màn hình:** `SecureWindow` vẫn gọi `WindowsDisplayAffinity.protect` (chỉ đổi `hwndOf` thành
     `internal` để dùng cho thanh tiêu đề tối); listener AWT toàn cục không đổi. Hộp thoại, menu, tooltip mới đều là
     `Dialog`/`DropdownMenu`/`TooltipArea` vẽ trong cửa sổ được bảo vệ, và detekt cấm import trực tiếp
     `DropdownMenu`, `TooltipArea`, `TooltipBox` (luật mới trong `config/detekt/detekt.yml`). Hộp chọn file Windows 11
     không được chặn chụp, đã ghi trong SPEC 5.5 (chỉ có tên file). Lịch sử ComDlg32 trong registry đã ghi là giới hạn.
   - **Ô mật khẩu:** `BasicSecureTextField` chặn copy/cut kể cả khi bật nút "hiện mật khẩu" (cơ chế chặn của Compose
     không phụ thuộc chế độ che); vẫn chặn Ctrl+Z/Y/Shift+Z và xoá lịch sử hoàn tác; `KeyboardType.Password`, tắt
     autocorrect; `contentDescription` là nhãn, không phải nội dung; ô được xoá ngay khi giao mật khẩu; trạng thái "hiện"
     tự tắt khi ô rỗng và mất khi màn hình bị bỏ lúc khoá.
   - **Clipboard tự xoá:** mọi ô nhập mới (`AppTextField`, editor, tag) là `BasicTextField` dưới `LocalClipboard` =
     `SecureClipboard` ở `AppRoot`; không có chỗ nào gọi `LocalClipboardManager` hay `systemClipboard` trực tiếp.
     `AwtSensitiveClipboard` và `CLEAR_AFTER_MS` = 60 s không đổi; `onLocked` vẫn gọi `clearIfOurs()`.
   - **Tự khoá:** `AutoLock`, listener hoạt động AWT, nguồn sự kiện hệ thống (Win+L, ngủ, tắt màn hình) không đổi; thêm
     `WindowsSystemTheme` trên cùng cửa sổ ẩn, chỉ đọc lại một giá trị registry khi có `WM_SETTINGCHANGE`. Khi hộp chọn
     file đang mở, app không nhận sự kiện nên đồng hồ rảnh vẫn chạy và app vẫn tự khoá (theo hướng an toàn).
   - **Khoá tạm sau nhiều lần sai, DPAPI:** ô và nút mở khoá vẫn tắt khi `lockedOut`; nút "Mở bằng tài khoản Windows"
     chỉ hiện khi tuỳ chọn bật và chỉ chạy khi bấm (không có `LaunchedEffect` nào gọi nó).
   - **Ảnh Internet:** xem trước Markdown vẫn dùng `NoOpImageTransformerImpl`, liên kết chỉ mở khi bấm và chỉ với
     http(s).
   - **Phím tắt:** `handleShortcut`/`shortcutOf` không đổi. Enter trong khung hộp thoại mới bỏ qua khi có Ctrl, nên
     không đụng Ctrl+Enter; nhưng xem #3 về Enter trong hộp thoại phá huỷ.
   - **Cờ JVM:** `desktopApp/build.gradle.kts` chỉ thêm hai lớp test vào `smokeTestInstalledApp`;
     `-XX:+DisableAttachMechanism`, `-XX:-HeapDumpOnOutOfMemoryError`, `-XX:+SuppressFatalErrorMessage`,
     `-XX:ErrorFile=NUL`, `-XX:-CreateCoredumpOnCrash`, `-XX:-UsePerfData` và các bước kiểm tra cờ phát triển
     (`verifyPortableLauncher`, `verifyMsiJvmOptions`) không đổi. Gói `D/security/` (ngoài `windows/`) không có file nào
     bị sửa.

## Những gì đã kiểm tra và thấy ĐÚNG

1. **Thư viện:** không thêm dependency nào (`gradle/libs.versions.toml` không đổi); JNA/`jna-platform` đã có từ 5c lõi.
   `Dwmapi` được map tay vì `jna-platform` không có; `DwmSetWindowAttribute` chỉ nhận một BOOL 4 byte.
2. **Không có API Android 17, không có thư viện native mới** (font và icon là tài nguyên, không phải `.so`/`.dll`).
3. **Danh sách cấm SPEC 6.7:** không thêm crypto nào. `MessageDigest` chỉ xuất hiện trong `BundledFontsTest` để băm
   file font, không phải băm mật khẩu. Không có khoá, salt, nonce hay mật khẩu viết cứng mới.
4. **Đường dẫn file được chọn:** hộp lưu chỉ trả về đường dẫn; `withPackageExtension` thêm `.pdpkg` khi thiếu; bộ xuất
   vẫn không bao giờ ghi đè (`.part` tạo bằng `CREATE_NEW`, `target` không `REPLACE_EXISTING`). Vì vậy câu hỏi "thay
   thế file?" của `FOS_OVERWRITEPROMPT` không bao giờ dẫn tới ghi đè thật: người dùng đồng ý thay thì vẫn nhận lỗi
   "file đã có" (gây khó hiểu, nhưng an toàn). Danh sách ảnh được lọc theo đuôi rồi đi qua bộ chuẩn hoá ảnh cũ
   (giới hạn 64 MiB, Skia, bỏ EXIF), không đổi.
5. **Dải thông báo:** lỗi không mong muốn vẫn chỉ hiện tên loại lỗi; các chuỗi định dạng mới (`strings_*.properties`)
   chỉ chèn số đếm và tên tag, không có đường dẫn hay nội dung.
6. **`DraftExcerpt`:** chỉ xét 4 096 ký tự đầu (bản nháp có thể tới 16 MiB), cắt theo code point, không tách cặp
   surrogate; các regex đều có phần đuôi tuỳ chọn hoặc lớp ký tự phủ định, nên không có backtracking theo cấp số mũ trên
   đầu vào do người dùng gõ.
7. **Chủ đề tối của thanh tiêu đề:** dùng lại `hwndOf` (bắt lỗi JAWT, bỏ qua `FileDialog`), không tạo đường mới tới
   JAWT cho cửa sổ của thư viện.

## Tổng kết

Cao 0, Trung bình 1 (#3), Thấp 2 (#1, #2), Thông tin 2 (#4, #5). Chủ repo quyết định sửa cả 5 mục trên nhánh
`fix/review-5c-ui` (tách từ `phase-5c-ui`, PR vào `phase-5c-ui`) trước khi merge PR #31.

### Sau khi merge (2026-12-06)

- PR #32 (`fix/review-5c-ui`) được merge vào `phase-5c-ui` lúc 01:40:31Z, rồi PR #31 (`phase-5c-ui`) vào `main` lúc
  01:44:15Z (`949c591`), **trước** khi review lại các bản sửa #1–#5. Vì vậy việc review lại làm trên `main` (từ
  `949c591` trở đi), không làm trên nhánh. Các nhánh `phase-5c-ui` và `fix/review-5c-ui` đã xoá.
- CI của lần push `949c591` lên `main` (run `47594610771`, lần 1): job `apk` pass, job `check` **fail** do 2 test, 387
  test chạy, 2 lỗi, 1 bỏ qua:
  - `WindowsFileDialogTest` › "a save dialog is modal to the app window and Esc-like closing cancels it":
    `AssertionError` (log CI chỉ trỏ tới `showThenClose`, không in câu assert nào hỏng);
  - `LockUxTest` › "the fifth wrong password shows the countdown at once and disables the field and the button":
    `ComposeTimeoutException` ở `waitUntil` (dòng 87, chờ bộ đếm lần sai và dòng báo lỗi quá 10 s).
- Nguyên nhân: **test chập chờn**, không phải lỗi code. Cây của `949c591` giống hệt `b6f4647`, mà CI của PR #31 trên
  `b6f4647` đã pass; chạy lại job lỗi (lần 2) pass. Trên máy dev, 2 lớp test chạy riêng 6 lần và cả bộ
  `:desktopApp:jvmTest` chạy 3 lần: đều pass, không tái hiện được. Cả hai test chờ theo thời gian thật (hộp thoại COM
  thật trên runner Windows; `waitUntil` của Compose chờ việc nền trên `Dispatchers.IO`/`Swing`). Chủ repo quyết định
  không sửa ở đợt này; không có PR sửa. Nếu lỗi lặp lại: bật `exceptionFormat = FULL` cho log test trên CI để có câu
  assert, rồi thay các chờ theo thời gian bằng latch hoặc đồng hồ giả lập.
