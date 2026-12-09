#!/usr/bin/env python3
"""Executable boundary and copy-hygiene verifier for GT-Simple-Wireless-Network (GTSWN)."""
from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import shutil
import subprocess
import sys

REQUIRED_LEGAL_FILES = (
    "LICENSE", "AGPL-ADDITIONAL-TERMS.md", "AGPL-ADDITIONAL-TERMS.zh-CN.md",
    "ASSET-LICENSE.md", "ASSET-LICENSE.zh-CN.md", "NOTICE.md", "NOTICE.zh-CN.md",
    "LICENSES/CC-BY-NC-ND-4.0.txt",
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
    if deps_f.is_file():
        m = re.search(r'findProperty\("miaokatzeCoreVersion"\)\s*\?:\s*"([^"]+)"', deps_f.read_text(encoding="utf-8", errors="replace"))
        if m:
            core_ver = m.group(1)
    if core_ver:
        mod_j = repo / "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java"
        if mod_j.is_file():
            m2 = re.search(r"required-after:miaokatzecore@\[([^,\]]+),", mod_j.read_text(encoding="utf-8", errors="replace"))
            if m2 and m2.group(1) != core_ver:
                findings.append(GtswnFinding("mod_annotation.core_version_drift", "src/main/java/com/miaokatze/gtswn/main/GTSimpleWirelessNetwork.java", f"@Mod '{m2.group(1)}' != deps '{core_ver}'"))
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
        bqs = sorted((repo / "src/main/resources").rglob("bqquests/Quests/**/*.json"))
        if bqs:
            cl = tools_dir / "player_copy_lint.py"
            if not cl.is_file():
                print("[ERROR] --with-mod-lint requested, but sibling CodeGT tools/player_copy_lint.py was not found", file=sys.stderr)
                return 2
            rc = subprocess.run([py, "-B", "-X", "utf8", str(cl), "--carrier", "bq", *[str(q) for q in bqs]]).returncode
            if rc != 0:
                return rc
    print("GTSWN_BOUNDARIES_OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
