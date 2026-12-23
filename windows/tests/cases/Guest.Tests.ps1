# Guest mode: vivac worn for a visit on someone else's Windows. What it installs is written down as it goes, and
# leaving removes exactly that: never a program that was there before the visit.
Import-Module (Join-Path $PSScriptRoot '..\Harness.psm1') -Force
Import-Module (Join-Path (Get-RepoRoot) 'lib\Vivac.psm1') -Force
Import-Module (Join-Path (Get-RepoRoot) 'lib\Guest.psm1') -Force

$dir = New-TempProfile
try {
    $script:had = @('Already.There')
    $script:calls = New-Object Collections.Generic.List[string]
    $isInstalled = { param($id) $script:had -contains $id }
    $install = { param($id) if ($id -eq 'Will.Fail') { throw 'boom' }; $script:calls.Add("install $id"); $script:had += $id }
    $uninstall = { param($id) if ($id -eq 'Stuck.One') { throw 'in use' }; $script:calls.Add("uninstall $id") }

    Case 'nothing is recorded before a visit' {
        Assert-True ($null -eq (Read-VivacGuestLedger)) 'a ledger exists with no visit'
        Assert-Throws { Exit-VivacGuest -Uninstall $uninstall } 'not a guest'
    }
    Case 'a dry run installs nothing and records nothing' {
        $plan = Enter-VivacGuest -Wanted @('Already.There', 'New.One') -IsInstalled $isInstalled -Install $install -DryRun
        Assert-Equal 'New.One' ($plan.installed -join ',')
        Assert-Equal 0 $script:calls.Count
        Assert-True ($null -eq (Read-VivacGuestLedger)) 'the dry run left a ledger'
    }
    Case 'entering installs only what is missing and writes it down' {
        $ledger = Enter-VivacGuest -Wanted @('Already.There', 'New.One', 'New.Two') -IsInstalled $isInstalled -Install $install
        Assert-Equal 'install New.One,install New.Two' ($script:calls -join ',')
        Assert-Equal 'New.One,New.Two' ($ledger.installed -join ',')
        Assert-Equal 'New.One,New.Two' ((Read-VivacGuestLedger).installed -join ',')
    }
    Case 'a second visit on top of the first is refused' {
        Assert-Throws { Enter-VivacGuest -Wanted @('X') -IsInstalled $isInstalled -Install $install } 'already a guest'
    }
    Case 'leaving removes what the visit installed, newest first, and nothing else' {
        $script:calls.Clear()
        Exit-VivacGuest -Uninstall $uninstall
        Assert-Equal 'uninstall New.Two,uninstall New.One' ($script:calls -join ',')
        Assert-True ($null -eq (Read-VivacGuestLedger)) 'the ledger outlived the visit'
        Assert-True (-not (Test-Path -LiteralPath (Split-Path -Parent (Get-VivacGuestLedgerPath)))) 'the guest folder is left behind'
    }
    Case 'an install that fails keeps what was already written down' {
        $script:had = @(); $script:calls.Clear()
        Assert-Throws { Enter-VivacGuest -Wanted @('Good.One', 'Will.Fail', 'Never.Tried') -IsInstalled $isInstalled -Install $install } 'boom'
        Assert-Equal 'Good.One' ((Read-VivacGuestLedger).installed -join ',')
    }
    Case 'a program that will not leave stays in the ledger for another try' {
        $path = Get-VivacGuestLedgerPath
        [IO.File]::WriteAllText($path, '{"entered":"x","installed":["Good.One","Stuck.One","Last.One"]}')
        $script:calls.Clear()
        Assert-Throws { Exit-VivacGuest -Uninstall $uninstall } 'Stuck.One'
        Assert-Equal 'uninstall Last.One,uninstall Good.One' ($script:calls -join ',')
        Assert-Equal 'Stuck.One' ((Read-VivacGuestLedger).installed -join ',')
        [IO.File]::Delete($path)
    }
    Case 'folders the visit creates are removed on the way out; the ones the owner had are kept' {
        $script:had = @(); $script:calls.Clear()
        $theirs = Join-Path $dir 'theirs'; $ours = Join-Path $dir 'ours'; $never = Join-Path $dir 'never'
        [void][IO.Directory]::CreateDirectory($theirs)
        $ledger = Enter-VivacGuest -Wanted @('New.One') -IsInstalled $isInstalled -Install $install -Residue @($theirs, $ours, $never)
        Assert-Equal "$ours,$never" ($ledger.folders -join ',')
        [void][IO.Directory]::CreateDirectory((Join-Path $ours 'deep'))
        [IO.File]::WriteAllText((Join-Path $ours 'deep\key'), 'secret')
        Exit-VivacGuest -Uninstall $uninstall
        Assert-True (-not (Test-Path -LiteralPath $ours)) 'a folder the visit made is left behind'
        Assert-True (Test-Path -LiteralPath $theirs) 'a folder the owner had was removed'
    }
    Case 'a machine where vivac already lives is not a guest' {
        $manifest = (Get-VivacPaths).Manifest
        [void][IO.Directory]::CreateDirectory((Split-Path -Parent $manifest))
        [IO.File]::WriteAllText($manifest, '[]')
        Assert-Throws { Enter-VivacGuest -Wanted @('X') -IsInstalled $isInstalled -Install $install } 'already lives here'
        [IO.File]::Delete($manifest)
    }
} finally { Remove-TempProfile $dir }

Case 'the guest set is small: the desktop, the tailnet and the stream' {
    $ids = @([IO.File]::ReadAllLines((Join-Path (Get-RepoRoot) 'packages\guest.txt')) | Where-Object { $_ -notmatch '^\s*(#|$)' })
    foreach ($id in 'glzr-io.glazewm', 'glzr-io.zebar', 'Tailscale.Tailscale', 'MoonlightGameStreamingProject.Moonlight') {
        Assert-True ($ids -contains $id) "$id is not in the guest set"
    }
    Assert-True ($ids.Count -le 8) 'the guest set grew past what a visit needs'
}
Complete-Cases
