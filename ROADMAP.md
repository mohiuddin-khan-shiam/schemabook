# Roadmap

- [ ] Execute first GitHub Actions CI build on Temurin Java 21 and verify 100% JUnit 5 pass rate.
- [ ] Add dialect-specific lint profiles (`postgres`, `mysql`, `sqlite`).
- [ ] Add `--baseline <version>` support for legacy repositories migrating onto `schemabook`.
- [ ] Add inline directive suppression comments (e.g., `-- schemabook:ignore SB202`).
- [ ] Support `schemabook diff <old.lock.json> <new.lock.json>` for PR review summaries.
- [ ] Publish GraalVM native-image release binaries once CI workflows are verified.
