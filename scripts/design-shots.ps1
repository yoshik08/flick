<#
Phase 3 screenshots on the real phone: for each design direction, light and dark, the 4 SPEC states
(suggestions, typing "ma", multi-section results, empty results). Saves PNGs to perf\phase3\ and one
contact sheet per direction (<design>-sheet.png). Restores the phone's dark-mode setting afterwards.

  scripts\design-shots.ps1                    # frost, ink, tint
  scripts\design-shots.ps1 -Designs frost
#>
param([string[]]$Designs = @('frost')) # Ink/Tint were removed after Phase 3 (git 243fcf3)
. "$PSScriptRoot\env.ps1"
$ErrorActionPreference = 'Continue' # adb pull reports success on stderr
Add-Type -AssemblyName System.Drawing

$out = Join-Path $Root 'perf\phase3'
New-Item -ItemType Directory -Force $out | Out-Null
$originalNight = ((& adb shell cmd uimode night) -join '') -replace '.*:\s*', ''

function Send-Debug([string]$design, [string]$plugins) {
    & adb shell am broadcast -n "$Pkg/.DebugReceiver" --ei pad 0 --es design $design --es plugins $plugins 2>&1 | Out-Null
}
function Save-Shot([string]$path) {
    & adb shell screencap -p /sdcard/flick-shot.png | Out-Null
    & adb pull /sdcard/flick-shot.png $path 2>&1 | Out-Null
}
function Open-Flick { & adb shell input swipe 15 2400 300 2120 70 | Out-Null; Start-Sleep -Milliseconds 1100 }
function Hide-Flick { & adb shell input tap 540 120 | Out-Null; Start-Sleep -Milliseconds 700 }

try {
    foreach ($d in $Designs) {
        $files = @()
        foreach ($mode in 'light', 'dark') {
            & adb shell cmd uimode night $(if ($mode -eq 'dark') { 'yes' } else { 'no' }) | Out-Null
            Start-Sleep -Seconds 2
            $states = [ordered]@{ suggestions = @('none', ''); typing = @('none', 'ma'); sections = @('settings,web', 'wi'); empty = @('none', 'zzqx') }
            foreach ($s in $states.Keys) {
                Send-Debug $d $states[$s][0]
                Start-Sleep -Milliseconds 300
                Open-Flick
                if ($states[$s][1]) { & adb shell input text $states[$s][1] | Out-Null; Start-Sleep -Milliseconds 700 }
                $f = Join-Path $out "$d-$mode-$s.png"
                Save-Shot $f
                $files += $f
                Hide-Flick
            }
        }
        # Contact sheet: 4 states x (light, dark), each scaled to 270 x 603.
        $w = 270; $h = 603
        $sheet = New-Object System.Drawing.Bitmap ($w * 4), ($h * 2)
        $g = [System.Drawing.Graphics]::FromImage($sheet)
        $g.InterpolationMode = 'HighQualityBicubic'
        for ($i = 0; $i -lt $files.Count; $i++) {
            $img = [System.Drawing.Image]::FromFile($files[$i])
            $g.DrawImage($img, ($i % 4) * $w, [math]::Floor($i / 4) * $h, $w, $h)
            $img.Dispose()
        }
        $g.Dispose()
        $sheetPath = Join-Path $out "$d-sheet.png"
        $sheet.Save($sheetPath, [System.Drawing.Imaging.ImageFormat]::Png)
        $sheet.Dispose()
        Write-Output "$d -> $sheetPath"
    }
} finally {
    & adb shell cmd uimode night $originalNight | Out-Null
    Send-Debug 'frost' 'none'
    Write-Output "restored night mode: $originalNight"
}
