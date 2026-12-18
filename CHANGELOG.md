# Changelog

## 1.0.0

First public release, based on jsonschema2pojo PR #1380.

- Generates public static nested classes for inline object subschemas.
- Preserves lexical ownership for shared definitions, array items and forward references.
- Supports the existing upstream custom RuleFactory extension point, with no patched upstream binaries.
- Tested against jsonschema2pojo 1.3.3 through Maven, Gradle, CLI and Java API consumers; a Maven consumer smoke test also passed with 1.3.2.
- Includes 50 automated rule-level and generated-source/runtime tests, coverage gates, and signed release packaging.
- Requires Java 17 or later for generation.

Known limitations: definitions-only documents and root arrays without an enclosing object do not receive artificial wrapper classes; external references can cause the owning document to be generated; non-pointer reference paths retain a compatibility fallback. Android Parcelable output, malformed reference cycles and all specialised upstream configuration combinations are not exhaustively verified. See docs/architecture.md.
