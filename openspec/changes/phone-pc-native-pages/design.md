# Design: Phone–PC link that is really off, and a native 11-20 page

## Technical Approach
This design follows approach A: extend the pad socket on port 8223, so there is still one port and one authentication step. It ships in three slices, and each slice is a pair of commits (one PC, one launcher):
- **S1, link off** (PC on `main` in `~/m2/hipurbia`; launcher on `feat/android-os`).
- **S2, pager.**
- **S3, duplex reader and native page.** The duplex reader lands first, inside S3, and is covered by a `u?` regression test before any `n` line exists.

The logic lives in pure Kotlin classes. The Compose and Android glue stays thin and is still tested with Robolectric, because Kover has no exclusions.

## Architecture Decisions
| Topic | Options | Tradeoff | Decision |
|---|---|---|---|
| How the PC learns ON over USB only | ContentProvider; a file in external files; replug | A provider needs DUMP and more code. The spike proved `adb shell cat` reads `/sdcard/Android/data/` on GrapheneOS | A plain file `files/pc-link` containing `on` or `off`. The PC reads it every watch tick |
| When the PC reads the flag | Only at plug-in; every tick | A switch flipped while the pad is not connected would be missed if read only at plug-in. Reading every tick costs one `adb shell` call per tick, the same as today's `reverse --list` | Every tick, for every serial. The tick drops to 2 s while the flag is set |
| Where Hyprland actions run | Python calls `hyprctl`; a bash helper over `hypr-ipc.sh` | Keeping a single closed dispatch table matters more than a few process spawns | New helper `vivac-pc-windows`. Python only reads (`hyprctl -j`) and listens on socket2 |
| Close or move by address in Lua | Keyed `hl.dsp.window.close({window=…})`; focus then act | **Lua silently ignores unknown keys, so an unproven keyed close CLOSES THE ACTIVE WINDOW** | Fallback by default: focus the window, then `killactive` or `movetoworkspace`, then restore the shown workspace. The keyed forms sit behind `KEYED=1` in the helper, flipped only by the throwaway-window spike |
| Delta granularity | Per-field patches; one replacement per workspace | Per-field patches are smaller, but their wire format and tests are complex | Replace one workspace per change, plus a `meta` line |
| Network keep-alive | 2 s everywhere; per route | 2 s over Tailscale costs about 0.8 MB/h | 2 s on USB, 15 s on the network. Any inbound line counts as alive |
| VNC dial | Always while started; lazy | A persistent VNC line costs data while unused | Dial only while the current page is pad, screen or native, and keep the line 30 s after leaving (`ScreenDemand`) |

## Wire Protocol (8223, additions)
Every line is UTF-8 and ends with `\n`. **The PC never sends an unsolicited line unless `n on` is active.** That is the compatibility guarantee: old phones keep working with the new PC. Old PCs log a warning once and ignore `L`, `n`, `a` and `i?`.

| Dir | Line | Meaning |
|---|---|---|
| P→C | `L on` / `L off` | `L on` is the first line after `OK`. `L off` is the last line before the phone closes, and only when the switch is turned off (not on a lifecycle stop) |
| P→C | `n on` / `n off` | Subscribe while the native page is visible. The phone re-sends `n on` after a reconnect |
| C→P | `n snap {json}` | A full snapshot. Sent after `n on`, and again whenever the set changes (swap) |
| C→P | `n ws {json}` | Replaces one workspace |
| C→P | `n meta {"shown":13,"focus":"0xa1"}` | Which workspace is shown and which window has focus |
| P→C | `a f ADDR` / `a x ADDR` / `a m ADDR N` | Focus, close, move to workspace N. There is no reply: the result arrives as a delta |
| P→C | `i? ADDR` | Asks for a picture of one window |
| C→P | `i ADDR <n>` + n bytes, or `i ADDR none` | A JPEG of at most 2 MiB, framed the same way as `u` |
| both | `p`→`pong`, `u?`→`u …` | Unchanged |

Field rules:
- **Snapshot JSON:** `{"set":11,"shown":13,"focus":"0x…","ws":[{"id":11,"windows":[{"a":"0x…","c":"class","t":"title"}]}…]}`. All 10 slots are always present. Titles are cut to 120 characters, and a line is at most 64 KiB.
- **Addresses:** `ADDR` must match `^0x[0-9a-f]{1,16}$`. The PC acts only on an address that is in a fresh `hyprctl -j clients` AND on a workspace of the phone's set. N must also be in the set.
- **Rate limit:** at most 4 `n` lines per second per client. Pending changes are merged (socket2 debounce of 100 ms, title changes 500 ms).
- **Write lock:** a per-client `wlock` covers every `sendall`. A `u` or `i` header and its bytes are written under one hold of the lock, so the socket2 thread's lines cannot interleave.

## Data Flow
```
Switch ─► Launcher.setPcLinkEnabled ─► LinkFlag file (on/off)
               │                          ▲ adb shell cat (PC watch tick)
               └► PcLink: L on / L off ───► vivac-pc-pad ─► $XDG_STATE_HOME/vivac/pc-pad/link-off
                                                           ├─ watch_phones: no reverse, no pairing broadcast
                                                           ├─ relay 8224: NO
                                                           └─ first set: remove reverses + vivac-phone-screen off
NetworkWatch ─► LinkPolicy(routes) ─► Backoff ─► PcLink.open / ScreenSession.dial
Hyprland socket2 ─► HyprFeed (pad) ─► model ─► diff ─► n lines ─► PcLink reader ─► NativeModel ─► NativePage
NativePage tap ─► a/i? ─► vivac-pc-windows (validate ─► hypr_dispatch / grim)
```

## Phone Components (Kotlin, `dev.vivac.launcher`)
| File | Action | Role |
|---|---|---|
| `pc/Backoff.kt` | Create | Pure. Waits 1 s up to 5 times after an enable or a network change, then 3, 6, 12, 24, 48, 60 s. `next()` and `reset()` |
| `pc/LinkPolicy.kt` | Create | Pure. `routes(net, pairing, tsOnCell)`: USB only if USB data is connected; LAN only on Wi-Fi or Ethernet; Tailscale on Wi-Fi, or on cellular only with the opt-in. Empty means no dial at all: wait for a network change |
| `pc/NetworkWatch.kt` | Create | `interface NetworkWatch { fun current(): NetSnapshot; val changes: Flow<NetSnapshot> }`. `AndroidNetworkWatch` uses `ConnectivityManager.registerDefaultNetworkCallback` and the sticky `USB_STATE` broadcast (`connected`) |
| `pc/LinkFlag.kt` | Create | `fun interface LinkFlag { fun write(on: Boolean) }`. `FileLinkFlag(getExternalFilesDir(null))` writes the file atomically and skips when the directory is null |
| `pc/PcLink.kt` | Modify | Full duplex (below), uses policy and backoff, sends `L`, and adds `fetchImage(addr)`, `native(on)` and `act(...)`. A new `PcState.Denied` covers EACCES, which GrapheneOS returns when the Network permission is revoked |
| `pc/Pad.kt` | Modify | Adds the `L`, `n`, `a` and `i?` encoders and an `inbound(line)` classifier |
| `pc/NativeModel.kt` | Create | Pure. Applies `snap`, `ws` and `meta` to an immutable `Workspaces`; bad JSON is ignored |
| `pc/NativeSession.kt` | Create | Pure. Turns visible plus Online into `n on`/`n off` and holds a `StateFlow<Workspaces>` |
| `pc/ScreenDemand.kt` | Create | Pure. `wanted(page, nowMs)` with the 30 s linger |
| `pc/ScreenSession.kt` | Modify | Dials only when `ScreenDemand` and `LinkPolicy` allow it, with backoff |
| `pc/NativePage.kt` | Create | Thin Compose: 10 rows; tap = focus; long-press = close or move menu; a picture icon = `i?` dialog. Does not take the pager's swipe gestures |
| `core/PagerPages.kt` | Modify | Adds `native: Boolean` and `PageView.Native`. Index order [pad][screen][native][camp][laderas]; ids pad −1, screen −2, native −3 |
| `core/Launcher.kt` | Modify | `NATIVE_PAGE = -3`; `showPage` special case; `setPcLinkEnabled` writes `LinkFlag` and calls `pc.farewell()`; new `KEY_TS_CELL` |
| `core/LauncherApp.kt` | Modify | Wiring: NativeSession visibility and ScreenDemand gating |
| `ajustes/SettingsScreen.kt` | Modify | Copy that says the PC stops too, plus a "Tailscale con datos móviles" toggle |

**PcLink duplex.** `serve` becomes a `coroutineScope` with two parts:
- **Reader** (a blocking loop on `io`): it reads lines and records `lastIn`. It dispatches `pong`, then `u …` (reads the bytes and completes `pendingUpdate`), then `i …` (completes `pendingImages[addr]`), then `n …` (to `NativeSession`). Unknown lines are ignored. If `now - lastIn > 3 × keepAlive`, it throws `IOException`.
- **Writer:** it drains the outbox and writes `p` after `keepAlive` of silence on its own side. It registers a pending deferred before it writes `u?` or `i?`.

**Farewell.** `farewell()` sets a flag. In `run()`'s `finally`, under `withContext(NonCancellable)` with a 500 ms cap, `L off` is written straight to the live connection before it closes. The flag is set only by the switch, so a background stop stays silent.

## PC Components
| File | Change |
|---|---|
| `bin/vivac-pc-pad` | Adds `link_is_off()` and `set_link_off(bool)` (atomic write and log); `on_link_off()` (remove `tcp:8223` reverses and run `vivac-phone-screen off`, once per transition). `watch_phones` checks the flag first each tick: when it is set, it only reads the phone's flag and the tick is 2 s. The relay sends `NO` while the flag is set. `Client`: `wlock`, the `L`, `n`, `a` and `i?` handlers. `HyprFeed`: one socket2 thread started at the first subscriber and stopped at the last; it finds its instance under `$XDG_RUNTIME_DIR/hypr/*`; `HYPRCTL` can be swapped for a fake. The model and diff are pure functions. New CLI: `link on|off|status` |
| `bin/vivac-pc-windows` (new) | `focus`, `close`, `move` and `capture ADDR` on top of `hypr-ipc.sh`. It validates against `hyprctl -j clients` again. Capture: when the window is hidden, focus it, wait 150 ms, then `grim -g "x,y WxH" -s 0.5 -t jpeg -q 70 -` |
| `bin/vivac-phone-screen` | Adds `link_off()`. `auto` skips and resets `seen` (so link-on counts as newly plugged). `on` and `connect` do nothing; `watch` breaks. `toggle` and `off` still work |
| `lib/hypr-ipc.sh` | Adds `closewindow address:0x…` and `movetoworkspacesilent N,address:0x…`: passed through as-is in classic mode, and in Lua only when `HYPR_IPC_KEYED_WINDOW=1`. Otherwise rc 2. The table stays closed |

## Data Budget
- **Link off, or no allowed route:** zero sockets and zero wakeups. The loop waits for `NetworkWatch.changes`.
- **Online, idle on the network:** about 105 KB/h (15 s keep-alive), against about 0.8 MB/h today.
- **Native page visible:** at most 4 lines/s, typically under 1 KB/min. Nothing is sent while it is hidden.
- **A picture:** about 30 to 80 KB, only on a tap.
- **Unreachable:** a few SYN packets per 60 s at worst. On cellular, Tailscale is never dialled by default.

## Testing Strategy
| Layer | What | How |
|---|---|---|
| Unit (JVM) | Backoff, LinkPolicy, NativeModel and Pad wire, ScreenDemand, PagerPages (the existing −1 cases stay) | Plain JUnit4 tables |
| Unit (coroutines) | PcLink: `n` between pongs keeps the link; the `u?` regression with APK bytes; `L on` first; `L off` only on farewell; no dial with empty routes; backoff on virtual time; EACCES leads to Denied | A scripted thread-safe `FakeConn`, `StandardTestDispatcher` |
| Robolectric | AndroidNetworkWatch (ShadowNetworkCapabilities plus the sticky intent), FileLinkFlag (temp directory), NativePage (rows, tap sends `a f`) | compose ui-test |
| Shell | `test_pc_pad.sh` (details below); `test_phone_screen.sh`: inert modes while the flag is set, `toggle` allowed; `test_hypr_ipc.sh`: the new entries, Lua gated, bad addresses give rc 2 | Fake adb, hyprctl and grim; the CALLS log |
| Manual | `ss` and logcat with the switch off; reconnection over USB, LAN and Tailscale in 5 s or less; the keyed-Lua spike on a throwaway, NOT active window | Real devices. The PC bridge is Linux only, so the Win11 VM is N/A (to be stated explicitly) |

The `test_pc_pad.sh` cases:
- `L off` writes the flag.
- No `reverse` and no broadcast appear in CALLS while the flag is set.
- A fake `cat on` clears the flag.
- The relay answers `NO` while the flag is set.
- `n on` sends a snapshot, then a delta from a fake socket2 UNIX socket.
- A bad or foreign ADDR causes no dispatch.
- `i?` returns the bytes framed.

## Rollback
- **PC:** remove `link-off` (`vivac-pc-pad link on`) or revert the slice commit. `n`, `a` and `i?` are inert unless a phone subscribes.
- **Launcher:** revert, then reinstall the previous APK through `u?` or adb. The `pc-link` file left behind is harmless.

## Open Questions
- [ ] Does the keyed Lua close or move hit the given address? This needs the spike; until then the fallback is used.
- [ ] Does GrapheneOS surface a revoked Network permission as EACCES on loopback? UNVERIFIED (spike 0.2, 2026-12-08): revoking INTERNET on the real launcher was not allowed. The code handles both: `SocketDialer.denied` maps `EACCES`/`Permission denied`/`SecurityException` to `PcState.Denied`; any other failure is plain Offline.
- [x] Is the sticky `USB_STATE` readable without a permission? Device is Android 17 (GrapheneOS, build CP4A.261205.008). `dumpsys activity broadcasts` lists a sticky `android.hardware.usb.action.USB_STATE` for user -1 with no required permission, and `dumpsys usb` shows `connected=true`. Not read from inside the app (no install in this phase); `AndroidNetworkWatch` falls back to `BATTERY_PLUGGED_USB` if the sticky intent is null.
- Spike 0.2 side finding: Android 17 has a runtime `ACCESS_LOCAL_NETWORK` permission (granted to the launcher, `REVOKE_WHEN_REQUESTED`). The launcher targets SDK 34, so it is not enforced today; if the target is raised, LAN dials need it.
