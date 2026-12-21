# jsonschema2pojo Nested Classes

[![CI](https://github.com/wigbam/jsonschema2pojo-nested-classes/actions/workflows/ci.yml/badge.svg)](https://github.com/wigbam/jsonschema2pojo-nested-classes/actions/workflows/ci.yml)
[![Consumer integration](https://github.com/wigbam/jsonschema2pojo-nested-classes/actions/workflows/consumer.yml/badge.svg)](https://github.com/wigbam/jsonschema2pojo-nested-classes/actions/workflows/consumer.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.wigbam/jsonschema2pojo-nested-classes)](https://central.sonatype.com/artifact/io.github.wigbam/jsonschema2pojo-nested-classes)

An independent custom RuleFactory extension for [jsonschema2pojo](https://github.com/joelittlejohn/jsonschema2pojo). Generates public static nested classes for object subschemas while retaining the upstream generator for other types. Based on [PR #1380](https://github.com/joelittlejohn/jsonschema2pojo/pull/1380).

**Checkout version:** 1.0.0-SNAPSHOT. See [architecture and limitations](docs/architecture.md).

## Compatibility

- **Java:** the extension needs no newer Java than jsonschema2pojo itself. It is compiled for Java 8, so it runs with jsonschema2pojo 1.2.x on Java 8 or later and with 1.3.x on Java 17 or later (which 1.3.x requires). CI runs the Maven, Gradle, CLI and Java API consumers on a real Java 8 JVM with 1.2.2. The generated code has no dependency on this extension.
- **Building the extension** from source needs JDK 17 or later (the tests use Java 17); the published JAR still targets Java 8.
- **jsonschema2pojo:** built against 1.3.3. CI runs the full regression suite and a Maven consumer test with 1.2.2, 1.3.1, 1.3.2 and 1.3.3.
- **jsonschema2pojo 1.3.0** is not supported with Maven: its Maven plugin fails on its own (`NoClassDefFoundError: org/codehaus/plexus/util/DirectoryScanner`), with or without this extension. Use 1.3.1 or later.
- Versions before 1.2.2 are untested.

## Example

A schema named Order.json:

```json
{
  "type": "object",
  "properties": {
    "address": {
      "type": "object",
      "properties": { "city": { "type": "string" } }
    }
  }
}
```

With the extension:

```java
public class Order {
    private Address address;

    public static class Address {
        private String city;
        // generated accessors and other methods
    }
    // generated accessors and other methods
}
```

## Installation

The extension uses the following Maven coordinates: `io.github.wigbam:jsonschema2pojo-nested-classes:1.0.0-SNAPSHOT`. Add it to the classpath of the jsonschema2pojo generator (not your application) and select the custom rule factory; no upstream configuration flag is required.

The examples use the version of this checkout. For a SNAPSHOT checkout, build and install locally first; for published versions, use the Maven Central badge above and the corresponding release tag.

### Building from source

To build and install the extension locally:

```sh
git clone https://github.com/wigbam/jsonschema2pojo-nested-classes.git
cd jsonschema2pojo-nested-classes
mvn clean install
```

## Maven

Add the extension to the generator plugin's dependencies, not your application's runtime dependencies:

```xml
<plugin>
  <groupId>org.jsonschema2pojo</groupId>
  <artifactId>jsonschema2pojo-maven-plugin</artifactId>
  <version>1.3.3</version>
  <dependencies>
    <dependency>
      <groupId>io.github.wigbam</groupId>
      <artifactId>jsonschema2pojo-nested-classes</artifactId>
      <version>1.0.0-SNAPSHOT</version>
    </dependency>
  </dependencies>
  <configuration>
    <sourceDirectory>${project.basedir}/src/main/resources/schema</sourceDirectory>
    <targetPackage>example.generated</targetPackage>
    <customRuleFactory>io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory</customRuleFactory>
    <includeGeneratedAnnotation>false</includeGeneratedAnnotation>
  </configuration>
  <executions><execution><goals><goal>generate</goal></goals></execution></executions>
</plugin>
```

Add the annotation/data-binding dependencies required by your generator configuration (for example Jackson databind). See the [complete tested Maven consumer](consumer-tests/maven/pom.xml).

## Gradle (Groovy DSL)

```groovy
buildscript {
    repositories {
        mavenLocal() // only needed for a local build
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        classpath 'org.jsonschema2pojo:jsonschema2pojo-gradle-plugin:1.3.3'
        classpath 'io.github.wigbam:jsonschema2pojo-nested-classes:1.0.0-SNAPSHOT'
    }
}
apply plugin: 'java'
apply plugin: 'jsonschema2pojo'

jsonSchema2Pojo {
    source = files('src/main/resources/schema')
    targetPackage = 'example.generated'
    customRuleFactory = 'io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory'
    includeGeneratedAnnotation = false
}
```

See the [tested Gradle consumer](consumer-tests/gradle/build.gradle). The plugin ID `jsonschema2pojo` works with every supported upstream version; the newer ID `org.jsonschema2pojo` is missing from the upstream 1.3.1 Gradle plugin. The tested Gradle version is 8.14.3.

## CLI and Java API

For the CLI, put the extension JAR alongside the upstream CLI and its runtime dependencies on the Java classpath:

```sh
java -cp "$CP" org.jsonschema2pojo.cli.Jsonschema2PojoCLI \
  --source Order.json --target generated --package example.generated \
  --custom-rule-factory io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory \
  --omit-generated-annotation
```

For direct Java API use, include both jsonschema2pojo-core and the extension (core is a provided dependency of the extension):

```java
com.sun.codemodel.JCodeModel model = new com.sun.codemodel.JCodeModel();
org.jsonschema2pojo.SchemaMapper mapper = new org.jsonschema2pojo.SchemaMapper(
    new io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory(),
    new org.jsonschema2pojo.SchemaGenerator());
mapper.generate(model, "Order", "example.generated",
    java.nio.file.Paths.get("Order.json").toUri().toURL());
model.build(java.nio.file.Files.createDirectories(
    java.nio.file.Paths.get("generated")).toFile());
```

See [standalone consumer verification](scripts/test-standalone.sh).

## Semantics

- Object document roots remain top-level; ordinary inline object schemas nest in their lexical owner.
- Shared definitions belong to the document class rather than the first referencing property.
- Explicit `javaType` and `existingJavaType` keep their upstream meaning.
- Generated class and enum binary names are unique within their package, ignoring case (`Outer$Name.class` files share a directory), so `theURL` and `theUrl` become `TheURL` and `TheUrl__1`. Literal dollar signs in identifiers cannot collide with actual nesting paths. Explicit `javaType` binary-name conflicts fail rather than being renamed.
- `NestedClassesRuleFactory` can be subclassed to combine nesting with other customisations. Overriding `getSchemaRule()`, `getTypeRule()` or `getEnumRule()` without delegating to it disables nesting for those schemas.
- Root arrays and definitions-only documents do not receive artificial wrapper classes.
- An external fragment may cause generation of its containing object document.
- Legacy non-pointer reference paths retain a compatibility fallback. Android Parcelable, malformed reference cycles and all specialised upstream settings are not exhaustively verified.

## Development

```sh
mvn clean verify
```

CI exercises 76 generated-source and rule-level tests, generated Java compilation and runtime behavior, JDK 17/21/25 for the build, a Java 8 runtime for jsonschema2pojo 1.2.x consumers, Linux/Windows/macOS, four actual consumer interfaces, and mandatory JaCoCo coverage of 90% lines and 80% branches. For release procedure see [release documentation](docs/release.md).

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
