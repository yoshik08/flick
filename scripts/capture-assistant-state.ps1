<#
Read-only snapshot of everything that decides whether the corner swipe can open Flick. Run it on the
NEXT failure BEFORE opening Flick, Settings, reinstalling, or running dev-install.ps1 (that script
re-assigns the assistant role and erases the evidence). Then run it again after a manual launch and
after a successful swipe:

  scripts\capture-assistant-state.ps1 -Label before
  scripts\capture-assistant-state.ps1 -Label after-manual-launch
  scripts\capture-assistant-state.ps1 -Label after-swipe

Writes perf\diag\<time>-<label>\*.txt plus summary.txt. Changes nothing on the phone: no install, no role
change, no force-stop, no settings writes, no logcat clear.
#>
param(
    [Parameter(Mandatory = $true)] [string]$Label,
    [string]$ExpectedModel = 'CPH2661',
    [switch]$AnyDevice
)
$ErrorActionPreference = 'Continue'
$Pkg = 'dev.flick'
$Root = Split-Path $PSScriptRoot -Parent
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$out = Join-Path $Root "perf\diag\$stamp-$Label"

# ---- Verify the connected device before touching it ----
$devices = (& adb devices -l 2>&1 | Select-Object -Skip 1 | Where-Object { $_ -match '\sdevice\s' })
if (@($devices).Count -ne 1) { Write-Error "Need exactly one device in 'adb devices' (found $(@($devices).Count))."; exit 1 }
$model = (& adb shell getprop ro.product.model 2>$null | Out-String).Trim()
if (-not $AnyDevice -and $model -ne $ExpectedModel) {
    Write-Error "Connected device is '$model', expected '$ExpectedModel' (the Nord 4). Use -AnyDevice to override."
    exit 1
}
New-Item -ItemType Directory -Force $out | Out-Null

function Save([string]$name, [string[]]$cmd) {
    $text = (& adb @cmd 2>&1 | ForEach-Object { "$_" }) -join "`n"
    "# adb $($cmd -join ' ')`n# captured $(Get-Date -Format o)`n$text" | Out-File -Encoding utf8 (Join-Path $out "$name.txt")
    return $text
}

$s = [ordered]@{}
$s.captured = Get-Date -Format o
$s.device = (Save 'devices' @('devices', '-l'))
$s.model = $model
$s.build = (Save 'build' @('shell', 'getprop ro.build.display.id; getprop ro.build.version.release; getprop ro.build.version.sdk')).Trim()
$s.uptime = (Save 'uptime' @('shell', 'uptime')).Trim()
$s.user = (Save 'current-user' @('shell', 'am', 'get-current-user')).Trim()
$s.pid = (Save 'pid' @('shell', 'pidof', $Pkg)).Trim()

# Role: the firmware may not support 'cmd role'; fall back to the settings and the service dump.
$role = Save 'role-holders' @('shell', 'cmd', 'role', 'get-role-holders', 'android.app.role.ASSISTANT')
$s.roleHolders = if ($role -match 'Unknown|Exception|not found|Error') { "unsupported: $($role.Trim())" } else { $role.Trim() }
$s.voiceInteractionService = (Save 'secure-voice_interaction_service' @('shell', 'settings', 'get', 'secure', 'voice_interaction_service')).Trim()
$s.assistantSetting = (Save 'secure-assistant' @('shell', 'settings', 'get', 'secure', 'assistant')).Trim()
Save 'secure-assist-keys' @('shell', 'settings list secure | grep -i -E ''assist|voice|navigation''') | Out-Null
Save 'global-assist-keys' @('shell', 'settings list global | grep -i -E ''assist|low_power|navigation''') | Out-Null
Save 'system-assist-keys' @('shell', 'settings list system | grep -i -E ''assist|gesture|corner''') | Out-Null

# Is the system's binding live, and does Flick itself say it's ready? (Diag dump; no polling.)
$vi = Save 'dumpsys-voiceinteraction' @('shell', 'dumpsys', 'voiceinteraction')
$s.voiceInteractionBound = ($vi -split "`n" | Where-Object { $_ -match 'mBound|mService|mComponent|mValidatedServiceInfo|mShown' } | Select-Object -First 8) -join ' | '
Save 'dumpsys-activity-services' @('shell', 'dumpsys', 'activity', 'services', $Pkg) | Out-Null
$diag = Save 'flick-diagnostics' @('shell', 'dumpsys', 'activity', 'service', "$Pkg/.FlickInteractionService")
$s.flickDiag = ($diag -split "`n" | Where-Object { $_ -match 'service ready|instance published|last stage|index:|process start' }) -join ' | '

# How did previous processes end? Was the package force-stopped / disabled?
$exit = Save 'exit-info' @('shell', 'dumpsys', 'activity', 'exit-info', $Pkg)
$s.lastExit = ($exit -split "`n" | Where-Object { $_ -match 'reason=|subreason|description|timestamp' } | Select-Object -First 6) -join ' | '
$pkgDump = Save 'dumpsys-package' @('shell', 'dumpsys', 'package', $Pkg)
$s.packageState = ($pkgDump -split "`n" | Where-Object { $_ -match 'versionName|stopped=|enabled=|installed=|suspended=|hidden=' } | Select-Object -First 8 | ForEach-Object { $_.Trim() }) -join ' | '
$s.standbyBucket = (Save 'standby-bucket' @('shell', 'am', 'get-standby-bucket', $Pkg)).Trim()

# Power / screen / lock state.
$s.batterySaver = (Save 'low-power' @('shell', 'settings', 'get', 'global', 'low_power')).Trim()
Save 'dumpsys-battery' @('shell', 'dumpsys', 'battery') | Out-Null
$s.deviceIdle = (Save 'deviceidle' @('shell', 'dumpsys deviceidle | grep -E ''mState|mLightState|mScreenOn|mCharging''')).Trim() -replace "`n", ' | '
$s.powerExempt = (Save 'deviceidle-whitelist' @('shell', 'dumpsys deviceidle whitelist')) -match $Pkg
$s.window = (Save 'window-state' @('shell', 'dumpsys window | grep -E ''mCurrentFocus|mFocusedApp|isKeyguardShowing|mShowingDream|KeyguardShowing''')).Trim() -replace "`n", ' | '
$s.wakefulness = (Save 'power' @('shell', 'dumpsys power | grep -E ''mWakefulness=|mHoldingDisplaySuspendBlocker|Display Power''')).Trim() -replace "`n", ' | '

# Logs: crashes, and a window around Flick / ActivityManager / voice interaction / SystemUI.
Save 'logcat-crash' @('logcat', '-b', 'crash', '-d', '-v', 'threadtime') | Out-Null
$log = Save 'logcat-all' @('logcat', '-d', '-v', 'threadtime', '-b', 'main,system,events', '-t', '6000')
($log -split "`n" | Where-Object { $_ -match 'FlickDiag|FlickPerf|dev\.flick|VoiceInteraction|AssistManager|AssistantRole|ActivityManager.*flick|am_proc_died.*flick|am_kill.*flick|force.?stop|SystemUi.*[Aa]ssist' }) -join "`n" |
    Out-File -Encoding utf8 (Join-Path $out 'logcat-filtered.txt')

$summary = ($s.GetEnumerator() | ForEach-Object { "{0,-24} {1}" -f $_.Key, $_.Value }) -join "`n"
$summary | Out-File -Encoding utf8 (Join-Path $out 'summary.txt')
Write-Output "Saved to $out"
Write-Output $summary
