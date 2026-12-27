# Requires PowerShell 7, MSVC x86, Python lief 1.0.0 and docs/03-build-env.md.
param(
    [Parameter(Mandatory)][string]$GameDir,
    [string]$Output,
    [switch]$ValidateOnly
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$repo = (Resolve-Path "$PSScriptRoot\..\..").Path
$src = (Resolve-Path -LiteralPath $GameDir).Path
$exe = Join-Path $src 'PlantsVsZombies.exe'
if ((Get-FileHash -LiteralPath $exe).Hash -ne 'EB3E47F58CC61A794B4A33AC675716234FE8F05ED33A9F7AC4F220E7733902F5') {
    throw 'Sun321 only supports the original Hybrid 3.21 executable used for this test.'
}

if ($env:VSCMD_ARG_TGT_ARCH -ne 'x86') {
    $vswhere = Join-Path ([Environment]::GetFolderPath('ProgramFilesX86')) 'Microsoft Visual Studio\Installer\vswhere.exe'
    $vs = & $vswhere -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
    & "$vs\Common7\Tools\Launch-VsDevShell.ps1" -Arch x86 -HostArch amd64 -SkipAutomaticLocation
}

$project = Join-Path $repo 'artifacts\sun321-dll'
$game = Join-Path $project 'game'
New-Item -ItemType Directory -Force -Path "$game\fonts", "$project\overlay" | Out-Null
foreach ($file in 'main.pak', 'bass.dll', 'gdi42.dll') {
    Copy-Item -LiteralPath (Join-Path $src $file) -Destination $game
}
Get-ChildItem -LiteralPath "$src\fonts" -File -Exclude '*.py' | Copy-Item -Destination "$game\fonts"
Copy-Item -LiteralPath "$src\logo.ico" -Destination "$project\icon.ico"
Copy-Item -LiteralPath "$repo\app\registry.json" -Destination $project
Copy-Item -LiteralPath "$PSScriptRoot\pack.json", "$PSScriptRoot\controls.json", "$PSScriptRoot\exports.json" -Destination $project
& cl.exe /nologo /W4 /O2 /MT /LD /utf-8 "/Fo$project\Sun321.obj" "/Fe$game\Sun321.dll" "$PSScriptRoot\Sun321.cpp" ws2_32.lib /link "/IMPLIB:$project\Sun321.lib"
& python "$PSScriptRoot\link_game.py" $src

$options = @()
if ($ValidateOnly) { $options += '--validate-only' }
elseif ($Output) { $options += '--output', $Output }
& python "$repo\scripts\pack-game.py" $project @options
