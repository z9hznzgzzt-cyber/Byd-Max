[CmdletBinding()]
param(
    [Parameter(Mandatory)][ipaddress]$CarIp,
    [switch]$Build,
    [switch]$PullLogs,
    [switch]$DryRun
)
$ErrorActionPreference='Stop'
if ($CarIp.AddressFamily -ne 'InterNetwork') { throw 'Use IPv4' }
$serial="$($CarIp.IPAddressToString):5555"
$adb='C:\BYD-Max\Android\sdk\platform-tools\adb.exe'
if (!(Test-Path $adb)) { $adb='adb.exe' }
function Invoke-CarAdb {
    if ($DryRun) { Write-Output "adb $args"; return }
    & $adb @args
    if ($LASTEXITCODE) { throw "Falha adb $args" }
}
$apk=Join-Path $PSScriptRoot 'app\build\outputs\apk\debug\app-debug.apk'
if ($Build) {
    if ($DryRun) { Write-Output 'android-dev.ps1 build' }
    else { & "$PSScriptRoot\android-dev.ps1" build }
}
Invoke-CarAdb connect $serial
Invoke-CarAdb -s $serial get-state
if (!$PullLogs -or $Build) {
    if (!$DryRun -and !(Test-Path $apk)) { throw 'APK ausente. Use -Build.' }
    Invoke-CarAdb -s $serial install -r $apk
    Invoke-CarAdb -s $serial shell am start -n com.bydmax.app/.MainActivity
}
if ($PullLogs) {
    $folder='/sdcard/Android/data/com.bydmax.app/files/Documents'
    $logs=Join-Path $PSScriptRoot 'logs'
    if ($DryRun) { Write-Output "adb -s $serial pull $folder/<zip ou resumo-ia.txt> $logs"; return }
    New-Item -ItemType Directory -Force $logs | Out-Null
    $names=Invoke-CarAdb -s $serial shell ls -1 $folder
    foreach ($line in $names) {
        $name=$line.Trim()
        if ($name -match '^(BYDMax-Engenharia-[0-9-]+\.zip|resumo-ia\.txt)$') {
            Invoke-CarAdb -s $serial pull "$folder/$name" $logs
        }
    }
}
