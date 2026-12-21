#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
version="${1:-$(python scripts/project-version.py)}"
upstream="${2:-1.3.3}"
base="$PWD"
work="$base/consumer-tests/standalone"
mkdir -p "$work/target"
mvn -B -ntp -f "$work/pom.xml" -Dextension.version="$version" -Dupstream.version="$upstream" \
    org.apache.maven.plugins:maven-dependency-plugin:3.11.0:build-classpath \
    -Dmdep.outputFile="$work/target/classpath.txt"
cp="$(cat "$work/target/classpath.txt")"
schema="$base/consumer-tests/shared/schema/Order.json"
probe="$base/consumer-tests/maven/src/test/java/example/consumer/ConsumerProbe.java"
for mode in cli api; do
    out="$work/target/$mode"
    mkdir -p "$out/generated" "$out/classes"
    if [ "$mode" = cli ]; then
        java -cp "$cp" org.jsonschema2pojo.cli.Jsonschema2PojoCLI \
            --source "$schema" --target "$out/generated" --package example.generated \
            --custom-rule-factory io.github.wigbam.jsonschema2pojo.nested.NestedClassesRuleFactory --omit-generated-annotation
    else
        javac -cp "$cp" -d "$out/classes" "$work/ApiGenerator.java"
        java -cp "$out/classes:$cp" example.consumer.ApiGenerator "$schema" "$out/generated"
        grep -q "Custom consumer marker" "$out/generated/example/generated/Order.java"
    fi
    mapfile -t sources < <(find "$out/generated" -name '*.java' -type f | sort)
    javac -cp "$cp" -d "$out/classes" "${sources[@]}" "$probe"
    java -cp "$out/classes:$cp" example.consumer.ConsumerProbe
    echo "$mode consumer passed"
done
