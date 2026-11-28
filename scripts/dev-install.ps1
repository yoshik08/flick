<#
Build, install, re-apply the assistant role, compile, and print the role holder.

  scripts\dev-install.ps1                       # release build
  scripts\dev-install.ps1 -Compile speed        # full AOT instead of profile-guided
  scripts\dev-install.ps1 -SkipBuild            # reinstall the last APK
#>
param(
    [ValidateSet('release', 'debug')] [string]$BuildType = 'release',
    [ValidateSet('speed-profile', 'speed', 'none')] [string]$Compile = 'speed-profile',
    [switch]$SkipBuild
)
. "$PSScriptRoot\env.ps1"
Write-Warning "dev-install re-assigns the assistant role and restarts Flick. If you're chasing a corner-swipe failure, run scripts\capture-assistant-state.ps1 -Label before FIRST."

$bt = (Get-Culture).TextInfo.ToTitleCase($BuildType)
if (-not $SkipBuild) {
    Invoke-Gradle ":app:assemble$bt" |
        Where-Object { $_ -match 'BUILD|error|e: |FAIL' }
}
$apk = Join-Path $Root "app\build\outputs\apk\$BuildType\app-$BuildType.apk"
Write-Output "APK: $apk ($([math]::Round((Get-Item $apk).Length / 1KB)) KB)"

Invoke-Adb install -r -d $apk | Select-Object -Last 1

# Reinstalling can clear the assistant role; always re-apply it.
Invoke-Adb shell cmd role add-role-holder android.app.role.ASSISTANT $Pkg 0 | Out-Null
Wait-FlickProcess | Out-Null

if ($Compile -eq 'speed-profile') {
    # Same steps macrobenchmark's CompilationMode.Partial() uses: write the APK's baseline profile, then compile.
    $r = Invoke-Adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE "$Pkg/androidx.profileinstaller.ProfileInstallReceiver"
    Write-Output "profileinstaller: $(($r | Select-String 'result=') -replace '.*result=(\d+).*', 'result=$1') (1 = installed)"
}
if ($Compile -ne 'none') {
    Invoke-Adb shell cmd package compile -f -m $Compile $Pkg | Select-Object -Last 1
}
# Compiling kills the process; the system rebinds the assistant service by itself.
$flickPid = Wait-FlickProcess

$holder = (Invoke-Adb shell cmd role get-role-holders android.app.role.ASSISTANT) -join ''
$vis = (Invoke-Adb shell settings get secure voice_interaction_service) -join ''
$status = (Invoke-Adb shell dumpsys package $Pkg | Select-String 'status=' | Select-Object -First 1) -replace '^\s+', ''
Write-Output "assistant role holder: $holder"
Write-Output "voice_interaction_service: $vis"
Write-Output "dexopt: $status"
Write-Output "dev.flick pid: $flickPid"
if ($holder.Trim() -ne $Pkg) { throw 'Flick is NOT the assistant role holder' }
