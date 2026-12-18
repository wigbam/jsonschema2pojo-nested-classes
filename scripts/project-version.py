#!/usr/bin/env python3
"""Read the standalone project's literal Maven version."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = ET.parse(Path(__file__).resolve().parents[1] / "pom.xml").getroot()
print(root.findtext("{http://maven.apache.org/POM/4.0.0}version"))
