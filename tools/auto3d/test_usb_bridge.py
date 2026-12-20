import subprocess
import unittest
from unittest.mock import Mock, patch

import usb_bridge


class BridgeTest(unittest.TestCase):
    @patch('usb_bridge.subprocess.run')
    def test_existing_mapping_is_not_rebound(self, run):
        for port in (49178, 12345):
            run.reset_mock()
            run.return_value.stdout = f'UsbFfs localabstract:depth tcp:{port}\n'.encode()
            self.assertEqual(usb_bridge.ensure_reverse('adb', 'quest', 'depth', 49178), port == 49178)
            run.assert_called_once()
            self.assertEqual(run.call_args.args[0], ['adb', '-s', 'quest', 'reverse', '--list'])

    @patch('usb_bridge.time.sleep')
    @patch('usb_bridge.subprocess.run')
    def test_reconnect_after_sleep(self, run, sleep):
        run.side_effect = [
            subprocess.TimeoutExpired('adb', 5), subprocess.CalledProcessError(1, 'adb'),
            Mock(stdout=b'UsbFfs localabstract:other tcp:49179\n'), Mock(stdout=b'')
        ]
        usb_bridge.maintain('adb', 'quest', 'depth', 49178,
                            alive=Mock(side_effect=[True, True, True, False]))
        self.assertEqual(run.call_args.args[0], [
            'adb', '-s', 'quest', 'reverse', '--no-rebind', 'localabstract:depth', 'tcp:49178'])
        self.assertEqual(sleep.call_count, 3)


if __name__ == '__main__':
    unittest.main()
