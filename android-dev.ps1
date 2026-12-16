[CmdletBinding(DefaultParameterSetName='Action')]
param(
    [Parameter(ParameterSetName='Action',Position=0)]
    [ValidateSet('build','devices','studio','emulator','check','validate','release')]
    [string]$Action='check',
    [Parameter(ParameterSetName='Check',Mandatory)][switch]$Check,
    [Parameter(ParameterSetName='Validate',Mandatory)][switch]$Validate,
    [Parameter(ParameterSetName='Release',Mandatory)][switch]$Release,
    [switch]$Apk,
    [string]$Test,
    [switch]$DryRun
)
$ErrorActionPreference='Stop'
if ($PSCmdlet.ParameterSetName -ne 'Action') { $Action=$PSCmdlet.ParameterSetName }
if ($Test -and $Action -ne 'check') { throw 'Use -Test somente com -Check.' }
if ($Apk -and $Action -notin 'validate','release') { throw 'Use -Apk com -Validate ou -Release.' }

$tools=Join-Path (Split-Path -Parent $PSScriptRoot) 'Android'
if (!(Test-Path "$tools\jdk")) { $tools=Join-Path (Split-Path -Parent $PSScriptRoot) '.android-dev' }
if (!(Test-Path "$tools\jdk") -and (Test-Path 'C:\BYD-Max\Android\jdk')) { $tools='C:\BYD-Max\Android' }
function Invoke-DevCommand([string]$File,[string[]]$Arguments) {
    if ($DryRun) { Write-Output "$File $Arguments"; return }
    & $File @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$File falhou ($LASTEXITCODE)" }
}

Push-Location -LiteralPath $PSScriptRoot
$previous=@{}
try {
    $cache="$tools\gradle-home"
    if (!(Test-Path $cache)) { $cache="$tools\gradle-cache" }
    if ($env:BYDMAX_GRADLE_HOME) { $cache=$env:BYDMAX_GRADLE_HOME }
    $settings=@{
        JAVA_HOME="$tools\jdk"; ANDROID_HOME="$tools\sdk"; ANDROID_SDK_ROOT="$tools\sdk"
        ANDROID_USER_HOME="$tools\user"; ANDROID_AVD_HOME="$tools\user\avd"; GRADLE_USER_HOME=$cache
    }
    if (Test-Path "$tools\dependencias") { $settings.GRADLE_RO_DEP_CACHE="$tools\dependencias" }
    foreach ($key in $settings.Keys) {
        $previous[$key]=[Environment]::GetEnvironmentVariable($key)
        [Environment]::SetEnvironmentVariable($key,$settings[$key])
    }
    switch ($Action) {
        'devices' { Invoke-DevCommand "$env:ANDROID_HOME\platform-tools\adb.exe" @('devices','-l'); return }
        'studio' { Invoke-DevCommand "$tools\studio\bin\studio64.exe" @($PSScriptRoot); return }
        'emulator' {
            $avd=if (Test-Path "$env:ANDROID_AVD_HOME\BYD_12_8.ini") {'BYD_12_8'} else {'BydMaxApi35'}
            Invoke-DevCommand "$env:ANDROID_HOME\emulator\emulator.exe" @('-avd',$avd)
            return
        }
        'release' {
            $branch=git branch --show-current
            if (!$branch) { throw 'Branch ausente.' }
            $config=Get-Content app/build.gradle -Raw
            $version=[regex]::Match($config,'(?m)^\s*versionName\s*=?\s*["'']([^"'']+)').Groups[1].Value
            $code=[regex]::Match($config,'(?m)^\s*versionCode\s*=?\s*(\d+)').Groups[1].Value
            if (!$code -or $version -notmatch '^(\d+\.\d+\.\d+)(-fix[.-]\d+)?$') { throw 'Versao invalida.' }
            if ($branch -notin "feature/$($Matches[1])","car/$($Matches[1])") { throw "Confira $branch e $version" }
            Write-Output "$branch | $version ($code)"
            git diff --check
            if ($LASTEXITCODE) { throw 'Revise o diff.' }
            git diff --cached --check
            if ($LASTEXITCODE) { throw 'Revise o stage.' }
            if ($branch -like 'feature/*') {
                git grep -q --untracked BydPermissionContext -- app/src
                if ($LASTEXITCODE -ne 1) { throw 'Revise BydPermissionContext em app/src.' }
            }
        }
    }
    $tasks=@('--offline','--build-cache')
    if ($Action -ne 'build') { $tasks+=':app:testDebugUnitTest' }
    if ($Test) { $tasks+=@('--tests',$Test) }
    if ($Action -in 'validate','release') { $tasks+=':app:lintDebug' }
    if ($Apk -or $Action -eq 'build') { $tasks+=':app:assembleDebug' }
    Invoke-DevCommand "$PSScriptRoot\gradlew.bat" $tasks
    if ($Apk -or $Action -eq 'build') {
        $file="$PSScriptRoot\app\build\outputs\apk\debug\app-debug.apk"
        Invoke-DevCommand "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" @('verify',$file)
        if (!$DryRun) { Get-FileHash $file -Algorithm SHA256 | Format-List Path,Hash }
        if ($Action -eq 'release' -and !$DryRun) {
            $dest=New-Item -ItemType Directory -Force -Path 'app/build/entregas'
            Copy-Item -LiteralPath $file -Destination "$dest\BYDMax-$($branch.Split('/')[0])-$version-$code-debug.apk" -PassThru
        }
    }
    if ($Action -eq 'release') {
        git status -sb
        git diff --stat HEAD
        Write-Output 'Revise os arquivos antes do commit. Nenhum commit ou push automatico.'
    }
} finally {
    foreach ($key in $previous.Keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key]) }
    Pop-Location
}
