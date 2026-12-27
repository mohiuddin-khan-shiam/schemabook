# Contributing to schemabook

Thank you for your interest in contributing!

1. Fork the repository and create a branch from `main`.
2. Keep **zero mandatory runtime dependencies** — test-scope dependencies only (JUnit 5).
3. Add or update JUnit 5 tests under `src/test/java/io/schemabook/` for every behavior change.
4. Run `mvn -B test package` locally on Java 21 before opening a pull request.
5. Ensure commit messages describe *why* the change is made.
