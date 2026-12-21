# Architecture

Override SchemaRule and TypeRule; delegate scalar types, top-level objects and explicit Java types to upstream. Adapt ObjectRule only for nested objects and ArrayRule to preserve lexical context. No upstream binary changes. A foreign object document is generated before a referenced fragment when an owner has not yet been established. Root arrays and definitions-only documents use package scope; no synthetic root is created. Cached generated types are reused. The original PR fixtures are preserved in src/test/resources/pr1380. Known limitations are documented below. Derived from upstream 1.3.3 and PR #1380.

## Lexical ownership

For standard JSON pointers, recover object ownership from the nearest generated lexical ancestor rather than the referring class. Missing object ancestors can be generated when resolving forward references. Definitions belong to their document class; explicit Java types and object elements of root arrays own their own children. Non-pointer legacy references retain a compatibility fallback. Enum generation delegates to upstream with enclosing-name collision protection and ownership selection.

## Naming

Nested class and enum names must differ, ignoring case, from the enclosing classes and from every sibling member type, because codemodel and the file system treat `Outer$Name.class` names case-insensitively. A clash is resolved with the upstream suffixes (`__1` for classes, `_` for enums). The package-wide binary-name check also distinguishes literal dollar signs from nesting separators, covers root and nested types, and reserves names of default inner builders. Explicit Java type names are not renamed: conflicting binary names fail generation. An unexpected clash fails generation instead of reusing a class generated from a different schema.

## Test scope

Focused rule-level tests complement generated-source compilation and runtime tests. Independent factory instances, each with its own SchemaStore and code model, may run concurrently; sharing a single mutable generation session across threads is not promised. Forward references through an array property should establish the array item using normal singularization before resolving a descendant. CI reports aggregate line, branch and instruction coverage.

## Coverage policy

Maven verify enforces aggregate JaCoCo coverage of at least 90% lines and 80% branches. The measured baseline after 76 tests is 98.12% lines and 90.70% branches. The 90% aspirational branch target is met; the mandatory thresholds remain unchanged. Parcelable generation is tested at source and CodeModel level; Android compilation/runtime, malformed reference cycles and specialized configuration combinations remain outside the verified scope.

## Java version

Main code is compiled with `--release 8` so the extension runs wherever jsonschema2pojo does: Java 8 for 1.2.x and Java 17 for 1.3.x. Tests are compiled for Java 17 (`maven.compiler.testRelease`), so building the project needs JDK 17 or later. Main code must therefore avoid newer syntax (records, switch expressions, pattern matching, `var`) and Java 9+ APIs; `--release 8` rejects the APIs at compile time, `scripts/check-jar.py` and the release bundle check reject any class newer than Java 8, and the Java 8 CI job runs the real consumers on Java 8. The distributable JAR is compiled against 1.3.3. CI exercises that same baseline-built binary through the Maven consumer with 1.2.2, 1.3.1, 1.3.2 and 1.3.3, and through all four consumer interfaces on Java 8 with 1.2.2. Separately, CI recompiles the extension against each of the four upstream versions and runs the full regression suite using JDK 17. The full regression suite is not run against the unchanged distributable binary on every upstream version or on Java 8.

## Verified consumer interfaces

The installed thin JAR has passed Maven, Gradle 8.14.3, CLI and Java API generation/compilation/runtime probes with upstream 1.3.3. The Maven consumer test using the same baseline-built binary also passes with upstream 1.2.2, 1.3.1 and 1.3.2. The full regression suite also passes when compiled and run against each of those four upstream versions. Upstream 1.3.0's Maven plugin fails independently of this extension.

## Upstream parity

`NestedObjectRule` copies the body of upstream `ObjectRule`. Parity tests generate the same object schema as an upstream top-level class and as a nested class and require equivalent class bodies after normalizing nesting-specific qualifications and serialVersionUID, so changing the upstream baseline reveals drift. These are targeted integration tests, not exhaustive backward-compatibility guarantees. See consumer-tests/README.md.

## Known limitations

- Root arrays and definitions-only documents have no enclosing object, so their object schemas are generated as top-level classes; no synthetic wrapper class is created.
- A reference into another document can cause that document's root class to be generated so that the referenced fragment has an owner.
- Non-pointer reference paths (for example `#definitions.address` with custom `refFragmentPathDelimiters`) use a compatibility fallback: their class nests in the referring class when that class belongs to the same document, otherwise in the document's root class, rather than in their lexical owner.
- Schemas with an explicit `javaType` or `existingJavaType` keep their upstream meaning and are never nested.
- References whose JSON pointer contains percent-encoded characters (such as `%20`) fail with `Path not present`, as they do in upstream jsonschema2pojo.
- Android Parcelable output, malformed reference cycles and many combinations of specialised upstream settings are not exhaustively verified.
- With Maven, jsonschema2pojo 1.3.0 is not supported because its own Maven plugin fails; versions before 1.2.2 are untested.
