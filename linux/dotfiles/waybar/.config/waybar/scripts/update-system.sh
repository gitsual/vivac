#!/usr/bin/env bash
# Vivac full update. Refresh first; resolve dependencies before installing anything.
# Never bypass pacman's dependency checks or report a partial update as success.
set -uo pipefail

STATE_DIR="${XDG_STATE_HOME:-$HOME/.local/state}/waybar-updates"
BLOCKED_FILE="$STATE_DIR/aur-blocked"
failed=()
YAY_AUTO=(--noconfirm --answerdiff None --answerclean None --answeredit None --removemake)

hold() { [[ -t 0 ]] || return 0; printf '\n'; read -rp 'Press Enter to close... ' _ || true; }
refresh_bar() {
  rm -f "${XDG_CACHE_HOME:-$HOME/.cache}/vivac/updates.json"
  pkill -RTMIN+8 waybar 2>/dev/null || true
}

upgrade_official() {
  echo ':: Refreshing official repositories (no packages installed yet)'
  sudo pacman -Sy --noconfirm || return 1
  echo ':: Checking the complete upgrade transaction'
  local plan rc
  plan=$(LC_ALL=C pacman -Sup --print-format '%n %v' 2>&1)
  rc=$?
  if (( rc != 0 )); then
    printf '%s\n' "$plan"
    echo '!! Full upgrade blocked BEFORE installing any package.'
    echo '!! A foreign/AUR package may require an older repository dependency.'
    echo '!! Resolve compatible repo + AUR versions together; do not use --nodeps,'
    echo '!! do not ignore the affected library, and do not install only the keyring.'
    return "$rc"
  fi
  echo ':: Upgrading ALL official packages in one transaction (including keyring)'
  sudo pacman -Su --noconfirm || return 1
  # Exit 1 from -Qu means no pending packages; other failures must not look clean.
  local pending
  pending=$(pacman -Qu 2>&1)
  rc=$?
  if (( rc > 1 )) || [[ -n $pending ]]; then
    printf '%s\n' "$pending"
    echo '!! Official packages remain pending, or verification failed.'
    return 1
  fi
}

# AUR build tools must agree with system libraries. An inherited pyenv/venv
# Python breaks g-ir-scanner (the system extension is built for system Python).
# Scope this to yay; never alter the user's shell or language environments.
aur_yay() (
  export PATH=/usr/bin:/bin
  unset PYTHONHOME PYTHONPATH VIRTUAL_ENV PYENV_VERSION
  yay "$@"
)

aur_pending() {
  local text rc
  text=$(aur_yay -Qua 2>&1)
  rc=$?
  # yay returns 1 for an empty update list, but errors have nonempty diagnostics.
  if (( rc != 0 )); then
    [[ $rc == 1 && -z $text ]] || return "$rc"
  fi
  printf '%s\n' "$text" | awk 'NF >= 4 && $3 == "->" {print $1, $4}'
}

upgrade_aur() {
  command -v yay >/dev/null || { echo ':: yay unavailable; AUR not checked'; failed+=(AUR); return 1; }
  local pending name ver batch_rc=0
  echo ':: Upgrading AUR packages'
  aur_yay -Sua "${YAY_AUTO[@]}" || batch_rc=$?
  pending=$(aur_pending) || { failed+=('AUR query'); return 1; }
  while read -r name ver; do
    [[ -n $name ]] || continue
    echo ":: Retrying $name ($ver) with a clean build"
    aur_yay -S "${YAY_AUTO[@]}" --answerclean All "$name" || true
  done <<< "$pending"
  pending=$(aur_pending) || { failed+=('AUR verification'); return 1; }
  printf '%s' "$pending" > "$BLOCKED_FILE"
  if [[ -n $pending ]]; then
    printf '!! AUR packages still pending (not a successful full update):\n%s\n' "$pending"
    failed+=(AUR)
  elif (( batch_rc != 0 )); then
    # A query cannot prove that a failed install completed correctly.
    echo '!! AUR command failed; inspect this log even though no updates are listed.'
    failed+=(AUR)
  fi
}

step() {
  local name=$1; shift
  echo ":: Upgrading $name"
  "$@" || failed+=("$name")
}

npm_globals() {
  local data rc pkgs
  data=$(npm outdated -g --json)
  rc=$?
  (( rc <= 1 )) || return "$rc"
  pkgs=$(printf '%s' "$data" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{const o=s.trim()?JSON.parse(s):{};if(o.error)process.exit(1);console.log(Object.keys(o).filter(n=>n!=="npm"&&n!=="corepack").map(n=>n+"@"+o[n].latest).join(" "))})') || return 1
  # npm itself stays pinned: its per-registry authentication may regress.
  [[ -n $pkgs ]] || { echo 'npm globals up to date (npm itself pinned)'; return 0; }
  local packages=()
  read -ra packages <<< "$pkgs"
  npm install -g "${packages[@]}"
}

main() {
  mkdir -p "$STATE_DIR" || return 1
  exec 9>"${XDG_RUNTIME_DIR:-$STATE_DIR}/waybar-update.lock"
  if ! flock -n 9; then
    echo 'An update is already running in another window.'
    hold; return 1
  fi
  local logfile
  logfile="$STATE_DIR/update-$(date -u +%Y%m%dT%H%M%SZ)-$$.log"
  exec > >(tee -a "$logfile") 2>&1
  echo ":: Update log: $logfile"
  trap refresh_bar EXIT
  # Never delete a lock on a process-name heuristic: another package manager
  # could own it. An interrupted update needs inspection, not blind removal.
  if [[ -e /var/lib/pacman/db.lck ]]; then
    echo '!! Pacman database is locked. No update started; inspect the lock owner.'
    hold; return 1
  fi
  if ! upgrade_official; then
    echo '!! UPDATE INCOMPLETE. Stopping; AUR and user tools were not updated.'
    echo "!! Details: $logfile"
    hold; return 1
  fi
  upgrade_aur || true
  command -v flatpak >/dev/null && step Flatpak flatpak update -y
  command -v fwupdmgr >/dev/null && step firmware sh -c 'fwupdmgr refresh --force >/dev/null && { fwupdmgr update -y --no-reboot-check; [ $? -le 2 ]; }'
  if command -v uv >/dev/null; then
    local tool
    for tool in $(uv tool list 2>&1 | sed -n "s/.*Tool \`\([^\`]*\)\` environment not found.*/\1/p"); do
      step "uv: repair $tool" uv tool install --reinstall "$tool"
    done
    step 'uv tools' uv tool upgrade --all
  fi
  command -v pipx >/dev/null && [[ -n $(pipx list --short 2>/dev/null) ]] && step pipx pipx upgrade-all
  if [[ -s ${NVM_DIR:-$HOME/.nvm}/nvm.sh ]]; then
    set +u
    # shellcheck disable=SC1091
    source "${NVM_DIR:-$HOME/.nvm}/nvm.sh" >/dev/null 2>&1
    set -u
  fi
  command -v npm >/dev/null && step 'npm globals' npm_globals
  echo
  if (( ${#failed[@]} == 0 )); then
    echo '== Everything updated successfully =='
  else
    echo "!! UPDATE INCOMPLETE: ${failed[*]}"
  fi
  echo ":: Log saved: $logfile"
  hold
  (( ${#failed[@]} == 0 ))
}

if [[ ${BASH_SOURCE[0]} == "$0" ]]; then
  main "$@"
fi
