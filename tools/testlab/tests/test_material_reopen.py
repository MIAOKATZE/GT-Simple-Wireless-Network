from copy import deepcopy
from pathlib import Path
import sys
import unittest


sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from material_reopen import MixedSaveTicks, compare, physical_delta, total


DRIVE = "14,80,-75:ae.drive.cell"
CHEST = "16,79,-75:ae.chest.cell"
HOPPER = "16,79,-74:minecraft.hopper"
INPUT = "16,80,-75:gt.261.input"
PENDING = "16,80,-75:gt.261.pending"
ZERO = {"cobble": 0, "stone": 0}


def boundary(tick, sites):
    return {"worldTick": tick, "chunkLastUpdate": {"0,-5": tick, "1,-5": tick},
            "materialBySite": sites, "cellMaterialBySite": {DRIVE: sites[DRIVE], CHEST: sites[CHEST]},
            "directTotal": total(sites)}


class MaterialReopenTest(unittest.TestCase):
    def setUp(self):
        self.sites = {
            DRIVE: {"cobble": 50, "stone": 5}, CHEST: {"cobble": 0, "stone": 93},
            HOPPER: {"cobble": 1, "stone": 0}, INPUT: {"cobble": 64, "stone": 0},
            PENDING: {"cobble": 0, "stone": 1},
        }
        self.saved = boundary(27973, self.sites)
        counts = total(self.saved["cellMaterialBySite"])
        self.monitor = {"worldTick": self.saved["worldTick"], "cached": counts, "fresh": counts,
                        "primaryCellSites": [DRIVE, CHEST]}

    def test_control_agrees_at_every_site(self):
        result = compare(self.saved, self.saved, self.monitor)
        self.assertEqual(result["physicalDelta"], ZERO)
        self.assertEqual(result["physicalDeltaBySite"], {})
        self.assertEqual(result["directOutsideCells"], ZERO)
        self.assertTrue(result["physicalConserved"])
        self.assertTrue(result["cachedAgreesWithFresh"])
        self.assertTrue(result["freshAgreesWithDirectPrimary"])

    def test_expected_cobblestone_to_stone_conversion_preserves_total(self):
        sites = deepcopy(self.sites)
        sites[INPUT]["cobble"] -= 1
        sites[PENDING]["stone"] += 1
        after = boundary(27974, sites)
        result = compare(self.saved, after, dict(self.monitor, worldTick=27974))
        self.assertTrue(result["physicalConserved"])
        self.assertEqual(result["physicalDelta"], {"cobble": -1, "stone": 1})
        self.assertEqual(result["physicalDeltaBySite"], {
            INPUT: {"cobble": -1, "stone": 0}, PENDING: {"cobble": 0, "stone": 1},
        })

    def test_isolated_cell_keeps_its_physical_contents(self):
        visible = self.sites[DRIVE]
        monitor = dict(self.monitor, primaryCellSites=[DRIVE], cached=visible, fresh=visible)
        result = compare(self.saved, self.saved, monitor)
        self.assertTrue(result["physicalConserved"])
        self.assertEqual(result["directPrimaryCells"], visible)
        self.assertEqual(result["directOutsideCells"], self.sites[CHEST])
        self.assertTrue(result["freshAgreesWithDirectPrimary"])

    def test_cache_difference_does_not_change_physical_inventory(self):
        monitor = dict(self.monitor, cached=dict(self.monitor["cached"], stone=99))
        result = compare(self.saved, self.saved, monitor)
        self.assertFalse(result["cachedAgreesWithFresh"])
        self.assertEqual(result["cachedMinusFresh"], {"cobble": 0, "stone": 1})
        self.assertTrue(result["freshAgreesWithDirectPrimary"])
        self.assertTrue(result["physicalConserved"])

    def test_fresh_enumeration_difference_is_independent_of_cache(self):
        readings = {"cobble": 50, "stone": 99}
        result = compare(self.saved, self.saved, dict(self.monitor, cached=readings, fresh=readings))
        self.assertTrue(result["cachedAgreesWithFresh"])
        self.assertFalse(result["freshAgreesWithDirectPrimary"])
        self.assertEqual(result["freshMinusDirectPrimary"], {"cobble": 0, "stone": 1})
        self.assertTrue(result["physicalConserved"])

    def test_extra_item_is_localized_with_agreeing_monitor(self):
        sites = deepcopy(self.sites)
        sites[HOPPER]["cobble"] += 1
        after = boundary(27974, sites)
        result = compare(self.saved, after, dict(self.monitor, worldTick=27974))
        self.assertFalse(result["physicalConserved"])
        self.assertEqual(result["netPhysicalDelta"], 1)
        self.assertEqual(result["physicalDeltaBySite"], {HOPPER: {"cobble": 1, "stone": 0}})
        self.assertTrue(result["cachedAgreesWithFresh"])
        self.assertTrue(result["freshAgreesWithDirectPrimary"])

    def test_rejects_mixed_save_in_imported_json(self):
        mixed = dict(self.saved, chunkLastUpdate={"0,-5": 27973, "1,-5": 27972})
        with self.assertRaisesRegex(MixedSaveTicks, "27972: 1"):
            physical_delta(self.saved, mixed)

    def test_rejects_later_monitor_world_tick(self):
        with self.assertRaisesRegex(ValueError, "share one capture boundary"):
            compare(self.saved, self.saved, dict(self.monitor, worldTick=27974))

    def test_live_capture_matches_host_business_and_server_tick(self):
        identity = {"hostRun": "host", "businessRun": "business", "serverTick": 700}
        live = dict(self.saved, **identity)
        del live["chunkLastUpdate"]
        monitor = dict(self.monitor, **identity)
        self.assertTrue(compare(self.saved, live, monitor)["physicalConserved"])
        for field, actual in (("hostRun", "other"), ("businessRun", "other"), ("serverTick", 701)):
            with self.subTest(field=field), self.assertRaisesRegex(ValueError, "share one capture boundary"):
                compare(self.saved, live, dict(monitor, **{field: actual}))

    def test_rejects_untagged_live_capture(self):
        live = dict(self.saved)
        del live["chunkLastUpdate"]
        with self.assertRaisesRegex(ValueError, "requires a host run and server tick"):
            compare(self.saved, live, self.monitor)

    def test_rejects_monitor_cell_missing_from_physical_census(self):
        monitor = dict(self.monitor, primaryCellSites=["17,80,-75:ae.drive.cell"])
        with self.assertRaisesRegex(ValueError, "unobserved physical cell site"):
            compare(self.saved, self.saved, monitor)


if __name__ == "__main__":
    unittest.main()
