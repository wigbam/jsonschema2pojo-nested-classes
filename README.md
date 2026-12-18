# jsonschema2pojo Nested Classes

Independent Apache-2.0 extension for generating Java static nested classes via the official custom RuleFactory API.

**Status:** experimental proof of concept; not published. Requires Java 17+ (upstream 1.3.3 baseline).

Origin: [PR #1380](https://github.com/joelittlejohn/jsonschema2pojo/pull/1380).

Build: `mvn clean verify`. For local experimentation `mvn install`, add `io.github.wigbam:jsonschema2pojo-nested-classes:0.1.0-SNAPSHOT` as a dependency of the jsonschema2pojo Maven plugin and select `io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory` as `customRuleFactory`.

See [architecture and known limitations](docs/architecture.md).
