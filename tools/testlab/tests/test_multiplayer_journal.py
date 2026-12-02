from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import Mock
from uuid import uuid4


PROJECT_TOOLS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(PROJECT_TOOLS))
sys.path.insert(0, str(PROJECT_TOOLS.parents[2] / 'tools/testlab'))

import host
from multiplayer_wire import CASE, DedicatedMultiplayer


class MultiplayerJournalTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        self.session = DedicatedMultiplayer(root, root, None, root, str(uuid4()), [])
        self.session.business = str(uuid4())
        self.session.stop = Mock()
        reports = root / 'gtswn-test-reports'
        reports.mkdir()
        self.report = reports / (self.session.business + '.json')
        self.failure = root / 'multiplayer-native-failure.json'

    def test_in_progress_journal_does_not_stop_either_client(self):
        for state in ('BUILDING', 'RUNNING', 'PASS'):
            with self.subTest(state=state):
                host.write(self.report, {'runId': self.session.business, 'selection': CASE, 'status': state})
                self.session.observe_failure()
                self.session.stop.assert_not_called()
                self.assertFalse(self.failure.exists())

    def test_final_failure_records_original_report_before_stopping(self):
        row = {'id': CASE, 'detail': 'physical cell count differed'}
        native = {'runId': self.session.business, 'selection': CASE, 'status': 'COMPLETE',
                  'outcome': 'FAIL', 'results': [row]}
        host.write(self.report, native)
        self.session.stop.side_effect = lambda: self.assertTrue(self.failure.is_file())
        self.session.observe_failure()
        self.session.stop.assert_called_once_with()
        self.assertEqual(host.read(self.failure), {
            'runId': self.session.run, 'case': CASE, 'businessRunId': self.session.business,
            'outcome': 'FAIL', 'failure': row['detail'], 'nativeSHA256': host.sha(self.report)})


if __name__ == '__main__':
    unittest.main()
