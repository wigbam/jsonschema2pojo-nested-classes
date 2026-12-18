#!/usr/bin/env python3
"""Print aggregate JaCoCo coverage from the Maven verify report."""
from pathlib import Path
import xml.etree.ElementTree as ET

report = ET.parse(Path("target/site/jacoco/jacoco.xml")).getroot()
for counter in report.findall("counter"):
    kind = counter.attrib["type"]
    if kind not in {"LINE", "BRANCH", "INSTRUCTION"}:
        continue
    covered = int(counter.attrib["covered"])
    missed = int(counter.attrib["missed"])
    print(f"{kind}: {covered}/{covered + missed} ({100 * covered / (covered + missed):.2f}%)")
