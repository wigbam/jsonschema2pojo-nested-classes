#!/usr/bin/env python3
"""Verify the thin extension JAR only contains extension classes and metadata,
and that every class runs on Java 8 (the minimum for jsonschema2pojo 1.2.x)."""
from pathlib import Path
import sys
import zipfile

jar = Path(sys.argv[1])
prefix = "io/github/wigbam/jsonschema2pojo/nested/"
JAVA_8 = 52  # class-file major version
with zipfile.ZipFile(jar) as archive:
    entries = archive.namelist()
    classes = [n for n in entries if n.endswith(".class")]
    assert classes, "No extension classes"
    assert prefix + "NestedClassesRuleFactory.class" in classes
    assert all(n.startswith(prefix) for n in classes), classes
    assert not any(n.endswith(".jar") for n in entries), "Bundled dependencies"
    newer = {n: int.from_bytes(archive.read(n)[6:8], "big") for n in classes}
    newer = {n: v - 44 for n, v in newer.items() if v > JAVA_8}
    assert not newer, f"Classes need a newer Java than 8: {newer}"
    print(f"Verified thin JAR: {len(classes)} classes, Java 8 bytecode, {jar.stat().st_size} bytes")
