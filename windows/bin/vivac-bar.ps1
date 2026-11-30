<#
.SYNOPSIS
  Hide the bar while a game is in fullscreen, and bring it back after.

.DESCRIPTION
    -Hide   hide every bar window
    -Show   show them again, without taking the focus

  The bar asks for this itself (static/zebar/vivac/bar.js, giveWayToGames):
  Zebar puts a top_most widget back on top within a second of it being
  lowered, and its own hide() never answers, so the window is hidden from
  outside, which Zebar leaves alone. The bar's page keeps running while
  hidden, so it still stamps bar.alive for bin/vivac-bar-watch.ps1.
  zpack.json grants the bar these two and nothing else.
#>
param(
    [switch]$Hide,
    [switch]$Show
)
Set-StrictMode -Version 2.0
$ErrorActionPreference = 'Stop'

Add-Type -Namespace Vivac -Name BarWindow -MemberDefinition @'
delegate bool EnumProc(IntPtr h, IntPtr l);
[DllImport("user32.dll")] static extern bool EnumWindows(EnumProc p, IntPtr l);
[DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr h, System.Text.StringBuilder s, int n);
[DllImport("user32.dll")] static extern bool ShowWindow(IntPtr h, int c);
public static int Set(int cmd) {
    int n = 0;
    EnumWindows((h, l) => {
        var s = new System.Text.StringBuilder(64);
        GetWindowText(h, s, 64);
        if (s.ToString() == "Zebar - vivac / bar") { ShowWindow(h, cmd); n++; }
        return true;
    }, IntPtr.Zero);
    return n;
}
'@

# SW_HIDE, and SW_SHOWNOACTIVATE so the window you went to keeps the focus.
if ($Hide) { [void][Vivac.BarWindow]::Set(0) }
elseif ($Show) { [void][Vivac.BarWindow]::Set(4) }
