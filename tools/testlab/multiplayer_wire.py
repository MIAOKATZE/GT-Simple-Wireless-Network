"""Run-scoped bridge for two whitelisted Testlab game connections on the owned Forge server."""

import hashlib
import shutil
import time
from uuid import UUID

import host


CASE = "quantum.multiplayer_access"
HELD_CASE = "quantum.multiplayer_held_terminal"
ACTORS = ("MiaoHostQA", "MiaoHostQAPeer")


def actor_uuid(name):
    return str(UUID(bytes=hashlib.md5(("OfflinePlayer:" + name).encode("utf-8")).digest(), version=3))


IDENTITIES = {name: actor_uuid(name) for name in ACTORS}
EVIDENCE = (
    "multiplayer-player-save-before.json",
    "multiplayer-player-save-after-stop.json",
    "multiplayer-start-console.json",
    "multiplayer-start.json",
    "multiplayer-native-failure.json",
    "server-native-recovery.json",
    "multiplayer-stop-ack.json",
    "multiplayer-native-stop-error.json",
    "multiplayer-offline-recovery.json",
)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def observed_business(response, request, artifacts):
    require(response and response.get("action") == "run"
            and response.get("accepted") is True and response.get("requestId") == request,
            "Dedicated console did not accept the exact multiplayer request")
    host.verify_response(response, "gtswn", artifacts)
    run = host.correlated_business_run([response], request)
    require(isinstance(run, str) and str(UUID(run)) == run, "Dedicated multiplayer run identity was not issued")
    return run


def accepted_business(response, request, artifacts, case=CASE):
    run = observed_business(response, request, artifacts)
    snapshot = response["snapshot"]
    selected = any(event.get("module") == "gtswn" and event.get("run") == run
                   and event.get("task") == case and event.get("phase") == "run.started"
                   and event.get("check") == "selected=" + case for event in response.get("events", []))
    state = snapshot.get("state")
    require(selected and (state == "BUILDING" and snapshot.get("taskId") in (None, case)
                          or state == "RUNNING" and snapshot.get("taskId") == case),
            "Dedicated console acceptance did not identify the selected multiplayer scenario")
    return run


def attach_evidence(evidence, receipt, multiplayer):
    files = {}
    for name in EVIDENCE:
        path = evidence / name
        if path.is_file():
            files[name] = host.sha(path)
    receipt["multiplayerEvidence"] = {"businessRunId": multiplayer.business if multiplayer else None, "files": files}


def collect_evidence(bridge, receipt):
    evidence = receipt["multiplayerEvidence"]
    business = evidence["businessRunId"]
    require(business is None or str(UUID(business)) == business, "Invalid multiplayer evidence identity")
    files = evidence["files"]
    require(set(files).issubset(EVIDENCE), "Unknown multiplayer evidence file")
    for name, digest in files.items():
        local = bridge.result / name
        bridge.remote.download(bridge.evidence / name, local)
        require(host.sha(local) == digest, f"Multiplayer evidence bytes differ for {name}")
        value = host.read(local)
        if name == "server-native-recovery.json":
            require(value["runId"] == business and value["selection"] == bridge.case, "Multiplayer recovery report is unrelated")
        elif name == "multiplayer-offline-recovery.json":
            require(value["hostRunId"] == bridge.run_id and value["businessRunId"] == business,
                    "Multiplayer offline recovery belongs to another run")
        elif name in ("multiplayer-start-console.json", "multiplayer-start.json", "multiplayer-native-failure.json",
                      "multiplayer-stop-ack.json", "multiplayer-native-stop-error.json"):
            require(value["runId"] == bridge.run_id and value["case"] == bridge.case
                    and value.get("businessRunId", business) == business,
                    "Multiplayer console evidence belongs to another run")


class DedicatedMultiplayer:
    def __init__(self, directory, evidence, server, world, run, artifacts, case=CASE):
        self.directory, self.evidence, self.server, self.world = directory, evidence, server, world
        self.run, self.artifacts, self.business = run, artifacts, None
        self.case = case
        self.dispatched = False
        self.recovered = False
        self.completed = False

    def tick(self):
        start = self.directory / "gtswn-multiplayer-start.json"
        if not self.dispatched and start.is_file():
            require(host.read(start) == {"runId": self.run, "hostRunId": self.run, "actors": IDENTITIES},
                    "Multiplayer start names other than the two registered test identities")
            from multiplayer_recovery import capture_baselines
            capture_baselines(self.server, self.world, IDENTITIES, self.evidence)
            self.dispatched = True
            response = self.server.report("run " + self.case, time.monotonic() + 20, self.run)
            host.write(self.evidence / "multiplayer-start-console.json", {
                "runId": self.run, "case": self.case, "command": "miaotest gtswn run " + self.case + " --request " + self.run,
                "response": response})
            self.business = observed_business(response, self.run, self.artifacts)
            accepted_business(response, self.run, self.artifacts, self.case)
            host.write(self.evidence / "multiplayer-start.json",
                       {"runId": self.run, "case": self.case, "businessRunId": self.business,
                        "actors": IDENTITIES, "response": response})
        request = self.directory / "gtswn-multiplayer-stop.json"
        if request.is_file() and not self.recovered:
            require(host.read(request) == {"runId": self.run, "hostRunId": self.run,
                    "businessRunId": self.business, "actors": IDENTITIES}, "Multiplayer stop belongs to another pair")
            self.stop()
        elif self.business is not None and not self.completed and not self.recovered:
            self.observe_failure()

    def observe_failure(self):
        path = self.world / "gtswn-test-reports" / (self.business + ".json")
        if not path.is_file():
            return
        native = host.read(path)
        outcome = host.native_outcome(native)
        if outcome not in {"FAIL", "SKIP", "INCOMPLETE", "RECOVERY_PENDING", "CANCELLED", "STOPPED", "INTERRUPTED", "BLOCKED"}:
            return
        rows = [row for row in native["results"] if row["id"] == self.case]
        require(native["runId"] == self.business and native["selection"] == self.case and len(rows) == 1,
                "The early native multiplayer report belongs to another run")
        host.write(self.evidence / "multiplayer-native-failure.json",
                   {"runId": self.run, "case": self.case, "businessRunId": self.business,
                    "outcome": outcome, "failure": rows[0].get("detail"),
                    "nativeSHA256": host.sha(path)})
        self.stop()

    def stop(self):
        if not self.dispatched or self.recovered:
            return
        require(self.business is not None, "The accepted native multiplayer run identity is unknown")
        self.server.report("stop", time.monotonic() + 10)
        response, native = self.server.completion(self.business, require_pass=False, seconds=30,
                                                  allow_pending_failure=True)
        shutil.copy2(native["path"], self.evidence / "server-native-recovery.json")
        report = host.read(native["path"])
        snapshot = response["snapshot"]
        require(snapshot["runId"] == self.business and not snapshot["cleanupPending"]
                and snapshot["reportWritten"], "Dedicated multiplayer actors remain pending")
        from multiplayer_recovery import flush_players, markers_clear, player_data, read_player, restored_by_native, unchanged_from_baseline
        restored = restored_by_native(report, self.case, self.business, IDENTITIES)
        unchanged = {name: actor for name, actor in IDENTITIES.items() if actor not in restored}
        if unchanged:
            flush_players(self.server, self.world, unchanged, self.evidence, "after-stop")
            require(all(unchanged_from_baseline(read_player(player_data(self.world, actor)), self.evidence, actor, name)
                        for name, actor in unchanged.items()), "An actor was neither restored nor exactly unchanged")
        markers_clear(self.world, IDENTITIES, required=True)
        proof = {name: "native online restore" if actor in restored else "verified unchanged against saved baseline"
                 for name, actor in IDENTITIES.items()}
        host.write(self.evidence / "multiplayer-stop-ack.json",
                   {"runId": self.run, "case": self.case, "businessRunId": self.business, "actors": IDENTITIES,
                    "restored": True, "participantRecovery": proof, "nativeSHA256": native["sha256"],
                    "nativeOutcome": native["status"]})
        self.recovered = True

    def stop_before_exit(self):
        if self.business is None or self.recovered or self.completed:
            return
        try:
            self.stop()
        except (OSError, ValueError, KeyError, RuntimeError) as error:
            host.write(self.evidence / "multiplayer-native-stop-error.json",
                       {"runId": self.run, "case": self.case, "businessRunId": self.business, "error": str(error)})

    def verify_completion(self, business, report):
        from multiplayer_recovery import restored_by_native
        require(business == self.business and restored_by_native(report, self.case, business, IDENTITIES)
                == set(IDENTITIES.values()), "The multiplayer result must restore both actors from the accepted run")

    def finish_world(self, passed, root, cleanup):
        from client_qa import delete_world
        from multiplayer_recovery import markers_clear, recover_world
        if passed:
            markers_clear(self.world, IDENTITIES, required=True)
            delete_world(self.world, root, self.run)
            cleanup["worldDeleted"] = True
        elif self.dispatched:
            original = host.read(self.evidence / "server-native-recovery.json")
            recover_world(self.world, self.evidence, self.run, self.business, self.case, IDENTITIES, original)
            cleanup["ownedWorldArchived"] = True
        else:
            markers_clear(self.world, IDENTITIES, required=False)
            self.world.rename(self.evidence / "world-not-started-archive")
            cleanup["ownedWorldArchived"] = True

    def recover_after_exit(self, cleanup):
        from multiplayer_recovery import recover_world
        if (self.business is None or not self.world.exists() or cleanup.get("serverExitCode") != 0
                or cleanup.get("serverForcedStop")):
            return
        try:
            path = self.evidence / "server-native-recovery.json"
            original = host.read(path) if path.is_file() else None
            if original is None:
                report = self.world / "gtswn-test-reports" / (self.business + ".json")
                if report.is_file():
                    shutil.copy2(report, path)
                    original = host.read(path)
            recover_world(self.world, self.evidence, self.run, self.business, self.case, IDENTITIES, original)
            cleanup["nativeBusinessRestored"] = True
            cleanup["ownedWorldArchived"] = True
        except (OSError, ValueError, KeyError, RuntimeError) as error:
            cleanup["multiplayerOfflineRecoveryError"] = str(error)


class WindowsMultiplayer:
    def __init__(self, bridge, outputs, artifacts, case=CASE):
        self.bridge, self.outputs, self.artifacts = bridge, outputs, artifacts
        self.case = case
        self.dispatched = False
        self.business = None
        self.next_read = 0
        self.stop_requested = False
        self.stop_sent = False
        self.recovered = False
        self.native_failure = None

    def tick(self, stop=False):
        self.stop_requested = self.stop_requested or stop
        now = time.monotonic()
        if not self.dispatched:
            if self.stop_requested or not all((folder / "multiplayer-client-ready.json").is_file()
                                             for folder in self.outputs.values()):
                return
            artifact = next(row["sha256"] for row in self.artifacts if row["modId"] == "gtswn")
            for actor, folder in self.outputs.items():
                value = host.read(folder / "multiplayer-client-ready.json")
                require(value["hostRunId"] == self.bridge.run_id and value["actorUuid"] == IDENTITIES[actor]
                        and value["actor"] == actor and value["artifact"]["jarSha256"] == artifact,
                        "The direct Forge clients report a different player, host or exact Testlab JAR")
            self.bridge.publish("gtswn-multiplayer-start.json", {"hostRunId": self.bridge.run_id, "actors": IDENTITIES})
            self.dispatched = True
        if now < self.next_read:
            return
        self.next_read = now + 0.75
        if self.business is None:
            accepted = self.bridge.read("multiplayer-start.json")
            if accepted is None:
                terminal = self.bridge.read("report.json")
                if terminal is not None:
                    raise RuntimeError("Owned Linux multiplayer startup stopped: " + str(terminal.get("error")))
                return
            response = accepted["response"]
            business = accepted_business(response, self.bridge.run_id, self.artifacts, self.case)
            require(accepted["case"] == self.case and accepted["businessRunId"] == business and accepted["actors"] == IDENTITIES,
                    "Dedicated start does not identify the two connected actors")
            self.business = business
            if not self.stop_requested:
                for actor, folder in self.outputs.items():
                    host.write(folder / "multiplayer-server-run.json",
                               {"hostRunId": self.bridge.run_id, "businessRunId": business,
                                "actorUuid": IDENTITIES[actor], "nativeResponse": response})
        if self.native_failure is None:
            self.native_failure = self.bridge.read("multiplayer-native-failure.json")
            if self.native_failure is not None:
                require(self.native_failure["case"] == self.case and self.native_failure["businessRunId"] == self.business,
                        "The early native failure belongs to another business")
        if not self.stop_requested and self.native_failure is None:
            return
        if not self.stop_sent:
            self.bridge.publish("gtswn-multiplayer-stop.json", {"hostRunId": self.bridge.run_id,
                               "businessRunId": self.business, "actors": IDENTITIES})
            self.stop_sent = True
        restored = self.bridge.read("multiplayer-stop-ack.json")
        if restored is None:
            return
        require(restored["case"] == self.case and restored["businessRunId"] == self.business and restored["actors"] == IDENTITIES
                and restored["restored"] is True, "Native multiplayer actors were not restored")
        self.recovered = True
        for folder in self.outputs.values():
            host.write(folder / "multiplayer-stop-ack.json", restored)
