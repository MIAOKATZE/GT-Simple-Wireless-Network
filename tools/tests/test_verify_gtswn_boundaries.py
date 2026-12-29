#!/usr/bin/env python3
"""Unit tests for tools/verify_gtswn_boundaries.py."""
from __future__ import annotations

from contextlib import redirect_stderr, redirect_stdout
import io
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import verify_gtswn_boundaries as v  # noqa: E402


def _mk(root: Path, c1: str = "1.0.3", c2: str = "1.0.3") -> None:
    (root / "gradle.properties").write_text("RELEASE_VERSION = 2.1.93\nmodId = gtswn\n", encoding="utf-8")
    (root / "dependencies.gradle").write_text(f'def c = project.findProperty("miaokatzeCoreVersion") ?: "{c1}"\n', encoding="utf-8")
    (root / "README.md").write_text(f"# GTSWN\nRequires MIAOKATZE-Core {c1}\n", encoding="utf-8")
    m = root / "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java"
    m.parent.mkdir(parents=True, exist_ok=True)
    m.write_text(
        f'@Mod(dependencies = "required-before:gregtech;required-after:appliedenergistics2;required-after:miaokatzecore@[{c2},);after:betterquesting;after:Baubles")\n'
        "public class GTSimpleWirelessNetwork {\n"
        "    public void serverStopped(FMLServerStoppedEvent event) {\n"
        "        CoverUiRedirectQueue.clear();\n"
        "        PacketRequestQuantumInfo.clear();\n"
        "        QuantumSecurityFeedback.clear();\n"
        "        NativeAssemblyIdentityIndex.clear();\n"
        "    }\n"
        "}\n",
        encoding="utf-8",
    )
    for rel in v.REQUIRED_LEGAL_FILES:
        p = root / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text("ok\n", encoding="utf-8")


def _run_main(argv: list[str]) -> tuple[int, str, str]:
    out = io.StringIO()
    err = io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        rc = v.main(argv)
    return rc, out.getvalue(), err.getvalue()


class Tests(unittest.TestCase):
    def test_dependency_order_must_be_in_mod_annotation(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            mod = root / "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java"
            source = mod.read_text(encoding="utf-8")
            for token in ("", "required-before:gregtech-extra", "required-before:gregtech@[5,)"):
                with self.subTest(token=token):
                    changed = source.replace("required-before:gregtech", token)
                    mod.write_text('/* @Mod(dependencies = "required-before:gregtech") */\n'
                                   + changed + '\n// required-before:gregtech\n', encoding="utf-8")
                    rules = {f.rule for f in v.verify_gtswn_repo(root)}
                    self.assertEqual("mod_annotation.missing_gregtech_order" in rules, "@" not in token)

    def test_optional_integrations_are_order_only(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            mod = root / "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java"
            source = mod.read_text(encoding="utf-8")
            for name in ("betterquesting", "Baubles"):
                for replacement in ("", "required-after:" + name, "after:" + name + ";required-after:" + name):
                    with self.subTest(name=name, replacement=replacement):
                        mod.write_text(source.replace("after:" + name, replacement), encoding="utf-8")
                        self.assertIn("mod_annotation.optional_order", {f.rule for f in v.verify_gtswn_repo(root)})

    def test_no_optional_driver_or_hidden_probe_in_production(self):
        with tempfile.TemporaryDirectory() as td:
            repo = Path(td)
            _mk(repo)
            source = repo / "src/main/java/com/miaokatze/gtswn/client/DeviceNameSearch.java"
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_text('class TestCoin { /* DebugTestGate */ String probe = "safety"; }', encoding="utf-8")
            self.assertEqual(v.verify_gtswn_repo(repo), [])
            for value in ('DebugTestGate.probesActive()', 'Class.forName("mod.testworld.Driver")',
                          '"enableAgentTestHarness"', 'SlotDiagnostics.observe(a, b)', 'BusinessDiagnostics.eu()'):
                source.write_text(value, encoding="utf-8")
                self.assertIn("production.test_hook", {f.rule for f in v.verify_gtswn_repo(repo)})
            (repo / "build.gradle.kts").write_text('testImplementation("core:testlab-dev")', encoding="utf-8")
            self.assertIn("production.test_dependency", {f.rule for f in v.verify_gtswn_repo(repo)})

    def test_ok(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            _mk(Path(td))
            self.assertEqual(v.verify_gtswn_repo(Path(td)), [])

    def test_drift(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            _mk(Path(td), "1.0.4", "1.0.3")
            self.assertIn("mod_annotation.core_version_drift", {f.rule for f in v.verify_gtswn_repo(Path(td))})

    def test_legal(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            _mk(Path(td))
            (Path(td) / "NOTICE.md").unlink()
            self.assertIn("legal.missing_file", {f.rule for f in v.verify_gtswn_repo(Path(td))})

    def test_missing_dependencies_gradle(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            (root / "dependencies.gradle").unlink()
            self.assertIn("deps.missing_file", {f.rule for f in v.verify_gtswn_repo(root)})

    def test_missing_core_default_in_dependencies(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            (root / "dependencies.gradle").write_text("dependencies {}\n", encoding="utf-8")
            self.assertIn("deps.missing_core_default", {f.rule for f in v.verify_gtswn_repo(root)})

    def test_missing_mod_java(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            (root / "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java").unlink()
            self.assertIn("mod_annotation.missing_mod_file", {f.rule for f in v.verify_gtswn_repo(root)})

    def test_missing_core_dep_in_mod_annotation(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            (root / "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java").write_text(
                '@Mod(dependencies = "required-before:gregtech;")\n',
                encoding="utf-8",
            )
            self.assertIn("mod_annotation.missing_core_dep", {f.rule for f in v.verify_gtswn_repo(root)})

    def test_with_mod_lint_missing_tools_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            repo = Path(td) / "standalone"
            repo.mkdir()
            _mk(repo)
            rc, out, err = _run_main(["--repo", str(repo)])
            self.assertEqual(rc, 0)
            self.assertIn("GTSWN_BOUNDARIES_OK", out)
            self.assertEqual(err, "")
            with mock.patch.object(v, "_find_codegt_tools", return_value=None):
                rc, out, err = _run_main(["--repo", str(repo), "--with-mod-lint"])
            self.assertEqual(rc, 2)
            self.assertNotIn("GTSWN_BOUNDARIES_OK", out)
            self.assertIn("[ERROR]", err)
            self.assertIn("mod_lint.py", err)

    def test_with_mod_lint_missing_player_copy_lint_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            tools = root / "tools"
            tools.mkdir()
            (tools / "mod_lint.py").write_text("import sys; sys.exit(0)\n", encoding="utf-8")
            repo = root / "gtswn"
            repo.mkdir()
            _mk(repo)
            bq = repo / "src/main/resources/assets/gtswn/bqquests/Quests/q1.json"
            bq.parent.mkdir(parents=True, exist_ok=True)
            bq.write_text("{}\n", encoding="utf-8")
            rc, out, err = _run_main(["--repo", str(repo), "--with-mod-lint"])
            self.assertEqual(rc, 2)
            self.assertNotIn("GTSWN_BOUNDARIES_OK", out)
            self.assertIn("[ERROR]", err)
            self.assertIn("player_copy_lint.py", err)

    def test_with_mod_lint_propagates_mod_lint_nonzero(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            tools = root / "tools"
            tools.mkdir()
            (tools / "mod_lint.py").write_text("import sys; sys.exit(3)\n", encoding="utf-8")
            repo = root / "gtswn"
            repo.mkdir()
            _mk(repo)
            rc, out, _ = _run_main(["--repo", str(repo), "--with-mod-lint"])
            self.assertEqual(rc, 3)
            self.assertNotIn("GTSWN_BOUNDARIES_OK", out)

    def test_with_mod_lint_propagates_player_copy_lint_nonzero(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            tools = root / "tools"
            tools.mkdir()
            (tools / "mod_lint.py").write_text("import sys; sys.exit(0)\n", encoding="utf-8")
            (tools / "player_copy_lint.py").write_text("import sys; sys.exit(4)\n", encoding="utf-8")
            repo = root / "gtswn"
            repo.mkdir()
            _mk(repo)
            bq = repo / "src/main/resources/assets/gtswn/bqquests/Quests/q1.json"
            bq.parent.mkdir(parents=True, exist_ok=True)
            bq.write_text("{}\n", encoding="utf-8")
            rc, out, _ = _run_main(["--repo", str(repo), "--with-mod-lint"])
            self.assertEqual(rc, 4)
            self.assertNotIn("GTSWN_BOUNDARIES_OK", out)

    def test_with_mod_lint_passes_all_green(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            tools = root / "tools"
            tools.mkdir()
            log = root / "copy_lint_calls.txt"
            (tools / "mod_lint.py").write_text("import sys; sys.exit(0)\n", encoding="utf-8")
            (tools / "player_copy_lint.py").write_text(
                "import pathlib, sys\n"
                f"with pathlib.Path({str(log)!r}).open('a', encoding='utf-8') as f:\n"
                "    f.write(' '.join(sys.argv[1:]) + '\\n')\n"
                "sys.exit(0)\n",
                encoding="utf-8",
            )
            repo = root / "gtswn"
            repo.mkdir()
            _mk(repo)
            bq = repo / "src/main/resources/assets/gtswn/bqquests/Quests/SubChapter/q1.json"
            bq.parent.mkdir(parents=True, exist_ok=True)
            bq.write_text("{}\n", encoding="utf-8")
            ql = repo / "src/main/resources/assets/gtswn/bqquests/QuestLines/LineA/QuestLine.json"
            ql.parent.mkdir(parents=True, exist_ok=True)
            ql.write_text("{}\n", encoding="utf-8")
            tt = repo / "src/main/resources/assets/gtswn/tooltip/authored_en_US.json"
            tt.parent.mkdir(parents=True, exist_ok=True)
            tt.write_text("{}\n", encoding="utf-8")
            rc, out, err = _run_main(["--repo", str(repo), "--with-mod-lint"])
            self.assertEqual(rc, 0)
            self.assertIn("GTSWN_BOUNDARIES_OK", out)
            self.assertEqual(err, "")
            calls = log.read_text(encoding="utf-8").splitlines()
            self.assertEqual(len(calls), 2)
            self.assertIn("--carrier bq", calls[0])
            self.assertIn("q1.json", calls[0])
            self.assertIn("QuestLine.json", calls[0])
            self.assertIn("--carrier ui", calls[1])
            self.assertIn("authored_en_US.json", calls[1])

    def test_with_mod_lint_fails_when_player_copy_lint_missing_for_questline_only(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            tools = root / "tools"
            tools.mkdir()
            (tools / "mod_lint.py").write_text("import sys; sys.exit(0)\n", encoding="utf-8")
            repo = root / "gtswn"
            repo.mkdir()
            _mk(repo)
            ql = repo / "src/main/resources/assets/gtswn/bqquests/QuestLines/LineA/QuestLine.json"
            ql.parent.mkdir(parents=True, exist_ok=True)
            ql.write_text("{}\n", encoding="utf-8")
            rc, out, err = _run_main(["--repo", str(repo), "--with-mod-lint"])
            self.assertEqual(rc, 2)
            self.assertNotIn("GTSWN_BOUNDARIES_OK", out)
            self.assertIn("player_copy_lint.py", err)

    def test_with_mod_lint_fails_when_player_copy_lint_missing_for_tooltip_only(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            tools = root / "tools"
            tools.mkdir()
            (tools / "mod_lint.py").write_text("import sys; sys.exit(0)\n", encoding="utf-8")
            repo = root / "gtswn"
            repo.mkdir()
            _mk(repo)
            tt = repo / "src/main/resources/assets/gtswn/tooltip/authored_zh_CN.json"
            tt.parent.mkdir(parents=True, exist_ok=True)
            tt.write_text("{}\n", encoding="utf-8")
            rc, out, err = _run_main(["--repo", str(repo), "--with-mod-lint"])
            self.assertEqual(rc, 2)
            self.assertNotIn("GTSWN_BOUNDARIES_OK", out)
            self.assertIn("player_copy_lint.py", err)

    def test_with_mod_lint_propagates_tooltip_copy_lint_nonzero(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            tools = root / "tools"
            tools.mkdir()
            (tools / "mod_lint.py").write_text("import sys; sys.exit(0)\n", encoding="utf-8")
            (tools / "player_copy_lint.py").write_text("import sys; sys.exit(7)\n", encoding="utf-8")
            repo = root / "gtswn"
            repo.mkdir()
            _mk(repo)
            tt = repo / "src/main/resources/assets/gtswn/tooltip/authored_en_US.json"
            tt.parent.mkdir(parents=True, exist_ok=True)
            tt.write_text("{}\n", encoding="utf-8")
            rc, out, _ = _run_main(["--repo", str(repo), "--with-mod-lint"])
            self.assertEqual(rc, 7)
            self.assertNotIn("GTSWN_BOUNDARIES_OK", out)

    def test_reflection_whitelist_allows_listed_and_comments(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            allowed = root / "src/main/java/com/miaokatze/gtswn/common/device/DeviceSpecialPowerProvider.java"
            allowed.parent.mkdir(parents=True, exist_ok=True)
            allowed.write_text(
                "class DeviceSpecialPowerProvider {\n"
                "    void probe() throws Exception {\n"
                '        Class<?> c = Class.forName("foo.Bar");\n'
                '        c.getDeclaredField("x").setAccessible(true);\n'
                "    }\n"
                "}\n",
                encoding="utf-8",
            )
            comment_only = root / "src/main/java/com/miaokatze/gtswn/common/CleanHelper.java"
            comment_only.parent.mkdir(parents=True, exist_ok=True)
            comment_only.write_text(
                "class CleanHelper {\n"
                "    // Avoid Class.forName(\"x\") and setAccessible(true)\n"
                "    /* getDeclaredMethod(\"y\") */\n"
                "}\n",
                encoding="utf-8",
            )
            self.assertEqual(v.verify_gtswn_repo(root), [])

    def test_reflection_whitelist_rejects_unlisted_file(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            bad = root / "src/main/java/com/miaokatze/gtswn/common/LegacyHack.java"
            bad.parent.mkdir(parents=True, exist_ok=True)
            bad.write_text(
                "class LegacyHack {\n"
                '    void hack(Class<?> c) throws Exception { c.getDeclaredMethod("secret"); }\n'
                "}\n",
                encoding="utf-8",
            )
            findings = v.verify_gtswn_repo(root)
            self.assertIn("reflection.unlisted_file", {f.rule for f in findings})
            self.assertIn("src/main/java/com/miaokatze/gtswn/common/LegacyHack.java", {f.path for f in findings})

    def test_c2s_packet_guard_passes_with_readable_bytes_or_container(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            pkt_bounds = root / "src/main/java/com/miaokatze/gtswn/network/PacketDeviceLinkAction.java"
            pkt_bounds.parent.mkdir(parents=True, exist_ok=True)
            pkt_bounds.write_text(
                "class PacketDeviceLinkAction {\n"
                "    public void fromBytes(ByteBuf buf) { if (buf.readableBytes() < 4) return; }\n"
                "}\n",
                encoding="utf-8",
            )
            pkt_container = root / "src/main/java/com/miaokatze/gtswn/network/PacketSetQuantumNetworkColor.java"
            pkt_container.write_text(
                "class PacketSetQuantumNetworkColor {\n"
                "    void handle(EntityPlayerMP p) { if (!(p.openContainer instanceof ContainerTerminal)) return; }\n"
                "}\n",
                encoding="utf-8",
            )
            self.assertEqual(v.verify_gtswn_repo(root), [])

    def test_c2s_packet_guard_rejects_unguarded_packet(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            pkt = root / "src/main/java/com/miaokatze/gtswn/network/PacketRequestWirelessEU.java"
            pkt.parent.mkdir(parents=True, exist_ok=True)
            pkt.write_text(
                "class PacketRequestWirelessEU {\n"
                "    // TODO: check buf.readableBytes() someday\n"
                "    public void fromBytes(ByteBuf buf) { buf.readInt(); }\n"
                "}\n",
                encoding="utf-8",
            )
            findings = v.verify_gtswn_repo(root)
            self.assertIn("network.c2s_missing_guard", {f.rule for f in findings})
            self.assertIn(
                "src/main/java/com/miaokatze/gtswn/network/PacketRequestWirelessEU.java",
                {f.path for f in findings},
            )

    def test_server_stopped_missing_hook_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            mod = root / "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java"
            mod.write_text(
                '@Mod(dependencies = "required-before:gregtech;required-after:appliedenergistics2;required-after:miaokatzecore@[1.0.3,)")\n'
                "public class GTSimpleWirelessNetwork {}\n",
                encoding="utf-8",
            )
            self.assertIn("lifecycle.missing_server_stopped", {f.rule for f in v.verify_gtswn_repo(root)})

    def test_server_stopped_missing_cleanup_fails(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            _mk(root)
            mod = root / "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java"
            mod.write_text(
                '@Mod(dependencies = "required-before:gregtech;required-after:appliedenergistics2;required-after:miaokatzecore@[1.0.3,)")\n'
                "public class GTSimpleWirelessNetwork {\n"
                "    public void serverStopped(FMLServerStoppedEvent event) {\n"
                "        CoverUiRedirectQueue.clear();\n"
                "        PacketRequestQuantumInfo.clear();\n"
                "        QuantumSecurityFeedback.clear();\n"
                "    }\n"
                "}\n",
                encoding="utf-8",
            )
            findings = v.verify_gtswn_repo(root)
            self.assertIn("lifecycle.missing_server_stopped_cleanup", {f.rule for f in findings})
            self.assertTrue(any("NativeAssemblyIdentityIndex.clear()" in f.message for f in findings))


if __name__ == "__main__":
    unittest.main()
