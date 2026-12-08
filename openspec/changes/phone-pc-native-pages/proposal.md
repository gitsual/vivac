# Proposal: Phone–PC link that is really off, and a native 11-20 page

## Intent
The phone should handle the PC natively and cheaply, with no tmux, mosh or Termux. Two things are wrong today. The "Conexión con el ordenador" switch only silences the phone: the PC keeps pushing to it (adb reverse, pairing broadcast, `vivac-phone-screen auto`, the relay). And while the PC is unreachable, the phone probes every 3 s on every route, with no backoff and no check of the network type, so Tailscale over cellular costs data. There is also no native view of workspaces 11-20.

## Current state (after 1107743 launcher, 7f84a85 PC)
- Done: the phone-side switch (`KEY_PC_LINK`, persisted, on by default). It gates `pc.run()`/`screen.run()`, and its Settings entry offers "Actualizar desde el ordenador" over any route.
- Done: the PC serves the newest APK on `u?`.
- Missing: the PC has no idea of link-off, there is no backoff or network gating, and there is no duplex reader or native page. The duplex rework MUST keep `u?` working.

## Scope
### In scope, as ordered slices
1. **Link really off** (about 350 lines). Phone:
   - sends `L off` before it closes and `L on` on connect;
   - probes USB only when plugged in, LAN only on Wi-Fi, and Tailscale off cellular unless the user opts in;
   - backs off from 3 s to 60 s and resets on a network change;
   - does nothing at all while off (to verify);
   - exposes a read-only, DUMP-gated flag for the USB bootstrap, after a GrapheneOS spike.

   PC:
   - keeps one global flag, `$XDG_STATE_HOME/vivac/pc-pad/link-off` (one token means one paired phone; a per-serial flag is deferred);
   - while it is set, `watch_phones`, `vivac-phone-screen auto|on|watch|connect` and the 8224 relay all stand down, and the 8223/5900 reverses are removed;
   - the first time the flag is set, it runs `vivac-phone-screen off` to restore the phone's settings;
   - when a phone is plugged in, it reads the phone's flag over adb. If that read is impossible, the fallback is "turn it on in Ajustes or replug".
2. **Pager** (about 150 lines): `NATIVE_PAGE = -3`, with the order [pad][VNC][native][Inicio][laderas]. It changes only the id↔index mapping. The Settings copy is updated, and VNC is dialled lazily, only when its page is current or adjacent.
3. **Native page** (about 400 or more lines, split phone/PC):
   - a full-duplex PcLink reader that dispatches `pong`, `u`, `n` and `i`;
   - `n on|off`: a snapshot, then deltas from Hyprland socket2, sent only while the page is visible;
   - focus, close and move-to-workspace actions, with the missing `hypr_dispatch` entries;
   - a scaled JPEG of a window, sent only on tap and never streamed. Tapping a hidden window focuses it first, then captures it.

### Out of scope
- tmux, mosh and Termux.
- Any new service or port: everything runs over 8223/8224.
- Capturing hidden workspaces, streaming thumbnails, and a per-serial link flag.
- Changes to the pad's input protocol.

## Capabilities
### New
- `pc-link-control`: the ON/OFF contract on both sides, the bootstrap, and network-aware probing with backoff.
- `phone-native-workspaces`: the native 11-20 page, the `n`/`i` lines and window actions.

### Modified
- None (`openspec/specs/` is empty).

## Approach
Extend the pad socket (approach A from the exploration): one port, one authentication, event-driven. The logic lives in pure Kotlin classes (`LinkPolicy`, `Backoff`, `PagerPages`), and Compose stays thin to protect the 99 % Kover gate. On the PC, the flag check is a single helper that every pusher consults.

## Affected areas
| Area | Change |
|---|---|
| `android/launcher/.../pc/PcLink.kt`, `ScreenSession.kt`, `PairReceiver` | Modified |
| `.../core/PagerPages.kt`, `Launcher.kt`, `LauncherApp.kt`, `ajustes/SettingsScreen.kt` | Modified |
| `.../pc/NativePage*` (new), a flag provider | New |
| `~/m2/hipurbia/linux/dotfiles/bridge/.local/bin/vivac-pc-pad`, `vivac-phone-screen` | Modified (main) |
| `~/m2/hipurbia/linux/lib/hypr-ipc.sh`, `tests/cases/test_pc_pad.sh`, `test_phone_screen.sh` | Modified (main) |

## Risks
| Risk | Likelihood | Mitigation |
|---|---|---|
| GrapheneOS blocks the adb read of the flag | Med | Spike first; fallback is replug or Ajustes |
| The duplex change makes the link flap or breaks `u?` | Med | Land the reader before any `n` lines; regression test `u?` |
| Hyprland Lua close/move by address unverified | Med | Spike; fallback is focus, then act |
| A revoked Network permission looks like "PC off" | Low | Detect it and say so in the UI |
| Branch split: PC scripts are only on main | High | PC work in `~/m2/hipurbia` main; launcher in the worktree |
| Pushers race the flag | Low | The flag wins; a manual `toggle` is still allowed |

## Rollback
Each slice is a separate commit pair (PC and launcher). To undo the PC side, delete the flag file or revert the commit; the pushers then go back to today's behaviour. To undo the launcher side, revert it and reinstall the previous APK through `u?` or adb.

## Success criteria
- [ ] With the switch OFF: no socket, no probe and no VNC on the phone (checked with `ss` and logcat), and none of the PC calls `adb reverse` or broadcast in the CALLS log. Phone-screen mode is restored.
- [ ] Turning it ON over USB-only, LAN or Tailscale reconnects in 5 s or less.
- [ ] While unreachable, the retry interval reaches 60 s, and there is no Tailscale dial on cellular by default.
- [ ] The native page lists 11-20 within 1 s, updates by deltas only while visible, and sends an image only on tap.
- [ ] Kover stays at 99 % or above, shell cases pass, and it is tested on Win11 where applicable (the PC bridge is Linux-only: state that explicitly).

## Proposal question round (automatic mode: assumptions to review)
- The global flag is enough, because only one phone is paired.
- Opting in to Tailscale on cellular is a setting, off by default.
- Link-off restoring the phone's settings is enough cleanup.
