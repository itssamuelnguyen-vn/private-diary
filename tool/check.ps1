# Chạy ./gradlew check (detekt, Lint, unit test, kiểm tra quyền) phía Windows.
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$env:JAVA_HOME = 'D:\dev\android-sdk\jbr'

.\gradlew.bat check @args
exit $LASTEXITCODE
