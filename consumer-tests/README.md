# Consumer tests

Build and install the extension from the repository root using JDK 17 or later:

```sh
mvn clean install
VERSION="$(python scripts/project-version.py)"
python scripts/check-jar.py "target/jsonschema2pojo-nested-classes-$VERSION.jar"
```

## Default consumers (jsonschema2pojo 1.3.3, JDK 17+)

Run from the repository root with Maven and Gradle 8.14.3:

```sh
mvn -f consumer-tests/maven/pom.xml "-Dextension.version=$VERSION" clean verify
gradle --no-daemon -p consumer-tests/gradle "-PextensionVersion=$VERSION" clean test
bash scripts/test-standalone.sh
```

## Java 8 consumers (jsonschema2pojo 1.2.2)

First build and install the same extension JAR with JDK 17 or later as above. Then switch `JAVA_HOME` and `PATH` to a Java 8 JDK, using Maven and Gradle versions that run on Java 8 (CI uses Gradle 8.14.3). Run the following from the repository root:

```sh
java -version
mvn -version
VERSION="$(python scripts/project-version.py)"
mvn -f consumer-tests/maven/pom.xml "-Dextension.version=$VERSION" -Dupstream.version=1.2.2 clean verify
bash scripts/test-standalone.sh "$VERSION" 1.2.2
gradle --no-daemon -p consumer-tests/gradle "-PextensionVersion=$VERSION" -PupstreamVersion=1.2.2 clean test
```

The upstream version override is required because the consumer defaults to upstream 1.3.3, which needs Java 17. The consumer Java sources are Java 8-compatible; Maven and Gradle select the compilation level according to the JDK running them.

## Verification scope

Each consumer uses the installed extension JAR and an actual upstream entry point. The Java probe imports generated nested types directly, verifies static/public modifiers and a Jackson round trip. The standalone Java API consumer exercises an externally subclassed factory and custom description rule.

The compatibility workflow runs the Maven consumer against 1.2.2, 1.3.1, 1.3.2 and 1.3.3 using the baseline-built binary. Separately, it recompiles the extension and runs the full regression suite against each tested upstream API on JDK 17. The Java 8 job builds with JDK 17, then runs the Maven, Gradle, CLI and Java API consumers with 1.2.2 on a real Java 8 JVM. The full regression suite is not run on Java 8. Version 1.3.0 is excluded because its Maven plugin fails without the extension too. These checks are not a guarantee of compatibility with every upstream configuration.
