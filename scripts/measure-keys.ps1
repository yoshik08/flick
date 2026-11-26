<#
T_key: pad the index to -Apps entries (synthetic, via the adb-only DebugReceiver), open Flick with the
corner swipe, type words one character at a time, and summarise the app's `key` lines:
T_key = edit arrives → end of the frame showing its results; frame = that frame's work.
Budget: frame ≤ 8.3 ms (one 120 Hz frame).

  scripts\measure-keys.ps1                              # 300 entries, plugins off
  scripts\measure-keys.ps1 -Plugins settings,web,play   # with plugins on
#>
param(
    [int]$Apps = 300,
    [string]$Plugins = '',
    [string[]]$Words = @('maps', 'cam', 'gall', 'set', 'phot', 'spot', 'whats', 'calc', 'tel', 'chrome'),
    # ime = tap Gboard keys (real path, touch-boosted); keyevent = adb input text (no boost, worst case)
    [ValidateSet('ime', 'keyevent')] [string]$Via = 'ime'
)
. "$PSScriptRoot\env.ps1"

# Gboard QWERTY key centres on the target phone (1080x2414 @ 480 dpi, keyboard height 897 px).
$Keys = @{}
$rows = @(@{ y = 1736; x0 = 59; keys = 'qwertyuiop' }, @{ y = 1888; x0 = 113; keys = 'asdfghjkl' }, @{ y = 2043; x0 = 219; keys = 'zxcvbnm' })
foreach ($r in $rows) { for ($i = 0; $i -lt $r.keys.Length; $i++) { $Keys["$($r.keys[$i])"] = @(($r.x0 + [int](107.2 * $i)), $r.y) } }

function Get-Percentile([double[]]$v, [double]$p) {
    $s = $v | Sort-Object
    $s[[math]::Min($s.Count - 1, [math]::Ceiling($p * $s.Count) - 1)]
}

Wait-FlickProcess | Out-Null
$pluginArg = if ($Plugins) { $Plugins } else { 'none' } # adb drops empty arguments
& adb shell am broadcast -n "$Pkg/.DebugReceiver" --ei pad $Apps --es plugins $pluginArg 2>&1 | Out-Null
Start-Sleep -Seconds 2
# Warm-up round (first keystrokes after a build pay one-time costs; reported separately by -Cold runs).
& adb shell input swipe 15 2400 300 2120 70 | Out-Null; Start-Sleep -Milliseconds 900
foreach ($c in 'warm'.ToCharArray()) { & adb shell input text $c | Out-Null; Start-Sleep -Milliseconds 120 }
& adb shell input tap 540 120 | Out-Null; Start-Sleep -Milliseconds 700
& adb logcat -c | Out-Null

foreach ($w in $Words) {
    & adb shell input swipe 15 2400 300 2120 70 | Out-Null
    Start-Sleep -Milliseconds 900
    foreach ($c in $w.ToCharArray()) {
        if ($Via -eq 'ime') {
            # Tap the real Gboard key: touch boost + IME commitText, exactly like a thumb.
            $xy = $Keys["$c"]
            & adb shell input tap $xy[0] $xy[1] | Out-Null
        } else {
            & adb shell input text $c | Out-Null
        }
        Start-Sleep -Milliseconds 150
    }
    & adb shell input tap 540 120 | Out-Null
    Start-Sleep -Milliseconds 700
}

$rows = foreach ($l in (& adb logcat -d -s FlickPerf:I)) {
    if ($l -notmatch 'FlickPerf: key ') { continue }
    $o = @{}
    foreach ($m in [regex]::Matches($l, '(\w+)=([^\s]+)')) { $o[$m.Groups[1].Value] = $m.Groups[2].Value }
    [pscustomobject]$o
}
$n = ($Words | ForEach-Object { $_.Length } | Measure-Object -Sum).Sum
Write-Output "T_key  keystrokes=$($rows.Count)/$n  index=$(($rows | Select-Object -First 1).apps) entries  plugins='$Plugins'"
foreach ($k in 'tKey', 'frame', 'unk', 'in', 'anim', 'layout', 'draw', 'sync', 'cmd', 'swap', 'gpu') {
    $v = [double[]]($rows | ForEach-Object { $_.$k })
    if ($v.Count -eq 0) { continue }
    '{0,-7} p50={1,6:N1}  p95={2,6:N1}  max={3,6:N1} ms' -f $k, (Get-Percentile $v 0.5), (Get-Percentile $v 0.95), ($v | Measure-Object -Maximum).Maximum
}
$janky = @($rows | Where-Object { $_.janky -eq 'true' }).Count
Write-Output "janky frames: $janky / $($rows.Count)"
