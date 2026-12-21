#!/usr/bin/env python3
"""Independently verify the bundle produced by Sonatype's Maven plugin."""
import hashlib
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile
import xml.etree.ElementTree as ET

version = subprocess.check_output([sys.executable, "scripts/project-version.py", "--expect", "release"], text=True).strip()
artifact = "jsonschema2pojo-nested-classes"
prefix = f"io/github/wigbam/{artifact}/{version}/{artifact}-{version}"
ns = {"m": "http://maven.apache.org/POM/4.0.0"}
with zipfile.ZipFile(sys.argv[1]) as bundle, tempfile.TemporaryDirectory() as work:
    assert bundle.testzip() is None
    entries = [n for n in bundle.namelist() if not n.endswith("/")]
    assert len(entries) == len(set(entries)), "Duplicate ZIP entries"
    expected = set()
    for suffix in (".pom", ".jar", "-sources.jar", "-javadoc.jar"):
        path = prefix + suffix
        data = bundle.read(path)
        sig = bundle.read(path + ".asc")
        expected.update((path, path + ".asc"))
        target = Path(work) / ("artifact" + suffix)
        target.write_bytes(data)
        signature = Path(str(target) + ".asc")
        signature.write_bytes(sig)
        subprocess.run(["gpg", "--batch", "--verify", str(signature), str(target)], check=True)
        for algorithm in ("md5", "sha1", "sha256", "sha512"):
            checksum = bundle.read(path + "." + algorithm).decode().strip().split()[0]
            assert checksum.lower() == hashlib.new(algorithm, data).hexdigest()
            expected.add(path + "." + algorithm)
        if suffix == ".pom":
            root = ET.fromstring(data)
            for key, value in (("groupId", "io.github.wigbam"), ("artifactId", artifact),
                               ("version", version), ("scm/m:tag", "v" + version)):
                assert root.findtext("m:" + key, namespaces=ns) == value, key
            for key in ("name", "description", "url", "licenses", "developers", "scm"):
                assert root.find("m:" + key, ns) is not None, key
        else:
            with zipfile.ZipFile(target) as jar:
                assert jar.testzip() is None
                if suffix == ".jar":
                    assert {"META-INF/LICENSE", "META-INF/NOTICE"}.issubset(jar.namelist())
                elif suffix == "-sources.jar":
                    assert any(n.endswith("NestedClassesRuleFactory.java") for n in jar.namelist())
                else:
                    assert any(n.endswith("NestedClassesRuleFactory.html") for n in jar.namelist())
            if suffix == ".jar":
                subprocess.run([sys.executable, "scripts/check-jar.py", str(target)], check=True)
    # Some publishing plugin versions checksum signatures as well. If present,
    # verify those checksums rather than assuming a fixed ZIP entry count.
    for path in set(entries) - expected:
        name, _, algorithm = path.rpartition(".")
        assert name in expected and name.endswith(".asc") and algorithm in ("md5", "sha1", "sha256", "sha512"), path
        assert bundle.read(path).decode().strip().split()[0].lower() == hashlib.new(algorithm, bundle.read(name)).hexdigest()
    print(f"Verified Sonatype bundle for {version}: four artifacts, signatures and checksums")
