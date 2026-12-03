# Checks that an APK runs on devices with 16 KB memory pages (SPEC 1.5, 11.1 Phase 0):
#  1. zipalign -c -P 16: .so files are stored uncompressed at 16 KB-aligned offsets inside the APK.
#  2. Reads the ELF header of every .so (in memory, never extracted to disk): every PT_LOAD segment must have
#     p_align >= 16 KB. Needed because zipalign does not look inside .so files.
param([Parameter(Mandatory = $true)][string]$Apk)
$ErrorActionPreference = 'Stop'

# CI (GitHub Actions) sets ANDROID_HOME; the development machine uses its local SDK.
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { 'C:\Users\Sammy\AppData\Local\Android\sdk' }
$zipalign = Get-ChildItem "$sdk\build-tools\*\zipalign.exe" | Sort-Object FullName | Select-Object -Last 1
& $zipalign.FullName -c -P 16 -v 4 $Apk | Select-String -Pattern '\.so|Verification' | ForEach-Object { Write-Host $_ }
if ($LASTEXITCODE -ne 0) { Write-Host "zipalign -P 16: FAIL ($Apk)"; exit 1 }
Write-Host "zipalign -P 16: PASS"

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $Apk))
$bad = 0; $count = 0
try {
  foreach ($e in $zip.Entries | Where-Object { $_.FullName -like 'lib/*.so' }) {
    $ms = New-Object IO.MemoryStream
    $s = $e.Open(); $s.CopyTo($ms); $s.Close()
    $b = $ms.ToArray()
    $is64 = $b[4] -eq 2
    if ($is64) {
      $phoff = [BitConverter]::ToUInt64($b, 0x20); $phentsize = [BitConverter]::ToUInt16($b, 0x36); $phnum = [BitConverter]::ToUInt16($b, 0x38)
    } else {
      $phoff = [BitConverter]::ToUInt32($b, 0x1c); $phentsize = [BitConverter]::ToUInt16($b, 0x2a); $phnum = [BitConverter]::ToUInt16($b, 0x2c)
    }
    $aligns = @()
    for ($i = 0; $i -lt $phnum; $i++) {
      $o = [int]($phoff + $i * $phentsize)
      if ([BitConverter]::ToUInt32($b, $o) -eq 1) {
        $aligns += if ($is64) { [BitConverter]::ToUInt64($b, $o + 0x30) } else { [BitConverter]::ToUInt32($b, $o + 0x1c) }
      }
    }
    $ok = ($aligns | Where-Object { $_ -lt 0x4000 }).Count -eq 0
    $count++
    if (-not $ok) { $bad++ }
    $status = if ($ok) { 'PASS' } else { 'FAIL' }
    Write-Host ("ELF {0} {1}  LOAD align = {2}" -f $status, $e.FullName, (($aligns | ForEach-Object { '0x{0:x}' -f $_ }) -join ', '))
  }
} finally { $zip.Dispose() }

if ($bad -gt 0) { Write-Host "ELF 16 KB: FAIL ($bad/$count .so files)"; exit 1 }
Write-Host "ELF 16 KB: PASS ($count .so files)"
exit 0
