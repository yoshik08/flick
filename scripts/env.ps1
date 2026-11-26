# Dot-source from other scripts: . "$PSScriptRoot\env.ps1"
$ErrorActionPreference = 'Stop'
# Gradle/AGP need JDK 21 (the machine default, Java 27, is too new for them).
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-21.0.13.102-hotspot'
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$Pkg = 'dev.flick'

# Java can't load jars from a path containing '!' (the project lives in "flick!"), so Gradle runs
# through a junction without it.
$RealRoot = Split-Path $PSScriptRoot -Parent
$Root = 'C:\Kalej\flick'
if (-not (Test-Path $Root)) {
    New-Item -ItemType Junction -Path $Root -Target $RealRoot | Out-Null
}
$Gradlew = Join-Path $Root 'gradlew.bat'

function Invoke-Gradle {
    Push-Location $Root
    try {
        & $Gradlew --console=plain @args 2>&1 | ForEach-Object { "$_" } |
            Where-Object { $_ -notmatch '^(> Task |\s*$)' }
        if ($LASTEXITCODE -ne 0) { throw "gradle failed ($LASTEXITCODE)" }
    } finally { Pop-Location }
}

function Invoke-Adb {
    $out = & adb @args 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -ne 0) { throw "adb $args failed: $out" }
    $out
}

function Wait-FlickProcess([int]$TimeoutSec = 15) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        $p = (& adb shell pidof $Pkg 2>$null)
        if ($p) { return "$p".Trim() }
        Start-Sleep -Milliseconds 250
    }
    throw "dev.flick process did not start within $TimeoutSec s"
}
