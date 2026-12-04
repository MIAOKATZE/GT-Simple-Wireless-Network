"""Census stone and cobblestone at saved and live furnace-factory boundaries."""

import argparse
from collections import Counter, defaultdict
from contextlib import ExitStack, closing
from hashlib import file_digest
import json
from pathlib import Path
import sys


NBT_SHA256 = "0279ad091a509dc8ad2ee9bb1e15cd122b26ae634cf64395a9ad81d88dab14cb"
MATERIALS = {"minecraft:stone": "stone", "minecraft:cobblestone": "cobble"}
MATERIAL_NAMES = tuple(sorted(MATERIALS.values()))
CELL_BUCKETS = {"BlockDrive": "ae.drive.cell", "BlockChest": "ae.chest.cell"}
REGION_DIRECTORY = Path("GTSWN-TEST/region")


class MixedSaveTicks(ValueError):
    """The level and selected chunks describe different save ticks."""


def sha256(path):
    with path.open("rb") as stream:
        return file_digest(stream, "sha256").hexdigest()


def use_nbt_reader(path):
    path = path.resolve(strict=True)
    if sha256(path) != NBT_SHA256:
        raise ValueError("The pinned Anvil reader differs")
    sys.path.insert(0, str(path))


def value(tag, name, default=None):
    return tag[name].value if name in tag else default


def entries(tag, name):
    return tag[name].tags if name in tag else ()


def item_ids(level):
    ids = {}
    for row in level["FML"]["ItemData"]:
        name = value(row, "K")
        if name.startswith("\x02") and name[1:] in MATERIALS:
            ids[value(row, "V")] = MATERIALS[name[1:]]
    if set(ids.values()) != set(MATERIAL_NAMES):
        raise ValueError("The Forge item mapping does not contain stone and cobblestone")
    return ids


def tile_position(tile):
    return tuple(value(tile, axis) for axis in "xyz")


def site_name(position, bucket):
    return ",".join(map(str, position)) + ":" + bucket


def as_counts(counter):
    return {material: counter.get(material, 0) for material in MATERIAL_NAMES}


def delta(after, before):
    return {material: after.get(material, 0) - before.get(material, 0) for material in MATERIAL_NAMES}


def total(buckets):
    counts = Counter()
    for site in buckets.values():
        counts.update(site)
    return as_counts(counts)


def add_stack(counter, stack, ids, quantity):
    item_id = value(stack, "id")
    if item_id in ids and value(stack, "Damage", 0) == 0 and "tag" not in stack and quantity:
        if quantity < 0:
            raise ValueError(f"Negative item count for {ids[item_id]}: {quantity}")
        counter[ids[item_id]] += quantity


def add_items(counter, stacks, ids, count_field="Count"):
    for stack in stacks:
        add_stack(counter, stack, ids, value(stack, count_field, 0))


def add_cell(counter, cell_item, ids):
    if "tag" not in cell_item:
        return
    tag = cell_item["tag"]
    cell_total = 0
    for slot in range(value(tag, "it", 0)):
        stack = tag[f"#{slot}"]
        quantity = value(tag, f"@{slot}")
        if quantity is None or quantity != value(stack, "Cnt") or quantity <= 0:
            raise ValueError(f"Inconsistent AE2 cell item count at index {slot}")
        cell_total += quantity
        add_stack(counter, stack, ids, quantity)
    if cell_total != value(tag, "ic", 0):
        raise ValueError("AE2 cell entry counts do not sum to the stored item count")


def add_tile(tile, ids, materials, tile_counts, mismatched_interfaces):
    kind = value(tile, "id")
    tile_counts[kind] += 1
    if kind == "BlockDrive":
        cells = materials[CELL_BUCKETS[kind]]
        for cell_item in entries(tile, "inv"):
            add_cell(cells, cell_item, ids)
    elif kind == "BlockChest":
        cells = materials[CELL_BUCKETS[kind]]
        for item in entries(tile, "inv"):
            if item.name == "item0":
                add_items(materials["ae.chest.input"], (item,), ids)
            elif item.name == "item1":
                add_cell(cells, item, ids)
    elif kind == "BlockInterface":
        storage = materials["ae.interface.storage"]
        internal = Counter()
        add_items(storage, entries(tile, "storage"), ids)
        add_items(internal, entries(tile, "inv"), ids)
        if storage != internal:
            mismatched_interfaces.append({"xyz": tile_position(tile), "storage": dict(storage), "inv": dict(internal)})
        add_items(materials["ae.interface.waitingToSend"], entries(tile, "waitingToSend"), ids, "Cnt")
    elif kind in {"Hopper", "Chest"}:
        add_items(materials[f"minecraft.{kind.lower()}"], entries(tile, "Items"), ids)
    elif kind == "BaseMetaTileEntity":
        meta = value(tile, "mID")
        tile_counts[f"gt.{meta}"] += 1
        slots = entries(tile, "Inventory")
        if meta == 261:
            # MTEBasicMachine puts the LV furnace's single input in slot 5 and output in slot 6.
            for slot in slots:
                index = value(slot, "IntSlot", value(slot, "Slot"))
                role = {5: "input", 6: "output"}.get(index, "other_inventory")
                add_items(materials[f"gt.{meta}.{role}"], (slot,), ids)
        else:
            add_items(materials[f"gt.{meta}.inventory"], slots, ids)
        outputs = (tag for tag in tile.tags if tag.name.startswith("mOutputItem"))
        add_items(materials[f"gt.{meta}.pending"], outputs, ids)


def read_regions(root, region_directory, positions):
    from nbt.region import RegionFile

    files = {"level.dat": sha256(root / "level.dat")}
    readers = {}
    results = {}
    with ExitStack() as stack:
        for x, z in sorted(positions):
            coordinates = (x >> 5, z >> 5)
            if coordinates not in readers:
                rx, rz = coordinates
                path = root / region_directory / f"r.{rx}.{rz}.mca"
                files[path.relative_to(root).as_posix()] = sha256(path)
                stream = stack.enter_context(path.open("rb"))
                readers[coordinates] = stack.enter_context(closing(RegionFile(fileobj=stream)))
            chunk = readers[coordinates].get_nbt(x & 31, z & 31)["Level"]
            if (value(chunk, "xPos"), value(chunk, "zPos")) != (x, z):
                raise ValueError(f"Unexpected Anvil chunk at {(x, z)}")
            results[(x, z)] = chunk
    return files, results


def require_save_tick(world_tick, chunk_ticks):
    if set(chunk_ticks.values()) != {world_tick}:
        histogram = dict(Counter(chunk_ticks.values()))
        raise MixedSaveTicks(f"level.dat tick {world_tick}, chunk LastUpdate counts {histogram}")


def inspect(root, positions, *, region_directory=REGION_DIRECTORY):
    """Read the explicitly selected chunks of a stopped world at one save tick."""
    from nbt import nbt

    positions = tuple(positions)
    if not positions or len(set(positions)) != len(positions):
        raise ValueError("Specify at least one chunk and list each chunk once")
    if region_directory.is_absolute() or ".." in region_directory.parts:
        raise ValueError("The region directory must be relative to the world")
    level = nbt.NBTFile(str(root / "level.dat"))
    world_tick = level["Data"]["Time"].value
    ids = item_ids(level)
    files, chunks = read_regions(root, region_directory, positions)
    ticks = {f"{x},{z}": chunk["LastUpdate"].value for (x, z), chunk in chunks.items()}
    require_save_tick(world_tick, ticks)

    types = Counter()
    tiles = {}
    sites = {}
    cells = {}
    mismatched_interfaces = []
    for chunk in chunks.values():
        for tile in entries(chunk, "TileEntities"):
            position = tile_position(tile)
            if position in tiles:
                raise ValueError(f"Duplicate tile position {position}")
            kind = value(tile, "id")
            tiles[position] = kind
            material = defaultdict(Counter)
            add_tile(tile, ids, material, types, mismatched_interfaces)
            for bucket, counts in material.items():
                name = site_name(position, bucket)
                if bucket == CELL_BUCKETS.get(kind):
                    cells[name] = as_counts(counts)
                if counts:
                    sites[name] = as_counts(counts)
        for entity in entries(chunk, "Entities"):
            if value(entity, "id") == "Item":
                position = tuple(tag.value for tag in entries(entity, "Pos"))
                collected = Counter()
                add_items(collected, (entity["Item"],), ids)
                if collected:
                    key = site_name(position, "minecraft.dropped_item")
                    sites[key] = as_counts(Counter(sites.get(key, {})) + collected)

    return {
        "worldTick": world_tick,
        "chunkLastUpdate": ticks,
        "files": files,
        "tiles": {",".join(map(str, xyz)): kind for xyz, kind in sorted(tiles.items())},
        "tileCounts": dict(sorted(types.items())),
        "materialBySite": dict(sorted(sites.items())),
        "cellMaterialBySite": dict(sorted(cells.items())),
        "directTotal": total(sites),
        "interfaceAliasMismatches": mismatched_interfaces,
    }


def physical_delta(before, after):
    for capture in (before, after):
        if "chunkLastUpdate" in capture:
            require_save_tick(capture["worldTick"], capture["chunkLastUpdate"])
        if capture["directTotal"] != total(capture["materialBySite"]):
            raise ValueError("Physical totals disagree with their contributing sites")
        if capture.get("interfaceAliasMismatches"):
            raise ValueError("Physical ME interface storage aliases disagree")
    if before["worldTick"] > after["worldTick"]:
        raise ValueError("Physical material boundaries are out of order")

    old_sites = before["materialBySite"]
    new_sites = after["materialBySite"]
    difference = delta(after["directTotal"], before["directTotal"])
    changed = {}
    for key in sorted(old_sites.keys() | new_sites.keys()):
        change = delta(new_sites.get(key, {}), old_sites.get(key, {}))
        if any(change.values()):
            changed[key] = change
    net = sum(difference.values())
    return {"physicalDelta": difference, "netPhysicalDelta": net, "physicalDeltaBySite": changed,
            "physicalConserved": net == 0}


def compare(before, after, monitor):
    """Compare a physical delta and the monitor read at the second boundary."""
    boundary_fields = ("worldTick", "hostRun", "businessRun", "serverTick")
    if any(monitor.get(key) != after.get(key) for key in boundary_fields):
        raise ValueError("Monitor and physical inventory do not share one capture boundary")
    if "chunkLastUpdate" not in after and (not after.get("hostRun") or type(after.get("serverTick")) is not int):
        raise ValueError("A live capture boundary requires a host run and server tick")

    result = physical_delta(before, after)
    cell_sites = after["cellMaterialBySite"]
    material_sites = after["materialBySite"]
    if any(as_counts(counts) != as_counts(material_sites.get(key, {})) for key, counts in cell_sites.items()):
        raise ValueError("Physical cell counts disagree with their contributing sites")
    primary = set(monitor["primaryCellSites"])
    if not primary.issubset(cell_sites):
        raise ValueError("The monitor references an unobserved physical cell site")
    outside = cell_sites.keys() - primary
    direct_primary = total({key: cell_sites[key] for key in primary})
    direct_outside = total({key: cell_sites[key] for key in outside})
    cache_difference = delta(monitor["cached"], monitor["fresh"])
    fresh_difference = delta(monitor["fresh"], direct_primary)
    return dict(result, cachedMinusFresh=cache_difference, freshMinusDirectPrimary=fresh_difference,
                directPrimaryCells=direct_primary, directOutsideCells=direct_outside,
                cachedAgreesWithFresh=not any(cache_difference.values()),
                freshAgreesWithDirectPrimary=not any(fresh_difference.values()))


def parse_chunk(value):
    try:
        x, z = map(int, value.split(","))
    except ValueError as exc:
        raise argparse.ArgumentTypeError("Expected a chunk coordinate X,Z") from exc
    return x, z


def read_json(path):
    return json.loads(path.read_text(encoding="utf-8"))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    census = commands.add_parser("inspect", help="Read a stopped Anvil world")
    census.add_argument("--world", type=Path, required=True)
    census.add_argument("--nbt-reader", type=Path, required=True, help="Pinned restart-nbt-deps.zip")
    census.add_argument("--chunk", type=parse_chunk, action="append", required=True, metavar="X,Z",
                        help="Repeat for each chunk. Use --chunk=-1,0 for a negative first coordinate.")
    census.add_argument("--region-directory", type=Path, default=REGION_DIRECTORY,
                        help="World-relative region directory (default: GTSWN-TEST/region)")
    comparison = commands.add_parser("compare", help="Compare two JSON captures and their monitor")
    comparison.add_argument("--before", type=Path, required=True)
    comparison.add_argument("--after", type=Path, required=True)
    comparison.add_argument("--monitor", type=Path, help="Use this monitor JSON instead of an embedded monitor")
    for command in (census, comparison):
        command.add_argument("--output", type=Path, help="Write a new JSON file instead of standard output")
    args = parser.parse_args()

    if args.command == "inspect":
        use_nbt_reader(args.nbt_reader)
        result = inspect(args.world, args.chunk, region_directory=args.region_directory)
    else:
        before = read_json(args.before)
        after = read_json(args.after)
        monitor = read_json(args.monitor) if args.monitor else after.get("monitor")
        result = physical_delta(before, after) if monitor is None else compare(before, after, monitor)

    output = json.dumps(result, indent=2) + "\n"
    if args.output:
        with args.output.open("x", encoding="utf-8") as stream:
            stream.write(output)
    else:
        print(output, end="")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError) as exc:
        raise SystemExit(str(exc)) from exc
