# Development instructions

Use JDK 17+, Maven and unmodified jsonschema2pojo 1.3.3. Main code targets Java 8 (`--release 8`): no records, switch expressions, pattern matching, `var` or Java 9+ APIs there; tests may use Java 17. No reflection into private internals or global mutable state. Preserve upstream attribution. Require compilation and behavioral tests. Publish only after green CI and release approval.
