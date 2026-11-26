<#
Idle memory: open + dismiss Flick once (so the session exists, as it would in real use), wait
-IdleSec (default 60), then report PSS and oom_score_adj for every Flick process.
#>
param([int]$IdleSec = 60)
. "$PSScriptRoot\env.ps1"

Wait-FlickProcess | Out-Null
& adb shell input keyevent KEYCODE_ASSIST | Out-Null
Start-Sleep -Milliseconds 1200
& adb shell input tap 540 250 | Out-Null
Start-Sleep -Seconds $IdleSec

$total = 0
$procs = & adb shell ps -A -o PID,NAME | Where-Object { $_ -match "\s$([regex]::Escape($Pkg))(:\S+)?$" }
foreach ($line in $procs) {
    $flickPid, $name = ("$line".Trim() -split '\s+')
    $mem = & adb shell dumpsys meminfo $flickPid
    $pss = [int](($mem | Select-String 'TOTAL PSS:\s+(\d+)').Matches[0].Groups[1].Value)
    $total += $pss
    $adj = (& adb shell cat /proc/$flickPid/oom_score_adj).Trim()
    $parts = foreach ($k in 'Java Heap', 'Native Heap', 'Code', 'Stack', 'Graphics', 'Private Other', 'System') {
        $m = $mem | Select-String "^\s+$($k):\s+(\d+)"
        if ($m) { '{0}={1:N1}' -f ($k -replace ' ', ''), ([int]$m.Matches[0].Groups[1].Value / 1024) }
    }
    Write-Output ('{0,-20} pid={1,-6} PSS={2,6:N1} MB  oom_adj={3,-4} {4}' -f $name, $flickPid, ($pss / 1024), $adj, ($parts -join ' '))
}
Write-Output ('TOTAL PSS all Flick processes: {0:N1} MB (after {1}s idle)' -f ($total / 1024), $IdleSec)
