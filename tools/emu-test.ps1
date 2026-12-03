# End-to-end ring test on the ph_phone emulator (debug build only: it relies on the debug adb hook,
# logged answers and the 15 s / 30 s awake-check timings).
# Usage: powershell -ExecutionPolicy Bypass -File tools\emu-test.ps1 -Out <folder for screenshots>
# Prints one line per check: [PASS] / [FAIL] / [INFO]. Screenshots land in -Out.
param(
    [string]$Out = "$PSScriptRoot\..\build\emu",
    [string]$Apk = "$PSScriptRoot\..\app\build\outputs\apk\debug\app-debug.apk"
)
$ErrorActionPreference = 'Continue'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:USERPROFILE\Android\Sdk" }
$adb = "$sdk\platform-tools\adb.exe"
$pkg = 'dev.voidwager.upright'
New-Item -ItemType Directory -Force $Out | Out-Null
$script:fails = 0

function Check($ok, $what, $detail) {
    if ($ok) { Write-Output "[PASS] $what $detail" } else { Write-Output "[FAIL] $what $detail"; $script:fails++ }
}
function Adb { & $adb @args 2>$null }
function Shot($name) {
    Adb shell screencap -p /sdcard/shot.png | Out-Null
    Adb pull /sdcard/shot.png "$Out\$name.png" | Out-Null
    Write-Output "[INFO] screenshot $Out\$name.png"
}
function Log { (Adb logcat -d -s Upright:D) -join "`n" }
function LastAnswer {
    $m = [regex]::Matches((Log), 'answer (\d+)')
    if ($m.Count -eq 0) { return $null }
    return $m[$m.Count - 1].Groups[1].Value
}
function AnswerCount { [regex]::Matches((Log), 'answer \d+').Count }
function Node($re) {
    for ($try = 0; $try -lt 3; $try++) {
        Adb shell uiautomator dump /sdcard/ui.xml | Out-Null
        Adb pull /sdcard/ui.xml "$Out\ui.xml" | Out-Null
        if (Test-Path "$Out\ui.xml") {
            [xml]$x = Get-Content "$Out\ui.xml" -Raw -Encoding UTF8
            $n = $x.SelectNodes('//node') | Where-Object { $_.text -match $re } | Select-Object -First 1
            Remove-Item "$Out\ui.xml"
            if ($n) {
                $b = [regex]::Matches($n.bounds, '\d+') | ForEach-Object { [int]$_.Value }
                return @([int](($b[0] + $b[2]) / 2), [int](($b[1] + $b[3]) / 2))
            }
        }
        Start-Sleep 1
    }
    return $null
}
function Tap($re) {
    $p = Node $re
    if ($p) { Adb shell input tap $p[0] $p[1] | Out-Null; return $true }
    return $false
}
function Type-Answer($ans) {
    Adb shell input text $ans | Out-Null
    Adb shell input keyevent KEYCODE_ENTER | Out-Null
}
# Answers every puzzle shown (reading the logged answer) until the alarm reports dismissed. Returns how many.
function Dismissals { [regex]::Matches((Log), 'dismissed alarm').Count }
function Solve-All($max) {
    $solved = 0
    $start = Dismissals
    for ($i = 0; $i -lt $max; $i++) {
        if ((Dismissals) -gt $start) { break }
        $before = AnswerCount
        Type-Answer (LastAnswer)
        $solved++
        for ($w = 0; $w -lt 10; $w++) {
            Start-Sleep -Milliseconds 500
            if ((AnswerCount) -gt $before -or (Dismissals) -gt $start) { break }
        }
    }
    return $solved
}
function Fresh-Ring($secs, $method, $extra) {
    Adb logcat -c | Out-Null
    # -S: cold start. Extras sent to an already-open MainActivity don't reach the debug hook.
    $args2 = @('shell', 'am', 'start', '-S', '-W', '-n', "$pkg/.MainActivity", '--ei', 'debug_ring_in', "$secs",
        '--ei', 'debug_method', "$method", '--ei', 'debug_kind', '0') + $extra
    & $adb @args2 2>$null | Out-Null
}

# ---- emulator up ----
if (-not ((Adb devices) -match 'emulator-\d+\s+device')) {
    $cmd = "`"$sdk\emulator\emulator.exe`" -avd ph_phone -no-window -no-audio -gpu swiftshader_indirect -no-snapshot-save"
    Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{ CommandLine = $cmd } | Out-Null
    Write-Output "[INFO] emulator starting"
}
Adb wait-for-device | Out-Null
for ($i = 0; $i -lt 120; $i++) { if ("$(Adb shell getprop sys.boot_completed)".Trim() -eq '1') { break }; Start-Sleep 2 }
Check ("$(Adb shell getprop sys.boot_completed)".Trim() -eq '1') 'emulator booted' ''

# ---- install fresh ----
Adb uninstall $pkg | Out-Null
$inst = (Adb install -g $Apk) -join ' '
Check ($inst -match 'Success') 'install' $inst
Adb shell cmd appops set $pkg USE_FULL_SCREEN_INTENT allow | Out-Null
Adb shell input keyevent KEYCODE_WAKEUP | Out-Null
Adb shell wm dismiss-keyguard | Out-Null
Adb shell am start -W -n "$pkg/.MainActivity" | Out-Null
Start-Sleep 4
Shot '01-main-empty'

# ---- 1. puzzles-only ring that fires while the screen is off ----
Fresh-Ring 8 2 @()
Start-Sleep 2
Adb shell input keyevent KEYCODE_SLEEP | Out-Null
Start-Sleep 14
$log = Log
Check ($log -match 'ringing alarm') 'alarm fired' ''
$wake = (Adb shell dumpsys power) -match 'mWakefulness=' | Select-Object -First 1
Check ("$wake" -match 'Awake') 'screen turned on by the alarm' "$wake".Trim()
$top = ((Adb shell dumpsys activity activities) -match 'topResumedActivity|mResumedActivity' | Select-Object -First 1)
Check ("$top" -match 'RingActivity') 'ring screen on top' "$top".Trim()
$fgs = ((Adb shell dumpsys activity services $pkg) -match 'isForeground=true|foregroundServiceType' | Select-Object -First 2) -join ' '
Check ($fgs -match 'isForeground=true') 'service is foreground' $fgs.Trim()
$audio = ((Adb shell dumpsys audio) -match 'USAGE_ALARM' | Select-Object -First 2) -join ' '
Check ($audio -match 'USAGE_ALARM') 'alarm audio playing' ''
$alarmVol = (Adb shell dumpsys audio) | Select-String -Pattern '- STREAM_ALARM:' -Context 0, 9 |
    ForEach-Object { $_.Context.PostContext } | Select-String 'Current' | Select-Object -First 1
Write-Output "[INFO] alarm stream volume: $("$alarmVol".Trim())"
Start-Sleep 2
$hun = ((Adb shell dumpsys notification --noredact) -match 'channel=ring_quiet' | Select-Object -First 1)
Check ([bool]$hun) 'notification goes quiet while the alarm screen is up' ''
Shot '02-ring-puzzle'

# wrong answer first: should add a puzzle
Type-Answer '1'
Start-Sleep 1
Shot '03-ring-wrong'
$n = Solve-All 10
$log = Log
Check ($log -match 'dismissed alarm') 'puzzles dismissed the alarm' "(solved $n after one wrong; expected 4)"
Check ($n -eq 4) 'wrong answer added one puzzle' "solved=$n"
Start-Sleep 1
Shot '04-done'

# ---- 2. awake check (debug: 15 s after dismissal, 30 s window) -> let it lapse -> escalation ----
Start-Sleep 18
Check ((Log) -match 'awake check for alarm') 'awake check rang' ''
Shot '05-awake-check'
Start-Sleep 33
$log = Log
Check ($log -match 'awake check missed') 'missed check escalates' ''
Check ($log -match 'ringing alarm \d+ snooze=1 bonus=1') 'escalated ring has no snooze, +1 bonus' ''
Start-Sleep 2
Shot '06-escalated'
$hasSnooze = Node '^Snooze'
Check (-not $hasSnooze) 'no snooze button after escalation' ''
$n = Solve-All 10
Check ($n -eq 5 -and (Dismissals) -ge 2) 'escalated ring dismissed' "(solved $n; expected 5)"

# ---- 3. pass the awake check by holding ----
Start-Sleep 18
Shot '07-awake-check-2'
$p = Node '^Hold$'
if ($p) { Adb shell input swipe $p[0] $p[1] $p[0] $p[1] 2600 | Out-Null }
Start-Sleep 2
Check ((Log) -match 'awake check passed') 'hold passes the awake check' ''

# ---- 4. scan + puzzle ring: camera step, then snooze ----
Fresh-Ring 5 0 @('--es', 'debug_spot', 'UPRIGHT-TEST')
Start-Sleep 9
Check ((Log) -match 'ringing alarm') 'scan alarm fired' ''
$cam = (Log) -match 'camera failed'
Check (-not $cam) 'camera started' ''
Shot '08-ring-scan'
Check (Tap '^Snooze') 'snooze tapped' ''
Start-Sleep 2
Check ((Log) -match 'snoozed alarm') 'snooze took effect' ''

# ---- 5. settings screens ----
Adb shell input keyevent KEYCODE_WAKEUP | Out-Null
Adb shell wm dismiss-keyguard | Out-Null
Adb shell am start -n "$pkg/.MainActivity" | Out-Null
Start-Sleep 2
Shot '09-main'
if (Tap 'New alarm') { Start-Sleep 2; Shot '10-edit-top'; Adb shell input swipe 540 1800 540 500 400 | Out-Null; Start-Sleep 1; Shot '11-edit-bottom'; Adb shell input keyevent KEYCODE_BACK | Out-Null }
Start-Sleep 1
if (Tap '^Scan spots$') { Start-Sleep 2; Shot '12-spots' }

$crash = (Adb logcat -d -b crash) -join "`n"
Check (-not ($crash -match $pkg)) 'no crashes' ''
if ($crash -match $pkg) { Write-Output ($crash -split "`n" | Select-String -Pattern 'Exception|at dev\.voidwager' | Select-Object -First 12) }

# ---- clean up: wipe state so nothing keeps ringing on the emulator ----
Adb shell pm clear $pkg | Out-Null
Write-Output "[INFO] done, $script:fails failure(s)"
