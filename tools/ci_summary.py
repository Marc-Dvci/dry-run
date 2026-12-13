"""Writes the CI run summary: tests per class, then coverage per package of the engine.

    python3 tools/ci_summary.py <junit-xml-folder> <kover-report.xml>
"""

import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def tests(folder: Path) -> list[str]:
    rows, total, failed, skipped = [], 0, 0, 0
    for path in sorted(folder.glob("*.xml")):
        suite = ET.parse(path).getroot()
        n = int(suite.get("tests", 0))
        bad = int(suite.get("failures", 0)) + int(suite.get("errors", 0))
        skip = int(suite.get("skipped", 0))
        total, failed, skipped = total + n, failed + bad, skipped + skip
        rows.append(f"| {suite.get('name', '').split('.')[-1]} | {n} | {bad} | {float(suite.get('time', 0)):.1f} s |")
    head = [f"### Tests: {total - failed} of {total} pass, {skipped} skipped", "", "| Class | Tests | Failed | Time |", "|---|---:|---:|---:|"]
    return head + rows


def coverage(report: Path) -> list[str]:
    root = ET.parse(report).getroot()

    def share(node: ET.Element, kind: str) -> str:
        c = node.find(f"counter[@type='{kind}']")
        if c is None:
            return "n/a"
        covered, missed = int(c.get("covered")), int(c.get("missed"))
        return f"{100 * covered / max(1, covered + missed):.1f} %"

    rows = ["", "### Coverage", "", "| Package | Lines | Branches |", "|---|---:|---:|"]
    for package in root.findall("package"):
        rows.append(f"| `{package.get('name').replace('/', '.')}` | {share(package, 'LINE')} | {share(package, 'BRANCH')} |")
    rows.append(f"| **All of the engine** | **{share(root, 'LINE')}** | **{share(root, 'BRANCH')}** |")
    return rows


if __name__ == "__main__":
    folder, report = Path(sys.argv[1]), Path(sys.argv[2])
    lines = tests(folder) if folder.exists() else ["Tests did not run."]
    if report.exists():
        lines += coverage(report)
    print("\n".join(lines))
