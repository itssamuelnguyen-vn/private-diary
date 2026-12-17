# Checks a release APK the way it ships (SPEC 9.1, 9.3), with the tools of the Android SDK:
#  1. aapt2: the manifest inside the APK is not debuggable, not test-only, and allowBackup is false.
#  2. dexdump: no code calls android.util.Log (R8 removes them: proguard-rules.pro, -assumenosideeffects).
# The dex files are copied out of the APK into build\apk-check (app code, no user data) and removed afterwards.
#  3. With -Signed (the owner's build): apksigner verifies the signature, the certificate is not a debug one, and with
#     -CertSha256 it is exactly the owner's release certificate.
#     CI builds release APKs unsigned (-PunsignedRelease) and checks 1 and 2 only.
param([Parameter(Mandatory = $true)][string]$Apk, [switch]$Signed, [string]$CertSha256)
$ErrorActionPreference = 'Stop'

$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { 'C:\Users\Sammy\AppData\Local\Android\sdk' }
$tools = Get-ChildItem "$sdk\build-tools\*" -Directory | Sort-Object { [version]($_.Name -replace '-.*', '') } | Select-Object -Last 1
$aapt2 = Join-Path $tools.FullName 'aapt2.exe'
$dexdump = Join-Path $tools.FullName 'dexdump.exe'

$manifest = & $aapt2 dump xmltree --file AndroidManifest.xml $Apk
if ($LASTEXITCODE -ne 0) { Write-Host "aapt2 failed on $Apk"; exit 1 }
# aapt2 prints e.g. "A: http://schemas.android.com/apk/res/android:debuggable(0x0101000f)=true".
$flags = $manifest | Select-String -Pattern ':(debuggable|testOnly)\(0x[0-9a-f]+\)=(true|0xffffffff|-1)'
if ($flags) { $flags | ForEach-Object { Write-Host $_ }; Write-Host "Manifest: FAIL (debuggable or testOnly)"; exit 1 }
if (-not ($manifest | Select-String -Pattern ':allowBackup\(0x[0-9a-f]+\)=false')) { Write-Host "Manifest: FAIL (allowBackup is not false)"; exit 1 }
Write-Host "Manifest: PASS (not debuggable, not test-only, no Android backup)"

$work = Join-Path (Split-Path $PSScriptRoot -Parent) 'build\apk-check'
Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $work | Out-Null
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $Apk))
$calls = @()
try {
  foreach ($e in $zip.Entries | Where-Object { $_.FullName -match '^classes\d*\.dex$' }) {
    $dex = Join-Path $work $e.FullName
    [IO.Compression.ZipFileExtensions]::ExtractToFile($e, $dex, $true)
    $calls += & $dexdump -d $dex | Select-String -Pattern 'Landroid/util/Log;\.(v|d|i|w|e|wtf|println):'
    if ($LASTEXITCODE -ne 0) { Write-Host "dexdump failed on $($e.FullName)"; exit 1 }
  }
} finally {
  $zip.Dispose()
  Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
}
if ($calls.Count -gt 0) {
  $calls | Select-Object -First 20 | ForEach-Object { Write-Host $_ }
  Write-Host "Log calls: FAIL ($($calls.Count) calls to android.util.Log)"
  exit 1
}
Write-Host "Log calls: PASS (none)"

if ($Signed) {
  $apksigner = Join-Path $tools.FullName 'apksigner.bat'
  $certs = & $apksigner verify --print-certs $Apk
  if ($LASTEXITCODE -ne 0) { Write-Host "Signature: FAIL (apksigner verify)"; exit 1 }
  if ($certs | Select-String -Pattern 'CN=Android Debug' -SimpleMatch) { Write-Host "Signature: FAIL (debug certificate)"; exit 1 }
  if ($CertSha256) {
    $want = ($CertSha256 -replace '[^0-9A-Fa-f]', '').ToLower()
    $digests = $certs | Select-String -Pattern 'certificate SHA-256 digest: ([0-9a-f]+)' | ForEach-Object { $_.Matches[0].Groups[1].Value }
    if ($digests -notcontains $want) { Write-Host "Signature: FAIL (not the release certificate named in keystore.properties)"; exit 1 }
  }
  Write-Host "Signature: PASS (release key)"
}
