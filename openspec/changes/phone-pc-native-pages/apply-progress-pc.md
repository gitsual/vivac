# Apply progress: PC side (repo ~/m2/hipurbia, main)

Mode: Strict TDD. Runner: `bash linux/tests/run.sh` (single case: `bash linux/tests/cases/<name>.sh`).

## Phase 0.1 spike: keyed Hyprland dispatch (DONE, PASS on Hyprland 0.57.2)
Throwaway kitty windows (`kitty -o confirm_os_window_close=0 -T vivac-spike-N sleep 600`) on `special:vivacspike`,
spawned with `hl.dsp.exec_cmd(cmd, { workspace = "special:vivacspike silent", no_focus = true })` (focus unchanged).
- Keyed move proven: `hl.dsp.window.move({ workspace = 19, follow = false, window = "address:0x..." })` moved only the throwaway.
- Keyed close proven with the ACTIVE window being a throwaway: `hl.dsp.window.close({ window = "address:0x..." })` closed the
  addressed throwaway and left the active one alive.
- Active real window address asserted unchanged before/after; all throwaways closed; special workspace hidden.
- Gotchas: kitty asks for confirmation on close while a process runs (use confirm_os_window_close=0); focus returns to the
  real window by itself within seconds; never `pkill -f` a pattern that appears in your own command line.
Result: KEYED=1 is the default in vivac-pc-windows (VIVAC_WINDOWS_KEYED=0 selects focus-act-restore fallback).

## Slice S1-PC (commit 03979c1): tasks 1.1-1.3, APK publish, uv? (from the other session) DONE
## Slice S3b-PC (5.1-5.4) DONE, commit 1424788

## TDD cycle evidence
| Task | RED | GREEN | REFACTOR |
|---|---|---|---|
| 1.1/1.2 link flag in vivac-pc-pad | test_pc_pad.sh L off/flag/relay NO/cat on (failed: usage) | pass 8/8 reruns | race fix: _link_lock around push vs L off |
| 1.3 vivac-phone-screen inert | test_phone_screen.sh block (failed: on turned the screen on) | pass up to pre-existing bar assertion | none |
| APK publish | test_pc_pad.sh publish/apk (failed: default path) | pass | none |
| 5.1 hypr-ipc entries | test_hypr_ipc.sh (failed: translation) | pass | none |
| 5.2 vivac-pc-windows | test_pc_windows.sh (missing tool) | pass | none |
| 5.3/5.4 n/a/i? feed | test_pc_pad.sh native scenario (timed out) | pass 5/5 reruns | wlock + stop-on-empty fixes |

## Pre-existing failures at HEAD (not caused here)
test_phone_screen (phone bar config assertion, custom/wsswap), test_gpu_base_unchanged, test_theme_drift; test_panel_server is flaky.

## Follow-up: n swap (uncommitted until commit below, main)
| Task | RED | GREEN |
|---|---|---|
| `n swap` in vivac-pc-pad runs `vivac-phone-screen swap` in background; ignored with link-off; feed's socket2 sends the new set's snapshot | test_pc_pad.sh: n swap scenario (failed: no phone-screen swap call) | pass |

## Fix batch from review (commit b3c3f8a, hipurbia main)
| Finding | RED | GREEN |
|---|---|---|
| W1 stale phone-file read undoes `L off` | test_pc_pad.sh: fake adb `cat` returns an old `on` a second late (failed: reverse re-pushed) | `_link_seq` bumped on each L line; watch drops a read that began before a bump |
| W2 manual `link off` overridden | test_pc_pad.sh: phone file `on` and `L on` after hand `link off` (failed) | `link-manual-off` file: only hand `link on` clears; going off cuts all pad sockets (CLIENTS registry) |
| W3 FEED.lock held across blocking sendall | python unit scenario with a never-reading peer + `a` with a hanging helper (failed: no feed_put / no pong) | bounded `send` (select + MSG_DONTWAIT, VIVAC_PAD_SEND_TIMEOUT stall limit), per-client feed queue + writer thread, `a` run in a per-client action thread |
| W6 publish stale metadata / pair | test_pc_pad.sh second publish without metadata (failed) | stage in `.publish-*` temp dir; stale meta removed first, APK renamed, meta last |
| S-gate | link-off scenario: `a`, `i?`, `n on` with link off | refused; `i?` answers `i ADDR none`; `n on` also refused (not asked, consistent with "no feed flows") |
Pre-existing failures unchanged: test_phone_screen, test_gpu_base_unchanged, test_theme_drift; test_panel_server flaky.

## Batch 09-12: terminal text (commit 5d4266c, hipurbia main)
| Task | RED | GREEN |
|---|---|---|
| `n ws N` + `n text {"t":[{"a","l"}]}` (kitty get-text, last 14 non-empty lines of at most 60 chars, ~1.5 KiB, changed windows only, one line per sweep, every VIVAC_PAD_TEXT_EVERY=2 s, woken by hypr events, only the workspace the phone shows) | test_pc_pad.sh scenario 11 (fake kitty; timed out waiting for n text) | pass; symlink out of XDG_RUNTIME_DIR, non-numeric pid, no socket, link off, n off: no kitty call |
Full suite: only the known failures (test_phone_screen, test_gpu_base_unchanged, test_theme_drift, flaky test_panel_server).

## Batch 09-12b: typed text did not show (bugs 1 and 3)
Root cause (verified against a real kitty 208 cols, `get-text --extent screen`: no trailing blank lines, the typed prompt line is the last line, 1 line per row): (a) `clean_text` cut every line to 60 columns, so on a long prompt the typed words after column 60 were thrown away on the PC; (b) `text_loop` waited TEXT_EVERY twice per cycle (`stop.wait(left)` then `poked.wait(TEXT_EVERY)`), so the real cadence was ~4 s, not 2 s; typing fires no Hyprland event, so only the poll refreshes it. Phone-side causes in apply-progress-phone.md.
| Task | RED | GREEN |
|---|---|---|
| Text per line up to 120 cols, no trailing spaces, 2400 B cap; poll the shown workspace every 1 s (one wait per cycle), sent only if changed | test_pc_pad.sh: 98-col line arrives whole, typed line (176 cols) is last and cut at 120, arrives within 0.5 s with poll 0.3 s, no event (failed: line cut to 60) | pass |
| `kitty_socket` returns the checked real path | test: symlink inside the run dir, the call must use the resolved path (failed: unresolved path called) | pass |
Full suite: only the known failures.

## Batch 09-12c: typed text "weird delay" (latency)
Root cause: typing fires no Hyprland event, so text only moved on a 1 s poll; each sweep read the windows serially (1.5 s timeout each, one hung window stalled all) and text shared the n-line rate limiter, so a snapshot could queue it behind older text. Measured on the PC (throwaway kitty on ws 20, separate pad instance, temp state/port, fake sink; send-text -> `n text` line, 16 samples at varied phase): BEFORE (HEAD ad1fec2) p50 476 ms, p95 899, max 901 (uniform 0-1 s). AFTER p50 51 ms, p95 55, max 83 (poll 0.15 s while text changed in last 3 s or `t`/`k` lines arrive; 1 s idle; reads parallel, 0.8 s timeout; text merged per window and never queued behind old text; stops when unsubscribed). Idle-start (no keys, cold) still waits up to the 1 s poll, then hot.
Also: TCP_NODELAY on the pad's accepted client sockets (was only on the screen relay); phone dialer already sets tcpNoDelay.
| Task | RED | GREEN |
|---|---|---|
| fast/hot poll, parallel reads, text merge | test_pc_pad.sh L1 (fake kitty: keys <=0.30 s, hot, hanging window, back-off, only latest text per window) | pass (keys max 0.100, hot 0.050, hang 0.102) |
| TCP_NODELAY on client socket | test_pc_pad.sh L2 (getsockopt) | pass |
Full suite: only the known failures (test_gpu_base_unchanged, test_panel_server, test_phone_screen, test_theme_drift).
Network context: tailscale ping to pixel-8 (direct LAN 192.168.1.100) 59 ms; phone not on USB now.
