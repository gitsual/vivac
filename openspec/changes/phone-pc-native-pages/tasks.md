# Tasks: Phone-PC link really off + native 11-20 page

## Review Workload Forecast

| Field | Value |
|-------|-------|
| Estimated changed lines | S0 ~40, S1 ~450, S2 ~170, S3a ~200, S3b ~350, S3c ~300 (about 1500 total, tests included) |
| 400-line budget risk | High |
| Chained PRs recommended | Yes |
| Suggested split | PR1 S1-PC, PR2 S1-phone, PR3 S2, PR4 S3a, PR5 S3b, PR6 S3c |
| Delivery strategy | ask-on-risk |
| Chain strategy | pending |

Decision needed before apply: Yes
Chained PRs recommended: Yes
Chain strategy: pending
400-line budget risk: High

### Suggested Work Units

| Unit | Goal | Likely PR | Notes |
|------|------|-----------|-------|
| 1 | S1 PC flag + pushers stand down | PR 1 | repo `~/m2/hipurbia` main; shell tests included |
| 2 | S1 phone: Backoff, LinkPolicy, NetworkWatch, LinkFlag, L lines | PR 2 | `feat/android-os`; independent of PR 1 |
| 3 | S2 pager + ScreenDemand + Settings copy | PR 3 | base = PR 2 branch if chained |
| 4 | S3a duplex reader, `u?` regression | PR 4 | base = PR 3 |
| 5 | S3b PC: HyprFeed, `vivac-pc-windows`, hypr-ipc entries | PR 5 | `~/m2/hipurbia` main; needs task 0.1 result |
| 6 | S3c phone: NativeModel/Session/Page | PR 6 | base = PR 4; needs PR 5 for device use |

## Spec vs design reconciliation (design wins)
- Wire: `a f|x|m ADDR [N]` (not `a focus|close|move`); `n snap|ws|meta {json}` (not `{"t":"s"}`/`{"t":"d"}`); no-image reply `i ADDR none` (not `0`); no `n?`.
- Timing: Backoff 1 s x5 then 3,6,12,24,48,60 s (not 3 s start); keep-alive 2 s USB / 15 s network, any inbound line counts (not pong-only); debounce 100 ms (titles 500 ms), max 4 `n` lines/s.
- Relay while off sends `NO` (spec: closes). Lazy VNC has a 30 s linger.

## Phase 0: Spikes (no product code)
- [ ] 0.1 Hyprland throwaway-window spike, PC main. Open a disposable window (e.g. `foot`) on a spare workspace. NEVER act on or focus the active window; record its address first and assert it is unchanged after. Try keyed `hl.dsp.window.close/move` by address. Record the result in `design.md` Open Questions. Pass sets `KEYED=1`; otherwise keep the focus-then-act fallback.
- [x] 0.2 Device spikes (GrapheneOS): revoked Network permission gives EACCES on loopback? Is sticky `USB_STATE` readable without a permission? Record the results. Fallback: `BATTERY_PLUGGED_USB`.

## Phase 1: S1 PC, link off (`~/m2/hipurbia`, main)
- [ ] 1.1 RED `linux/tests/cases/test_pc_pad.sh`: `L off` writes the flag; CALLS has no `reverse` or broadcast; a second `L off` does not run `phone-screen off`; the relay answers `NO`; fake `cat on` clears the flag.
- [ ] 1.2 GREEN `linux/dotfiles/bridge/.local/bin/vivac-pc-pad`: `link_is_off`, `set_link_off`, `on_link_off`, `L` handler, `link on|off|status` CLI, 2 s tick, per-tick adb read of `files/pc-link`. Missing file leaves the flag alone (S7).
- [ ] 1.3 RED then GREEN `test_phone_screen.sh` and `vivac-phone-screen`: `auto|on|watch|connect` are inert while the flag is set, and `seen` is reset; `toggle` and `off` still work.
- [ ] Verify: `bash linux/tests/run.sh`. Commit: `feat(pad): link-off flag stands down pushers`. PC bridge is Linux only: Win11 N/A.

## Phase 2: S1 phone, link off (`feat/android-os`)
- [x] 2.1 RED/GREEN `pc/Backoff.kt` + test: sequence, 60 s cap, `reset()`.
- [x] 2.2 RED/GREEN `pc/LinkPolicy.kt` + test: table over net x usb x opt-in (S8); empty means no dial.
- [x] 2.3 RED/GREEN `pc/NetworkWatch.kt` (Robolectric ShadowNetworkCapabilities + sticky intent) and `pc/LinkFlag.kt` (temp dir, atomic, null dir skipped).
- [x] 2.4 RED/GREEN `Pad.kt` `L` encoders; `PcLink.kt`: `L on` first after `OK`, `farewell()` sends `L off` (NonCancellable, 500 ms), no dial with empty routes, `PcState.Denied`; `Launcher.setPcLinkEnabled` writes the flag first; `KEY_TS_CELL`.
- [x] 2.5 `u?` still works with the switch off (S11).
- [x] Verify: `./gradlew testDebugUnitTest koverVerifyDebug` (plain `koverVerify` also runs the release variant, whose unit tests cannot start: ui-test-manifest is debug-only). Commit: `feat(launcher): link really off, network-aware backoff`.

- [x] 2.6 (added) PcUpdate persists the newest build offered (`Launcher.KEY_UPDATE_TRIED`); the automatic check runs on (re)connect and then every 30 min; the manual button always works.

## Phase 3: S2 pager
- [x] 3.1 RED `PagerPagesTest`: all 8 flag combos, S1-S3 ids, old -1 cases stay.
- [x] 3.2 GREEN `core/PagerPages.kt`, `Launcher.kt` (`NATIVE_PAGE=-3`, `showPage`, `back()`), `LauncherApp.kt` wiring.
- [x] 3.3 RED/GREEN `pc/ScreenDemand.kt` (30 s linger) + `ScreenSession.kt` gating; test S5.
- [x] 3.4 `SettingsScreen.kt`: new copy + "Tailscale con datos moviles" toggle; string assertion (S7).
- [x] Verify: `./gradlew testDebugUnitTest koverVerifyDebug`. Commit: `feat(launcher): native page slot and lazy VNC`. NOTE: pager order is now [pad][native][screen][camp] per the approved design (ids unchanged: pad -1, screen -2, native -3).

## Phase 4: S3a duplex reader
- [x] 4.1 RED `PcLinkTest` with a scripted `FakeConn`: an unsolicited `n` between pongs keeps the link; `u?` with APK bytes; `i` frame completes `pendingImages`; unknown lines ignored.
- [x] 4.2 GREEN `PcLink.kt`: reader and writer in a `coroutineScope`, `lastIn` > 3x keep-alive throws; `Pad.inbound()` classifier.
- [x] Verify: `./gradlew testDebugUnitTest koverVerifyDebug`. Commit: `refactor(launcher): duplex PcLink reader`. Lands before any `n` line.

## Phase 5: S3b PC native feed (main)
- [ ] 5.1 RED `test_hypr_ipc.sh`: `closewindow`/`movetoworkspacesilent` are gated in Lua and bad addresses give rc 2. GREEN `linux/lib/hypr-ipc.sh`.
- [ ] 5.2 RED/GREEN new `vivac-pc-windows` (`focus|close|move|capture`) with fake hyprctl/grim: an unknown or foreign ADDR gives no dispatch (S5); capture frames a JPEG, grim failure gives `i ADDR none`.
- [ ] 5.3 RED `test_pc_pad.sh`: `n on` gives a snapshot then deltas from a fake socket2; `n off` closes it; two clients (S12); swapped offset (S11); `wlock`; rate limit.
- [ ] 5.4 GREEN `vivac-pc-pad`: `HyprFeed`, pure model/diff, `n`/`a`/`i?` handlers.
- [ ] Verify: `bash linux/tests/run.sh`. Commit: `feat(pad): native workspaces feed and window actions`.

## Phase 6: S3c phone native page
- [ ] 6.1 RED/GREEN `NativeModel.kt` (snap/ws/meta, bad JSON ignored, result equals a fresh snapshot) and `NativeSession.kt` (visible and Online gives `n on`/`n off`, re-sent after reconnect).
- [ ] 6.2 RED/GREEN `NativePage.kt` (Robolectric: 10 rows, tap sends `a f`, long-press menu, image dialog, hidden window focuses first, then `i?`).
- [ ] 6.3 Wire `LauncherApp.kt` and swipe isolation.
- [ ] Verify: `./gradlew testDebugUnitTest koverVerify && bash android/tests/run.sh && bash android/scripts/check.sh`. Commit: `feat(launcher): native 11-20 workspaces page`.

## Phase 7: On-device (release APK)
- [ ] 7.1 Build and install the release APK. Check pad, VNC and native pages; the list appears in 1 s or less; an image arrives only on tap.
- [ ] 7.2 Switch OFF: `ss -tnp` and logcat show no socket or dial for 60 s; the PC CALLS log has no `reverse` or broadcast; phone-screen restored.
- [ ] 7.3 Replug USB with the switch OFF: no reconnect and no reverse. Switch ON gives online in 5 s or less over USB, LAN and Tailscale. No Tailscale dial on cellular.
- [ ] 7.4 Report the Win11 VM as N/A (the bridge is Linux only); tell the user plainly.
