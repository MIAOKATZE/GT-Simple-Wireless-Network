from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch
from uuid import uuid4


PROJECT_TOOLS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(PROJECT_TOOLS))
sys.path.insert(0, str(PROJECT_TOOLS.parents[2] / 'tools/testlab'))

import host
import multiplayer_wire as wire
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


class WindowsMultiplayerStopTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        self.run, self.business = str(uuid4()), str(uuid4())
        self.messages = {}
        self.bridge = SimpleNamespace(run_id=self.run, read=self.messages.get, publish=Mock())
        self.outputs = {actor: root / actor for actor in wire.ACTORS}
        for actor, folder in self.outputs.items():
            folder.mkdir()
            host.write(folder / "multiplayer-client-ready.json", {"hostRunId": self.run, "actor": actor,
                "actorUuid": wire.IDENTITIES[actor], "artifact": {"jarSha256": "mod-sha"}})
        self.control = wire.WindowsMultiplayer(self.bridge, self.outputs,
                          [{"modId": "gtswn", "sha256": "mod-sha"}, {"modId": "miaokatzecore", "sha256": "core-sha"}])
        self.time = SimpleNamespace(now=0)
        self.enterContext(patch.object(wire, "time", SimpleNamespace(monotonic=lambda: self.time.now)))

    def accept(self, case=CASE):
        self.messages["multiplayer-start.json"] = {"case": case, "businessRunId": self.business, "actors": wire.IDENTITIES,
            "response": {"requestId": self.run, "action": "run", "accepted": True, "schema": 1, "module": "gtswn",
                "snapshot": {"state": "BUILDING", "taskId": case, "runId": self.business},
                "artifact": {"module": {"jarSha256": "mod-sha", "artifactKind": "jar"},
                             "core": {"jarSha256": "core-sha", "artifactKind": "jar"}},
                "events": [{"module": "gtswn", "run": self.business, "task": case,
                            "phase": "run.started", "check": "selected=" + case}]}}

    def test_stop_with_both_ready_never_publishes_start(self):
        self.control.tick(stop=True)
        self.control.tick()
        self.bridge.publish.assert_not_called()
        self.assertFalse(self.control.dispatched)

    def test_stop_while_waiting_for_native_uuid_only_publishes_stop_and_forwards_recovery(self):
        self.control.tick()
        self.bridge.publish.assert_called_once_with("gtswn-multiplayer-start.json",
                                                   {"hostRunId": self.run, "actors": wire.IDENTITIES})
        self.control.tick(stop=True)
        self.assertIsNone(self.control.business)
        self.accept()
        self.time.now = 1
        self.control.tick()
        self.assertEqual(self.control.business, self.business)
        self.assertEqual(self.bridge.publish.call_count, 2)
        self.bridge.publish.assert_called_with("gtswn-multiplayer-stop.json",
                    {"hostRunId": self.run, "businessRunId": self.business, "actors": wire.IDENTITIES})
        self.assertTrue(all(not (folder / "multiplayer-server-run.json").exists() for folder in self.outputs.values()))
        ack = {"case": CASE, "businessRunId": self.business, "actors": wire.IDENTITIES, "restored": True}
        self.messages["multiplayer-stop-ack.json"] = ack
        self.time.now = 2
        self.control.tick()
        self.assertTrue(self.control.recovered)
        self.assertEqual(self.bridge.publish.call_count, 2)
        self.assertTrue(all(host.read(folder / "multiplayer-stop-ack.json") == ack for folder in self.outputs.values()))

    def test_accepted_native_uuid_notifies_both_clients_on_normal_start(self):
        self.accept()
        self.control.tick()
        for actor, folder in self.outputs.items():
            receipt = host.read(folder / "multiplayer-server-run.json")
            self.assertEqual((receipt["hostRunId"], receipt["businessRunId"], receipt["actorUuid"]),
                             (self.run, self.business, wire.IDENTITIES[actor]))
        self.assertFalse(self.control.stop_sent)

    def test_held_client_rejects_the_permission_case_for_the_same_request(self):
        self.control.case = wire.HELD_CASE
        self.accept()
        with self.assertRaisesRegex(ValueError, "selected multiplayer scenario"):
            self.control.tick()
        self.assertIsNone(self.control.business)
        self.accept(wire.HELD_CASE)
        self.time.now = 1
        self.control.tick()
        self.assertEqual(self.control.business, self.business)
        self.time.now = 2
        self.control.tick(stop=True)
        self.bridge.publish.assert_called_with("gtswn-multiplayer-stop.json",
            {"hostRunId": self.run, "businessRunId": self.business, "actors": wire.IDENTITIES})
        ack = {"case": CASE, "businessRunId": self.business, "actors": wire.IDENTITIES, "restored": True}
        self.messages["multiplayer-stop-ack.json"] = ack
        self.time.now = 3
        with self.assertRaisesRegex(ValueError, "Native multiplayer actors were not restored"):
            self.control.tick()
        self.assertFalse(self.control.recovered)
        ack["case"] = wire.HELD_CASE
        self.time.now = 4
        self.control.tick()
        self.assertTrue(self.control.recovered)
        for folder in self.outputs.values():
            self.assertEqual(host.read(folder / "multiplayer-stop-ack.json"), ack)


if __name__ == '__main__':
    unittest.main()
