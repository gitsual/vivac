"""Regression tests: never install just the keyring on a blocked full upgrade.
Mocks package managers; never touches the host package database.
"""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parents[1] / "dotfiles/waybar/.config/waybar/scripts/update-system.sh"


class FullUpdateTests(unittest.TestCase):
    def run_official(self, failure=""):
        with tempfile.TemporaryDirectory(prefix="vivac-update-", dir=os.environ.get("TMPDIR")) as tmp:
            calls = Path(tmp) / "calls"
            env = dict(os.environ, SCRIPT=str(SCRIPT), CALLS=str(calls), FAILURE=failure)
            result = subprocess.run(["bash", "-c", '''
source "$SCRIPT"
sudo() { "$@"; }
pacman() {
  printf '%s\\n' "$*" >> "$CALLS"
  case "$1" in
    -Sy) [[ $FAILURE != sync ]] ;;
    -Sup) if [[ $FAILURE == resolve ]]; then
      echo 'audit update breaks audit=4.2.1 required by lib32-audit' >&2; return 1
      fi ;;
    -Su) [[ $FAILURE != install ]] ;;
    -Qu) if [[ $FAILURE == pending ]]; then echo 'audit 4.2.1 -> 4.2.2'; return 0
      elif [[ $FAILURE == query ]]; then return 2
      else return 1; fi ;;
  esac
}
upgrade_official
'''], env=env, text=True, capture_output=True)
            return result, calls.read_text().splitlines()

    def test_dependency_conflict_installs_nothing(self):
        result, calls = self.run_official("resolve")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(calls, ["-Sy --noconfirm", "-Sup --print-format %n %v"])
        self.assertIn("BEFORE installing", result.stdout)

    def test_sync_failure_stops(self):
        result, calls = self.run_official("sync")
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual(calls, ["-Sy --noconfirm"])

    def test_install_failure_stops(self):
        result, calls = self.run_official("install")
        self.assertNotEqual(result.returncode, 0)
        self.assertNotIn("-Qu", calls)

    def test_pending_is_not_success(self):
        result, _ = self.run_official("pending")
        self.assertNotEqual(result.returncode, 0)

    def test_query_error_is_not_success(self):
        result, _ = self.run_official("query")
        self.assertNotEqual(result.returncode, 0)

    def test_full_upgrade_no_separate_keyring_install(self):
        result, calls = self.run_official()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(calls, ["-Sy --noconfirm", "-Sup --print-format %n %v", "-Su --noconfirm", "-Qu"])
        self.assertNotIn("archlinux-keyring", " ".join(calls))

    def test_aur_network_error_is_not_empty_success(self):
        result = subprocess.run(["bash", "-c", 'source "$1"; yay() { echo "network failure" >&2; return 1; }; aur_pending', "test", str(SCRIPT)], capture_output=True, text=True)
        self.assertNotEqual(result.returncode, 0)

    def test_aur_build_uses_system_tools_not_python_virtualenv(self):
        env = dict(os.environ, PYTHONHOME="/poison", PYTHONPATH="/poison", VIRTUAL_ENV="/poison", PYENV_VERSION="3.11.0")
        result = subprocess.run(["bash", "-c", '''
source "$1"
yay() {
  command -v python3
  [[ -z ${PYTHONHOME+x} && -z ${PYTHONPATH+x} && -z ${VIRTUAL_ENV+x} && -z ${PYENV_VERSION+x} ]]
}
aur_yay -S example
''', "test", str(SCRIPT)], env=env, capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.strip(), "/usr/bin/python3")

    def test_aur_empty_list_is_success(self):
        result = subprocess.run(["bash", "-c", 'source "$1"; yay() { return 1; }; aur_pending', "test", str(SCRIPT)], capture_output=True, text=True)
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stdout.strip(), "")


if __name__ == "__main__":
    unittest.main()
