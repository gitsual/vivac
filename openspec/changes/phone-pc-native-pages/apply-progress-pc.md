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
