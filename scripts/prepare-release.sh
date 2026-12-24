#!/usr/bin/env bash
# Run only in an isolated CI checkout. Maven creates the release commit and tag.
set -euo pipefail
version="$1"
next="$2"
[[ "$version" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]]
[[ "$next" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)-SNAPSHOT$ ]]
test "$(python scripts/project-version.py --expect snapshot)" = "$version-SNAPSHOT"
python -c 'import sys; assert tuple(map(int, sys.argv[2][:-9].split("."))) > tuple(map(int, sys.argv[1].split(".")))' "$version" "$next"
if [ -n "$(git status --porcelain)" ]; then
  echo "Release preparation requires a clean working tree:" >&2
  git status --short >&2
  exit 1
fi
git switch -c "local-release/v$version"
# The changelog is the only project-specific metadata Maven does not manage.
VERSION="$version" python - <<'PY'
from datetime import datetime, timezone
from pathlib import Path
import os
p = Path("CHANGELOG.md")
text = p.read_text()
heading = "\n## Unreleased\n"
assert text.count(heading) == 1, "Expected exactly one Unreleased changelog heading"
notes = text.split(heading, 1)[1].split("\n## ", 1)[0].strip()
assert notes, "Add release notes under Unreleased"
p.write_text(text.replace(heading, f"\n## {os.environ['VERSION']} - {datetime.now(timezone.utc).date()}\n", 1))
PY
git add CHANGELOG.md
git commit -m "Document release $version"
mvn -B -ntp release:prepare -Dresume=false -DpushChanges=false \
  "-DreleaseVersion=$version" "-DdevelopmentVersion=$next" "-Dtag=v$version"
test "$(python scripts/project-version.py --expect snapshot)" = "$next"
mvn -B -ntp release:clean
git checkout --detach "v$version"
test "$(python scripts/project-version.py --expect release)" = "$version"
test "$(git cat-file -t "refs/tags/v$version")" = tag
if [ -n "$(git status --porcelain)" ]; then
  echo "Release preparation requires a clean working tree:" >&2
  git status --short >&2
  exit 1
fi
