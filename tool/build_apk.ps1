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
# The certificate the APKs must carry (README, "Release key"): another key would not install over the app.
$certSha256 = (Select-String -Path keystore.properties -Pattern '^\s*certSha256\s*=\s*([0-9A-Fa-f:]+)\s*$').Matches |
  ForEach-Object { $_.Groups[1].Value } | Select-Object -First 1
function Get-KeyProperty([string]$name) {
  (Select-String -Path keystore.properties -Pattern "^\s*$name\s*=\s*(.+?)\s*$").Matches |
    ForEach-Object { $_.Groups[1].Value } | Select-Object -First 1
}
# APKs of an earlier build must never pass for this one.
Remove-Item 'androidApp\build\outputs\apk\*\release\*.apk' -ErrorAction SilentlyContinue
$secure = Read-Host -AsSecureString 'Release key password'
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
  $env:PD_RELEASE_KEY_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
  if (-not $certSha256) {
    # First build with this key: its certificate is read with the password just typed and pinned in
    # keystore.properties (a public value). Every later APK must carry exactly this certificate.
    $keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
    $listing = & $keytool -list -v -keystore (Get-KeyProperty 'storeFile') -alias (Get-KeyProperty 'keyAlias') -storepass:env PD_RELEASE_KEY_PASSWORD 2>&1
    if ($LASTEXITCODE -ne 0) { throw 'keytool could not read the release key (wrong password, file or alias?)' }
    $certSha256 = ($listing | Select-String -Pattern 'SHA256:\s*([0-9A-Fa-f:]{64,})').Matches |
      ForEach-Object { $_.Groups[1].Value } | Select-Object -First 1
    if (-not $certSha256) { throw 'keytool printed no SHA-256 fingerprint for the release key' }
    Add-Content -Path keystore.properties -Value "certSha256=$certSha256"
    Write-Host "Pinned the release certificate in keystore.properties (SHA-256): $certSha256"
  }
  # The Kotlin compiler runs inside Gradle, so no Kotlin daemon outlives this build with the password in its environment.
  .\gradlew.bat :androidApp:assembleFullRelease :androidApp:assembleOfflineRelease -Pkotlin.compiler.execution.strategy=in-process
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
  & "$PSScriptRoot\verify_release_apk.ps1" -Apk $apk -Signed -CertSha256 $certSha256
  if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
  $built += (Resolve-Path $apk)
}
Write-Host ""
foreach ($p in $built) { Write-Host "APK: $p" }
