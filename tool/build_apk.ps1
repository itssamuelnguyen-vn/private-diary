# Builds the release APK, copies it to build\apk\ with its SHA-256 (.sha256 next to it), checks 16 KB page alignment
# and the shipped manifest and code (tool/verify_release_apk.ps1). Release 1.0 ships the offline flavor only (no
# network permission); the full flavor waits for 1.1 (owner, 2026-12-17; SPEC 2.4, 9.3).
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$env:JAVA_HOME = 'D:\dev\android-sdk\jbr'

$app = 'privatediary'
# Windows PowerShell 5.1 (the build task runs powershell.exe): a pipeline of $null still runs ForEach-Object once with
# $_ = $null, so every read below checks for "no match" itself instead of indexing into what is not there.
function Get-FirstMatch([string]$path, [string]$pattern) {
  $hit = Select-String -Path $path -Pattern $pattern | Select-Object -First 1
  if ($null -eq $hit) { return $null }
  $value = $hit.Matches[0].Groups[1].Value
  if ($value) { return $value }
  return $null
}

$version = Get-FirstMatch 'androidApp\build.gradle.kts' 'versionName\s*=\s*"([^"]+)"'
if (-not $version) { throw 'No versionName in androidApp\build.gradle.kts' }
$stamp = Get-Date -Format 'yyyyMMdd-HHmm'

# SPEC 9.3: signed with the owner's release key (README, "Release key"). The password is asked here, kept in memory
# only, handed to this one Gradle run through PD_RELEASE_KEY_PASSWORD, then removed; the Gradle daemon that saw it
# is stopped.
if (-not (Test-Path 'keystore.properties')) { throw 'keystore.properties is missing (README, "Release key")' }
function Get-KeyProperty([string]$name) {
  Get-FirstMatch 'keystore.properties' ('^\s*' + [regex]::Escape($name) + '\s*=\s*(.*?)\s*$')
}
$storeFile = Get-KeyProperty 'storeFile'
$keyAlias = Get-KeyProperty 'keyAlias'
if (-not $storeFile) { throw 'keystore.properties has no "storeFile=..." line (README, "Release key")' }
if (-not $keyAlias) { throw 'keystore.properties has no "keyAlias=..." line (README, "Release key")' }
if (-not (Test-Path -LiteralPath $storeFile)) { throw "The release key named in keystore.properties is not there: $storeFile" }
# The certificate the APKs must carry (README, "Release key"): another key would not install over the app. Empty
# until the first signed build pins it below.
$certSha256 = Get-KeyProperty 'certSha256'
if ($certSha256 -and $certSha256 -notmatch '^[0-9A-Fa-f:]{64,}$') {
  throw 'keystore.properties: certSha256 is not a SHA-256 fingerprint (hexadecimal, colons allowed)'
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
    # 5.1 turns any stderr line of a redirected native command into an error, which 'Stop' would throw before the
    # exit code is read: 'Continue' while keytool runs, then the exit code decides. Its output holds no secret.
    $ErrorActionPreference = 'Continue'
    $listing = & $keytool -list -v -keystore $storeFile -alias $keyAlias -storepass:env PD_RELEASE_KEY_PASSWORD 2>&1 |
      ForEach-Object { "$_" }
    $keytoolExit = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($keytoolExit -ne 0) { throw 'keytool could not read the release key: wrong password, file or alias?' }
    $hit = $listing | Select-String -Pattern 'SHA256:\s*([0-9A-Fa-f:]{64,})' | Select-Object -First 1
    if ($null -eq $hit) { throw 'keytool printed no SHA-256 fingerprint for the release key' }
    $certSha256 = $hit.Matches[0].Groups[1].Value
    # On a line of its own, even if the file does not end with a line break.
    $raw = [IO.File]::ReadAllText((Resolve-Path 'keystore.properties'))
    $lead = if ($raw.Length -gt 0 -and -not $raw.EndsWith("`n")) { [Environment]::NewLine } else { '' }
    [IO.File]::AppendAllText((Resolve-Path 'keystore.properties'), "$lead" + "certSha256=$certSha256" + [Environment]::NewLine)
    Write-Host "Pinned the release certificate in keystore.properties (SHA-256): $certSha256"
  }
  # The Kotlin compiler runs inside Gradle, so no Kotlin daemon outlives this build with the password in its environment.
  # Quoted: Windows PowerShell 5.1 splits an unquoted argument at its first dot when it calls a .bat file, and Gradle
  # took ".compiler.execution.strategy=in-process" for a task name.
  .\gradlew.bat :androidApp:assembleOfflineRelease "-Pkotlin.compiler.execution.strategy=in-process"
  $code = $LASTEXITCODE
} finally {
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
  Remove-Item Env:PD_RELEASE_KEY_PASSWORD -ErrorAction SilentlyContinue
  .\gradlew.bat --stop | Out-Null
}
if ($code -ne 0) { exit $code }

$out = 'build\apk'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$name = "$app-$version-$stamp.apk"
$apk = Join-Path $out $name
Copy-Item 'androidApp\build\outputs\apk\offline\release\androidApp-offline-release.apk' $apk -Force
& "$PSScriptRoot\verify_16kb.ps1" -Apk $apk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$PSScriptRoot\verify_release_apk.ps1" -Apk $apk -Signed -CertSha256 $certSha256
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
# What the user checks before installing (README, "Check the download"): the sha256sum format, "<hash>  <file name>".
$sha256 = (Get-FileHash -Algorithm SHA256 -LiteralPath $apk).Hash.ToLowerInvariant()
Set-Content -LiteralPath "$apk.sha256" -Value "$sha256  $name" -Encoding Ascii
Write-Host ""
Write-Host "APK: $(Resolve-Path $apk)"
Write-Host "SHA-256: $sha256"
