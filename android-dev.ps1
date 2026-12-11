param(
    [ValidateSet('build', 'devices', 'studio', 'emulator')]
    [string]$Action = 'build'
)

$ErrorActionPreference = 'Stop'
$toolchain = Join-Path (Split-Path -Parent $PSScriptRoot) '.android-dev'
$env:JAVA_HOME = Join-Path $toolchain 'jdk'
$env:ANDROID_HOME = Join-Path $toolchain 'sdk'
$env:GRADLE_USER_HOME = Join-Path $toolchain 'gradle-cache'
$env:ANDROID_USER_HOME = Join-Path $toolchain 'user'
$env:ANDROID_AVD_HOME = Join-Path $env:ANDROID_USER_HOME 'avd'

switch ($Action) {
    'build' {
        $gradle = Join-Path $toolchain 'gradle\bin\gradle.bat'
        & $gradle --no-daemon -p $PSScriptRoot :app:assembleDebug
    }
    'devices' {
        $adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
        & $adb devices -l
    }
    'studio' {
        $studio = Join-Path $toolchain 'studio\bin\studio64.exe'
        & $studio $PSScriptRoot
    }
    'emulator' {
        $emulator = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
        & $emulator -avd BydMaxApi35
    }
}

if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
