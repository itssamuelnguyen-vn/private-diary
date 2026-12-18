# Process-death checks on a plugged-in phone (owner, 2026-12-17): see
# androidApp/src/androidTest/kotlin/app/privatediary/data/ProcessDeathInstrumentedTest.kt.
# Each test runs twice: "kill" ends with "Process crashed" (expected), then "check" opens the diary again.
#
# Before: install the offlineDebug app and its test APK. They are app.privatediary.debug and app.privatediary.debug.test,
# apart from the release app and its data (owner, 2026-12-18); the tests delete only the debug app's data.
#   cmd.exe /c "set JAVA_HOME=D:\dev\android-sdk\jbr&& gradlew.bat :androidApp:installOfflineDebug :androidApp:installOfflineDebugAndroidTest"
param(
    [string[]]$Tests = @('manualBackup', 'autoBackup', 'restoreReplace', 'addPhotoAfterItsFile',
        'addPhotoInItsTransaction', 'importPackage'),
    [string[]]$KillWith = @('forceStop', 'signal')
)
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)

$sdkLine = Get-Content local.properties | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
if (-not $sdkLine) { throw 'local.properties has no sdk.dir' }
$sdk = ($sdkLine -replace '^sdk\.dir=', '') -replace '\\:', ':' -replace '\\\\', '\'
$adb = Join-Path $sdk 'platform-tools\adb.exe'
if (-not (Test-Path $adb)) { throw "adb not found: $adb" }

# The debug build's test APK; GuardedTestRunner refuses to run in any other app.
$runner = 'app.privatediary.debug.test/app.privatediary.GuardedTestRunner'
$class = 'app.privatediary.data.ProcessDeathInstrumentedTest'
$failed = 0
foreach ($kill in $KillWith) {
    foreach ($test in $Tests) {
        $name = "$test ($kill)"
        $first = & $adb shell am instrument -w -r -e processDeath kill -e killWith $kill -e class "$class#$test" $runner | Out-String
        if ($first -notmatch 'Process crashed') {
            Write-Host "FAIL $name - the kill stage did not die:"
            ($first -split "`n" | Select-String -Pattern 'Error|Exception|OK \(' | Select-Object -First 6) | ForEach-Object { Write-Host "  $_" }
            $failed++
            continue
        }
        $second = & $adb shell am instrument -w -r -e processDeath check -e class "$class#$test" $runner | Out-String
        if ($second -match 'OK \(1 test\)') {
            Write-Host "PASS $name"
        } else {
            Write-Host "FAIL ${name}:"
            ($second -split "`n" | Select-String -Pattern 'Error|Exception|expected' | Select-Object -First 8) | ForEach-Object { Write-Host "  $_" }
            $failed++
        }
    }
}
Write-Host ""
Write-Host "$failed failed"
exit $failed
