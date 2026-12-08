# Delta spec: phone-native-workspaces (NEW)

Native page for workspaces 11-20, plus the pad-protocol additions it needs (`n`, `i`, `L`, window actions, duplex reader). Existing pad lines are unchanged.

## Protocol additions (port 8223, after `VIVAC-PAD 1 <token>` -> `OK`)
Phone -> PC: `L on|off`, `n on|off`, `n?` (resend snapshot), `a focus 0xADDR`, `a close 0xADDR`, `a move 0xADDR N`, `i? 0xADDR`.
PC -> phone: `pong`, `u <ver> <n>`+bytes, `n <json>` (snapshot: `{"t":"s",...}`, delta: `{"t":"d",...}`), `i 0xADDR <n>`+JPEG bytes, `i 0xADDR 0` (no image).
Every PC line is newline-terminated; binary payloads use the `u?` framing.

## Requirements

### R1. Duplex reader
`PcLink` MUST read continuously in a dedicated reader and dispatch by line prefix (`pong`, `u`, `n`, `i`). An unsolicited `n` or `i` line MUST NOT drop the link or be read as a failed ping. Unknown prefixes MUST be ignored. Keep-alive MUST be judged by time since the last `pong`, not by the next line read. This MUST land and pass `u?` regression before any `n` line is sent.

### R2. Subscription
The PC MUST open Hyprland socket2 only while at least one client has sent `n on`, and MUST close it on `n off` or disconnect. On `n on` it MUST send one snapshot, then deltas. The phone MUST send `n on` only while the native page is visible (current page, app started) and `n off` otherwise.

### R3. Content
The snapshot MUST list workspaces 11-20 (the phone's set, honouring the swapped offset when `vivac-phone-screen.swapped` exists) with per window: address, class, title, workspace id, and the focused address. It is computed by a pure function over `hyprctl -j` output with hyprctl injectable. The page MUST display within 1 s of `n on`.

### R4. Deltas
Open/close/move/title/focus events MUST yield deltas that, applied to the previous model on the phone, equal a fresh snapshot. Event bursts SHOULD be debounced (<= 50 ms). Nothing is sent while no client has `n on`.

### R5. Actions
- The PC MUST validate that the address exists in the current client list before dispatch; unknown addresses MUST be rejected with no dispatch (so the ACTIVE window is never affected).
- Because Hyprland 0.57.2 Lua dispatch silently ignores unknown table keys, the `close` and `movetoworkspacesilent` entries added to `hypr_dispatch` (`linux/lib/hypr-ipc.sh`) MUST have their argument names proven against a throwaway window (open it, act on it by address, assert result, assert the previously active window is unchanged). If a by-address form cannot be proven, the fallback MUST be focus-by-address then act, verified the same way.
- `focus` uses the existing `focuswindow address:`; the phone MAY switch workspace via `workspace N`.
- Action failures MUST NOT close the connection.

### R6. Image on tap
`i?` MUST return a JPEG (grim, output VIVAC-PHONE, region of the window, scale 0.5, quality 70) only for a window on the shown workspace. Images MUST NEVER be pushed unrequested or streamed. For a hidden window the phone, on tap, MUST first focus (switch to its workspace), then request the image; if the capture fails the PC replies `i 0xADDR 0` and the phone shows the title only.

### R7. Off and privacy
With the switch off, nothing here runs. `n`/`i` lines MUST require the authenticated pad session.

## Scenarios

S1. Given an idle link, When the PC sends `n ...` unsolicited, Then the link stays online and the keep-alive still works (regression with `u?`).
S2. Given the native page becomes visible, Then `n on` is sent, a snapshot arrives and the list shows the 11-20 windows within 1 s.
S3. Given the page becomes hidden (swipe, app to background), Then `n off` is sent and the PC closes socket2 when no client remains; a window opened afterwards produces no traffic.
S4. Given a window opens on ws 12 while subscribed, Then exactly one delta arrives and the model equals a fresh snapshot.
S5. Given `a close 0xDEAD` with an address not in the client list, Then nothing is dispatched and the active window is unchanged.
S6. Given a throwaway window W and a different active window A, When `a close W`, Then W closes and A remains open and active.
S7. Given `a move W 15`, Then W is on ws 15 and A is unchanged and still focused.
S8. Given tap on a visible window, Then one `i?` produces one `i` with a decodable JPEG; no further images arrive without another tap.
S9. Given tap on a window in a hidden workspace, Then the phone focuses first, then requests the image.
S10. Given grim fails, Then `i 0xADDR 0` is returned and the UI shows the title without crashing.
S11. Given the phone swapped offset file exists, Then the snapshot lists the phone's current set consistent with `ws-render.sh --phone`.
S12. Given two clients, one sends `n off`, Then deltas continue for the other.

## Testability
Pure Kotlin: line dispatcher, model reducer (snapshot+delta), `NativePage` state. PC: model builder with injected hyprctl fixtures and a fake socket2 stream in `test_pc_pad.sh`; actions tested with fake `hyprctl`/dispatch recording CALLS (no live Hyprland). The throwaway-window proof is a separate apply-time check on the real machine, not part of `bash linux/tests/run.sh`.
