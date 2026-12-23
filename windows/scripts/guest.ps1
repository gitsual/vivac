<#
.SYNOPSIS
  Wear vivac on someone else's Windows for a visit, and take it off again.

.DESCRIPTION
  -Enter  installs what is missing from packages/guest.txt (writing each one down), deploys vivac and starts it.
  -Leave  signs out of the tailnet, stops vivac, puts every setting back (scripts/uninstall.ps1) and removes
          exactly the programs the visit installed. What the owner already had is never touched.
  -Status says whether this machine is a guest and what the visit installed.

.PARAMETER DryRun
  Say what would be installed or removed, and change nothing.
.PARAMETER NoStart
  With -Enter: deploy without starting the desktop (for a session with no screen).
#>
[CmdletBinding()]
param([switch]$Enter, [switch]$Leave, [switch]$Status, [switch]$DryRun, [switch]$NoStart)
Set-StrictMode -Version 2.0
$ErrorActionPreference = 'Stop'
Import-Module (Join-Path $PSScriptRoot '..\lib\Vivac.psm1') -Force
Import-Module (Join-Path $PSScriptRoot '..\lib\Guest.psm1') -Force
$root = Split-Path -Parent $PSScriptRoot

$isInstalled = {
    param($id)
    (winget list --id $id -e --accept-source-agreements 2>$null | Out-String) -match [regex]::Escape($id)
}
$install = {
    param($id)
    Write-Host "  [install]    $id"
    winget install --id $id -e --silent --accept-package-agreements --accept-source-agreements | Out-Host
    if ($LASTEXITCODE -ne 0 -and $LASTEXITCODE -ne -1978335189) { throw "winget could not install $id ($LASTEXITCODE)" }
}
$uninstall = {
    param($id)
    Write-Host "  [remove]     $id"
    winget uninstall --id $id -e --silent --accept-source-agreements | Out-Host
    if ($LASTEXITCODE -ne 0) { throw "winget could not remove $id ($LASTEXITCODE)" }
}

if ($Status -or -not ($Enter -or $Leave)) {
    $ledger = Read-VivacGuestLedger
    if ($null -eq $ledger) { Write-Host 'not a guest'; return }
    Write-Host "guest since $($ledger.entered)"
    foreach ($id in $ledger.installed) { Write-Host "  installed by the visit: $id" }
    return
}

if ($Enter) {
    if (-not (Get-Command winget -ErrorAction SilentlyContinue)) { throw 'winget is not available on this machine' }
    $wanted = @([IO.File]::ReadAllLines((Join-Path $root 'packages\guest.txt')) | Where-Object { $_ -notmatch '^\s*(#|$)' } | ForEach-Object { $_.Trim() })
    # What the guest set's uninstallers leave behind; Tailscale's hold the node's keys.
    $paths = Get-VivacPaths
    $residue = @(
        (Join-Path $env:ProgramData 'Tailscale'), (Join-Path $paths.LocalAppData 'Tailscale'),
        (Join-Path $paths.LocalAppData 'FlowLauncher'), (Join-Path $paths.AppData 'FlowLauncher'),
        (Join-Path $paths.LocalAppData 'SquirrelTemp'), (Join-Path $paths.LocalAppData 'Moonlight Game Streaming Project'),
        (Join-Path $paths.AppData 'zebar'), (Join-Path $paths.Profile '.glzr'),
        $paths.Config, $paths.State
    )
    $ledger = Enter-VivacGuest -Wanted $wanted -IsInstalled $isInstalled -Install $install -Residue $residue -DryRun:$DryRun
    if ($DryRun) {
        foreach ($id in $ledger.installed) { Write-Host "  [install]    $id" }
        & (Join-Path $PSScriptRoot 'bootstrap.ps1') -NoInstall -DryRun
        return
    }
    $env:Path = [Environment]::GetEnvironmentVariable('Path', 'Machine') + ';' + [Environment]::GetEnvironmentVariable('Path', 'User')
    & (Join-Path $PSScriptRoot 'bootstrap.ps1') -NoInstall -NoStart:$NoStart
    return
}

$ledger = Read-VivacGuestLedger
if ($null -eq $ledger) { throw 'this machine is not a guest: nothing to leave' }
if ($DryRun) {
    & (Join-Path $PSScriptRoot 'uninstall.ps1') -DryRun
    foreach ($id in $ledger.installed) { Write-Host "  [remove]     $id" }
    return
}
# The node leaves the tailnet now instead of lingering until it expires.
$tailscale = Get-Command tailscale -ErrorAction SilentlyContinue
if ($tailscale) { try { & $tailscale.Source logout | Out-Null } catch { Write-Warning "tailscale logout: $_" } }
foreach ($name in 'zebar', 'glazewm', 'Flow.Launcher', 'Moonlight') {
    Get-Process -Name $name -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
}
& (Join-Path $PSScriptRoot 'uninstall.ps1')
Exit-VivacGuest -Uninstall $uninstall
Write-Host 'the visit is over: settings restored, programs removed'
