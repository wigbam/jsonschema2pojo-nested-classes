# Changelog
n## Unreleased


## 1.0.0 - 2026-12-21

First public release, based on jsonschema2pojo PR #1380.

- Generates public static nested classes for inline object subschemas.
- Preserves lexical ownership for shared definitions, array items and forward references.
- Supports the existing upstream custom RuleFactory extension point, with no patched upstream binaries.
- Tested against jsonschema2pojo 1.3.3 through Maven, Gradle, CLI and Java API consumers; the Maven consumer test also passes with 1.2.2, 1.3.1 and 1.3.2. jsonschema2pojo 1.3.0 is not supported with Maven because its own Maven plugin is broken.
- Generated class and enum binary names are kept unique ignoring case, including collisions between literal dollar signs and actual nesting paths, top-level types and default inner builders.
- `NestedClassesRuleFactory` is extensible so nesting can be combined with other custom rules.
- Includes 76 automated rule-level and generated-source/runtime tests, coverage gates, and signed release packaging, parity tests for upstream class bodies, and byte-for-byte checks of independently built unsigned JARs.
- Compiled for Java 8: runs with jsonschema2pojo 1.2.x on Java 8 or later and with 1.3.x on Java 17 or later, so it never needs a newer Java than jsonschema2pojo itself. Verified on a real Java 8 JVM with 1.2.2.

Known limitations: definitions-only documents and root arrays without an enclosing object do not receive artificial wrapper classes; external references can cause the owning document to be generated; non-pointer reference paths retain a compatibility fallback. Android Parcelable output, malformed reference cycles and all specialised upstream configuration combinations are not exhaustively verified. See docs/architecture.md.
