"""Project the factory's two native fixture chunks into a fresh offline test directory."""

import argparse
from contextlib import closing
import json
from pathlib import Path
from shutil import copyfile
import sys


sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from material_reopen import (MixedSaveTicks, REGION_DIRECTORY, compare, inspect, item_ids, site_name, tile_position,
                             total, use_nbt_reader, value)


REGION = REGION_DIRECTORY / "r.0.-1.mca"
CHUNKS = ((0, -5), (1, -5))
NODES = ((15, 80, -75), (17, 80, -75))
HOPPERS = {(15, 79, -74): 5, (16, 79, -74): 5, (17, 79, -74): 2}
FURNACE = (16, 80, -75)
DRIVE = (14, 80, -75)
CHEST = (16, 79, -75)
CHANGED_HOPPER = (16, 79, -74)
TILES = {
    **dict.fromkeys(NODES, "BlockCableBus"),
    **dict.fromkeys(HOPPERS, "Hopper"),
    DRIVE: "BlockDrive",
    CHEST: "BlockChest",
    (15, 80, -74): "BlockInterface",
    (17, 79, -75): "BlockInterface",
    FURNACE: "BaseMetaTileEntity",
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def native_block(level, position):
    x, y, z = position
    section, = (entry for entry in level["Sections"] if value(entry, "Y") == y >> 4)
    offset = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15)
    block = section["Blocks"].value[offset] & 255
    if "Add" in section:
        block |= ((section["Add"].value[offset >> 1] >> (4 * (offset & 1))) & 15) << 8
    metadata = (section["Data"].value[offset >> 1] >> (4 * (offset & 1))) & 15
    return block, metadata


def project(source, destination, ids, *, extra_item=False, mixed_ticks=False):
    from nbt.region import RegionFile

    region = destination / REGION
    region.parent.mkdir(parents=True)
    copyfile(source / "level.dat", destination / "level.dat")
    devices = {}
    with (source / REGION).open("rb") as source_stream, region.open("x+b") as output_stream:
        with closing(RegionFile(fileobj=source_stream)) as original, closing(RegionFile(fileobj=output_stream)) as copy:
            for cx, cz in CHUNKS:
                chunk = original.get_nbt(cx & 31, cz & 31)
                level = chunk["Level"]
                level["TileEntities"].tags = [tile for tile in level["TileEntities"] if tile_position(tile) in TILES]
                level["Entities"].tags = []
                for tile in level["TileEntities"]:
                    position = tile_position(tile)
                    require(value(tile, "id") == TILES[position], f"Native role changed at {position}")
                    if position in HOPPERS:
                        block, metadata = native_block(level, position)
                        require(block == 154 and metadata & 7 == HOPPERS[position],
                                f"Native cross-chunk hopper direction changed at {position}")
                    if extra_item and position == CHANGED_HOPPER:
                        stack, = tile["Items"].tags
                        require(ids.get(value(stack, "id")) == "cobble" and value(stack, "Count") == 1,
                                "The mutation requires one original cobblestone in the selected hopper")
                        stack["Count"].value += 1
                    devices[position] = tile
                if mixed_ticks and cx == CHUNKS[-1][0]:
                    level["LastUpdate"].value -= 1
                copy.write_chunk(cx & 31, cz & 31, chunk)

    require(devices.keys() == TILES.keys(), "The projection lacks a fixture device")
    centers = [devices[position]["extra:6"] for position in NODES]
    anchor_fields = ("anchorDim", "anchorX", "anchorY", "anchorZ", "anchorGeneration")
    anchors = [tuple(value(center, field) for field in anchor_fields) for center in centers]
    require(anchors[0] == anchors[1] and all(field is not None for field in anchors[0]) and bool(anchors[0][-1]),
            "The native quantum centers do not share a retained anchor")
    furnace = devices[FURNACE]
    progress = value(furnace, "mProgresstime")
    duration = value(furnace, "mMaxProgresstime")
    pending = furnace["mOutputItem0"]
    require(value(furnace, "mID") == 261 and 0 < progress < duration and value(pending, "Count") == 1
            and ids.get(value(pending, "id")) == "stone", "The LV furnace must contain one pending stone")
    return {"pairedQuantumAnchor": anchors[0], "furnaceProgress": [progress, duration], "pendingStone": 1,
            "hopperDirectionOrder": ["EAST", "EAST", "NORTH"]}


def run_fixture(source, output):
    from nbt import nbt

    source_files = inspect(source, CHUNKS)["files"]
    ids = item_ids(nbt.NBTFile(str(source / "level.dat")))
    output.mkdir()
    facts = project(source, output / "control", ids)
    project(source, output / "physical-delta", ids, extra_item=True)
    project(source, output / "mixed-save-ticks", ids, mixed_ticks=True)

    control = inspect(output / "control", CHUNKS)
    physical = inspect(output / "physical-delta", CHUNKS)
    cells = control["cellMaterialBySite"]
    contents = total(cells)
    monitor = {"worldTick": control["worldTick"], "primaryCellSites": list(cells),
               "cached": contents, "fresh": contents}
    nominal = compare(control, control, monitor)
    require(nominal["physicalConserved"] and not nominal["physicalDeltaBySite"]
            and nominal["cachedAgreesWithFresh"] and nominal["freshAgreesWithDirectPrimary"],
            "The control captures must agree at every site")
    pending_site = site_name(FURNACE, "gt.261.pending")
    require(control["materialBySite"][pending_site] == {"cobble": 0, "stone": 1},
            "The census must account for the pending furnace output")

    cached = dict(contents, stone=contents["stone"] + 1)
    cache_only = compare(control, control, dict(monitor, cached=cached))
    require(cache_only["physicalConserved"] and cache_only["cachedMinusFresh"] == {"cobble": 0, "stone": 1}
            and cache_only["freshAgreesWithDirectPrimary"], "The cache error must be isolated")

    one_item = compare(control, physical, monitor)
    hopper = site_name(CHANGED_HOPPER, "minecraft.hopper")
    require(one_item["netPhysicalDelta"] == 1 and one_item["physicalDeltaBySite"] == {hopper: {"cobble": 1, "stone": 0}}
            and one_item["cachedAgreesWithFresh"] and one_item["freshAgreesWithDirectPrimary"],
            "The extra item must be localized to its hopper")

    drive = site_name(DRIVE, "ae.drive.cell")
    chest = site_name(CHEST, "ae.chest.cell")
    visible = dict(monitor, primaryCellSites=[drive], cached=cells[drive], fresh=cells[drive])
    isolated = compare(control, control, visible)
    require(isolated["physicalConserved"] and isolated["directOutsideCells"] == cells[chest]
            and cells[chest]["stone"] > 0 and isolated["freshAgreesWithDirectPrimary"],
            "The isolated chest's stock must remain physically accounted for")

    try:
        inspect(output / "mixed-save-ticks", CHUNKS)
    except MixedSaveTicks as exc:
        mixed_ticks = str(exc)
    else:
        raise ValueError("The mixed-tick save was accepted")
    require(source_files == inspect(source, CHUNKS)["files"], "The fixture source files changed")
    return {
        "scope": "Offline projection of native Anvil tile NBT using fixture monitor inputs",
        "sourceFiles": source_files,
        "fixture": facts,
        "controlAnvil": control,
        "control": nominal,
        "monitorOnlyDelta": cache_only,
        "onePhysicalItemDelta": one_item,
        "chestOutsidePrimary": isolated,
        "mixedSaveTicksRejected": mixed_ticks,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-world", type=Path, required=True,
                        help="Stopped factory world with the fixture layout")
    parser.add_argument("--nbt-reader", type=Path, required=True, help="Pinned restart-nbt-deps.zip")
    parser.add_argument("--output", type=Path, required=True, help="Fresh directory for the projections and receipt")
    args = parser.parse_args()
    use_nbt_reader(args.nbt_reader)
    receipt = run_fixture(args.source_world.resolve(strict=True), args.output)
    path = args.output / "receipt.json"
    path.write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
    print(path)


if __name__ == "__main__":
    main()
