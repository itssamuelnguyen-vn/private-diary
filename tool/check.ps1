# Runs ./gradlew check (detekt, Lint, unit tests, permission check) on the Windows side.
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$env:JAVA_HOME = 'D:\dev\android-sdk\jbr'

.\gradlew.bat check @args
exit $LASTEXITCODE
