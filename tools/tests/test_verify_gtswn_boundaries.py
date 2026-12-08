#!/usr/bin/env python3
from __future__ import annotations
from pathlib import Path
import sys, tempfile, unittest
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import verify_gtswn_boundaries as v

def _mk(root: Path, c1="1.0.3", c2="1.0.3"):
    (root / "gradle.properties").write_text("RELEASE_VERSION = 2.1.93\nmodId = gtswn\n", encoding="utf-8")
    (root / "dependencies.gradle").write_text(f'def c = project.findProperty("miaokatzeCoreVersion") ?: "{c1}"\n', encoding="utf-8")
    m = root / "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java"
    m.parent.mkdir(parents=True, exist_ok=True)
    m.write_text(f'@Mod(dependencies = "required-after:miaokatzecore@[{c2},)")\n', encoding="utf-8")
    for rel in v.REQUIRED_LEGAL_FILES:
        p = root / rel; p.parent.mkdir(parents=True, exist_ok=True); p.write_text("ok\n", encoding="utf-8")

class Tests(unittest.TestCase):
    def test_ok(self):
        with tempfile.TemporaryDirectory() as td:
            _mk(Path(td)); self.assertEqual(v.verify_gtswn_repo(Path(td)), [])
    def test_drift(self):
        with tempfile.TemporaryDirectory() as td:
            _mk(Path(td), "1.0.4", "1.0.3"); self.assertIn("mod_annotation.core_version_drift", {f.rule for f in v.verify_gtswn_repo(Path(td))})
    def test_legal(self):
        with tempfile.TemporaryDirectory() as td:
            _mk(Path(td)); (Path(td) / "NOTICE.md").unlink(); self.assertIn("legal.missing_file", {f.rule for f in v.verify_gtswn_repo(Path(td))})

if __name__ == "__main__":
    unittest.main()
