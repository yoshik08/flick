<#
Run the macrobenchmark against the currently installed Flick build (install it first with
dev-install.ps1; this script never rebuilds or reinstalls the app, so the measured build is exactly
the one on the phone).

  scripts\bench.ps1                          # warm, 20 opens, CompilationMode.Partial (baseline profile)
  scripts\bench.ps1 -Test coldOpen           # cold process, 8 opens
  scripts\bench.ps1 -Compilation full        # full AOT
#>
param(
    [ValidateSet('warmOpen', 'coldOpen')] [string]$Test = 'warmOpen',
    [ValidateSet('partial', 'full', 'none', 'ignore')] [string]$Compilation = 'partial',
    [int]$Iterations = 0
)
. "$PSScriptRoot\env.ps1"

Invoke-Gradle ':benchmark:assembleBenchmark' | Where-Object { $_ -match 'BUILD|e: ' }
$testApk = Join-Path $Root 'benchmark\build\outputs\apk\benchmark\benchmark-benchmark.apk'
Invoke-Adb install -r -d -t $testApk | Select-Object -Last 1

$extra = @('-e', 'compilation', $Compilation)
if ($Iterations -gt 0) { $extra += @('-e', 'iterations', "$Iterations") }
& adb logcat -c | Out-Null
& adb shell am instrument -w -r @extra -e class "dev.flick.benchmark.OpenBenchmark#$Test" `
    -e androidx.benchmark.suppressErrors LOW-BATTERY `
    dev.flick.benchmark/androidx.test.runner.AndroidJUnitRunner 2>&1 |
    ForEach-Object { "$_" } |
    Where-Object { $_ -match 'frameDuration|frameOverrun|FAIL|Error|Exception|OK \(' } |
    Select-Object -First 12

# Macrobenchmark prints min/median/max for custom metrics; compute p50/p95 from its JSON.
$json = Join-Path $env:TEMP 'flick-bench.json'
$ErrorActionPreference = 'Continue' # adb pull reports success on stderr
& adb pull /sdcard/Android/media/dev.flick.benchmark/dev.flick.benchmark-benchmarkData.json $json | Out-Null
foreach ($b in (Get-Content $json -Raw | ConvertFrom-Json).benchmarks) {
    foreach ($p in $b.metrics.PSObject.Properties | Where-Object Name -like 'tShow*') {
        $r = @($p.Value.runs | Sort-Object)
        $pct = { param($q) $r[[math]::Min($r.Count - 1, [math]::Ceiling($q * $r.Count) - 1)] }
        '{0} {1,-11} n={2} p50={3:N1} p95={4:N1} min={5:N1} max={6:N1} ms' -f $b.name, $p.Name, $r.Count, (& $pct 0.5), (& $pct 0.95), $r[0], $r[-1]
    }
}
