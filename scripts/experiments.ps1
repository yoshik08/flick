<#
Phase 1 experiment matrix. For each build: install, 20 warm opens via the real corner swipe, 20 warm
opens via KEYCODE_ASSIST (no touch boost = worst case), 8 cold opens, idle PSS.
Output: perf\phase1\<name>.txt. Run one config per call (each takes ~6 min).

  scripts\experiments.ps1 -Only same-views-reuse
#>
param([string[]]$Only)
. "$PSScriptRoot\env.ps1"

$configs = [ordered]@{
    'same-compose-reuse'     = @{ Process = 'same'; Ui = 'compose' }
    'separate-compose-reuse' = @{ Process = 'separate'; Ui = 'compose' }
    'same-views-reuse'       = @{ Process = 'same'; Ui = 'views' }
    'same-compose-rebuild'   = @{ Process = 'same'; Ui = 'compose'; Rebuild = $true }
}
$outDir = Join-Path $Root 'perf\phase1'
New-Item -ItemType Directory -Force $outDir | Out-Null

function Add-Section([string]$out, [string]$title, [scriptblock]$body) {
    "-- $title" | Add-Content -Encoding utf8 $out
    & $body 2>&1 | ForEach-Object { "$_" } | Add-Content -Encoding utf8 $out
}

foreach ($name in $configs.Keys) {
    if ($Only -and $name -notin $Only) { continue }
    $c = $configs[$name]
    $out = Join-Path $outDir "$name.txt"
    "== $name  $(Get-Date -Format s)" | Set-Content -Encoding utf8 $out
    & "$PSScriptRoot\dev-install.ps1" @c 2>&1 | ForEach-Object { "$_" } | Select-String 'APK:|BUILD|dexopt' | ForEach-Object { "$_" } | Add-Content -Encoding utf8 $out
    Add-Section $out 'warm, corner swipe (real gesture)' { & "$PSScriptRoot\measure-opens.ps1" -N 20 -Swipe }
    Add-Section $out 'warm, KEYCODE_ASSIST (no touch boost)' { & "$PSScriptRoot\measure-opens.ps1" -N 20 }
    Add-Section $out 'cold process, corner swipe (force-stop before each open)' { & "$PSScriptRoot\measure-opens.ps1" -Cold -N 8 -Swipe }
    Add-Section $out 'idle memory' { & "$PSScriptRoot\pss.ps1" }
    Write-Output "done: $name"
}
