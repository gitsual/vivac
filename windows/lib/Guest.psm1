Set-StrictMode -Version 2.0

# Guest mode: vivac worn for a visit on a machine that is not ours. The ledger is the visit's memory: every program
# the visit installs is written down the moment it lands, so leaving can remove exactly that and nothing the owner
# already had. It lives outside vivac's own state folder, which uninstall is free to clear.

Import-Module (Join-Path $PSScriptRoot 'Vivac.psm1')

function Get-VivacGuestLedgerPath {
    Join-Path (Join-Path (Get-VivacPaths).LocalAppData 'vivac-guest') 'ledger.json'
}

function Read-VivacGuestLedger {
    $path = Get-VivacGuestLedgerPath
    if (-not (Test-Path -LiteralPath $path)) { return $null }
    $raw = [IO.File]::ReadAllText($path) | ConvertFrom-Json
    $folders = @()
    if ($raw.PSObject.Properties['folders']) { $folders = @($raw.folders | Where-Object { $_ }) }
    [pscustomobject]@{ entered = [string]$raw.entered; installed = @($raw.installed | Where-Object { $_ }); folders = $folders }
}

function Write-VivacGuestLedger($Ledger) {
    $path = Get-VivacGuestLedgerPath
    [void][IO.Directory]::CreateDirectory((Split-Path -Parent $path))
    $json = [pscustomobject]@{ entered = $Ledger.entered; installed = @($Ledger.installed); folders = @($Ledger.folders) } | ConvertTo-Json -Compress
    [IO.File]::WriteAllText($path, $json)
}

function Enter-VivacGuest {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string[]]$Wanted,
        [Parameter(Mandatory)][scriptblock]$IsInstalled,
        [Parameter(Mandatory)][scriptblock]$Install,
        # Folders the visit's programs leave behind after they are removed. Only the ones that do not exist yet are
        # written down: a folder the owner already had is theirs.
        [string[]]$Residue = @(),
        [switch]$DryRun
    )
    if ($null -ne (Read-VivacGuestLedger)) { throw 'this machine is already a guest: leave first (guest.ps1 -Leave)' }
    if (Test-Path -LiteralPath (Get-VivacPaths).Manifest) { throw 'vivac already lives here: this is not a visit' }
    $ledger = [pscustomobject]@{ entered = [DateTime]::UtcNow.ToString('o'); installed = @(); folders = @($Residue | Where-Object { -not (Test-Path -LiteralPath $_) }) }
    $missing = @($Wanted | Where-Object { -not (& $IsInstalled $_) })
    if ($DryRun) { $ledger.installed = $missing; return $ledger }
    Write-VivacGuestLedger $ledger
    foreach ($id in $missing) {
        & $Install $id
        $ledger.installed = @($ledger.installed) + $id
        Write-VivacGuestLedger $ledger
    }
    $ledger
}

function Exit-VivacGuest {
    [CmdletBinding()]
    param([Parameter(Mandatory)][scriptblock]$Uninstall)
    $ledger = Read-VivacGuestLedger
    if ($null -eq $ledger) { throw 'this machine is not a guest: nothing to leave' }
    $order = @($ledger.installed)
    [array]::Reverse($order)
    $stuck = @()
    foreach ($id in $order) {
        try { & $Uninstall $id } catch { $stuck = @($id) + $stuck; continue }
        $ledger.installed = @($ledger.installed | Where-Object { $_ -ne $id })
        Write-VivacGuestLedger $ledger
    }
    if ($stuck.Count) { throw ('could not remove: ' + ($stuck -join ', ') + ' (run guest.ps1 -Leave again)') }
    foreach ($folder in $ledger.folders) {
        if (Test-Path -LiteralPath $folder) { Remove-Item -LiteralPath $folder -Recurse -Force }
    }
    Remove-Item -LiteralPath (Split-Path -Parent (Get-VivacGuestLedgerPath)) -Recurse -Force
}

Export-ModuleMember -Function Get-VivacGuestLedgerPath, Read-VivacGuestLedger, Enter-VivacGuest, Exit-VivacGuest
