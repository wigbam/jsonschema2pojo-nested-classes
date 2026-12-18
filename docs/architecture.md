# Architecture

Override SchemaRule and TypeRule; delegate scalar types, top-level objects and explicit Java types to upstream. Adapt ObjectRule only for nested objects and ArrayRule to preserve lexical context. No upstream binary changes. A foreign object document is generated before a referenced fragment when an owner has not yet been established. Root arrays and definitions-only documents use package scope; no synthetic root is created. Cached generated types are reused. The original PR fixtures are preserved in src/test/resources/pr1380. Remaining edge cases include complex inheritance, enum collisions, deeply nested forward references, source types and consumer integration. Derived from upstream 1.3.3 and PR #1380.

## Lexical ownership

For standard JSON pointers, recover object ownership from the nearest generated lexical ancestor rather than the referring class. Missing object ancestors can be generated when resolving forward references. Definitions belong to their document class; explicit Java types and object elements of root arrays own their own children. Non-pointer legacy references retain a compatibility fallback. Enum generation delegates to upstream with enclosing-name collision protection and ownership selection.

## Naming

Nested class and enum names must differ, ignoring case, from the enclosing classes and from every sibling member type, because codemodel and the file system treat `Outer$Name.class` names case-insensitively. A clash is resolved with the upstream suffixes (`__1` for classes, `_` for enums). An unexpected clash fails generation instead of reusing a class generated from a different schema. Forward references through array items and inheritance need further dedicated tests.

## Test scope

Focused rule-level tests complement generated-source compilation and runtime tests. Independent factory instances, each with its own SchemaStore and code model, may run concurrently; sharing a single mutable generation session across threads is not promised. Forward references through an array property should establish the array item using normal singularization before resolving a descendant. CI reports aggregate line, branch and instruction coverage.

## Coverage policy

Maven verify enforces aggregate JaCoCo coverage of at least 90% lines and 80% branches. The measured baseline after 53 tests is 94.24% lines and 81.51% branches on Linux. The longer-term branch target of 85% remains open. Android Parcelable output, malformed reference cycles and specialized configuration combinations remain outside the verified scope.

## Verified consumer interfaces

The installed thin JAR has passed Maven, Gradle 8.14.3, CLI and Java API generation/compilation/runtime probes with upstream 1.3.3. The Maven consumer test using the same baseline-built binary also passes with upstream 1.2.2, 1.3.1 and 1.3.2. Upstream 1.3.0's Maven plugin fails independently of this extension.

## Upstream parity

`NestedObjectRule` copies the body of upstream `ObjectRule`. A parity test generates the same object schema as an upstream top-level class and as a nested class and requires identical class bodies, so changing the upstream baseline reveals drift. These are targeted integration tests, not exhaustive backward-compatibility guarantees. See consumer-tests/README.md.
