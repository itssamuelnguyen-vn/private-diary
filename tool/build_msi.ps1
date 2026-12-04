# Builds the desktop installer (SPEC 5.6) and prints its path and SHA-256 (README: users check it before installing).
# Needs a JDK with jpackage for packaging only (SPEC 5.6: Eclipse Temurin 25 in D:\dev\jdk-temurin-25 by default;
# -Jdk <dir> or $env:PD_PACKAGING_JDK to override). Gradle itself still runs on the Android Studio JBR.
param([string]$Jdk = $(if ($env:PD_PACKAGING_JDK) { $env:PD_PACKAGING_JDK } else { 'D:\dev\jdk-temurin-25' }))
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$env:JAVA_HOME = 'D:\dev\android-sdk\jbr'
if (-not $Jdk) { throw 'Give a JDK with jpackage: -Jdk <dir> or $env:PD_PACKAGING_JDK' }

.\gradlew.bat :desktopApp:packageMsi "-PpackagingJdk=$Jdk"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$version = (Select-String -Path desktopApp\build.gradle.kts -Pattern 'packageVersion\s*=\s*"([^"]+)"').Matches[0].Groups[1].Value
$stamp = Get-Date -Format 'yyyyMMdd-HHmm'
$msi = Get-ChildItem 'desktopApp\build\compose\binaries\main\msi\*.msi' | Sort-Object LastWriteTime | Select-Object -Last 1
$out = 'build\msi'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$target = Join-Path $out "NhatKy-$version-$stamp.msi"
Copy-Item $msi.FullName $target -Force
$hash = (Get-FileHash $target -Algorithm SHA256).Hash.ToLower()
Write-Host ""
Write-Host "MSI:     $(Resolve-Path $target)"
Write-Host "SHA-256: $hash"
