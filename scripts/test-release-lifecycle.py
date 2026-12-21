#!/usr/bin/env python3
"""Test version synchronization and the separate release-commit lifecycle locally."""
import importlib.util
import shutil
import subprocess
import tempfile
from pathlib import Path
import unittest
from unittest.mock import patch
import urllib.error
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def load(name, file):
    spec = importlib.util.spec_from_file_location(name, ROOT / "scripts" / file)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


rv = load("release_version", "release-version.py")
pub = load("release_publication", "release-publication.py")
ci = load("release_ci", "release-ci.py")


def git(path, *args):
    return subprocess.check_output(["git", "-C", str(path), *args], text=True).strip()


class LifecycleTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "repo"
        self.root.mkdir()
        original = rv.read_files(ROOT)
        # Work from the real metadata, including when tests run on a stable candidate.
        self.version = rv.version_of(original).removesuffix("-SNAPSHOT")
        self.day = "2026-12-21"
        snapshot = rv.change_metadata(original, self.version + "-SNAPSHOT", self.day)
        heading = rv.first_heading(snapshot["CHANGELOG.md"])
        if heading != "Unreleased":
            snapshot["CHANGELOG.md"] = snapshot["CHANGELOG.md"].replace("## " + heading + "\n", "## Unreleased\n", 1)
        if not rv.release_notes(snapshot["CHANGELOG.md"]):
            snapshot["CHANGELOG.md"] = snapshot["CHANGELOG.md"].replace("## Unreleased\n", "## Unreleased\n\nTest release notes.\n", 1)
        self.snapshot = snapshot
        for path, content in snapshot.items():
            dest = self.root / path
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_text(content, encoding="utf-8")
        (self.root / "source.txt").write_text("unchanged source\n")
        git(self.root, "init", "-b", "main")
        git(self.root, "config", "user.name", "Release CI")
        git(self.root, "config", "user.email", "release@example.invalid")
        git(self.root, "add", ".")
        git(self.root, "commit", "-m", "Development snapshot")
        self.base = git(self.root, "rev-parse", "HEAD")

    def candidate(self):
        git(self.root, "checkout", "--detach", self.base)
        prepared = rv.prepare(self.snapshot, self.version, self.day)
        rv.write_files(self.root, self.snapshot, prepared)
        git(self.root, "add", "-u")
        git(self.root, "commit", "-m", "Release " + self.version)
        return git(self.root, "rev-parse", "HEAD")

    def test_detached_release_and_advance(self):
        sha = self.candidate()
        self.assertEqual(self.base, rv.verify_candidate(self.root, sha, self.version))
        self.assertEqual(self.base, git(self.root, "rev-parse", "main"))
        remote = Path(self.temp.name) / "remote.git"
        remote.mkdir()
        git(remote, "init", "--bare")
        git(self.root, "remote", "add", "origin", str(remote))
        git(self.root, "push", "origin", "main")
        git(self.root, "push", "origin", sha + ":refs/heads/release-candidates/v" + self.version)
        self.assertEqual(self.base, git(remote, "rev-parse", "main"))
        tag = "v" + self.version
        git(self.root, "tag", "-a", tag, sha, "-m", "Release " + self.version)
        git(self.root, "push", "origin", "refs/tags/" + tag)
        self.assertEqual(sha, git(remote, "rev-parse", tag + "^{commit}"))
        git(self.root, "checkout", "main")
        major, minor, _ = map(int, self.version.split("."))
        next_version = f"{major}.{minor + 1}.0-SNAPSHOT"
        updated = rv.advance(self.snapshot, rv.read_commit(self.root, tag), next_version, self.day)
        rv.write_files(self.root, self.snapshot, updated)
        git(self.root, "add", "-u")
        git(self.root, "commit", "-m", "Next development version")
        git(self.root, "push", "origin", "main")
        self.assertEqual(next_version, rv.check(rv.read_files(self.root), "snapshot"))
        self.assertIn("## " + self.version + " - " + self.day, updated["CHANGELOG.md"])
        self.assertEqual(sha, git(remote, "rev-parse", tag + "^{commit}"))
        self.assertEqual(self.version, rv.check(rv.read_commit(self.root, tag), "release"))

    def test_rejects_mismatched_version_and_metadata(self):
        with self.assertRaises(ValueError):
            rv.prepare(self.snapshot, "999.0.0", self.day)
        with self.assertRaises(ValueError):
            rv.prepare(self.snapshot, self.version, "invalid")
        broken = self.snapshot.copy()
        broken["README.md"] = broken["README.md"].replace(self.version + "-SNAPSHOT", "999.0.0", 1)
        with self.assertRaises(ValueError):
            rv.check(broken)
        with self.assertRaises(ValueError):
            rv.check(rv.prepare(self.snapshot, self.version, self.day), "snapshot")

    def test_rejects_unexpected_release_source_change(self):
        self.candidate()
        (self.root / "source.txt").write_text("unexpected source change\n")
        git(self.root, "add", "source.txt")
        git(self.root, "commit", "--amend", "--no-edit")
        with self.assertRaises(ValueError):
            rv.verify_candidate(self.root, "HEAD", self.version)

    def test_rejects_next_version_not_greater(self):
        with self.assertRaises(ValueError):
            rv.advance(self.snapshot, rv.prepare(self.snapshot, self.version, self.day),
                       self.version + "-SNAPSHOT", self.day)

    def test_publication_requires_exact_bytes(self):
        bundle = self.root / "bundle.zip"
        contents = {p: p.encode() for p in pub.locations(self.version)}
        with zipfile.ZipFile(bundle, "w") as archive:
            for path, data in contents.items():
                archive.writestr(path, data)
        with patch.object(pub, "fetch", side_effect=lambda p: contents[p]):
            pub.verify_published(self.version, bundle)
        with patch.object(pub, "fetch", return_value=b"wrong"):
            with self.assertRaises(ValueError):
                pub.verify_published(self.version, bundle)
            with self.assertRaises(ValueError):
                pub.require_unpublished(self.version)
        with patch.object(pub, "fetch", side_effect=urllib.error.HTTPError("", 404, "", None, None)):
            pub.require_unpublished(self.version)
        with patch.object(pub, "fetch", side_effect=urllib.error.HTTPError("", 429, "", None, None)):
            with self.assertRaises(urllib.error.HTTPError):
                pub.require_unpublished(self.version)

    def test_latest_ci_must_be_green(self):
        good = {"status": "completed", "conclusion": "success", "html_url": "test"}
        bad = dict(good, conclusion="failure")
        with patch.object(ci, "runs", return_value=[good]):
            ci.latest_green("repo", self.base, "main")
        with patch.object(ci, "runs", return_value=[bad, good]):
            with self.assertRaises(ValueError):
                ci.latest_green("repo", self.base, "main")
        with patch.object(ci, "runs", return_value=[]):
            with self.assertRaises(ValueError):
                ci.latest_green("repo", self.base, "main")


if __name__ == "__main__":
    unittest.main(verbosity=2)
