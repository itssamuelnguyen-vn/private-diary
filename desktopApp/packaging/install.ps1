# Cài hoặc cập nhật Nhật Ký trên máy tính (SPEC 5.6). Chạy từ thư mục đã giải nén:
#   powershell -NoProfile -ExecutionPolicy Bypass -File install.ps1
# Không cần quyền admin, không có file thực thi chưa ký số: shortcut chạy javaw.exe (có chữ ký của Eclipse Foundation)
# của JRE đi kèm. Mỗi phiên bản nằm trong thư mục riêng <InstallRoot>\<phiên bản>; shortcut "Nhật Ký" trong Start Menu
# trỏ sang bản vừa cài; chỉ giữ thêm bản liền trước để quay lại khi cần.
# KHÔNG BAO GIỜ đụng vào thư mục dữ liệu %LOCALAPPDATA%\PrivateDiary (bản nháp đã mã hoá).
param(
    [string]$InstallRoot = (Join-Path $env:LOCALAPPDATA 'Programs\NhatKy'),
    [string]$ShortcutDir = [Environment]::GetFolderPath('Programs'),
    # Chỉ in tham số dòng lệnh của shortcut rồi thoát (dùng cho task Gradle verifyPortableLauncher).
    [switch]$PrintArguments
)
$ErrorActionPreference = 'Stop'

$source = $PSScriptRoot
$version = (Get-Content -LiteralPath (Join-Path $source 'version.txt') -Raw).Trim()
# Review 7e-D L8: the version names a folder that is deleted and replaced, so it must be a plain version number.
if ($version -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$') { throw "version.txt không hợp lệ: $version" }
$dataDir = Join-Path $env:LOCALAPPDATA 'PrivateDiary'
$shortcutName = 'Nhật Ký.lnk'

function Assert-NotDataDirectory([string]$path) {
    $full = [IO.Path]::GetFullPath($path).TrimEnd('\')
    $data = [IO.Path]::GetFullPath($dataDir).TrimEnd('\')
    if ($full -ieq $data -or $full.StartsWith($data + '\', [StringComparison]::OrdinalIgnoreCase) -or
        $data.StartsWith($full + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw "Thư mục cài đặt không được chứa hoặc nằm trong thư mục dữ liệu $dataDir"
    }
}

# Tham số của shortcut: các cờ JVM trong jvm-options.txt ($APPDIR = thư mục app của bản này), classpath, lớp main.
function Get-LauncherArguments([string]$versionDir) {
    $appDir = Join-Path $versionDir 'app'
    $options = Get-Content -LiteralPath (Join-Path $source 'jvm-options.txt') |
        Where-Object { $_.Trim() -ne '' -and -not $_.StartsWith('#') } |
        ForEach-Object { $_.Replace('$APPDIR', $appDir) } |
        ForEach-Object { if ($_.Contains(' ')) { '"' + $_ + '"' } else { $_ } }
    $classpath = '"' + (Join-Path $appDir '*') + '"'
    (@($options) + @('-cp', $classpath, 'app.privatediary.desktop.MainKt')) -join ' '
}

Assert-NotDataDirectory $InstallRoot
$target = Join-Path $InstallRoot $version
$arguments = Get-LauncherArguments $target
# Cờ privatediary.dev.* chỉ dành cho bản phát triển (gradlew run), ví dụ cờ tắt chặn chụp màn hình: bản cài không
# bao giờ được mang chúng (SPEC 9.2).
if ($arguments.Contains('privatediary.dev.')) {
    throw 'jvm-options.txt có cờ chỉ dành cho bản phát triển (privatediary.dev.*): không cài.'
}
if ($PrintArguments) {
    Write-Output $arguments
    return
}

# Review 7e-D L8: only a folder named NhatKy is ever filled and pruned, so a mistyped -InstallRoot (a shared folder such
# as %LOCALAPPDATA%\Programs) never loses the other programs in it.
if ((Split-Path -Leaf ([IO.Path]::GetFullPath($InstallRoot).TrimEnd('\'))) -ne 'NhatKy') {
    throw "Thư mục cài đặt phải tên NhatKy: $InstallRoot"
}

# A folder of one installed version: <InstallRoot>\<x.y.z>[.partial], never the data directory.
function Assert-VersionFolder([string]$path) {
    Assert-NotDataDirectory $path
    $parent = [IO.Path]::GetFullPath((Split-Path -Parent $path)).TrimEnd('\')
    $root = [IO.Path]::GetFullPath($InstallRoot).TrimEnd('\')
    if ($parent -ine $root -or (Split-Path -Leaf $path) -notmatch '^[0-9]+\.[0-9]+\.[0-9]+(\.partial)?$') {
        throw "Không xoá thư mục ngoài các phiên bản đã cài: $path"
    }
}

$running = Get-CimInstance Win32_Process -Filter "Name='javaw.exe'" |
    Where-Object { $_.ExecutablePath -and $_.ExecutablePath.StartsWith($InstallRoot, [StringComparison]::OrdinalIgnoreCase) }
if ($running) { throw 'Nhật Ký đang chạy. Đóng app rồi chạy lại lệnh cài.' }

# Chép vào thư mục tạm rồi đổi tên: không bao giờ để lại một phiên bản cài dở.
New-Item -ItemType Directory -Force -Path $InstallRoot | Out-Null
$staging = "$target.partial"
if (Test-Path -LiteralPath $staging) { Assert-VersionFolder $staging; Remove-Item -LiteralPath $staging -Recurse -Force }
New-Item -ItemType Directory -Path $staging | Out-Null
foreach ($item in 'runtime', 'app', 'NhatKy.ico', 'jvm-options.txt', 'version.txt', 'uninstall.ps1') {
    Copy-Item -LiteralPath (Join-Path $source $item) -Destination $staging -Recurse
}
if (Test-Path -LiteralPath $target) { Assert-VersionFolder $target; Remove-Item -LiteralPath $target -Recurse -Force }
Rename-Item -LiteralPath $staging -NewName $version

$javaw = Join-Path $target 'runtime\bin\javaw.exe'
$signature = Get-AuthenticodeSignature -LiteralPath $javaw
if ($signature.Status -ne 'Valid') { throw "javaw.exe không có chữ ký hợp lệ: $($signature.Status)" }

New-Item -ItemType Directory -Force -Path $ShortcutDir | Out-Null
$lnk = Join-Path $ShortcutDir $shortcutName
# WScript.Shell saves through the ANSI code page ("ậ" would become "?"): write an ASCII name, check it, then rename.
$asciiLnk = Join-Path $ShortcutDir ("NhatKy-" + [guid]::NewGuid().ToString('N') + '.lnk')
$shell = New-Object -ComObject WScript.Shell
$shortcut = $shell.CreateShortcut($asciiLnk)
$shortcut.TargetPath = $javaw
$shortcut.Arguments = $arguments
$shortcut.WorkingDirectory = $target
$shortcut.IconLocation = (Join-Path $target 'NhatKy.ico') + ',0'
$shortcut.Description = 'Nhật Ký'
$shortcut.Save()

# Đọc lại shortcut: đủ mọi cờ JVM (SPEC 9.2) và đường dẫn thư viện (SPEC 5.6), đúng javaw.exe và icon của app.
$check = $shell.CreateShortcut($asciiLnk)
$required = Get-Content -LiteralPath (Join-Path $source 'jvm-options.txt') |
    Where-Object { $_.StartsWith('-') } |
    ForEach-Object { $_.Replace('$APPDIR', (Join-Path $target 'app')) }
$missing = $required | Where-Object { -not $check.Arguments.Contains($_) }
if ($missing -or $check.TargetPath -ne $javaw -or -not $check.IconLocation.StartsWith((Join-Path $target 'NhatKy.ico'))) {
    Remove-Item -LiteralPath $asciiLnk -Force
    throw "Shortcut sai: thiếu $($missing -join ', ')"
}
Move-Item -LiteralPath $asciiLnk -Destination $lnk -Force

# Chỉ giữ bản vừa cài và bản liền trước. Chỉ xoá thư mục là một bản cài thật (tên là số phiên bản, có javaw.exe).
Get-ChildItem -LiteralPath $InstallRoot -Directory |
    Where-Object { $_.Name -ne $version -and $_.Name -match '^[0-9]+\.[0-9]+\.[0-9]+$' } |
    Where-Object { -not ($_.Attributes -band [IO.FileAttributes]::ReparsePoint) } |
    Where-Object { Test-Path -LiteralPath (Join-Path $_.FullName 'runtime\bin\javaw.exe') } |
    Sort-Object { try { [version]$_.Name } catch { [version]'0.0' } } -Descending |
    Select-Object -Skip 1 |
    ForEach-Object { Assert-VersionFolder $_.FullName; Remove-Item -LiteralPath $_.FullName -Recurse -Force }

Write-Host "Đã cài Nhật Ký $version vào $target"
Write-Host "Shortcut: $lnk"
