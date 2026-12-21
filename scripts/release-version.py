#!/usr/bin/env python3
"""Single version-metadata editor for development and detached release commits."""
import argparse
from datetime import date
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
SEMVER = r"(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)"
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
FILES = (
    "pom.xml", "README.md", "CHANGELOG.md", "consumer-tests/maven/pom.xml",
    "consumer-tests/standalone/pom.xml", "consumer-tests/gradle/build.gradle",
)
FIELDS = (
    ("pom.xml", r"(?m)^(  <version>)([^<]+)(</version>)$", 1),
    ("README.md", r"(?m)^(\*\*Checkout version:\*\* )(\S+)(\. See .*)$", 1),
    ("README.md", r"(io\.github\.wigbam:jsonschema2pojo-nested-classes:)([^`'\s]+)([`'])", 2),
    ("README.md", r"(?m)^(      <version>)([^<]+)(</version>)$", 1),
    ("consumer-tests/maven/pom.xml", r"(<extension\.version>)([^<]+)(</extension\.version>)", 1),
    ("consumer-tests/standalone/pom.xml", r"(<extension\.version>)([^<]+)(</extension\.version>)", 1),
    ("consumer-tests/gradle/build.gradle", r"(findProperty\('extensionVersion'\) \?: ')([^']+)(')", 1),
)
SCM = r"(<tag>)([^<]+)(</tag>)"
STAMP = r"(<project\.build\.outputTimestamp>)([^<]+)(</project\.build\.outputTimestamp>)"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def git(root, *args):
    return subprocess.check_output(["git", "-C", str(root), *args], text=True)


def read_files(root):
    return {p: (root / p).read_text(encoding="utf-8") for p in FILES}


def read_commit(root, ref):
    return {p: git(root, "show", f"{ref}:{p}") for p in FILES}


def match_values(text, pattern, count):
    matches = list(re.finditer(pattern, text))
    require(len(matches) == count, f"Expected {count} version field(s): {pattern}")
    return [m.group(2) for m in matches]


def version_of(files):
    version = ET.fromstring(files["pom.xml"]).findtext("m:version", namespaces=NS)
    require(version is not None and re.fullmatch(SEMVER + r"(?:-SNAPSHOT)?", version),
            f"Unsupported version: {version}")
    return version


def timestamp_date(files):
    value, = match_values(files["pom.xml"], STAMP, 1)
    require(re.fullmatch(r"\d{4}-\d{2}-\d{2}T00:00:00Z", value),
            "Expected fixed midnight UTC outputTimestamp")
    return date.fromisoformat(value[:10]).isoformat()


def first_heading(changelog):
    headings = re.findall(r"(?m)^## (.+)$", changelog)
    require(bool(headings), "Missing changelog section")
    return headings[0]


def check(files, expect=None):
    version = version_of(files)
    snapshot = version.endswith("-SNAPSHOT")
    if expect:
        require(snapshot == (expect == "snapshot"), f"Expected {expect} version, got {version}")
    for path, pattern, count in FIELDS:
        require(all(v == version for v in match_values(files[path], pattern, count)),
                f"Out-of-sync version field in {path}")
    tag, = match_values(files["pom.xml"], SCM, 1)
    require(tag == ("HEAD" if snapshot else "v" + version), "SCM tag does not match version")
    day = timestamp_date(files)
    heading = first_heading(files["CHANGELOG.md"])
    require(heading == ("Unreleased" if snapshot else f"{version} - {day}"),
            f"Unexpected first changelog section: {heading}")
    return version


def set_field(text, pattern, value, count):
    match_values(text, pattern, count)
    return re.sub(pattern, lambda m: m.group(1) + value + m.group(3), text)


def change_metadata(files, version, day):
    result = files.copy()
    require(re.fullmatch(SEMVER + r"(?:-SNAPSHOT)?", version), "Invalid version")
    require(date.fromisoformat(day).isoformat() == day, "Invalid release date")
    for path, pattern, count in FIELDS:
        result[path] = set_field(result[path], pattern, version, count)
    result["pom.xml"] = set_field(result["pom.xml"], SCM,
                                  "HEAD" if version.endswith("-SNAPSHOT") else "v" + version, 1)
    result["pom.xml"] = set_field(result["pom.xml"], STAMP, day + "T00:00:00Z", 1)
    return result


def release_notes(changelog):
    section = re.split(r"(?m)^## ", changelog, maxsplit=2)[1]
    return section.partition("\n")[2].strip()


def prepare(files, version, day):
    require(check(files, "snapshot") == version + "-SNAPSHOT",
            "Release version must match the development SNAPSHOT")
    result = change_metadata(files, version, day)
    result["CHANGELOG.md"] = result["CHANGELOG.md"].replace(
        "## Unreleased\n", f"## {version} - {day}\n", 1)
    check(result, "release")
    return result


def advance(files, released, next_version, day):
    current = check(files, "snapshot")
    stable = check(released, "release")
    require(current == stable + "-SNAPSHOT", "Main is not at the released development version")
    require(re.fullmatch(SEMVER + "-SNAPSHOT", next_version), "Next version must be a SNAPSHOT")
    require(tuple(map(int, next_version[:-9].split("."))) > tuple(map(int, stable.split("."))),
            "Next version must be greater than the release")
    require(prepare(files, stable, timestamp_date(released)) == released,
            "Release metadata differs from this development checkout")
    result = change_metadata(files, next_version, day)
    result["CHANGELOG.md"] = released["CHANGELOG.md"].replace(
        "# Changelog\n\n", "# Changelog\n\n## Unreleased\n\n", 1)
    check(result, "snapshot")
    return result


def verify_candidate(root, candidate, version):
    """Prove that a release commit has one parent and only the expected metadata changes."""
    commits = git(root, "rev-list", "--parents", "-n", "1", candidate).split()
    require(len(commits) == 2, "Release commit must have exactly one development parent")
    sha, parent = commits
    source = read_commit(root, parent)
    actual = read_commit(root, sha)
    require(check(actual, "release") == version, "Candidate version mismatch")
    expected = prepare(source, version, timestamp_date(actual))
    require(actual == expected, "Candidate metadata differs from the release transformation")
    changed = set(git(root, "diff", "--name-only", "-z", parent, sha).split("\0")) - {""}
    require(changed == {p for p in FILES if source[p] != expected[p]},
            "Candidate contains unexpected file changes")
    require(not git(root, "diff", "--summary", parent, sha).strip(), "Unexpected file mode/path changes")
    return parent


def write_files(root, original, result):
    for path, value in result.items():
        if original[path] != value:
            (root / path).write_text(value, encoding="utf-8", newline="\n")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=ROOT)
    sub = parser.add_subparsers(dest="command", required=True)
    c = sub.add_parser("check")
    c.add_argument("--expect", choices=["snapshot", "release"])
    p = sub.add_parser("prepare")
    p.add_argument("--version", required=True)
    p.add_argument("--date", required=True)
    a = sub.add_parser("advance")
    a.add_argument("--tag", required=True)
    a.add_argument("--next-version", required=True)
    a.add_argument("--date", required=True)
    v = sub.add_parser("verify-candidate")
    v.add_argument("--candidate", required=True)
    v.add_argument("--version", required=True)
    n = sub.add_parser("notes")
    n.add_argument("--tag", required=True)
    args = parser.parse_args()
    root = args.root
    try:
        if args.command == "verify-candidate":
            print(verify_candidate(root, args.candidate, args.version))
        elif args.command == "notes":
            print(release_notes(read_commit(root, args.tag)["CHANGELOG.md"]))
        else:
            files = read_files(root)
            if args.command == "check":
                print(check(files, args.expect))
            elif args.command == "prepare":
                write_files(root, files, prepare(files, args.version, args.date))
            elif args.command == "advance":
                write_files(root, files, advance(files, read_commit(root, args.tag),
                                                 args.next_version, args.date))
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"Release metadata error: {error}\n")


if __name__ == "__main__":
    main()
