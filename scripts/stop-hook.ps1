# Claude Code Stop hook: compile everything and run the unit tests. On failure, exit 2 with the errors
# on stderr so Claude has to fix them before it can finish. Gradle's up-to-date checks keep a no-change
# run to a few seconds.
. "$PSScriptRoot\env.ps1"
$ErrorActionPreference = 'Continue'

$log = Join-Path $env:TEMP 'flick-stop-hook.log'
Push-Location $Root
# "$_" turns PowerShell 5.1's stderr ErrorRecords back into plain Gradle lines.
& $Gradlew --console=plain :app:testDebugUnitTest :app:compileReleaseKotlin :benchmark:compileBenchmarkKotlin 2>&1 |
    ForEach-Object { "$_" } | Set-Content -Encoding utf8 $log
$code = $LASTEXITCODE
Pop-Location

if ($code -ne 0) {
    $errors = Get-Content $log |
        Select-String -Pattern '^e: |> \w+ FAILED$| FAILED$|AssertionError|Exception:|What went wrong' -Context 0, 2 |
        Select-Object -First 25 | ForEach-Object { $_.ToString() }
    [Console]::Error.WriteLine("Stop hook: compile or unit tests FAILED (full log: $log). Fix this before finishing:`n$($errors -join "`n")")
    exit 2
}
exit 0
