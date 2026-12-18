# Builds the portable desktop app (SPEC 5.6: the default distribution, no MSI) and prints the zip path and SHA-256.
# Needs a JDK with jlink and jpackage for packaging only (SPEC 5.6: Eclipse Temurin 25 in D:\dev\jdk-temurin-25 by
# default; -Jdk <dir> or $env:PD_PACKAGING_JDK to override). Gradle itself still runs on the Android Studio JBR.
param([string]$Jdk = $(if ($env:PD_PACKAGING_JDK) { $env:PD_PACKAGING_JDK } else { 'D:\dev\jdk-temurin-25' }))
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)

# SPEC 9.3: only the JDK whose SHA-256 was checked (Eclipse Temurin 25.0.5.1+2); change both together.
$release = Join-Path $Jdk 'release'
$expected = @('IMPLEMENTOR="Eclipse Adoptium"', 'JAVA_RUNTIME_VERSION="25.0.5.1+2-LTS"')
foreach ($line in $expected) {
  if (-not (Test-Path $release) -or -not (Select-String -Path $release -SimpleMatch $line -Quiet)) {
    throw "The packaging JDK in $Jdk is not the one SPEC 9.3 names (missing: $line)"
  }
}
$env:JAVA_HOME = 'D:\dev\android-sdk\jbr'

.\gradlew.bat :desktopApp:portableZip "-PpackagingJdk=$Jdk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

# The version this build packaged (old NhatKy-* folders from earlier versions may still be in build\portable).
$version = (Select-String -Path desktopApp\build.gradle.kts -Pattern '^val appVersion\s*=\s*"([^"]+)"').Matches[0].Groups[1].Value
if ((Get-Content "desktopApp\build\portable\NhatKy-$version\version.txt" -Raw).Trim() -ne $version) {
  throw "desktopApp\build\portable\NhatKy-$version\version.txt does not say $version"
}
$stamp = Get-Date -Format 'yyyyMMdd-HHmm'
$out = 'build\desktop'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$target = Join-Path $out "NhatKy-$version-$stamp.zip"
Copy-Item "desktopApp\build\portable\NhatKy-$version.zip" $target -Force
$hash = (Get-FileHash $target -Algorithm SHA256).Hash.ToLower()
Write-Host ""
Write-Host "ZIP:     $(Resolve-Path $target)"
Write-Host "SHA-256: $hash"
