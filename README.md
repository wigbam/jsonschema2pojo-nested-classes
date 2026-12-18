# jsonschema2pojo Nested Classes

[![CI](https://github.com/wigbam/jsonschema2pojo-nested-classes/actions/workflows/ci.yml/badge.svg)](https://github.com/wigbam/jsonschema2pojo-nested-classes/actions/workflows/ci.yml)
[![Consumer integration](https://github.com/wigbam/jsonschema2pojo-nested-classes/actions/workflows/consumer.yml/badge.svg)](https://github.com/wigbam/jsonschema2pojo-nested-classes/actions/workflows/consumer.yml)

An independent custom RuleFactory extension for [jsonschema2pojo](https://github.com/joelittlejohn/jsonschema2pojo). Generates public static nested classes for object subschemas while retaining the upstream generator for other types. Based on [PR #1380](https://github.com/joelittlejohn/jsonschema2pojo/pull/1380).

**Version:** 1.0.0 (first release; publication pending until the Central deployment is published). Java 17+ is required for the generator. Baseline upstream 1.3.3; Maven consumer smoke test also passed with 1.3.2. See [architecture and limitations](docs/architecture.md).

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

Until version 1.0.0 is available in Maven Central, build and install locally:

```sh
git clone https://github.com/wigbam/jsonschema2pojo-nested-classes.git
cd jsonschema2pojo-nested-classes
mvn clean install
```

Coordinates: `io.github.wigbam:jsonschema2pojo-nested-classes:1.0.0`. Selecting the custom rule factory enables nesting; no upstream configuration flag is required.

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
      <version>1.0.0</version>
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
        classpath 'io.github.wigbam:jsonschema2pojo-nested-classes:1.0.0'
    }
}
apply plugin: 'java'
apply plugin: 'org.jsonschema2pojo'

jsonSchema2Pojo {
    source = files('src/main/resources/schema')
    targetPackage = 'example.generated'
    customRuleFactory = 'io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory'
    includeGeneratedAnnotation = false
}
```

See the [tested Gradle consumer](consumer-tests/gradle/build.gradle). The tested Gradle version is 8.14.3.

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
var model = new com.sun.codemodel.JCodeModel();
var mapper = new org.jsonschema2pojo.SchemaMapper(
    new io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory(),
    new org.jsonschema2pojo.SchemaGenerator());
mapper.generate(model, "Order", "example.generated",
    java.nio.file.Path.of("Order.json").toUri().toURL());
model.build(java.nio.file.Files.createDirectories(
    java.nio.file.Path.of("generated")).toFile());
```

See [standalone consumer verification](scripts/test-standalone.sh).

## Semantics

- Object document roots remain top-level; ordinary inline object schemas nest in their lexical owner.
- Shared definitions belong to the document class rather than the first referencing property.
- Explicit `javaType` and `existingJavaType` keep their upstream meaning.
- Root arrays and definitions-only documents do not receive artificial wrapper classes.
- An external fragment may cause generation of its containing object document.
- Legacy non-pointer reference paths retain a compatibility fallback. Android Parcelable, malformed reference cycles and all specialised upstream settings are not exhaustively verified.

## Development

```sh
mvn clean verify
```

CI exercises 50 tests, generated Java compilation and runtime behavior, JDK 17/21/25, Linux/Windows/macOS, four actual consumer interfaces, and mandatory JaCoCo coverage of 90% lines and 80% branches. For release procedure see [release documentation](docs/release.md).

Apache License 2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
