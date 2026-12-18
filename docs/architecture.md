# Architecture

Override SchemaRule and TypeRule; delegate scalar types, top-level objects and explicit Java types to upstream. Adapt ObjectRule only for nested objects and ArrayRule to preserve lexical context. No upstream binary changes. A foreign object document is generated before a referenced fragment when an owner has not yet been established. Root arrays and definitions-only documents use package scope; no synthetic root is created. Cached generated types are reused. The original PR fixtures are preserved in src/test/resources/pr1380. Remaining edge cases include complex inheritance, enum collisions, deeply nested forward references, source types and consumer integration. Derived from upstream 1.3.3 and PR #1380.

## Lexical ownership

For standard JSON pointers, recover object ownership from the nearest generated lexical ancestor rather than the referring class. Missing object ancestors can be generated when resolving forward references. Definitions belong to their document class; explicit Java types and object elements of root arrays own their own children. Non-pointer legacy references retain a compatibility fallback. Enum generation delegates to upstream with enclosing-name collision protection and ownership selection. Forward references through array items and inheritance need further dedicated tests.

## Test scope

Focused rule-level tests complement generated-source compilation and runtime tests. Independent factory instances, each with its own SchemaStore and code model, may run concurrently; sharing a single mutable generation session across threads is not promised. Forward references through an array property should establish the array item using normal singularization before resolving a descendant. CI reports aggregate line, branch and instruction coverage.

## Coverage policy

Maven verify enforces aggregate JaCoCo coverage of at least 90% lines and 80% branches. The measured baseline after 50 tests is 93.96% lines and 81.51% branches on Linux Java 21/25 and Windows Java 21. The longer-term branch target of 85% remains open. Android Parcelable output, malformed reference cycles and specialized configuration combinations remain outside the verified scope.

## Verified consumer interfaces

The installed thin JAR has passed Maven, Gradle 8.14.3, CLI and Java API generation/compilation/runtime probes with upstream 1.3.3. A Maven consumer smoke test using the same baseline-built binary passed with upstream 1.3.2. These are targeted integration tests, not exhaustive backward-compatibility guarantees. See consumer-tests/README.md.
