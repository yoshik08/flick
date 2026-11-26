<#
Leak check (SPEC acceptance 7): 50 open/close cycles via the corner swipe, typing on every 5th, then
compare Flick's live object counts (Views, ViewRootImpl, AppContexts, Activities, binders) and PSS.
A leaked session/window/context shows up as growing ViewRootImpl/AppContexts/Views.
#>
param([int]$Cycles = 50)
. "$PSScriptRoot\env.ps1"
$ErrorActionPreference = 'Continue'

function Get-Objects {
    & adb shell am broadcast -n "$Pkg/.DebugReceiver" --ez gc true 2>&1 | Out-Null # GC first
    Start-Sleep -Seconds 2
    $m = & adb shell dumpsys meminfo $Pkg
    $o = [ordered]@{}
    foreach ($k in 'Views', 'ViewRootImpl', 'AppContexts', 'Activities', 'Local Binders', 'Proxy Binders', 'Death Recipients') {
        $x = $m | Select-String ('\s' + [regex]::Escape($k) + ':\s+(\d+)')
        if ($x) { $o[$k] = [int]$x.Matches[0].Groups[1].Value }
    }
    $p = $m | Select-String 'TOTAL PSS:\s+(\d+)'
    $o['PSS MB'] = [math]::Round([int]$p.Matches[0].Groups[1].Value / 1024, 1)
    $o
}
function Open-Flick { & adb shell input swipe 15 2400 300 2120 70 | Out-Null }
function Hide-Flick { & adb shell input tap 540 120 | Out-Null }

Open-Flick; Start-Sleep -Milliseconds 900; Hide-Flick; Start-Sleep -Seconds 3
$before = Get-Objects
for ($i = 0; $i -lt $Cycles; $i++) {
    Open-Flick; Start-Sleep -Milliseconds 650
    if ($i % 5 -eq 0) { & adb shell input text m | Out-Null; Start-Sleep -Milliseconds 200 }
    Hide-Flick; Start-Sleep -Milliseconds 450
}
Start-Sleep -Seconds 10
$after = Get-Objects
Write-Output "after $Cycles open/close cycles:"
foreach ($k in $before.Keys) { Write-Output ('{0,-17} before={1,-7} after={2}' -f $k, $before[$k], $after[$k]) }
