#!/usr/bin/env python3
"""Compare unsigned binary, source and Javadoc JARs from separate build directories."""
import hashlib
from pathlib import Path
import subprocess
import sys
import zipfile

version = subprocess.check_output([sys.executable, "scripts/project-version.py"], text=True).strip()
stem = "jsonschema2pojo-nested-classes-" + version
for suffix in (".jar", "-sources.jar", "-javadoc.jar"):
    name = stem + suffix
    first, second = [Path(p) / name for p in sys.argv[1:]]
    a, b = [hashlib.sha256(p.read_bytes()).hexdigest() for p in (first, second)]
    print(f"{name}: {a} / {b}", flush=True)
    if a != b:
        with zipfile.ZipFile(first) as x, zipfile.ZipFile(second) as y:
            print("Differing entries:", sorted(set(x.namelist()) ^ set(y.namelist()) |
                {n for n in set(x.namelist()) & set(y.namelist()) if x.read(n) != y.read(n)}))
        raise SystemExit("Artifacts are not byte-for-byte reproducible")
print("All three unsigned JARs are byte-for-byte reproducible")
