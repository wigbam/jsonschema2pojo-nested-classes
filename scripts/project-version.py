#!/usr/bin/env python3
"""Read the root POM version and optionally enforce the development/release policy."""
import argparse
from pathlib import Path
import re
import xml.etree.ElementTree as ET

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--expect", choices=["snapshot", "release"])
args = parser.parse_args()
ns = {"m": "http://maven.apache.org/POM/4.0.0"}
root = ET.parse(Path(__file__).resolve().parents[1] / "pom.xml").getroot()
version = root.findtext("m:version", namespaces=ns)
tag = root.findtext("m:scm/m:tag", namespaces=ns)
if not version or not re.fullmatch(r"(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)(?:-SNAPSHOT)?", version):
    parser.error("Expected a literal semantic version")
snapshot = version.endswith("-SNAPSHOT")
if args.expect and snapshot != (args.expect == "snapshot"):
    parser.error(f"Expected {args.expect}, found {version}")
if tag != ("HEAD" if snapshot else "v" + version):
    parser.error(f"SCM tag {tag} does not match {version}")
print(version)
