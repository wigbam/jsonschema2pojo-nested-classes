# Development instructions

Use JDK 17+, Maven and unmodified jsonschema2pojo 1.3.3. Main code targets Java 8 (`--release 8`): no records, switch expressions, pattern matching, `var` or Java 9+ APIs there; tests may use Java 17. No reflection into private internals or global mutable state. Preserve upstream attribution. Require compilation and behavioral tests. Publish only after green CI and release approval.

Development main and PRs targeting main must use a SNAPSHOT version. Use scripts/release-version.py for synchronized version metadata; stable commits belong only to release candidates and tags, never merge them into main. Follow docs/release.md; never publish dry-run artifacts or force-update release tags.
