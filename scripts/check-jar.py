#!/usr/bin/env python3
"""Verify the thin extension JAR only contains extension classes and metadata."""
from pathlib import Path
import sys
import zipfile

jar = Path(sys.argv[1])
prefix = "io/github/wigbam/jsonschema2pojo/nested/"
with zipfile.ZipFile(jar) as archive:
    entries = archive.namelist()
    classes = [n for n in entries if n.endswith(".class")]
    assert classes, "No extension classes"
    assert prefix + "NestedClassesRuleFactory.class" in classes
    assert all(n.startswith(prefix) for n in classes), classes
    assert not any(n.endswith(".jar") for n in entries), "Bundled dependencies"
    print(f"Verified thin JAR: {len(classes)} classes, {jar.stat().st_size} bytes")
