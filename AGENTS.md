# Development instructions

Use JDK 17+, Maven and unmodified jsonschema2pojo 1.3.3. Main code targets Java 8 (`--release 8`): no records, switch expressions, pattern matching, `var` or Java 9+ APIs there; tests may use Java 17. No reflection into private internals or global mutable state. Preserve upstream attribution. Require compilation and behavioral tests. Publish only after green CI and release approval.

Development main and PRs targeting main must use a SNAPSHOT version. Use Maven Release and Versions plugins for version management; stable commits belong only to release candidates and tags, never merge them into main. Follow docs/release.md; never publish dry-run artifacts or force-update release tags.

## Code style

Use the upstream jsonschema2pojo Eclipse and IntelliJ formatter profiles in the repository root, copied from upstream commit 6b44c8a9d9cb01f479e6b95e34c01b27dfc7fc80. Format Java with `mvn formatter:format` and check it with `mvn formatter:validate` (JDK 17+). The formatter uses Java 17 syntax parsing for the test text blocks; production compilation remains Java 8. Group imports as upstream: static first, then java, javax, org, com, and other imports, separated by blank lines and sorted within each group. Keep explicit imports rather than introducing wildcard imports solely for formatting. Use four spaces in Maven XML and preserve schema fixtures, license headers and generated-source semantics.
