#!/usr/bin/env python3
"""Package the exact installed, signed Maven artifacts; do not upload them."""
import argparse
import hashlib
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET
import zipfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--repository", type=Path, default=Path.home() / ".m2/repository")
parser.add_argument("--output", type=Path, default=Path("target/central-bundle.zip"))
args = parser.parse_args()
ns = {"m": "http://maven.apache.org/POM/4.0.0"}
root = ET.parse(Path(__file__).resolve().parents[1] / "pom.xml").getroot()
group, artifact, version = [root.findtext("m:" + key, namespaces=ns) for key in ("groupId", "artifactId", "version")]
if group != "io.github.wigbam" or artifact != "jsonschema2pojo-nested-classes":
    raise ValueError("Unexpected project coordinates")
if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+(?:-rc\.[0-9]+)?", version):
    raise ValueError("A literal release or release-candidate version is required")
prefix = "/".join([group.replace(".", "/"), artifact, version])
directory = args.repository / prefix
stem = artifact + "-" + version
files = [stem + suffix for suffix in (".pom", ".jar", "-sources.jar", "-javadoc.jar")]
for name in files:
    path = directory / name
    signature = directory / (name + ".asc")
    if not path.is_file() or not signature.is_file():
        raise FileNotFoundError(f"Missing artifact or signature: {name}")
    subprocess.run(["gpg", "--batch", "--verify", str(signature), str(path)], check=True)
    if path.suffix == ".jar":
        with zipfile.ZipFile(path) as jar:
            entries = jar.namelist()
            if jar.testzip() is not None:
                raise ValueError(f"Invalid JAR {name}")
            if name == stem + ".jar":
                classes = [entry for entry in entries if entry.endswith(".class")]
                if not classes or not all(c.startswith("io/github/wigbam/jsonschema2pojo/nested/") for c in classes):
                    raise ValueError("Not a thin extension JAR")
                if not {"META-INF/LICENSE", "META-INF/NOTICE"}.issubset(entries):
                    raise ValueError("Missing distribution notices")
                # jsonschema2pojo 1.2.x runs on Java 8, so the extension must too.
                too_new = [c for c in classes if int.from_bytes(jar.read(c)[6:8], "big") > 52]
                if too_new:
                    raise ValueError(f"Classes compiled for a newer Java than 8: {too_new}")
            elif name.endswith("-sources.jar") and not any(e.endswith("NestedClassesRuleFactory.java") for e in entries):
                raise ValueError("Missing actual Java sources")
            elif name.endswith("-javadoc.jar") and not any(e.endswith("NestedClassesRuleFactory.html") for e in entries):
                raise ValueError("Missing public API Javadoc")

installed = ET.parse(directory / (stem + ".pom")).getroot()
for key, expected in (("groupId", group), ("artifactId", artifact), ("version", version)):
    if installed.findtext("m:" + key, namespaces=ns) != expected:
        raise ValueError(f"Installed POM mismatch: {key}")
for key in ("name", "description", "url", "licenses", "developers", "scm"):
    if installed.find("m:" + key, ns) is None:
        raise ValueError(f"Missing POM metadata: {key}")

args.output.parent.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(args.output, "w", compression=zipfile.ZIP_DEFLATED) as out:
    for name in files:
        data = (directory / name).read_bytes()
        out.writestr(prefix + "/" + name, data)
        out.write(directory / (name + ".asc"), prefix + "/" + name + ".asc")
        for algorithm in ("md5", "sha1", "sha256", "sha512"):
            out.writestr(prefix + "/" + name + "." + algorithm, hashlib.new(algorithm, data).hexdigest())
with zipfile.ZipFile(args.output) as out:
    if out.testzip() is not None or len(out.namelist()) != 24:
        raise ValueError("Invalid bundle contents")
print(f"Verified Central bundle: {group}:{artifact}:{version}; 4 artifacts, 4 signatures, 16 checksums")
print(f"Bundle: {args.output} ({args.output.stat().st_size} bytes)")
