# Delta spec: pc-link-control (NEW)

The ON/OFF contract of the phone-PC link on both sides, the USB bootstrap, and network-aware probing.

## Definitions
- LINK-OFF FLAG (PC): file `$XDG_STATE_HOME/vivac/pc-pad/link-off`. Present = off. One global flag (one paired phone).
- PHONE FLAG: file `<getExternalFilesDir>/pc-link` of `dev.vivac.launcher` containing exactly `on` or `off` (plus optional newline). Written by the launcher on every switch change and at first start.
- PUSHERS: `watch_phones`, `vivac-phone-screen auto|on|watch|connect`, the 8224 relay, the 8223/5900 adb reverses, the pairing broadcast.

## Requirements

### R1. Phone does nothing while off
While `KEY_PC_LINK` is off, the launcher MUST NOT open any socket, probe, retry, dial VNC, or keep a timer for the link. The switch state MUST persist across restarts (default on).

### R2. Phone announces state
- On a successful connect the phone MUST send `L on`.
- Before closing because the user turned the switch off, the phone SHOULD send `L off` best-effort (a failed send MUST NOT block going off).
- The phone MUST write the PHONE FLAG on every switch change, before any socket work.

### R3. PC honours the flag
- On receiving `L off`, the PC MUST create the LINK-OFF FLAG; on `L on` it MUST remove it.
- While the flag exists, every PUSHER MUST stand down: no `adb reverse`, no broadcast, no `vivac-phone-screen` activation, no relay accept (8224 connections are closed without relaying).
- On the transition to set, the PC MUST remove the 8223 and 5900 reverses and run `vivac-phone-screen off` exactly once to restore the phone's settings (stay-awake, brightness, timeout).
- A manual `vivac-phone-screen toggle` MUST still work while the flag is set.
- The flag check MUST be a single shared helper consulted by all pushers.
- The flag wins any race with a pusher tick.

### R4. USB-only ON bootstrap
- When a phone is plugged in, the PC SHOULD read the PHONE FLAG with `adb shell cat` and sync LINK-OFF FLAG to it (off -> set; on -> clear and resume pushers).
- If the file is missing or unreadable, the PC MUST NOT change the flag and MUST NOT error; the documented fallback is "turn it on in Ajustes or replug".
- The read MUST be read-only and require no ContentProvider and no debuggable build.

### R5. Network-aware probing (phone)
- USB loopback (127.0.0.1) MUST be probed only when USB is plugged in.
- LAN MUST be probed only on Wi-Fi.
- Tailscale MUST NOT be probed on cellular unless the user opted in (setting, default off).
- With no allowed route, the phone MUST NOT dial.
- Retry interval MUST back off from 3 s to a 60 s cap and reset to 3 s on a network change, a plug event, or turning the switch on.
- If the Network permission is revoked, the UI MUST show that cause rather than "PC off".

### R6. Compatibility
`u?` (update fetch) MUST keep working over any route, including with the switch off via the Settings "Actualizar desde el ordenador" entry. The pairing token flow MUST be unchanged.

## Scenarios

S1. Given the switch is on and connected, When the user turns it off, Then the phone sends `L off`, closes 8223 and 8224, and `ss` shows no launcher sockets and logcat shows no dial attempts for 60 s.

S2. Given the PC receives `L off`, When the next watch tick runs, Then the CALLS log has no `adb reverse` or broadcast, and `vivac-phone-screen off` was invoked once.

S3. Given the flag is set and a second `L off` arrives, Then `vivac-phone-screen off` is NOT run again.

S4. Given the flag is set and `vivac-phone-screen auto` runs with a phone plugged in, Then it exits without activating phone-screen mode.

S5. Given the flag is set, When `vivac-phone-screen toggle` is run manually, Then it acts as today.

S6. Given USB-only and the switch off, When the user turns it on, Then the phone writes `on` to the PHONE FLAG; within the next watch tick the PC reads it via adb, clears the flag, restores the reverses, and the link is online in 5 s or less.

S7. Given adb cannot read the PHONE FLAG (missing dir), Then the PC leaves the flag untouched and logs no failure beyond a debug line.

S8. Given the phone is on cellular with Tailscale opt-in off, Then no connection attempt to the wifi (Tailscale) host occurs.

S9. Given the PC is unreachable, Then successive retry gaps are 3, then growing, reaching 60 s and never exceeding it; after a network change the next gap is 3 s.

S10. Given Network permission is revoked, Then the UI shows a permission message distinct from "PC off".

S11. Given the switch is off, When the user taps "Actualizar desde el ordenador", Then `u?` succeeds over an available route.

## Testability
Pure Kotlin `LinkPolicy` (allowed routes from network/usb/opt-in state) and `Backoff` (sequence, cap, reset) with unit tests; PC flag helper and pushers covered by `test_pc_pad.sh` / `test_phone_screen.sh` using fake adb and the CALLS log; no live machine access.
