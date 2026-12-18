# Every adb command that deletes app data or reads inside an app goes through this script (owner, 2026-12-18): uninstall,
# pm clear, pm uninstall, run-as. It refuses any of them aimed at the release package app.privatediary, which holds the
# real diary; only the debug and benchmark builds (app.privatediary.debug, app.privatediary.benchmark) and their test
# APKs may be targeted. AdbGuardTest (androidApp unit tests) checks this script and that no other script in tool/
# runs those commands itself.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File tool\adb_guard.ps1 shell pm clear app.privatediary.debug
#   powershell -NoProfile -ExecutionPolicy Bypass -File tool\adb_guard.ps1 -DryRun uninstall app.privatediary
param(
    [switch]$DryRun,
    [Parameter(ValueFromRemainingArguments = $true)][string[]]$AdbArgs
)
$ErrorActionPreference = 'Stop'

$allowed = @('app.privatediary.debug', 'app.privatediary.benchmark', 'app.privatediary.debug.test',
    'app.privatediary.benchmark.test')
$line = ($AdbArgs -join ' ')
$destructive = $line -match '(^|\s)(uninstall|run-as)(\s|$)' -or $line -match '(^|\s)pm\s+(clear|uninstall)(\s|$)'
if ($destructive) {
    $targets = @($AdbArgs | ForEach-Object { $_ -split '\s+' } | Where-Object { $_ -match '^app\.privatediary(\.[A-Za-z0-9_.]+)?$' })
    $refused = @($targets | Where-Object { $allowed -notcontains $_ })
    if ($targets.Count -eq 0 -or $refused.Count -gt 0) {
        Write-Host "REFUSED: '$line' would reach a package other than the debug or benchmark build ($($refused -join ', '))."
        exit 3
    }
}
if ($DryRun) {
    Write-Output "ALLOWED: $line"
    exit 0
}
$sdkLine = Get-Content (Join-Path (Split-Path $PSScriptRoot -Parent) 'local.properties') |
    Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
if (-not $sdkLine) { throw 'local.properties has no sdk.dir' }
$sdk = ($sdkLine -replace '^sdk\.dir=', '') -replace '\\:', ':' -replace '\\\\', '\'
& (Join-Path $sdk 'platform-tools\adb.exe') @AdbArgs
exit $LASTEXITCODE
