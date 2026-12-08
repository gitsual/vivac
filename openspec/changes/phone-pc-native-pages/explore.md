# Exploration: phone-pc-native-pages

Status: complete (written by orchestrator from the explore agent's result, 2026-12-08).

## User goal
Everything native in vivac (no tmux/mosh/Termux). Pager order: [pad][VNC 11-20 = -2][native 11-20 = -1][Inicio 0][laderas].
Switch "Conexión con el ordenador", persisted. OFF = really off on both sides: the phone does no probing, opens no sockets, does no retries and runs no VNC. The PC stops pushing: no adb reverse, no pairing broadcast, no relay. ON = automatic over USB, LAN or Tailscale. Save data, fit Inicio, fast.

## 1. Pager today
- `core/PagerPages.kt` `PagerPages(pad, screen, shown)`. The order today is [screen VNC][pad][camp][laderas].
- Page ids: camp 0, laderas 1..; pad -1; `SCREEN_PAGE = -2` (`Launcher.kt:1314`). `page` is not persisted.
- `PagerPages.indexOf`/`pageAt` are the only id↔index mapping.
- `Launcher.showPage` (`Launcher.kt:1123`) special-cases SCREEN_PAGE. `back()` sends any page < 0 to the camp (line 780).
- Gates:
  - `pcPage` = `PcState.Online && pcLinkEnabled`.
  - `screenPage` = `ScreenState.Online && pcLinkEnabled`.
  - CampamentoScreen (~189/245) uses `key(pad != null, screen != null)`.
  - `onPad` excludes `padArea`/`screenArea` from the camp's gestures.
- Target: add `NATIVE_PAGE = -3` (a third boolean in PagerPages) and change only the index mapping, so the existing -1 = pad tests stay valid. The native page must not capture touches.
- The phone-side switch ALREADY EXISTS:
  - `KEY_PC_LINK`, persisted, default on.
  - Settings toggle at `SettingsScreen.kt:196`. It is also passed to ScreenPage/PadScreen as `setPcLinkEnabled`.
  - `LauncherApp.kt:79-90` runs `pc.run()`/`screen.run()` only when it is on. Off cancels both, which closes the sockets.
  - The Settings copy needs updating. The PC knows nothing about the switch.

## 2. PcLink / Pairing / ScreenSession
- `PairReceiver` (DUMP-gated broadcast `dev.vivac.launcher.PC_PAIR`) saves token, host, wifi (Tailscale), lan and port.
- PcLink:
  - It runs while the launcher is STARTED.
  - `open()` tries 127.0.0.1:8223 (USB adb reverse), then lan, then wifi, with an 800 ms dial timeout.
  - Offline or unpaired, it loops every `probeMs = 3000` with NO backoff.
  - Online, it pings every 2 s (`keepAliveMs`).
  - The outbox is dropped while offline.
- PcLink is NOT full duplex. It reads only after a ping (expects `pong`) or after `u?`. An unsolicited server line breaks the keep-alive (`readLine() != PONG` drops the link). The native page needs a reader coroutine that dispatches `pong`/`u…`/`n…`/`i…`.
- ScreenSession:
  - Dials USB 127.0.0.1:5900 (wayvnc via adb reverse), else lan/wifi on 8224 with `VIVAC-SCREEN 1 <token>` (PC relay to wayvnc). Retries every 3 s.
  - Online only after the RFB handshake.
  - The line stays up in the background; `visible` only gates update requests (`LauncherApp.kt:98`).
  - The network route uses ZRLE, at most 10 updates/s.
- With the PC unreachable and the switch on, two loops probe every 3 s. No network-type check, no USB check, no backoff. Tailscale over cellular costs data.
- The existing screen-mode switch `s on|off` goes through `PcLink.screen()` and makes the PC run `vivac-phone-screen on|off`.

## 3. PC side (main worktree ~/m2/hipurbia)
- vivac-pc-pad, port 8223:
  - Handshake `VIVAC-PAD 1 <token>` → `OK <host>` | `NO`.
  - Lines: p→pong, `m dx dy`, `w dx dy`, `b btn 0|1`, `c btn`, `t text`, `k combo`, `s on|off`, `v N`+WAV, `u?` → `u <ver> <n>`+APK.
  - Listens on 127.0.0.1, the Tailscale IP and the LAN IPs; never 0.0.0.0. Token compared with hmac.compare_digest.
  - Port 8224 is the screen relay.
- Pushers today, with no "link off" concept:
  - `watch_phones` every WATCH = 5 s: ensures `adb reverse tcp:8223` and sends the pairing broadcast once per serial.
  - `vivac-phone-screen auto` turns phone-screen mode on when a phone is plugged in (headless VIVAC-PHONE, wayvnc, reverse 5900, stay-awake/brightness 255/timeout 30 min).
  - Its `watch` loop re-creates the 5900 reverse every 5 s.
- What link-off needs on the PC: a state flag consulted by `watch_phones`, `vivac-phone-screen auto`/`on`/`watch`/`connect` and the relay.
- How the PC learns the phone's switch:
  - (a) A pad line `L off`/`L on`, so the PC writes `$XDG_STATE_HOME/vivac/pc-pad/link-off`. Works only while reachable.
  - (b) A read-only flag the PC reads over adb when a phone is plugged in. Either a file in the app's external files dir, or a DUMP-gated ContentProvider read with `adb shell content query`. UNVERIFIED on GrapheneOS: spike first.
- Turning ON over USB-only is a bootstrap problem once the reverse is removed. Use (b), or have the phone dial LAN/Tailscale and send `L on`, or the user replugs.
- Tests: `linux/tests/cases/test_pc_pad.sh` (fake adb, CALLS log, `VIVAC_PAD_WATCH=0.2`), and `test_phone_screen.sh`.

## 4. Workspace data 11-20
- `waybar/.config/waybar/scripts/ws-refresh.sh` reads socket2 via socat, debounces 50 ms, and writes `$XDG_RUNTIME_DIR/waybar-ws.json`: `{active, shown:{monitor:id}, workspaces:[{id,name,windows:[{address,class,initialClass,title}],urgent}]}`.
- `ws-render.sh --phone N` renders the phone's workspace 10+N, or N when the swapped file `$XDG_RUNTIME_DIR/vivac-phone-screen.swapped` exists. Glyphs come from `workspace-icons.json`.
- The cache lacks geometry, the focused address and fullscreen. It also lacks the phone's set offset.
- Cheapest shipping: the pad opens socket2 itself (AF_UNIX), only while a client sends `n on`. It sends one snapshot, then deltas. The model is a pure function over `hyprctl -j` output, with hyprctl injectable.
- Actions go through `hypr_dispatch` in `linux/lib/hypr-ipc.sh` (classic → Lua `hl.dsp.*`, closed table):
  - `focuswindow address:` and `workspace N` are already there.
  - MISSING: close a window by address and `movetoworkspacesilent N,address:`. Their Lua arguments are UNVERIFIED (spike). Fallback: focus, then act.
- Per-window image on tap: `grim -o VIVAC-PHONE -g "x,y WxH" -s 0.5 -t jpeg -q 70 -`, replied as `i 0xADDR <n>` + bytes (the `u?` framing). Only windows on the shown workspace can be captured; hidden ones get the title only.

## 5. Data and battery
- Today: pings every 2 s while home shows, 2 × 3 s redial loops when unreachable, a persistent VNC line.
- Recommended:
  - Backoff from 3 s to about 60 s, reset on a network change.
  - Probe the USB loopback only when plugged in, the LAN only on Wi-Fi, and Tailscale only when not on cellular unless the user opts in.
  - Use a longer keep-alive or TCP keepalive.
  - Send deltas only while the native page is visible.
  - Dial VNC lazily, only when the screen page is current or adjacent.

## 6. Approaches
- A. Extend the pad socket (duplex PcLink, plus `n`/`L`/actions/`i` lines, model from socket2). One port and one auth, event-driven. Effort: Medium-High. RECOMMENDED.
- B. A new HTTP/WS service. Effort: High. It duplicates routes and auth.
- C. Pull-only `n?` returning the ws cache. Effort: Low-Medium. Stale, or polling.

Slices:
1. Link off end to end: phone `L off`, backoff and network gating; PC flag honoured by every pusher; the bootstrap for ON.
2. Pager: NATIVE_PAGE = -3 and the reorder, plus the Settings copy.
3. Native page: duplex PcLink, `n on|off` deltas, focus/close/move, the hypr-ipc additions, the on-tap image.

## Risks
- Kover 99 % line gate: keep logic in pure classes, keep Compose thin.
- Duplex change first, otherwise the link flaps.
- The USB ON bootstrap: spike whether the adb shell can read the app flag on GrapheneOS.
- Hyprland Lua close/move by address is unverified.
- GrapheneOS can revoke the Network permission, so a socket IOException looks the same as "PC off". Detect it and say so.
- The swap offset (11-20 vs 1-10).
- Branch split: feat/android-os is 86 commits behind main, and the PC scripts live only on main. Make PC changes in ~/m2/hipurbia (main).
- PC pushers can race the flag. The flag wins; a manual `vivac-phone-screen toggle` is still allowed.
- Does link-off also end phone-screen mode and restore the phone's settings? To decide.

## Open decisions for the proposal
1. Does link-off end phone-screen mode?
2. How does the PC learn ON over USB?
3. Fallback for an image of a hidden window?
4. Which slice ships first?
