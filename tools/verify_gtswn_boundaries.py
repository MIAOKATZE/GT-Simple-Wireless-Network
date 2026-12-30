#!/usr/bin/env python3
"""Executable boundary and copy-hygiene verifier for GT-Simple-Wireless-Network (GTSWN)."""
from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import subprocess
import sys

REQUIRED_LEGAL_FILES = (
    "LICENSE",
    "LICENSE-CC-BY-NC-ND.txt",
    "AGPL-ADDITIONAL-TERMS.md",
    "AGPL-ADDITIONAL-TERMS.zh-CN.md",
    "NOTICE.md",
    "NOTICE.zh-CN.md",
    "legal/asset-notice.md",
    "legal/asset-notice.zh-CN.md",
    "legal/asset-scope.json",
    "src/main/resources/assets/gtswn/textures/COPYRIGHT.txt",
    "src/main/resources/assets/baubles/textures/COPYRIGHT.txt",
)

ALLOWED_REFLECTION_FILES = frozenset(
    {
        "codegt/mui2/v7/modules/GtswnDynamoCrtTemplate.java",
        "com/miaokatze/gtswn/client/DeviceNameSearch.java",
        "com/miaokatze/gtswn/common/device/DeviceMachineTypes.java",
        "com/miaokatze/gtswn/common/device/DeviceSpecialPowerProvider.java",
    }
)

REFLECTION_CALL_RE = re.compile(
    r"\b(Class\.forName|getDeclaredField|getDeclaredMethod|setAccessible)\s*\("
)

GUARDED_C2S_PACKETS = (
    "src/main/java/com/miaokatze/gtswn/network/PacketUpdateNetworkInfoPanelConfig.java",
    "src/main/java/com/miaokatze/gtswn/network/PacketDeviceLinkAction.java",
    "src/main/java/com/miaokatze/gtswn/network/PacketRequestWirelessEU.java",
    "src/main/java/com/miaokatze/gtswn/network/PacketSetQuantumNetworkColor.java",
)

REQUIRED_SERVER_STOPPED_CLEARS = (
    "CoverUiRedirectQueue.clear()",
    "PacketRequestQuantumInfo.clear()",
    "QuantumSecurityFeedback.clear()",
    "NativeAssemblyIdentityIndex.clear()",
)

_JAVA_COMMENT_OR_STRING_RE = re.compile(
    r'"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|/\*[\s\S]*?\*/|//[^\n]*'
)


def _strip_java_comments(source: str) -> str:
    def _repl(match: re.Match[str]) -> str:
        token = match.group(0)
        if token.startswith("/"):
            return "\n" * token.count("\n")
        return token

    return _JAVA_COMMENT_OR_STRING_RE.sub(_repl, source)


def _extract_method_body(source: str, method_name: str) -> str | None:
    m = re.search(rf"\bvoid\s+{re.escape(method_name)}\s*\([^)]*\)\s*\{{", source)
    if not m:
        return None
    depth = 0
    i = m.end() - 1
    n = len(source)
    in_str = ""
    escaped = False
    while i < n:
        ch = source[i]
        if in_str:
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == in_str:
                in_str = ""
        else:
            if ch in ('"', "'"):
                in_str = ch
            elif ch == "{":
                depth += 1
            elif ch == "}":
                depth -= 1
                if depth == 0:
                    return source[m.end() : i]
        i += 1
    return None


_TEST_BRIDGE = re.compile(
    r"DebugTestGate|BusinessDiagnostics|SlotDiagnostics|testDimension(?:Enabled|Id)|"
    r"enableAgentTestHarness|\btestworld\b|testlab|/gtswn\s+test\b|\bprobeToken\b",
    re.IGNORECASE,
)


def _check_production_boundary(repo: Path, findings: list[GtswnFinding]) -> None:
    for path in (repo / "build.gradle.kts", repo / "dependencies.gradle", *sorted((repo / "gradle").glob("*.gradle*"))):
        if path.is_file() and _TEST_BRIDGE.search(_strip_java_comments(path.read_text(encoding="utf-8"))):
            findings.append(GtswnFinding("production.test_dependency", path.relative_to(repo).as_posix(),
                                         "Keep external test dependencies and variants out of Gradle"))
    java_root = repo / "src/main/java"
    if not java_root.is_dir():
        return
    for java_file in sorted(java_root.rglob("*.java")):
        rel_posix = java_file.relative_to(java_root).as_posix()
        code = _strip_java_comments(java_file.read_text(encoding="utf-8", errors="replace"))
        if _TEST_BRIDGE.search(code):
            findings.append(GtswnFinding("production.test_hook", f"src/main/java/{rel_posix}",
                                         "Move controlled test hooks to the independent suite"))
        if rel_posix in ALLOWED_REFLECTION_FILES:
            continue
        apis = sorted(set(REFLECTION_CALL_RE.findall(code)))
        if apis:
            findings.append(
                GtswnFinding(
                    "reflection.unlisted_file",
                    f"src/main/java/{rel_posix}",
                    f"Unlisted reflection usage ({', '.join(apis)}) outside ALLOWED_REFLECTION_FILES",
                )
            )


def _check_c2s_packet_guards(repo: Path, findings: list[GtswnFinding]) -> None:
    for rel in GUARDED_C2S_PACKETS:
        pkt = repo / rel
        if not pkt.is_file():
            continue
        code = _strip_java_comments(pkt.read_text(encoding="utf-8", errors="replace"))
        has_bounds = bool(re.search(r"\breadableBytes\s*\(", code))
        has_container = bool(re.search(r"\bopenContainer\s+instanceof\b", code))
        if not (has_bounds or has_container):
            findings.append(
                GtswnFinding(
                    "network.c2s_missing_guard",
                    rel,
                    "C2S packet missing readableBytes() bounds guard or openContainer validation",
                )
            )


def _check_server_stopped_cleanups(
    mod_src: str, mod_j_rel: str, findings: list[GtswnFinding]
) -> None:
    code = _strip_java_comments(mod_src)
    body = _extract_method_body(code, "serverStopped")
    if body is None:
        findings.append(
            GtswnFinding(
                "lifecycle.missing_server_stopped",
                mod_j_rel,
                "Missing serverStopped() lifecycle hook",
            )
        )
        return
    for call in REQUIRED_SERVER_STOPPED_CLEARS:
        target = call[:-2]
        if not re.search(rf"\b{re.escape(target)}\s*\(\s*\)", body):
            findings.append(
                GtswnFinding(
                    "lifecycle.missing_server_stopped_cleanup",
                    mod_j_rel,
                    f"serverStopped() missing {call}",
                )
            )


@dataclass(frozen=True)
class GtswnFinding:
    rule: str
    path: str
    message: str


def verify_gtswn_repo(repo: Path) -> list[GtswnFinding]:
    repo = repo.resolve()
    findings: list[GtswnFinding] = []
    props_f = repo / "gradle.properties"
    if not props_f.is_file():
        findings.append(GtswnFinding("gradle.missing_properties", "gradle.properties", "Missing gradle.properties"))
    else:
        props = props_f.read_text(encoding="utf-8", errors="replace")
        if not re.search(r"^\s*RELEASE_VERSION\s*=\s*\S+", props, re.MULTILINE):
            findings.append(GtswnFinding("gradle.missing_release_version", "gradle.properties", "RELEASE_VERSION missing"))
        if not re.search(r"^\s*modId\s*=\s*gtswn\b", props, re.MULTILINE):
            findings.append(GtswnFinding("gradle.wrong_mod_id", "gradle.properties", "modId must be gtswn"))
    deps_f = repo / "dependencies.gradle"
    core_ver = ""
    if not deps_f.is_file():
        findings.append(GtswnFinding("deps.missing_file", "dependencies.gradle", "Missing dependencies.gradle"))
    else:
        m = re.search(r'findProperty\("miaokatzeCoreVersion"\)\s*\?:\s*"([^"]+)"', deps_f.read_text(encoding="utf-8", errors="replace"))
        if not m:
            findings.append(GtswnFinding("deps.missing_core_default", "dependencies.gradle", "miaokatzeCoreVersion default missing"))
        else:
            core_ver = m.group(1)
    mod_j_rel = "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java"
    mod_j = repo / mod_j_rel
    if not mod_j.is_file():
        findings.append(GtswnFinding("mod_annotation.missing_mod_file", mod_j_rel, "Missing GTSimpleWirelessNetwork.java"))
    else:
        mod_src = mod_j.read_text(encoding="utf-8", errors="replace")
        code = _strip_java_comments(mod_src)
        match = re.search(r'(?m)^\s*@Mod\s*\((?:[^"()]|"(?:\\.|[^"\\])*")*?'
                          r'\bdependencies\s*=\s*"([^"]*)"\s*[,)]', code)
        dependencies = match[1] if match else ""
        orders = {token.strip().partition("@")[0] for token in dependencies.split(";")}
        m2 = re.search(r"(?:^|;)\s*required-after:miaokatzecore@\[([^,\]]+),", dependencies)
        if not m2:
            findings.append(GtswnFinding("mod_annotation.missing_core_dep", mod_j_rel, "@Mod dependencies missing required-after:miaokatzecore@[X,)"))
        elif core_ver and m2.group(1) != core_ver:
            findings.append(GtswnFinding("mod_annotation.core_version_drift", mod_j_rel, f"@Mod '{m2.group(1)}' != deps '{core_ver}'"))
        if "required-before:gregtech" not in orders:
            findings.append(GtswnFinding("mod_annotation.missing_gregtech_order", mod_j_rel, "@Mod dependencies missing required-before:gregtech"))
        if "required-after:appliedenergistics2" not in orders:
            findings.append(GtswnFinding("mod_annotation.missing_ae2_dep", mod_j_rel, "@Mod dependencies missing required-after:appliedenergistics2"))
        for name in ("betterquesting", "Baubles"):
            if {order for order in orders if order.endswith(":" + name)} != {f"after:{name}"}:
                findings.append(GtswnFinding("mod_annotation.optional_order", mod_j_rel, f"Expected optional after:{name} only"))
        _check_server_stopped_cleanups(mod_src, mod_j_rel, findings)
    _check_production_boundary(repo, findings)
    _check_c2s_packet_guards(repo, findings)
    if core_ver:
        readme = repo / "README.md"
        if not readme.is_file():
            findings.append(GtswnFinding("readme.missing_file", "README.md", "Missing README.md"))
        else:
            r_text = readme.read_text(encoding="utf-8", errors="replace")
            rm_vers = re.findall(
                r"(?:\[MIAOKATZE[- ]Core\]\([^)]+\)(?:\s*\|\s*|\s+)|MIAOKATZE[- ]Core\s+|Core\s+)(\d+\.\d+\.\d+)",
                r_text,
            )
            if not rm_vers:
                findings.append(GtswnFinding("readme.missing_core_version", "README.md", "README.md missing MIAOKATZE Core version reference"))
            else:
                for ver in sorted(set(rm_vers)):
                    if ver != core_ver:
                        findings.append(
                            GtswnFinding(
                                "readme.core_version_drift",
                                "README.md",
                                f"README.md states Core {ver}, but dependencies.gradle defaults to {core_ver}",
                            )
                        )
    for rel in REQUIRED_LEGAL_FILES:
        if not (repo / rel).is_file():
            findings.append(GtswnFinding("legal.missing_file", rel, f"Missing {rel}"))
    return findings


def _find_codegt_tools(repo: Path) -> Path | None:
    for parent in repo.parents:
        if (parent / "tools" / "mod_lint.py").is_file():
            return parent / "tools"
    return None


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", default=str(Path(__file__).resolve().parents[1]))
    parser.add_argument("--with-mod-lint", action="store_true")
    args = parser.parse_args(argv)
    repo = Path(args.repo).resolve()
    findings = verify_gtswn_repo(repo)
    if findings:
        for f in findings:
            print(f"[ERROR] {f.rule} {f.path}: {f.message}", file=sys.stderr)
        return 1
    if args.with_mod_lint:
        tools_dir = _find_codegt_tools(repo)
        if tools_dir is None:
            print("[ERROR] --with-mod-lint requested, but sibling CodeGT tools/mod_lint.py was not found", file=sys.stderr)
            return 2
        py = sys.executable
        rc = subprocess.run([py, "-B", "-X", "utf8", str(tools_dir / "mod_lint.py"), "--repo", str(repo), "--check-lang-copy"]).returncode
        if rc != 0:
            return rc
        bq_root = repo / "src/main/resources/assets/gtswn/bqquests"
        bqs = sorted(
            [
                *(bq_root / "Quests").rglob("*.json"),
                *(bq_root / "QuestLines").rglob("QuestLine.json"),
            ]
        )
        tooltips = sorted((repo / "src/main/resources/assets/gtswn/tooltip").glob("*.json"))
        if bqs or tooltips:
            cl = tools_dir / "player_copy_lint.py"
            if not cl.is_file():
                print("[ERROR] --with-mod-lint requested, but sibling CodeGT tools/player_copy_lint.py was not found", file=sys.stderr)
                return 2
            if bqs:
                rc = subprocess.run([py, "-B", "-X", "utf8", str(cl), "--carrier", "bq", *[str(q) for q in bqs]]).returncode
                if rc != 0:
                    return rc
            if tooltips:
                rc = subprocess.run([py, "-B", "-X", "utf8", str(cl), "--carrier", "ui", *[str(t) for t in tooltips]]).returncode
                if rc != 0:
                    return rc
    print("GTSWN_BOUNDARIES_OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
