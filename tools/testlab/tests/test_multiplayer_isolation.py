from contextlib import ExitStack, nullcontext, redirect_stdout
from io import StringIO
import json
from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace
import unittest
import zipfile
from unittest.mock import Mock, patch
from uuid import uuid4


sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import multiplayer_host as game


class Clock:
    def __init__(self):
        self.now = 0

    def monotonic(self):
        return self.now

    def sleep(self, interval):
        self.now += interval


class Process:
    def __init__(self, clock, pid, ends_at, code):
        self.clock, self.pid, self.ends_at, self.code = clock, pid, ends_at, code

    def poll(self):
        return self.returncode

    @property
    def returncode(self):
        return self.code if self.clock.now >= self.ends_at else None


class MultiplayerIsolationTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.run = uuid4()
        self.out = self.root / str(self.run)
        self.out.mkdir()
        self.private = self.root / "private"
        self.private.mkdir()

    def test_staged_clients_keep_the_reserve_during_shortage_and_cancel(self):
        clock = Clock()
        lock = self.root / "lease.json"
        run = str(self.run)
        with (patch.object(game, "time", clock),
              patch.object(game.host, "require_memory", side_effect=[RuntimeError("low"), 10]) as reserve):
            self.assertEqual(game.wait_for_staged_memory(lock, run, 900), 10)
            self.assertEqual((clock.now, reserve.call_count), (2, 2))
            reserve.assert_called_with(2)
        with patch.object(game, "time", clock), patch.object(game.host, "require_memory", side_effect=RuntimeError("low")):
            with self.assertRaises(RuntimeError):
                game.wait_for_staged_memory(lock, run, 3)
            self.assertEqual(clock.now, 5)
            (self.root / ("stop-" + run + ".json")).touch()
            with self.assertRaises(RuntimeError):
                game.wait_for_staged_memory(lock, run, 900)
            self.assertEqual(clock.now, 5)

    def test_multiplayer_worker_freezes_shared_api_and_native_recovery(self):
        nbt = self.root / "nbt.py"
        nbt.write_text("approved = True")
        folder = self.root / "transport"
        frozen = game.prepare_transport(folder, nbt)
        worker = folder / "gtswn-worker.pyz"
        self.assertEqual(game.host.sha(worker), frozen[worker.name])
        with zipfile.ZipFile(worker) as archive:
            self.assertEqual(archive.read("__main__.py"), (folder / "gtswn_remote.py").read_bytes())
            for name in ("remote", "host", "file_state", "client_qa", "opis", "preparation", "profiler"):
                self.assertEqual(archive.read(name + ".py"), (game.SHARED / (name + ".py")).read_bytes())
            for name in ("multiplayer_wire.py", "multiplayer_recovery.py", "nbt.py"):
                self.assertEqual(archive.read(name), (folder / name).read_bytes())

    def test_only_unsubmitted_worker_may_cleanup_without_server_receipt(self):
        for submitted in (False, True):
            receipt = {"status": "ERROR", "cleanup": {}}
            if submitted:
                receipt["linuxDedicated"] = {"runId": str(self.run)}
            with (patch.object(game, "registered_originals", return_value=([], {})),
                  patch.object(game, "delete_private_profiles") as remove):
                game.restore_windows(self.out, self.private, str(self.run), self.root, [], {}, {}, {}, receipt, {})
            self.assertEqual(remove.called, not submitted)
            self.assertEqual("windowsRestorationErrors" in receipt["cleanup"], submitted)

    def test_private_profile_applies_gate_and_preserves_optional_network_file(self):
        source = self.root / "client"
        (source / "mods").mkdir(parents=True)
        (source / "mods/base.jar").write_bytes(b"base")
        cfg = Path("config/gtswn/gtswn_network.cfg")
        (source / cfg).parent.mkdir(parents=True)
        helper = self.root / "helper.jar"
        helper.write_bytes(b"test")
        for idx, original in enumerate((None, b"", b"# HUD\r\nI:HudPinnedRows=2\r\n")):
            with self.subTest(original=original):
                if original is not None:
                    (source / cfg).write_bytes(original)
                profile = self.private / str(idx)
                game.stage_client(source, profile, [], helper, set())
                for root in (profile, source):
                    path = root / cfg
                    self.assertEqual(path.read_bytes() if path.exists() else None, original)
                self.assertIn(b"B:enableAgentTestHarness=true", (profile / "config/gtswn/gtswn.cfg").read_bytes())
                self.assertFalse((source / "config/gtswn/gtswn.cfg").exists())

    def play(self, failed_actor=None, fails_at=None, *, failure_code=2,
             watcher_ends_first=False, bound_client_alive=False):
        clock = Clock()
        started, ticks, fake_states = [], [], {}
        bridge = SimpleNamespace(port=25565, completion=lambda run: ({"runId": run}, {"sha256": "native-sha"}))
        adapter = SimpleNamespace(connect=lambda *args: nullcontext(bridge))
        control = SimpleNamespace(dispatched=False, native_failure=None, recovered=False, business=None)

        def tick(stop):
            ticks.append(stop)
            if stop:
                self.assertTrue(control.dispatched, "Invoking the native control can dispatch even with stop=True")
                control.recovered = True
            elif len(started) == 2:
                control.business = str(self.run)
                control.dispatched = True

        def launch(stack, args, actor, profile, folder, spec, port, actors, observers):
            started.append(actor)
            folder.mkdir(parents=True)
            (folder / "multiplayer-client-ready.json").touch()
            index = len(started)
            pid = index + 10
            failure = actor == failed_actor
            early_watcher = watcher_ends_first and actor == game.ACTORS[0]
            client_identity = {"pid": pid, "birth": pid + 200}
            observers[actor] = game.ClientWitness(
                Process(clock, pid + 20, fails_at if failure else 1, failure_code if failure else 0),
                identity={"pid": pid + 20, "birth": pid + 100}, client_identity=client_identity)
            actors[actor] = Process(clock, pid, 1.25 if early_watcher else 1, 0)
            fake_states[folder] = {"status": "PASS"}
            if early_watcher:
                desktop = "private-desktop"
                game.host.write(folder / "pid.json", {"identity": client_identity, "pid": pid,
                    "hostRunId": str(self.run), "actor": actor, "actorUuid": game.IDENTITIES[actor], "desktop": desktop})
                game.host.write(folder / "desktop-witness.json", {"passed": True, "expectedDesktop": desktop,
                    "foregroundObservedOwned": False, "inputDesktopChanged": False, "cursorClipChanged": False,
                    "sampleCount": 8,
                    "renderProof": [{"threadName": "Client thread", "desktop": desktop}]})
                (folder / "desktop-witness.log").touch()
            if failure:
                game.host.write(folder / "desktop-witness.json", {"sampleCount": 3, "observationError": "WinError 5"})
                event = {"event": "Win32DesktopReadFailed", "api": "OpenInputDesktop",
                    "winError": 5, "utc": "failure", "lastSuccessfulSampleStartUtc": "earlier",
                    "lastSuccessfulSampleEndUtc": "later"}
                (folder / "desktop-witness.log").write_text(json.dumps(event) + "\n", encoding="utf-8")

        control.tick = tick
        args = SimpleNamespace(run_id=self.run, timeout=5, bundle=None, case=game.CASE)
        with (patch.object(game, "doctor", return_value=(self.out, {"_path": self.root}, None, [], adapter, None)),
              patch.object(game, "profile_root", return_value=self.private),
              patch.object(game, "registered_originals", return_value=([], {})), patch.object(game, "verify_profiles"),
              patch.object(game, "restore_windows"), patch.object(game, "start_client", side_effect=launch),
              patch.object(game.host, "lease", return_value=nullcontext((None, None))),
              patch.object(game.host, "require_memory"), patch.object(game.host, "recovery_pending", return_value=False),
              patch.object(game.host, "alive", return_value=bound_client_alive),
              patch.object(game, "WindowsMultiplayer", return_value=control), patch.object(game, "verify_client"),
              patch.object(game, "read_status", side_effect=lambda folder: fake_states.get(folder, {})),
              patch.object(game, "time", clock), redirect_stdout(StringIO())):
            status = game.run_game(args)
        return status, started, ticks, game.host.read(self.out / "report.json")

    def test_failed_primary_witness_prevents_peer_and_dispatch(self):
        status, started, ticks, outcome = self.play(game.ACTORS[0], 0)
        self.assertEqual((status, started, ticks), (2, [game.ACTORS[0]], []))
        self.assertEqual(outcome["inputIsolation"]["phase"], "before_dispatch")
        fault = outcome["inputIsolation"]["failedObservers"][game.ACTORS[0]]
        self.assertEqual((fault["api"], fault["winError"], fault["lastSuccessfulSampleEndUtc"]),
                         ("OpenInputDesktop", 5, "later"))

    def test_failed_peer_witness_prevents_dispatch_after_both_ready(self):
        status, started, ticks, outcome = self.play(game.ACTORS[1], 0)
        self.assertEqual((status, started, ticks), (2, list(game.ACTORS), []))
        self.assertEqual(len(outcome["inputIsolation"]["clientIdentities"]), 2)

    def test_live_business_stops_and_records_failed_observation(self):
        status, started, ticks, outcome = self.play(game.ACTORS[1], .25)
        self.assertEqual((status, started, ticks), (2, list(game.ACTORS), [False, True]))
        self.assertEqual(outcome["inputIsolation"]["phase"], "native_active")
        self.assertEqual(len(outcome["inputIsolation"]["clientIdentities"]), 2)

    def test_natural_game_and_observer_exit_preserve_native_pass(self):
        status, started, ticks, outcome = self.play()
        self.assertEqual((status, started), (0, list(game.ACTORS)))
        self.assertTrue(ticks and not any(ticks))
        self.assertEqual(outcome["status"], "PASS")
        self.assertNotIn("inputIsolation", outcome)

    def test_guard_pass_can_precede_the_process_handle_signal(self):
        status, started, ticks, outcome = self.play(watcher_ends_first=True)
        self.assertEqual((status, started), (0, list(game.ACTORS)))
        self.assertFalse(any(ticks))
        self.assertNotIn("inputIsolation", outcome)
        closed = outcome["naturalClientExits"][game.ACTORS[0]]
        self.assertEqual((closed["identity"], closed["businessRunId"]), ({"pid": 11, "birth": 211}, str(self.run)))

    def test_guard_pass_cannot_end_while_exact_process_is_still_alive(self):
        status, _, ticks, outcome = self.play(watcher_ends_first=True, bound_client_alive=True)
        self.assertEqual(status, 2)
        self.assertTrue(ticks[-1])
        failure = outcome["inputIsolation"]["failedObservers"][game.ACTORS[0]]
        self.assertIn("still alive", failure["naturalExitProofError"])
        self.assertNotIn("naturalClientExits", outcome)

    def test_observer_exit_zero_before_dispatch_cannot_start_peer(self):
        status, started, ticks, outcome = self.play(game.ACTORS[0], 0, failure_code=0)
        self.assertEqual((status, started, ticks), (2, [game.ACTORS[0]], []))
        self.assertEqual(outcome["inputIsolation"]["phase"], "before_dispatch")

    def test_reused_client_pid_does_not_signal_a_different_process(self):
        process = Process(Clock(), 51, 900, 0)
        identity = {"pid": 51, "birth": 700}
        with patch.object(game.host, "alive", return_value=False), patch.object(game.host, "stop_owned_process") as signal:
            with self.assertRaisesRegex(ValueError, "PID and birth"):
                game.stop_bound_client(process, identity, self.out, str(self.run))
        signal.assert_not_called()

    def test_held_case_assembles_two_exact_client_launches_without_starting_a_process(self):
        args = SimpleNamespace(run_id=self.run, timeout=5, case=game.HELD_CASE, guard=self.root / "guards")
        spec = {"command": ["java.exe", "--gameDir", "original", "--username", "original", "--uuid", "original",
                            "--width", "320", "--height", "240"]}
        actors, witnesses = {}, {}

        def witness(command, **kwargs):
            Path(command[command.index("--ready-marker") + 1]).touch()
            return Mock(pid=17, **{"poll.return_value": None})

        desktop = Mock(**{"CloseDesktop.return_value": True})
        with (patch.object(game.subprocess, "Popen", side_effect=witness),
              patch.object(game.host, "identity", side_effect=lambda pid: {"pid": pid, "birth": 100 + pid}),
              patch.object(game.host, "create_private_desktop", return_value=(desktop, 4, "startup")) as create,
              patch.object(game, "launch_private_desktop", side_effect=[Mock(pid=21), Mock(pid=22)]) as launch,
              patch.object(game, "stop_bound_client"), ExitStack() as stack):
            profiles = game.actor_profiles(self.private)
            for actor, profile in profiles.items():
                game.start_client(stack, args, actor, profile, self.out / actor, spec, 25565, actors, witnesses)
        self.assertEqual(set(actors), set(game.ACTORS))
        self.assertEqual(len({call.args[0] for call in create.call_args_list}), 2)
        for actor, call in zip(game.ACTORS, launch.call_args_list):
            command = call.args[0]
            self.assertEqual(command[command.index("--username") + 1], actor)
            self.assertEqual(command[command.index("--uuid") + 1], game.IDENTITIES[actor])
            self.assertEqual(command[command.index("--gameDir") + 1], str(profiles[actor]))
            self.assertIn("-Dmiaotest.host.profile=" + game.HELD_CASE, command)
            self.assertIn("-Dmiaotest.host.port=25565", command)
            self.assertTrue(witnesses[actor].desktop_closed and witnesses[actor].reaped)

    def test_held_receipts_require_actual_window_identity_and_exact_conflict_disposition(self):
        names = ("OPEN", "TAKE_BOTH", "PUT_BOTH", "SUSPEND", "CONFLICT", "RESUME", "TAKE_HELD", "PUT_HELD",
                 "OPEN_FRESH", "TAKE_FRESH", "PUT_FRESH")
        frames = self.out / "screenshots"
        frames.mkdir()
        for phase in ("OPEN", "CONFLICT", "TAKE_HELD", "OPEN_FRESH"):
            (frames / f"multiplayer-0-{phase}.png").touch()
        for sent in (False, True):
            with self.subTest(sent=sent):
                steps = [{"step": name, "window": 12 if index < 8 else 13, "originalGuiAndContainer": index < 8,
                          "freshGuiAndContainer": index >= 8, "observed": "ACTION_SENT", "dispatchedClientTick": 100,
                          "cursor": int(name in ("TAKE_BOTH", "TAKE_HELD", "TAKE_FRESH"))}
                         for index, name in enumerate(names)]
                conflict = steps[4]
                conflict.update(observed="DENIAL_ATTEMPT_SENT" if sent else "NO_VISIBLE_STOCK",
                                nativeWindowPowered=False, naturalDraws=3, businessInputDispatched=sent,
                                stoneVisibleAtDecision=sent, dispatchedClientTick=100 if sent else None)
                game.verify_held_client(self.out, game.ACTORS[1], steps)
                conflict["businessInputDispatched"] = not sent
                with self.assertRaisesRegex(ValueError, "distinguish"):
                    game.verify_held_client(self.out, game.ACTORS[1], steps)
                conflict["businessInputDispatched"] = sent
                steps[6]["originalGuiAndContainer"] = False
                with self.assertRaisesRegex(ValueError, "retain the same"):
                    game.verify_held_client(self.out, game.ACTORS[1], steps)
                steps[6]["originalGuiAndContainer"] = True
                steps[9]["freshGuiAndContainer"] = False
                with self.assertRaisesRegex(ValueError, "fresh window"):
                    game.verify_held_client(self.out, game.ACTORS[1], steps)

    def test_linux_original_outcome_is_kept_separate_from_failed_witness(self):
        (self.out / "gtswn-job.json").touch()
        raw = self.out / "server-native-report.json"
        game.host.write(raw, {"runId": "case-id", "selection": game.CASE, "status": "PASS"})
        flags = dict.fromkeys(("serverExited", "settingsRestored", "helperRemoved", "worldBaselineRestored",
                              "jarsAndConfigRestored", "leaseReleased", "worldDeleted"), True)
        flags.update(serverExitCode=0, serverForcedStop=False, pending=[])
        game.host.write(self.out / "linux-server-receipt.json", {"runId": str(self.run), "status": "PASS", "case": game.CASE,
            "cleanup": flags, "native": {"runId": "case-id", "sha256": game.host.sha(raw)}})
        receipt = {"status": "FAIL", "inputIsolation": {"status": "FAIL"}, "cleanup": {"linuxTunnelClosed": True}}
        self.assertEqual(game.verified_linux_close(self.out, str(self.run), receipt), "native completed and owned world removed")
        self.assertEqual((receipt["status"], receipt["nativeOutcome"], receipt["businessRunId"]), ("FAIL", "PASS", "case-id"))

    def test_recovered_native_outcome_needs_the_same_linux_actor_acknowledgement(self):
        (self.out / "gtswn-job.json").touch()
        run, business = str(self.run), str(uuid4())
        raw = self.out / "server-native-recovery.json"
        ack = self.out / "multiplayer-stop-ack.json"
        game.host.write(raw, {"runId": business, "selection": game.CASE, "status": "PASS"})
        digest = game.host.sha(raw)
        flags = dict.fromkeys(("serverExited", "settingsRestored", "helperRemoved", "worldBaselineRestored",
                              "jarsAndConfigRestored", "leaseReleased", "ownedWorldArchived", "nativeBusinessRestored"), True)
        flags.update(serverExitCode=0, serverForcedStop=False, pending=[])
        for ack_run in (run, str(uuid4())):
            with self.subTest(ack_run=ack_run):
                game.host.write(ack, {"runId": ack_run, "case": game.CASE, "businessRunId": business,
                    "actors": game.IDENTITIES, "restored": True, "nativeOutcome": "PASS", "nativeSHA256": digest})
                game.host.write(self.out / "linux-server-receipt.json", {"runId": run, "case": game.CASE,
                    "status": "ERROR", "cleanup": flags, "multiplayerEvidence": {"businessRunId": business,
                        "files": {raw.name: digest, ack.name: game.host.sha(ack)}}})
                receipt = {"status": "FAIL", "cleanup": {"linuxTunnelClosed": True}}
                self.assertEqual(game.verified_linux_close(self.out, run, receipt),
                                 "failed native result preserved and owned world archived")
                self.assertEqual(receipt["status"], "FAIL")
                self.assertEqual(receipt.get("nativeOutcome"), "PASS" if ack_run == run else None)

    def test_only_complete_recovery_allows_archiving_after_isolation_failure(self):
        actor = game.ACTORS[0]
        identity = {"pid": 7, "birth": 44}
        process = Process(Clock(), 7, 0, 0)
        state = game.ClientWitness(Process(Clock(), 8, 0, 2), client_identity=identity,
                                   desktop="private-desktop", desktop_closed=True, reaped=True)
        for complete in (False, True):
            with self.subTest(complete=complete):
                receipt = {"status": "PASS", "cleanup": {}}
                def archive(root, run, private):
                    return private.rename(root / "archived")
                linux = Mock(return_value="native completed and owned world removed")
                if not complete:
                    linux.side_effect = RuntimeError("Linux actor restoration unverified")
                with (patch.object(game, "registered_originals", return_value=([], {})),
                      patch.object(game, "verify_actor_exit", return_value={"identity": identity}),
                      patch.object(game, "verify_desktop", side_effect=RuntimeError("observer failed")),
                      patch.object(game, "verified_linux_close", linux),
                      patch.object(game, "archive_private_profiles", side_effect=archive) as moved,
                      patch.object(game, "delete_private_profiles") as deleted):
                    game.restore_windows(self.out, self.private, str(self.run), self.root, [], {},
                                         {actor: process}, {actor: self.out}, receipt, {actor: state})
                self.assertEqual(receipt["status"], "FAIL")
                self.assertEqual(receipt["nativeOutcome"], "PASS")
                self.assertEqual(moved.call_count, int(complete))
                self.assertEqual(self.private.exists(), not complete)
                self.assertIn("desktopIsolationErrors", receipt["cleanup"])
                deleted.assert_not_called()


if __name__ == "__main__":
    unittest.main()
