"""Verify online restores and recover only owned offline multiplayer player data."""

from copy import deepcopy
from io import BytesIO
import os
import shutil
import time
from uuid import UUID

import host
from nbt import MalformedFileError, NBTFile, TAG_Double, TAG_Float, TAG_Int, TAG_List


MARKER = "GTSWN_Multiplayer_Backup_v1"
PLAYER_FIELDS = ("Inventory", "SelectedItemSlot", "Dimension", "Pos", "Rotation")


def player_data(world, actor):
    if str(UUID(actor)) != actor:
        raise ValueError("Invalid offline actor UUID")
    return host.unredirected(world / "playerdata" / (actor + ".dat"))


def read_player(path):
    if not path.is_file() or path.stat().st_size > 8 * 1024**2:
        raise ValueError("Missing or excessively large exact player data")
    try:
        return NBTFile(str(path))
    except MalformedFileError as error:
        raise ValueError("Malformed exact native player data") from error


def marker(player):
    forge = player.get("ForgeData")
    persisted = forge.get("PlayerPersisted") if forge is not None else None
    return persisted, persisted.get(MARKER) if persisted is not None else None


def markers_clear(world, identities, required):
    for name, actor in identities.items():
        path = player_data(world, actor)
        if (required or path.is_file()) and marker(read_player(path))[1] is not None:
            raise ValueError(f"Previous exact test actor recovery remains pending for {name}")


def flush_players(server, world, identities, evidence, stage):
    started = time.time_ns()
    server.send("save-all")
    response = server.report("status", time.monotonic() + 12)
    if (not response or response.get("action") != "status" or response.get("accepted") is not True
            or response.get("snapshot", {}).get("state") != "IDLE"):
        raise ValueError("Could not prove vanilla player save before the native status barrier")
    host.write(evidence / ("multiplayer-player-save-" + stage + ".json"),
               {"commands": ["save-all", "miaotest gtswn status"], "response": response, "startedNs": started})
    for actor in identities.values():
        path = player_data(world, actor)
        if not path.is_file() or path.stat().st_mtime_ns < started:
            raise ValueError("One whitelisted player did not persist across the exact save barrier")


def capture_baselines(server, world, identities, evidence):
    flush_players(server, world, identities, evidence, "before")
    folder = evidence / "original-player-baseline"
    folder.mkdir(exist_ok=False)
    hashes = {}
    for name, actor in identities.items():
        path = player_data(world, actor)
        initial = read_player(path)
        if marker(initial)[1] is not None or any(key not in initial for key in PLAYER_FIELDS):
            raise ValueError(f"Cannot capture exact pre-scenario inventory and location for {name}")
        backup = folder / path.name
        shutil.copy2(path, backup)
        if host.sha(backup) != host.sha(path):
            raise ValueError("Whitelisted player baseline changed during capture")
        hashes[name] = {"uuid": actor, "sha256": host.sha(backup)}
    host.write(folder / "index.json", hashes)


def binary(tag):
    output = BytesIO()
    tag._render_buffer(output)
    return output.getvalue()


def vector(tag_type, values):
    result = TAG_List(type=tag_type)
    result.tags = [tag_type(value) for value in values]
    return result


def target_tags(saved, expected_run):
    if saved is None or saved["Run"].value != expected_run or saved["Sneaking"].value:
        raise ValueError("The exact owned backup or representable original sneaking state is missing")
    return {
        "Inventory": deepcopy(saved["Inventory"]),
        "SelectedItemSlot": TAG_Int(saved["Selected"].value),
        "Dimension": TAG_Int(saved["Dimension"].value),
        "Pos": vector(TAG_Double, [saved[key].value for key in ("X", "Y", "Z")]),
        "Rotation": vector(TAG_Float, [saved[key].value for key in ("Yaw", "Pitch")]),
    }


def conforms(player, expected):
    return marker(player)[1] is None and all(binary(player[key]) == binary(value) for key, value in expected.items())


def unchanged_from_baseline(player, evidence, actor, name):
    folder = evidence / "original-player-baseline"
    index = folder / "index.json"
    if not index.is_file():
        return False
    baseline = host.read(index)[name]
    original = host.unredirected(folder / (actor + ".dat"))
    if baseline["uuid"] != actor or not original.is_file() or host.sha(original) != baseline["sha256"]:
        raise ValueError("Pre-scenario player baseline is not bound to the exact actor and contents")
    before = read_player(original)
    return conforms(player, {key: before[key] for key in PLAYER_FIELDS})


def restore_player(path, backup, expected_run):
    old = path.read_bytes()
    player = read_player(path)
    persisted, saved = marker(player)
    original = target_tags(saved, expected_run)
    for key, value in original.items():
        player[key] = value
    del persisted[MARKER]
    backup.parent.mkdir(parents=True, exist_ok=True)
    if backup.exists():
        if backup.read_bytes() != old:
            raise ValueError("The prior exact player-data backup was replaced")
    else:
        with backup.open("xb") as stream:
            stream.write(old)
    temporary = path.with_name("." + path.name + ".multiplayer-restore")
    if not temporary.exists():
        player.write_file(filename=str(temporary))
    if not conforms(read_player(temporary), original) or path.read_bytes() != old:
        raise ValueError("Offline native player-data restoration was not verified")
    os.replace(temporary, path)
    return {"method": "offline exact persisted ForgeData/PlayerPersisted backup", "backupSHA256": host.sha(backup),
            "restoredSHA256": host.sha(path), "slotsAndPositionVerified": True}


def restored_by_native(report, case, business, identities):
    if report.get("runId") != business or report.get("selection") != case:
        raise ValueError("The dedicated report belongs to a different scenario")
    rows = [row for row in report["results"] if row["id"] == case]
    if len(rows) != 1:
        raise ValueError("Missing exact native multiplayer result")
    events = [row for row in rows[0]["events"] if row.get("type") == "real_actor_restored"]
    return {
        actor for actor in identities.values()
        if sum(event.get("runId") == business and ("actor=" + actor + " ") in event.get("detail", "")
               for event in events) == 1
    }


def recover_world(world, evidence, host_run, business, case, identities, native):
    world, evidence = host.unredirected(world), host.unredirected(evidence)
    if world.name != "MiaoHost-" + host_run or str(UUID(business)) != business:
        raise ValueError("Only the host-owned run world may be recovered")
    restored = restored_by_native(native, case, business, identities) if native else set()
    proof = {}
    for name, actor in identities.items():
        path = player_data(world, actor)
        backup = evidence / "original-playerdata" / path.name
        player = read_player(path)
        pending = marker(player)[1]
        if actor in restored and pending is None:
            proof[name] = {"uuid": actor, "method": "native online actor restore", "restoredSHA256": host.sha(path)}
        elif pending is not None and pending["Run"].value == business:
            proof[name] = {"uuid": actor, **restore_player(path, backup, business)}
        elif pending is None and backup.is_file() and conforms(
                player, target_tags(marker(read_player(backup))[1], business)):
            proof[name] = {"uuid": actor, "method": "readback of previous exact offline restore",
                           "backupSHA256": host.sha(backup), "restoredSHA256": host.sha(path)}
        elif pending is None and unchanged_from_baseline(player, evidence, actor, name):
            proof[name] = {"uuid": actor, "method": "unchanged inventory and location relative to saved pre-run baseline",
                           "unchangedSHA256": host.sha(path)}
        else:
            raise ValueError(f"No online restoration event or exact offline checkpoint for {name}")
    markers_clear(world, identities, True)
    final = evidence / "world-recovery-archive"
    if final.exists():
        raise ValueError("The exact recovery archive already exists")
    world.rename(final)
    host.write(evidence / "multiplayer-offline-recovery.json",
               {"hostRunId": host_run, "businessRunId": business, "actors": proof,
                "archive": str(final), "sameWorldRestoreVerified": not world.exists() and final.is_dir()})
    return proof
