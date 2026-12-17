# Builds the release APK of both flavors (full, offline), copies them to build\apk\, checks 16 KB page alignment and
# the shipped manifest and code (tool/verify_release_apk.ps1).
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$env:JAVA_HOME = 'D:\dev\android-sdk\jbr'

$app = 'privatediary'
$version = (Select-String -Path androidApp\build.gradle.kts -Pattern 'versionName\s*=\s*"([^"]+)"').Matches[0].Groups[1].Value
$stamp = Get-Date -Format 'yyyyMMdd-HHmm'

# SPEC 9.3: signed with the owner's release key (README, "Release key"). The password is asked here, kept in memory
# only, handed to this one Gradle run through PD_RELEASE_KEY_PASSWORD, then removed; the Gradle daemon that saw it
# is stopped.
if (-not (Test-Path 'keystore.properties')) { throw 'keystore.properties is missing (README, "Release key")' }
$secure = Read-Host -AsSecureString 'Release key password'
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
  $env:PD_RELEASE_KEY_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
  .\gradlew.bat :androidApp:assembleFullRelease :androidApp:assembleOfflineRelease
  $code = $LASTEXITCODE
} finally {
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
  Remove-Item Env:PD_RELEASE_KEY_PASSWORD -ErrorAction SilentlyContinue
  .\gradlew.bat --stop | Out-Null
}
if ($code -ne 0) { exit $code }

$out = 'build\apk'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$built = @()
foreach ($flavor in 'full', 'offline') {
  $apk = Join-Path $out "$app-$flavor-$version-$stamp.apk"
  Copy-Item "androidApp\build\outputs\apk\$flavor\release\androidApp-$flavor-release.apk" $apk -Force
  & "$PSScriptRoot\verify_16kb.ps1" -Apk $apk
  if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
  & "$PSScriptRoot\verify_release_apk.ps1" -Apk $apk -Signed
  if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
  $built += (Resolve-Path $apk)
}
Write-Host ""
foreach ($p in $built) { Write-Host "APK: $p" }
