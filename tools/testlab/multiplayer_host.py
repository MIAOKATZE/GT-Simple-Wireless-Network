"""Run the native GTSWN Testlab case with two isolated Forge clients and the registered Linux server."""

import argparse
from contextlib import ExitStack
from dataclasses import dataclass
import importlib
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import sys
import time
from types import SimpleNamespace
from uuid import UUID
import zipfile


HERE = Path(__file__).resolve().parent
WORKSPACE = HERE.parents[2]
SHARED = WORKSPACE / "tools/testlab"
sys.path.append(str(SHARED))

import client_qa
import host
import preparation
from multiplayer_wire import ACTORS, CASE, HELD_CASE, IDENTITIES, WindowsMultiplayer, require
from prepare_multiplayer_transport import prepare_transport
from remote import Remote
from runtime_windows import launch_private_desktop


GUARD = "testlab-input-witness-guard.jar"
RENDER = "render-desktop-witness.jar"
GUARD_SHA = "fda063517ab4f078bfca6cb6aef80fe84eeecad0b1cd3be481dcf161cda95eb2"
RENDER_SHA = "39c93e088df9ae92bcfcecbf39250b57214854ca34ba8bc6d1e3643aad5d5032"
WITNESS_SHA = "576bb878578c491259ec8ade02c0afabf1091ca3308332305b481700aba4e360"
NBT_SHA = "3fc8b5c7607d9409502657df61332685e59be7ade8e0f47fbc0f1beb62cd6961"
DRIVER = "miaotest/host/GtswnMultiplayerClient.class"
PROFILES = WORKSPACE / ".artifacts/gtswn-mp"


@dataclass
class ClientWitness:
    process: subprocess.Popen
    identity: dict | None = None
    client_identity: dict | None = None
    last_alive: str | None = None
    desktop: str | None = None
    desktop_closed: bool = False
    reaped: bool = False


def bundle(args):
    artifacts = host.bundle_artifacts(args.bundle, "gtswn")
    mod = next(row for row in artifacts if row["modId"] == "gtswn")
    require(mod["sha256"] == args.expected_testlab_sha and isinstance(mod.get("version"), str)
            and bool(mod["version"].strip()), "Expected the exact versioned multiplayer Testlab bundle")
    with zipfile.ZipFile(mod["path"]) as jar:
        for name in ("client/testworld/QuantumMultiplayerClientCheck", "common/testworld/QuantumMultiplayerScenario"):
            require("com/miaokatze/gtswn/" + name + ".class" in jar.namelist(),
                    "Multiplayer scenario and client controller must be in the exact Testlab artifact")
    return artifacts


def selected(args):
    run = str(args.run_id)
    root = host.unredirected(args.evidence.resolve() / run)
    item = host.registered(host.REGISTRY, "gtswn", "client")
    source = item["_path"]
    spec = host.read(client_qa.workspace("gtswn") / "client-launch.json")
    java = host.require_java26(item["client_java"])
    original = spec["command"]
    require(Path(spec["cwd"]).resolve() == source and Path(original[0]).resolve() == Path(java).resolve()
            and Path(original[original.index("--gameDir") + 1]).resolve() == source,
            "Registered Forge launcher metadata changed")
    guard, render = args.guard / GUARD, args.guard / RENDER
    require(host.sha(guard) == GUARD_SHA and host.sha(render) == RENDER_SHA
            and host.sha(args.guard / "desktop_witness.py") == WITNESS_SHA, "The audited private desktop guards differ")
    return root, item, spec, java, bundle(args)


def prepare(args):
    root, _, spec, java, artifacts = selected(args)
    require(host.sha(args.nbt) == NBT_SHA, "The native backup reader differs from the audited NBT 1.5.1 module")
    workspace = client_qa.workspace("gtswn")
    source = workspace / "miaotest-host-client-qa.jar"
    compiled = host.read(workspace / "host-helper-compile.json")
    helper_digest = host.sha(source)
    source_digest = host.sha(SHARED / "client_qa/HostClientQa.java")
    require(compiled["status"] == "COMPILED_NOT_RUN" and compiled["sourceSHA256"] == source_digest
            and compiled["jarSHA256"] == helper_digest, "Build the registered Forge helper from the current shared Testlab source")
    root.mkdir(parents=True, exist_ok=False)
    command = spec["command"]
    index = command.index("-cp") if "-cp" in command else command.index("-classpath")
    available = [entry for entry in command[index + 1].split(";") if "gson-" in Path(entry).name
                 or "forge-1.7.10-" in Path(entry).name]
    require(any("gson-" in Path(entry).name for entry in available), "The registered Forge client lacks Gson metadata")
    classes = root / "helper-classes"
    classes.mkdir()
    with (root / "helper-compile.log").open("wb") as log:
        compile_result = subprocess.run(
            [str(Path(java).with_name("javac.exe")), "--release", "8", "-cp", ";".join([str(source), *available]),
             "-d", str(classes), str(HERE / "client_qa/GtswnMultiplayerClient.java")],
            stdout=log, stderr=subprocess.STDOUT, creationflags=subprocess.CREATE_NO_WINDOW)
    require(compile_result.returncode == 0, "Native host helper compilation failed; see " + str(root / "helper-compile.log"))
    target = root / "miaotest-host-client-qa.jar"
    with zipfile.ZipFile(source) as old, zipfile.ZipFile(target, "w") as new:
        require(DRIVER not in old.namelist(), "The frozen helper already contains the multiplayer class")
        for entry in old.infolist():
            new.writestr(entry, old.read(entry))
        new.write(classes / DRIVER, DRIVER, compress_type=zipfile.ZIP_DEFLATED)
    with zipfile.ZipFile(source) as old, zipfile.ZipFile(target) as new:
        require(set(new.namelist()) - set(old.namelist()) == {DRIVER}
                and all(old.read(name) == new.read(name) for name in old.namelist()), "Existing Forge helper entries changed")
    transport = prepare_transport(root / "transport", args.nbt)
    host.write(root / "prepared.json", {"runId": str(args.run_id), "case": args.case, "artifacts": artifacts,
               "bundleSHA256": host.sha(args.bundle), "helperSHA256": host.sha(target), "transport": transport,
               "helperBaseSHA256": helper_digest, "helperBaseSourceSHA256": source_digest})


def transport(root, prepared):
    source = root / "transport"
    require(all(host.sha(source / name) == value for name, value in prepared["transport"].items()),
            "Prepared multiplayer transport changed")
    require(host.sha(Path(sys.modules["multiplayer_wire"].__file__)) == prepared["transport"]["multiplayer_wire.py"],
            "Windows and Linux multiplayer wire code must match the prepared snapshot")
    require("gtswn_remote" not in sys.modules, "Unexpected preloaded shared single-client transport")
    sys.path.insert(0, str(source))
    return importlib.import_module("gtswn_remote")


def profile_root(run):
    return host.unredirected(PROFILES / run)


def doctor(args, remote_required):
    root, item, spec, java, artifacts = selected(args)
    run = str(args.run_id)
    private = profile_root(run)
    require(not (root / "report.json").exists(), "This multiplayer UUID already has an execution receipt")
    prepared = host.read(root / "prepared.json")
    helper = root / "miaotest-host-client-qa.jar"
    require(prepared["runId"] == str(args.run_id) and prepared.get("case", CASE) == args.case
            and prepared["bundleSHA256"] == host.sha(args.bundle)
            and prepared["artifacts"] == artifacts and host.sha(helper) == prepared["helperSHA256"],
            "Prepared multiplayer exact bundle or helper differs")
    adapter = transport(root, prepared)
    source = item["_path"]
    require(not (source / ".testlab-host/lease.json").exists() and not host.recovery_pending(item),
            "The registered client is leased or has pending recovery")
    if private.exists():
        _, originals = registered_originals(source, artifacts)
        verify_profiles(root, private, run, artifacts, helper, originals)
    host.require_memory(2)
    checked = adapter.doctor(Remote.from_workspace(WORKSPACE), args.case, True) if remote_required else None
    if checked is not None:
        require(checked["status"] == "READY", "Registered Linux dedicated server preflight failed")
    plan = {"status": "READY", "runId": str(args.run_id), "case": args.case, "actors": IDENTITIES,
            "registeredReadOnlyClient": str(source), "privateProfileRoot": str(private),
            "windowsAvailableBytes": host.available_memory(), "windowsRequiredBytes": host.required_memory(2),
            "linux": checked, "bundleSHA256": prepared["bundleSHA256"], "testlab": artifacts,
            "physicalMouseControl": False}
    host.write(root / "plan.json", plan)
    return root, item, spec, artifacts, adapter, plan


def profile_entries(directory):
    with os.scandir(directory) as entries:
        for entry in entries:
            info = entry.stat(follow_symlinks=False)
            path = Path(entry.path)
            is_directory = stat.S_ISDIR(info.st_mode)
            attributes = getattr(info, "st_file_attributes", 0)
            require(not attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT
                    and (is_directory or stat.S_ISREG(info.st_mode)), "Invalid or redirected profile entry: " + str(path))
            yield path, is_directory
            if is_directory:
                yield from profile_entries(path)


def registered_originals(source, artifacts):
    remove_mods = {row["modId"] for row in artifacts}
    exclude = {Path(row["path"]) for row in host.inventory(source / "mods") if row["modId"] in remove_mods}
    require(len(exclude) == len(remove_mods), "The registered client lacks its original exact Mod pair")
    protected = {*exclude, source / "options.txt", source / "config/gtswn/gtswn.cfg"}
    return exclude, {str(path): host.sha(path) if path.is_file() else None for path in protected}


def actor_profiles(private):
    return dict(zip(ACTORS, (private / "a", private / "b")))


def verify_profiles(root, private, run, artifacts, helper, originals):
    registry = host.read(root / "private-profile-registry.json")
    require(registry["runId"] == run and registry["originalSHA256"] == originals
            and host.read(private / "owner.json") == {"runId": run, "actors": IDENTITIES},
            "Private client stage does not match this run or the registered original files")
    for actor, profile in actor_profiles(private).items():
        require(registry["actors"][actor]["uuid"] == IDENTITIES[actor]
                and registry["actors"][actor]["ownGameDir"] == str(profile)
                and not (profile / "logs").exists() and not (profile / "saves").exists(),
                "Private profile belongs to another actor or was already used")
        copies = {Path(row["path"]).name: row["sha256"] for row in artifacts}
        copies[helper.name] = host.sha(helper)
        for name, digest in copies.items():
            path = host.unredirected(profile / "mods" / name)
            require(host.sha(path) == digest, "The staged private JAR differs: " + name)


def create_profiles(root, private, run, source, lock, artifacts, helper, exclude, originals):
    private.mkdir(parents=True, exist_ok=False)
    host.write(private / "owner.json", {"runId": run, "actors": IDENTITIES})
    instances = actor_profiles(private)
    for profile in instances.values():
        stage_client(source, profile, artifacts, helper, exclude)
    host.write(root / "private-profile-registry.json", {
        "runId": run, "registeredStaticSource": str(source), "registeredLease": str(lock), "originalSHA256": originals,
        "actors": {actor: {"uuid": IDENTITIES[actor], "ownGameDir": str(profile),
                           "endpoint": "one owned Linux SSH TCP forward"} for actor, profile in instances.items()}})
    verify_profiles(root, private, run, artifacts, helper, originals)


def stage_profiles(args):
    root, item, _, _, artifacts = selected(args)
    helper = root / "miaotest-host-client-qa.jar"
    prepared = host.read(root / "prepared.json")
    run = str(args.run_id)
    private = profile_root(run)
    require(not (root / "report.json").exists() and prepared["runId"] == run
            and prepared.get("case", CASE) == args.case
            and prepared["artifacts"] == artifacts and prepared["helperSHA256"] == host.sha(helper),
            "An unstarted, prepared exact multiplayer run is required")
    source = item["_path"]
    with host.lease(source, run, root, lambda: False) as (_, lock):
        exclude, originals = registered_originals(source, artifacts)
        if private.exists():
            verify_profiles(root, private, run, artifacts, helper, originals)
        else:
            create_profiles(root, private, run, source, lock, artifacts, helper, exclude, originals)
    print(json.dumps({"status": "STAGED", "runId": run, "privateProfileRoot": str(private)}))


def stage_client(source, profile, artifacts, helper, exclude):
    profile.mkdir(parents=True, exist_ok=False)
    for name in ("config", "mods", "resourcepacks", "scripts"):
        origin = host.unredirected(source / name)
        destination = profile / name
        if not origin.is_dir():
            continue
        for entry, is_directory in profile_entries(origin):
            target = destination / entry.relative_to(origin)
            if is_directory:
                target.mkdir(parents=True, exist_ok=True)
            elif entry not in exclude:
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(entry, target)
    mods = profile / "mods"
    for item in artifacts:
        source = Path(item["path"])
        target = mods / source.name
        require(not target.exists(), "A test artifact collides in the isolated Mod profile")
        shutil.copy2(source, target)
        require(host.sha(target) == item["sha256"], "Private profile test JAR differs from the selected exact artifacts")
    shutil.copy2(helper, mods / helper.name)
    for entry in preparation.changes(profile, "gtswn", client=True):
        path = host.unredirected(entry["path"])
        require(path.is_relative_to(profile / "config"), "Temporary client preparation escaped private scope")
        original = path.read_bytes() if path.is_file() else None
        preparation.apply_config(path, entry, original)
    (profile / "tmp").mkdir()
    (profile / "AppData/Roaming").mkdir(parents=True)
    (profile / "AppData/Local").mkdir()
    (profile / "options.txt").write_text(
        "fullscreen:false\npauseOnLostFocus:false\nsoundCategory_master:0.0\nguiScale:2\nlang:en_US\nrenderDistance:3\n"
        "maxFps:30\nenableVsync:false\n", encoding="ascii")


def stop_bound_client(process, identity, output, run):
    if process.poll() is not None:
        return
    require(identity is not None and identity.get("pid") == process.pid and host.alive(identity),
            "Private Forge client PID and birth no longer match; retain recovery evidence")
    host.stop_owned_process(process, lambda: host.write(output / "stop.json", {"runId": run}), timeout=35)


def start_client(stack, args, actor, profile, output, spec, port, actors, witnesses=None):
    run = str(args.run_id)
    output.mkdir(parents=True, exist_ok=False)
    host.write(output / "owner.json", {"runId": run, "actor": actor, "actorUuid": IDENTITIES[actor]})
    suffix = "peer-" if actor == ACTORS[1] else ""
    desktop = "MiaoHost-gtswn-" + suffix + run
    witness_ready, witness_done = output / "witness-ready", output / "witness-done"
    cli = [sys.executable, "-B", str(args.guard / "desktop_witness.py"), "--desktop", desktop,
           "--pid-record", str(output / "pid.json"), "--client-log", str(output / "stdout.log"),
           "--output", str(output / "desktop-witness.json"), "--expected-run", run,
           "--ready-marker", str(witness_ready), "--finish-marker", str(witness_done),
           "--deadline", str(args.timeout + 120), "--fail-close"]
    log = stack.enter_context((output / "desktop-witness.log").open("wb"))
    witness_env = dict(os.environ, PYTHONPATH=str(SHARED))
    watch = subprocess.Popen(cli, stdout=log, stderr=subprocess.STDOUT, env=witness_env,
                             creationflags=subprocess.CREATE_NO_WINDOW)
    witness = ClientWitness(watch)
    if witnesses is not None:
        witnesses[actor] = witness

    def close_witness():
        witness_done.touch()
        watch.wait(timeout=15)
        witness.reaped = True

    stack.callback(close_witness)
    witness.identity = host.identity(watch.pid)
    until = time.monotonic() + 8
    while not witness_ready.is_file() and watch.poll() is None and time.monotonic() < until:
        time.sleep(0.05)
    require(witness_ready.is_file() and watch.poll() is None, "Private desktop witness did not arm")
    witness.last_alive = host.stamp()
    api, window, startup = host.create_private_desktop(desktop)
    witness.desktop = desktop

    def close_desktop():
        witness.desktop_closed = bool(api.CloseDesktop(window))
        require(witness.desktop_closed, "Private Forge desktop handle did not close: " + actor)

    stack.callback(close_desktop)
    command = client_qa.command_with(spec, {"--gameDir": str(profile), "--username": actor,
                                           "--uuid": IDENTITIES[actor], "--width": "1280", "--height": "720"})
    command = [value for value in command if not value.startswith(("-Xmx", "-Xms", "-Dgtsr.uiqa.enabled=",
                                                                   "-Djava.io.tmpdir=", "-Duser.home="))]
    command[1:1] = [
        "-Xmx4G", "-Xms512M", "-Dfml.noGrab=true", "--enable-native-access=ALL-UNNAMED",
        "-javaagent:" + str(args.guard / GUARD) + "=" + str(args.guard / RENDER),
        "-Djava.io.tmpdir=" + str(profile / "tmp"), "-Duser.home=" + str(profile),
        "-Dmiaotest.host.enabled=true", "-Dmiaotest.host.module=gtswn",
        "-Dmiaotest.host.profile=" + args.case, "-Dmiaotest.host.tcpController=miaotest.host.GtswnMultiplayerClient",
        "-Dmiaotest.host.runId=" + run, "-Dmiaotest.host.receiptDir=" + str(output),
        "-Dmiaotest.host.remoteLinux=true", "-Dmiaotest.host.actorUuid=" + IDENTITIES[actor],
        "-Dmiaotest.host.port=" + str(port), "-Dmiaotest.host.timeoutMillis=" + str(args.timeout * 1000),
    ]
    client_log = stack.enter_context((output / "stdout.log").open("wb"))
    env = dict(os.environ, APPDATA=str(profile / "AppData/Roaming"), LOCALAPPDATA=str(profile / "AppData/Local"),
               TEMP=str(profile / "tmp"), TMP=str(profile / "tmp"))
    require(watch.poll() is None and (witnesses is None or all(state.process.poll() is None for state in witnesses.values())),
            "Private desktop witness stopped before the Forge launch")
    process = launch_private_desktop(command, cwd=profile, startup=startup, stdout=client_log, env=env)
    actors[actor] = process

    stack.callback(lambda: stop_bound_client(process, witness.client_identity, output, run))
    identity = witness.client_identity = host.identity(process.pid)
    require(identity is not None, "Private Forge client exited before PID identity was recorded")
    host.write(output / "pid.json", {"identity": identity, "pid": process.pid, "hostRunId": run,
               "actor": actor, "actorUuid": IDENTITIES[actor], "profile": str(profile), "desktop": desktop})


def read_status(folder):
    result = folder / "multiplayer-client.json"
    return host.read(result) if result.is_file() else {}


def observe_witnesses(witnesses, actors, outputs, receipt, control, artifacts):
    for actor, witness in witnesses.items():
        result = witness.process.poll()
        if result is None:
            witness.last_alive = host.stamp()
            continue
        client = actors.get(actor)
        folder = outputs[actor]
        close_error = None
        if result == 0 and client is not None:
            if client.poll() is not None or actor in receipt.get("naturalClientExits", {}):
                continue
            if control.dispatched and control.business is not None:
                try:
                    run = receipt["runId"]
                    record = verify_actor_record(folder, actor, run, client, witness.client_identity)
                    # The observer checks the exit code by PID. The owned process handle can still be unsignaled.
                    require(not host.alive(record["identity"]), "Exact Forge process is still alive")
                    verify_desktop(folder, actor, record)
                    verify_client(folder, actor, run, control.business, artifacts, receipt.get("case", CASE))
                    receipt.setdefault("naturalClientExits", {})[actor] = {
                        "identity": record["identity"], "businessRunId": control.business,
                        "confirmedUtc": host.stamp(),
                    }
                    continue
                except (OSError, ValueError, KeyError, RuntimeError) as error:
                    close_error = str(error)
        isolation = receipt.setdefault("inputIsolation", {
            "status": "FAIL", "phase": "native_active" if control.dispatched else "before_dispatch",
            "clientIdentities": {name: witnesses[name].client_identity if name in witnesses else None for name in ACTORS},
            "failedObservers": {},
        })
        failed = isolation["failedObservers"]
        if actor in failed:
            continue
        failure = {"detectedUtc": host.stamp(), "lastObserverAliveUtc": witness.last_alive,
                   "watcherPid": witness.process.pid, "watcherIdentity": witness.identity, "exitCode": result}
        if close_error is not None:
            failure["naturalExitProofError"] = close_error
        failed[actor] = failure
        try:
            raw = folder / "desktop-witness.json"
            if raw.is_file():
                observation = host.read(raw)
                failure.update(lastSampleCount=observation.get("sampleCount"),
                               observerError=observation.get("observationError"))
            for line in (folder / "desktop-witness.log").read_text(encoding="utf-8", errors="replace").splitlines():
                if not line.startswith("{"):
                    continue
                event = json.loads(line)
                if event.get("event") == "Win32DesktopReadFailed":
                    failure.update(api=event.get("api"), winError=event.get("winError"), failureUtc=event.get("utc"),
                                   lastSuccessfulSampleStartUtc=event.get("lastSuccessfulSampleStartUtc"),
                                   lastSuccessfulSampleEndUtc=event.get("lastSuccessfulSampleEndUtc"))
        except (OSError, ValueError) as error:
            failure["diagnosticReadError"] = str(error)
    return "inputIsolation" in receipt


def verify_client(folder, actor, run, business, artifacts, case=CASE):
    status = host.read(folder / "checks.json")
    game = status["nativeProfile"]
    require(status["status"] == game["status"] == "PASS" and status["runId"] == game["hostRunId"] == run
            and status["businessRunId"] == game["businessRunId"] == business
            and status["realClient"] is True and status["osInput"] is False
            and status["connectionEntry"] == "FMLClientHandler.setupServerList/connectToServer(GuiScreen,ServerData)"
            and status["profile"] == case and game["actorUuid"] == IDENTITIES[actor] and game["originalInventoryRestored"],
            "Expected the selected native terminal case and verified original inventory")
    for item in artifacts:
        require(status[item["modId"] + "Artifact"]["jarSha256"] == item["sha256"],
                "Real client GTSWN/Core artifact differs")
    if case == HELD_CASE:
        verify_held_client(folder, actor, game["steps"])
        return status
    names = ("OPEN", "TAKE_BOTH", "PUT_BOTH", "OPEN_REVOKED", "TAKE_REVOKED", "PUT_OWNER",
             "OPEN_RESTORED", "TAKE_RESTORED", "PUT_RESTORED")
    expected = (0, 1, 0, 0, 1 if actor == ACTORS[0] else 0, 0, 0, 1, 0)
    require(tuple(row["step"] for row in game["steps"]) == names and tuple(row["cursor"] for row in game["steps"]) == expected,
            "The actual actor cursor did not show the required accepted and denied transactions")
    require(len(list((folder / "screenshots").glob("multiplayer-*-OPEN*.png"))) == 3,
            "Three natural frame captures are required for each actor")
    return status


def verify_held_client(folder, actor, steps):
    names = ("OPEN", "TAKE_BOTH", "PUT_BOTH", "SUSPEND", "CONFLICT", "RESUME", "TAKE_HELD", "PUT_HELD",
             "OPEN_FRESH", "TAKE_FRESH", "PUT_FRESH")
    require(tuple(row["step"] for row in steps) == names, "The held-window client missed a native phase")
    by_name = dict(zip(names, steps))
    taking = {"TAKE_BOTH"} if actor == ACTORS[0] else {"TAKE_BOTH", "TAKE_HELD", "TAKE_FRESH"}
    require(all(row["cursor"] == int(name in taking) for name, row in by_name.items()),
            "The native client cursor changed by the wrong amount")
    if actor == ACTORS[0]:
        require(all(by_name[name]["observed"] == "CONTROLLER_USE_SENT"
                    and by_name[name]["dispatchedClientTick"] is not None for name in ("SUSPEND", "RESUME")),
                "The ordinary owner must send both controller interactions")
        return
    original = by_name["OPEN"]["window"]
    require(all(by_name[name]["window"] == original and by_name[name]["originalGuiAndContainer"] is True
                for name in names[3:8]), "The peer did not retain the same client GUI and its original window")
    conflict = by_name["CONFLICT"]
    sent = conflict["observed"] == "DENIAL_ATTEMPT_SENT"
    require(conflict["observed"] in ("NO_VISIBLE_STOCK", "DENIAL_ATTEMPT_SENT")
            and conflict["nativeWindowPowered"] is False and conflict["naturalDraws"] > 0
            and conflict["businessInputDispatched"] is sent
            and conflict["stoneVisibleAtDecision"] is sent
            and (conflict["dispatchedClientTick"] is not None) is sent,
            "The observed conflict must distinguish the empty GUI from a real extraction attempt")
    fresh = by_name["OPEN_FRESH"]["window"]
    require(fresh != original and all(by_name[name]["window"] == fresh
                and by_name[name]["freshGuiAndContainer"] is True for name in names[8:]),
            "The peer's fresh window must be distinct and support both transactions")
    require(all(by_name[name]["observed"] == "ACTION_SENT" and by_name[name]["dispatchedClientTick"] is not None
                for name in ("TAKE_HELD", "PUT_HELD", "TAKE_FRESH", "PUT_FRESH")),
            "The four stock transfers must use actual client input")
    for phase in ("OPEN", "CONFLICT", "TAKE_HELD", "OPEN_FRESH"):
        require(len(list((folder / "screenshots").glob(f"multiplayer-*-{phase}.png"))) == 1,
                f"One natural frame is required for the peer's {phase} phase")


def verified_linux_close(root, run, receipt):
    if "linuxDedicated" not in receipt and not (root / "gtswn-job.json").exists():
        return "transaction not submitted"
    server = host.read(root / "linux-server-receipt.json")
    state = server["cleanup"]
    case = receipt.get("case", CASE)
    require(server["runId"] == run and server["case"] == case
            and receipt["cleanup"].get("linuxTunnelClosed") is True
            and all(state.get(key) is True for key in ("serverExited", "settingsRestored", "helperRemoved",
                     "worldBaselineRestored", "jarsAndConfigRestored", "leaseReleased"))
            and state["serverExitCode"] == 0 and not state["serverForcedStop"] and not state["pending"],
            "Dedicated server, files, world, or lease restoration remains unverified")
    claim = server.get("native") or {}
    if not claim and state.get("nativeBusinessRestored") is True:
        recovered = server.get("multiplayerEvidence") or {}
        files = recovered.get("files") or {}
        acknowledgement = root / "multiplayer-stop-ack.json"
        if acknowledgement.is_file() and host.sha(acknowledgement) == files.get(acknowledgement.name):
            acknowledgement_data = host.read(acknowledgement)
            if (acknowledgement_data.get("runId") == run and acknowledgement_data.get("case") == case
                    and acknowledgement_data.get("businessRunId") == recovered.get("businessRunId")
                    and acknowledgement_data.get("actors") == IDENTITIES and acknowledgement_data.get("restored") is True
                    and acknowledgement_data.get("nativeSHA256") == files.get("server-native-recovery.json")):
                claim = {"runId": acknowledgement_data["businessRunId"], "sha256": acknowledgement_data["nativeSHA256"],
                         "status": acknowledgement_data.get("nativeOutcome")}
    for name in ("server-native-report.json", "server-native-recovery.json"):
        original = root / name
        if original.is_file() and claim.get("sha256") == host.sha(original):
            result = host.read(original)
            if (result.get("selection") == case and result.get("runId") == claim.get("runId")
                    and isinstance(result.get("status"), str) and claim.get("status") in (None, result["status"])):
                receipt.setdefault("businessRunId", result["runId"])
                receipt.setdefault("nativeOutcome", result["status"])
                receipt.setdefault("nativeSHA256", claim["sha256"])
                break
    if server["status"] == "PASS" and state.get("worldDeleted") is True:
        return "native completed and owned world removed"
    require(receipt["status"] != "PASS" and state.get("ownedWorldArchived") is True
            and (state.get("nativeBusinessRestored") is True or state.get("nativeBusinessNotStarted") is True),
            "Dedicated multiplayer participants or owned world remain unverified")
    if state.get("nativeBusinessNotStarted") is True:
        return "native transaction never dispatched and owned world archived"
    return "failed native result preserved and owned world archived"


def verify_actor_record(folder, actor, run, process, expected):
    record = host.read(folder / "pid.json")
    require(expected is not None and record["identity"] == expected
            and record["hostRunId"] == run and record["actor"] == actor and record["actorUuid"] == IDENTITIES[actor]
            and record["pid"] == expected["pid"] == process.pid, "Exact actor identity is unverified: " + actor)
    return record


def verify_actor_exit(folder, actor, run, process, expected):
    record = verify_actor_record(folder, actor, run, process, expected)
    require(process.poll() is not None and not host.alive(expected),
            "Exact actor JVM exit is unverified: " + actor)
    return record


def verify_desktop(folder, actor, record):
    proof = host.read(folder / "desktop-witness.json")
    require(proof["passed"] and record["desktop"] == proof["expectedDesktop"]
            and not any(proof[name] for name in ("foregroundObservedOwned", "inputDesktopChanged", "cursorClipChanged"))
            and any(row["threadName"] == "Client thread" and row["desktop"] == proof["expectedDesktop"]
                    for row in proof["renderProof"]), "Exact private desktop witness failed for " + actor)
    return {"pid": record["pid"], "desktop": proof["expectedDesktop"], "observations": proof["sampleCount"], "exited": True}


def restore_windows(root, private, run, source, artifacts, originals, actors, outputs, receipt, observations):
    cleanup = receipt["cleanup"]
    errors = []
    isolation_errors = []
    witnesses, exited = {}, {}
    for actor, witness in observations.items():
        if not witness.reaped or (witness.desktop is not None and not witness.desktop_closed):
            errors.append("Private desktop handle or observer exit unverified: " + actor)
    for actor, process in actors.items():
        try:
            record = verify_actor_exit(outputs[actor], actor, run, process, observations[actor].client_identity)
            exited[actor] = record["identity"]
        except (OSError, ValueError, KeyError, RuntimeError) as error:
            errors.append(str(error))
            continue
        try:
            witnesses[actor] = verify_desktop(outputs[actor], actor, record)
        except (OSError, ValueError, KeyError, RuntimeError) as error:
            isolation_errors.append(str(error))
    cleanup["privateDesktops"] = witnesses
    cleanup["ownedClientExits"] = exited
    if isolation_errors:
        cleanup["desktopIsolationErrors"] = isolation_errors
    isolation_failed = bool(isolation_errors) or receipt.get("inputIsolation", {}).get("status") == "FAIL"
    if isolation_failed and receipt["status"] == "PASS":
        receipt.update(status="FAIL", nativeOutcome="PASS", failure="Private desktop isolation lacks required proof")
    try:
        require(registered_originals(source, artifacts)[1] == originals,
                "Registered Windows original JAR, option or test gate changed")
        cleanup["registeredWindowsOriginalsVerified"] = True
    except (OSError, ValueError, KeyError, RuntimeError) as error:
        errors.append(str(error))
    try:
        cleanup["ownedServerRestoration"] = verified_linux_close(root, run, receipt)
    except (OSError, ValueError, KeyError, RuntimeError) as error:
        errors.append(str(error))
    try:
        if not errors and private.is_dir():
            if isolation_failed:
                cleanup["ownedProfilesArchived"] = str(archive_private_profiles(root, run, private))
            else:
                delete_private_profiles(run, private)
    except (OSError, ValueError, KeyError, RuntimeError, subprocess.SubprocessError) as error:
        errors.append(str(error))
    cleanup["ownedProfilesRemoved"] = not private.exists()
    if errors:
        cleanup["windowsRestorationErrors"] = errors
        if private.exists():
            cleanup["privateProfilesRetained"] = str(private)
        if receipt["status"] == "PASS":
            receipt.update(status="FAIL", nativeOutcome="PASS", failure="Windows or Linux restoration lacks required proof")


def verify_private_profile_owner(run, private):
    require(private == profile_root(run) and str(UUID(run)) == run and private.parent == host.unredirected(PROFILES)
            and host.read(private / "owner.json") == {"runId": run, "actors": IDENTITIES},
            "Private Windows profile escaped its exact host directory")
    for path, _ in profile_entries(private):
        require(path.is_relative_to(private), "Private Windows profile contains a redirected path")


def archive_private_profiles(root, run, private):
    verify_private_profile_owner(run, private)
    archive = host.unredirected(root / "windows-profile-recovery")
    require(root.name == run and not archive.exists() and private.stat().st_dev == root.stat().st_dev,
            "Private client evidence cannot be archived to its exact run on the same volume")
    private.rename(archive)
    require(not private.exists() and archive.is_dir(), "Exact private profile archive not verified")
    return archive


def delete_private_profiles(run, private):
    verify_private_profile_owner(run, private)
    script = """$ErrorActionPreference = 'Stop'
$owned = ConvertFrom-Json -InputObject ([Console]::In.ReadToEnd())
Remove-Item -LiteralPath $owned.path -Recurse
"""
    subprocess.run(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
                   input=json.dumps({"path": str(private)}).encode("ascii"), capture_output=True, check=True,
                   creationflags=subprocess.CREATE_NO_WINDOW)
    require(not private.exists(), "Private Windows profile cleanup is incomplete")


def wait_for_staged_memory(lock, run, seconds):
    # A transient shortage after both copies should not discard them immediately. No JVM is started here.
    end = time.monotonic() + min(120, seconds)
    while True:
        try:
            return host.require_memory(2)
        except RuntimeError:
            remaining = end - time.monotonic()
            if remaining <= 0 or (lock.parent / ("stop-" + run + ".json")).exists():
                raise
            time.sleep(min(2, remaining))


def run_game(args):
    root, item, spec, artifacts, adapter, _ = doctor(args, True)
    run = str(args.run_id)
    source = item["_path"]
    helper = root / "miaotest-host-client-qa.jar"
    private = profile_root(run)
    instances = actor_profiles(private)
    outputs = {actor: root / "clients" / actor for actor in ACTORS}
    actors = {}
    witnesses = {}
    receipt = {"status": "ERROR", "runId": run, "case": args.case, "cleanup": {}, "startedAt": host.stamp()}
    try:
        with host.lease(source, run, root, lambda: any(process.poll() is None for process in actors.values())) as (_, lock), ExitStack() as recovery:
            exclude, originals = registered_originals(source, artifacts)
            recovery.callback(restore_windows, root, private, run, source, artifacts, originals, actors, outputs,
                              receipt, witnesses)
            if private.exists():
                verify_profiles(root, private, run, artifacts, helper, originals)
            else:
                create_profiles(root, private, run, source, lock, artifacts, helper, exclude, originals)
            wait_for_staged_memory(lock, run, args.timeout)
            remote_args = SimpleNamespace(run=run, mode=args.case, bundle=args.bundle, deadline=args.timeout, prepare=True)
            with adapter.connect(remote_args, helper, artifacts, root, receipt, lock) as server:
                control = WindowsMultiplayer(server, outputs, artifacts, args.case)
                end = time.monotonic() + args.timeout
                stop_at = None
                with ExitStack() as stack:
                    def launch(actor):
                        try:
                            start_client(stack, args, actor, instances[actor], outputs[actor], spec, server.port,
                                         actors, witnesses)
                        except (OSError, ValueError, RuntimeError):
                            observe_witnesses(witnesses, actors, outputs, receipt, control, artifacts)
                            raise

                    launch(ACTORS[0])
                    while time.monotonic() < end + 90:
                        now = time.monotonic()
                        if observe_witnesses(witnesses, actors, outputs, receipt, control, artifacts):
                            stop_at = now if stop_at is None else stop_at
                        if (stop_at is None and ACTORS[1] not in actors and
                                (outputs[ACTORS[0]] / "multiplayer-client-ready.json").is_file()):
                            host.require_memory(1)
                            if observe_witnesses(witnesses, actors, outputs, receipt, control, artifacts):
                                stop_at = now
                            else:
                                launch(ACTORS[1])
                        states = {actor: read_status(folder).get("status") for actor, folder in outputs.items()}
                        failed = any(status == "FAIL" for status in states.values()) or any(
                            process.poll() is not None and (process.returncode != 0 or states[actor] != "PASS")
                            for actor, process in actors.items())
                        if (failed or now >= end or observe_witnesses(witnesses, actors, outputs, receipt, control, artifacts)
                                or (source / ".testlab-host" / ("stop-" + run + ".json")).exists()):
                            stop_at = now if stop_at is None else stop_at
                        # Before dispatch there is no native business to stop.
                        if stop_at is None or control.dispatched:
                            control.tick(stop=stop_at is not None)
                        if control.native_failure is not None:
                            receipt["nativeFailure"] = control.native_failure
                            stop_at = now if stop_at is None else stop_at
                        if control.recovered or (stop_at is not None and (not control.dispatched or now - stop_at >= 75)):
                            if "inputIsolation" in receipt:
                                raise RuntimeError("Private desktop observation ended before the multiplayer run was verified")
                            failure = control.native_failure
                            if failure is not None:
                                raise RuntimeError("Native multiplayer " + failure["outcome"] + ": " + str(failure["failure"]))
                            raise RuntimeError("Stopped multiplayer case; original Linux recovery is preserved separately")
                        if stop_at is None and len(actors) == 2 and all(process.poll() is not None for process in actors.values()):
                            require(all(process.returncode == 0 for process in actors.values()) and control.business is not None,
                                    "One of the real Forge clients failed")
                            for actor, folder in outputs.items():
                                verify_client(folder, actor, run, control.business, artifacts, args.case)
                            response, native = server.completion(control.business)
                            receipt.update(status="PASS", businessRunId=control.business, serverCompletion=response,
                                           nativeSHA256=native["sha256"])
                            break
                        time.sleep(0.25)
                    else:
                        raise RuntimeError("Multiplayer deadline expired before exact native actor cleanup")
    except (OSError, ValueError, RuntimeError, KeyError, subprocess.SubprocessError) as failure:
        receipt.update(status="FAIL", failure=str(failure))
    finally:
        lease_released = not (source / ".testlab-host/lease.json").exists() and not host.recovery_pending(item)
        receipt["cleanup"]["windowsLeaseReleased"] = lease_released
        if not lease_released and receipt["status"] == "PASS":
            receipt.update(status="FAIL", nativeOutcome="PASS", failure="Registered Windows client still has pending cleanup")
        receipt["finishedAt"] = host.stamp()
        host.write(root / "report.json", receipt)
        print(json.dumps(receipt, indent=2))
    return 0 if receipt["status"] == "PASS" else 2


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("prepare", "stage", "doctor", "run"))
    parser.add_argument("--case", choices=(CASE, HELD_CASE), default=CASE)
    parser.add_argument("--run-id", type=UUID, required=True)
    parser.add_argument("--bundle", type=Path, required=True)
    parser.add_argument("--expected-testlab-sha", required=True)
    parser.add_argument("--guard", type=Path, required=True)
    parser.add_argument("--evidence", type=Path, required=True)
    parser.add_argument("--nbt", type=Path)
    parser.add_argument("--timeout", type=int, default=1500)
    parser.add_argument("--local-only", action="store_true")
    parser.add_argument("--execute", action="store_true")
    args = parser.parse_args()
    try:
        if args.action == "prepare":
            require(args.nbt and args.nbt.is_file(), "Prepare requires the approved archived NBT module")
            prepare(args)
            return 0
        if args.action == "stage":
            stage_profiles(args)
            return 0
        if args.action == "doctor":
            print(json.dumps(doctor(args, not args.local_only)[-1], indent=2))
            return 0
        require(args.execute and not args.local_only, "Both hosts require explicit execution")
        return run_game(args)
    except (OSError, ValueError, KeyError, RuntimeError, subprocess.SubprocessError) as error:
        print(json.dumps({"status": "BLOCKED", "runId": str(args.run_id), "error": str(error)}, indent=2))
        return 2


if __name__ == "__main__":
    sys.exit(main())
