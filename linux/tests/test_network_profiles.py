"""Regression tests: SSIDs are not connection IDs; replace saved secrets explicitly."""
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'lib'))
from vivacpanel import network as n


class ProfilesTest(unittest.TestCase):
    def fake_nm(self, *args, **kw):
        if args == ('-t', '-f', 'UUID,TYPE,DEVICE', 'connection', 'show'):
            return 0, 'old:802-11-wireless:\nworking:802-11-wireless:wlan0\n'
        if args[:2] == ('-g', 'connection.interface-name,802-11-wireless.ssid,connection.autoconnect-priority'):
            return 0, 'wlan0\nMy WiFi\n5\n'
        if 'IN-USE,SSID,SECURITY,SIGNAL,CHAN,FREQ' in args:
            return 0, ' :My WiFi:WPA2:80:6:2437 MHz\n'
        return 0, ''

    def test_known_uses_ssid_not_profile_name(self):
        with patch.object(n, '_nm', side_effect=self.fake_nm):
            self.assertTrue(n.networks('wlan0')[0].known)

    def test_password_updates_actual_profile_before_activation(self):
        with patch.object(n, '_nm', side_effect=self.fake_nm) as nm:
            self.assertIsNone(n.connect('My WiFi', 'wlan0', 'correct pass'))
            calls = [c.args for c in nm.call_args_list]
            modify = ('connection', 'modify', 'uuid', 'working', '802-11-wireless-security.psk', 'correct pass', '802-11-wireless-security.psk-flags', '0', 'connection.autoconnect', 'yes')
            activate = ('connection', 'up', 'uuid', 'working', 'ifname', 'wlan0')
            self.assertIn(modify, calls)
            self.assertIn(activate, calls)
            self.assertLess(calls.index(modify), calls.index(activate))
            self.assertFalse(any(c[:3] == ('device', 'wifi', 'connect') for c in calls))

    def test_saved_profile_activated_by_uuid(self):
        with patch.object(n, '_nm', side_effect=self.fake_nm) as nm:
            self.assertIsNone(n.connect('My WiFi', 'wlan0'))
            self.assertIn(('connection', 'up', 'uuid', 'working', 'ifname', 'wlan0'), [c.args for c in nm.call_args_list])

    def test_other_adapter_not_selected(self):
        with patch.object(n, '_nm', side_effect=self.fake_nm) as nm:
            n.connect('My WiFi', 'wlan9', 'correct pass')
            self.assertIn(('device', 'wifi', 'connect', 'My WiFi', 'password', 'correct pass', 'ifname', 'wlan9'), [c.args for c in nm.call_args_list])

    def test_modify_failure_does_not_activate_old_secret(self):
        def fail(*args, **kw):
            return (1, 'permission denied') if args[:2] == ('connection', 'modify') else self.fake_nm(*args, **kw)
        with patch.object(n, '_nm', side_effect=fail) as nm:
            self.assertEqual(n.connect('My WiFi', 'wlan0', 'correct pass'), 'permission denied')
            self.assertFalse(any(c.args[:2] == ('connection', 'up') for c in nm.call_args_list))


if __name__ == '__main__':
    unittest.main()
