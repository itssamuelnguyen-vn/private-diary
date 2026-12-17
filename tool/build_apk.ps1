# Builds the release APK of both flavors (full, offline), copies them to build\apk\, checks 16 KB page alignment and
# the shipped manifest and code (tool/verify_release_apk.ps1).
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$env:JAVA_HOME = 'D:\dev\android-sdk\jbr'

$app = 'privatediary'
$version = (Select-String -Path androidApp\build.gradle.kts -Pattern 'versionName\s*=\s*"([^"]+)"').Matches[0].Groups[1].Value
$stamp = Get-Date -Format 'yyyyMMdd-HHmm'

.\gradlew.bat :androidApp:assembleFullRelease :androidApp:assembleOfflineRelease
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$out = 'build\apk'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$built = @()
foreach ($flavor in 'full', 'offline') {
  $apk = Join-Path $out "$app-$flavor-$version-$stamp.apk"
  Copy-Item "androidApp\build\outputs\apk\$flavor\release\androidApp-$flavor-release.apk" $apk -Force
  & "$PSScriptRoot\verify_16kb.ps1" -Apk $apk
  if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
  & "$PSScriptRoot\verify_release_apk.ps1" -Apk $apk
  if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
  $built += (Resolve-Path $apk)
}
Write-Host ""
foreach ($p in $built) { Write-Host "APK: $p" }
