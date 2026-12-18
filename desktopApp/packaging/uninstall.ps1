# Gỡ Nhật Ký khỏi máy tính (SPEC 5.6): xoá thư mục app và shortcut "Nhật Ký". Dữ liệu (các bản nháp đã mã hoá ở
# %LOCALAPPDATA%\PrivateDiary) chỉ bị xoá khi người dùng trả lời riêng và gõ XOÁ; mặc định giữ nguyên.
#   powershell -NoProfile -ExecutionPolicy Bypass -File uninstall.ps1
param(
    [string]$InstallRoot = (Join-Path $env:LOCALAPPDATA 'Programs\NhatKy'),
    [string]$ShortcutDir = [Environment]::GetFolderPath('Programs'),
    # Không hỏi về dữ liệu, giữ nguyên (dùng khi thử nghiệm tự động).
    [switch]$KeepData
)
$ErrorActionPreference = 'Stop'

$dataDir = Join-Path $env:LOCALAPPDATA 'PrivateDiary'
$full = [IO.Path]::GetFullPath($InstallRoot).TrimEnd('\')
$data = [IO.Path]::GetFullPath($dataDir).TrimEnd('\')
if ($full -ieq $data -or $full.StartsWith($data + '\', [StringComparison]::OrdinalIgnoreCase) -or
    $data.StartsWith($full + '\', [StringComparison]::OrdinalIgnoreCase)) {
    throw "Thư mục cài đặt không được chứa hoặc nằm trong thư mục dữ liệu $dataDir"
}

$running = Get-CimInstance Win32_Process -Filter "Name='javaw.exe'" |
    Where-Object { $_.ExecutablePath -and $_.ExecutablePath.StartsWith($InstallRoot, [StringComparison]::OrdinalIgnoreCase) }
if ($running) { throw 'Nhật Ký đang chạy. Đóng app rồi chạy lại lệnh gỡ.' }

# Review 7e-D L8: only a folder named NhatKy, and in it only the installed versions, are deleted; a mistyped
# -InstallRoot (a shared folder) never loses the other programs in it.
if ((Split-Path -Leaf $full) -ne 'NhatKy') { throw "Thư mục cài đặt phải tên NhatKy: $InstallRoot" }

$lnk = Join-Path $ShortcutDir 'Nhật Ký.lnk'
if (Test-Path -LiteralPath $lnk) { Remove-Item -LiteralPath $lnk -Force }
if (Test-Path -LiteralPath $InstallRoot) {
    Get-ChildItem -LiteralPath $InstallRoot -Directory |
        Where-Object { $_.Name -match '^[0-9]+\.[0-9]+\.[0-9]+(\.partial)?$' } |
        Where-Object { -not ($_.Attributes -band [IO.FileAttributes]::ReparsePoint) } |
        ForEach-Object { Remove-Item -LiteralPath $_.FullName -Recurse -Force }
    if (-not (Get-ChildItem -LiteralPath $InstallRoot -Force | Select-Object -First 1)) {
        Remove-Item -LiteralPath $InstallRoot -Force
    } else {
        Write-Host "Còn tệp khác trong $InstallRoot (không phải bản cài của Nhật Ký): giữ nguyên."
    }
}
Write-Host "Đã gỡ Nhật Ký (thư mục app và shortcut)."

if ($KeepData -or -not (Test-Path -LiteralPath $dataDir)) { return }
Write-Host ""
Write-Host "Dữ liệu vẫn còn ở $dataDir (các bản nháp chưa gửi, đã mã hoá)."
Write-Host "Xoá dữ liệu là mất vĩnh viễn mọi bản nháp chưa gửi sang điện thoại."
$answer = Read-Host 'Gõ XOÁ để xoá cả dữ liệu, hoặc Enter để giữ lại'
$normalized = $answer.Trim().Normalize([Text.NormalizationForm]::FormC).ToUpperInvariant()
if ($normalized -eq 'XOÁ' -or $normalized -eq 'XÓA') {
    Remove-Item -LiteralPath $dataDir -Recurse -Force
    Write-Host "Đã xoá dữ liệu."
} else {
    Write-Host "Giữ nguyên dữ liệu."
}
