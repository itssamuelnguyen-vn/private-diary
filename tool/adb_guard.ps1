# Every adb command that deletes app data or reads inside an app goes through this script (owner, 2026-12-18): uninstall,
# pm clear, pm uninstall, cmd package clear/uninstall, run-as, rm. Rules:
#   - A command that names the release package app.privatediary (the real diary) is refused, unless it is one of the
#     read-only commands below (dumpsys, pm list, pm path, cmd package list, bmgr backupnow, am force-stop, am start).
#   - A destructive command may only target the debug and benchmark builds and their test APKs; the old test APK
#     app.privatediary.test (before 2026-12-18) may only be uninstalled.
#   - A destructive command, or one that names the release package, may not contain shell punctuation (; & | quotes
#     backquote $ ( ) < > newline): one guarded call runs exactly one command on the phone.
# AdbGuardTest (androidApp unit tests) checks this script and that no other script runs those commands itself.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File tool\adb_guard.ps1 shell pm clear app.privatediary.debug
#   powershell -NoProfile -ExecutionPolicy Bypass -File tool\adb_guard.ps1 -DryRun uninstall app.privatediary
param(
    [switch]$DryRun,
    [Parameter(ValueFromRemainingArguments = $true)][string[]]$AdbArgs
)
$ErrorActionPreference = 'Stop'

function Refuse([string]$why) {
    Write-Host "REFUSED: '$line': $why"
    exit 3
}

$testPackages = @('app.privatediary.debug', 'app.privatediary.benchmark', 'app.privatediary.debug.test',
    'app.privatediary.benchmark.test')
$line = ($AdbArgs -join ' ')
$command = ($line -replace '^\s*shell\s+', '').Trim()
$namesRelease = $line -match 'app\.privatediary(?![\w.])'
$destructive = $line -match '(^|\s)(uninstall|run-as|rm)(\s|$)' -or
    $line -match '(^|\s)pm\s+(clear|uninstall|trim-caches)(\s|$)' -or
    $line -match '(^|\s)cmd\s+package\s+(clear|uninstall|trim-caches)(\s|$)'
$readOnly = $command -match '^(dumpsys|pm\s+list|pm\s+path|cmd\s+package\s+list|bmgr\s+backupnow|am\s+force-stop|am\s+start)(\s|$)'

if (($destructive -or $namesRelease) -and $line -match '[;&|`$()<>''"\r\n]') {
    Refuse 'shell punctuation in a command that deletes data or names the release package'
}
if ($namesRelease -and ($destructive -or -not $readOnly)) {
    Refuse 'it names the release package app.privatediary (the real diary)'
}
if ($destructive) {
    $targets = @($AdbArgs | ForEach-Object { $_ -split '\s+' } | Where-Object { $_ -match '^app\.privatediary(\.[A-Za-z0-9_.]+)?$' })
    $uninstallOnly = $line -match '(^|\s)uninstall(\s|$)'
    $allowed = if ($uninstallOnly) { $testPackages + 'app.privatediary.test' } else { $testPackages }
    $refused = @($targets | Where-Object { $allowed -notcontains $_ })
    if ($targets.Count -eq 0 -or $refused.Count -gt 0) {
        Refuse "it would reach a package other than the debug or benchmark build ($($refused -join ', '))"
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
