from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from tools.testlab import profile


class NetworkConfigTest(unittest.TestCase):
    def test_preserve_network_config_on_server_and_client(self):
        for client in (False, True):
            for original in (None, b'', b'# HUD\r\nI:HudPinnedRows=2\r\n'):
                with self.subTest(client=client, original=original), TemporaryDirectory() as directory:
                    root = Path(directory)
                    network = root / 'config/gtswn/gtswn_network.cfg'
                    if original is not None:
                        network.parent.mkdir(parents=True)
                        network.write_bytes(original)
                    entries = profile.extra_changes(root, client=client, physical=False)
                    self.assertEqual([Path(entry['path']) for entry in entries], [network])
                    self.assertEqual(profile.prepared_bytes(entries[0], original), original)
