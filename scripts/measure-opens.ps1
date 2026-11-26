<#
Open Flick N times the way the system does (KEYCODE_ASSIST), dismiss with an outside tap, and
summarise the app's own FlickPerf lines. No instrumentation is attached, so accessibility stays off
and nothing else runs in Flick's process (the macrobenchmark can't guarantee either).

  scripts\measure-opens.ps1                 # 20 warm opens
  scripts\measure-opens.ps1 -Cold -N 8      # force-stop before each open (cold process)
#>
param(
    [int]$N = 20,
    [switch]$Cold,
    [int]$WarmupOpens = 3,
    [switch]$Swipe
)
. "$PSScriptRoot\env.ps1"

# -Swipe: the real gesture (diagonal from the bottom-left corner, quick release); default: KEYCODE_ASSIST.
function Open-Flick { if ($Swipe) { & adb shell input swipe 15 2400 300 2120 70 | Out-Null } else { & adb shell input keyevent KEYCODE_ASSIST | Out-Null } }
function Hide-Flick { & adb shell input tap 540 250 | Out-Null }
function Get-Percentile([double[]]$v, [double]$p) {
    $s = $v | Sort-Object
    $s[[math]::Min($s.Count - 1, [math]::Ceiling($p * $s.Count) - 1)]
}

& adb shell input keyevent KEYCODE_WAKEUP | Out-Null
& adb logcat -G 16M | Out-Null
Wait-FlickProcess | Out-Null
if (-not $Cold) {
    for ($i = 0; $i -lt $WarmupOpens; $i++) { Open-Flick; Start-Sleep -Milliseconds 900; Hide-Flick; Start-Sleep -Milliseconds 700 }
}
& adb logcat -c | Out-Null

for ($i = 0; $i -lt $N; $i++) {
    if ($Cold) {
        & adb shell am force-stop $Pkg | Out-Null
        Wait-FlickProcess | Out-Null
        Start-Sleep -Milliseconds 2500 # let the index load: we measure a cold process, not a racing one
    }
    Open-Flick
    Start-Sleep -Milliseconds ($(if ($Cold) { 1500 } else { 900 }))
    Hide-Flick
    Start-Sleep -Milliseconds 700
}

# Parse in log order so a separate-process session line can be joined with the service's svcT0 line.
$lastSvcNs = $null
$log = & adb logcat -d -s FlickPerf:I
$panelFrames = 0; $panelJanky = 0; $imeShows = 0; $imeDropped = 0; $imeMaxStep = 0
foreach ($l in $log) {
    if ($l -match 'motion panel frames=(\d+) janky=(\d+)') { $panelFrames += [int]$Matches[1]; $panelJanky += [int]$Matches[2] }
    if ($l -match 'motion ime show .*dropped=(\d+) .*maxStep=(\d+)px') { $imeShows++; $imeDropped += [int]$Matches[1]; $imeMaxStep = [math]::Max($imeMaxStep, [int]$Matches[2]) }
}
$rows = foreach ($l in $log) {
    if ($l -match 'FlickPerf: svcT0 ns=(\d+)') { $lastSvcNs = [long]$Matches[1]; continue }
    if ($l -notmatch 'FlickPerf: open ') { continue }
    $o = @{}
    foreach ($m in [regex]::Matches($l, '(\w+)=([^\s\]\[]+)')) { $o[$m.Groups[1].Value] = $m.Groups[2].Value }
    if ($o.t0 -eq 'session' -and $lastSvcNs) {
        # True T_show from the service's T0, including the cross-process hop.
        $o.show = '{0:F1}' -f (([long]$o.endNs - $lastSvcNs) / 1e6)
        $o.t0 = 'svc(joined)'
        $lastSvcNs = $null
    }
    [pscustomobject]$o
}
if ($Cold) { $rows = @($rows | Where-Object { $_.firstInProc -eq 'true' }) }
if ($rows.Count -lt $N) { Write-Warning "expected $N open lines, got $($rows.Count)" }
$exp = ($rows | Select-Object -First 1).exp
$t0 = ($rows | Select-Object -First 1).t0
Write-Output "exp=$exp  opens=$($rows.Count)  cold=$Cold  t0=$t0  via=$(if ($Swipe) { 'corner swipe' } else { 'KEYCODE_ASSIST' })"
foreach ($k in 'show', 'sys', 'onShow', 'frameStart', 'frame', 'layout', 'draw', 'anim', 'unk', 'cmd', 'swap', 'gpu') {
    $v = [double[]]($rows | ForEach-Object { $_.$k } | Where-Object { $_ -and $_ -ne '?' })
    if ($v.Count -eq 0) { continue }
    '{0,-10} p50={1,6:N1}  p95={2,6:N1}  min={3,6:N1}  max={4,6:N1}' -f $k, (Get-Percentile $v 0.5), (Get-Percentile $v 0.95), ($v | Measure-Object -Minimum).Minimum, ($v | Measure-Object -Maximum).Maximum
}
Write-Output ("smoothness: panel janky {0}/{1} frames; keyboard shown {2}/{3} opens, dropped {4} frames, max step {5}px" -f `
        $panelJanky, $panelFrames, $imeShows, $rows.Count, $imeDropped, $imeMaxStep)
$a11y = @($rows | Where-Object { $_.a11y -eq 'true' }).Count
if ($a11y) { Write-Warning "$a11y opens ran with accessibility enabled" }
