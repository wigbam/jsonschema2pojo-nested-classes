#!/usr/bin/env python3
"""Fail closed unless Maven Central publication matches the staged release."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import urllib.error
import urllib.request
import zipfile

GROUP = "io/github/wigbam"
ARTIFACT = "jsonschema2pojo-nested-classes"
CENTRAL = "https://repo.maven.apache.org/maven2/"
SUFFIXES = (".pom", ".jar", "-sources.jar", "-javadoc.jar")


def locations(version):
    if not re.fullmatch(r"(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)", version):
        raise ValueError("Invalid stable version")
    prefix = f"{GROUP}/{ARTIFACT}/{version}/{ARTIFACT}-{version}"
    return [prefix + suffix for suffix in SUFFIXES]


def fetch(path):
    request = urllib.request.Request(CENTRAL + path,
                                     headers={"User-Agent": "jsonschema2pojo-nested-classes-release"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def require_unpublished(version):
    for path in locations(version):
        try:
            fetch(path)
        except urllib.error.HTTPError as error:
            if error.code == 404:
                continue
            raise
        raise ValueError(f"Already present on Maven Central: {path}. Do not upload again.")
    print("Release coordinates are not present on Maven Central")


def verify_published(version, bundle):
    with zipfile.ZipFile(bundle) as archive:
        for path in locations(version):
            local = archive.read(path)
            public = fetch(path)
            if public != local:
                raise ValueError(f"Published artifact differs from staged artifact: {path}")
            print(f"Published and verified: {path} (sha256 {hashlib.sha256(public).hexdigest()})")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["unpublished", "published"])
    parser.add_argument("--version", required=True)
    parser.add_argument("--bundle", type=Path)
    args = parser.parse_args()
    if args.command == "unpublished":
        require_unpublished(args.version)
    else:
        if args.bundle is None:
            parser.error("--bundle is required for published verification")
        verify_published(args.version, args.bundle)


if __name__ == "__main__":
    main()
