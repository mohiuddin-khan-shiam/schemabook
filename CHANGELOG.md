# Changelog

All notable changes to `schemabook` will be documented in this file.

## [0.1.0] - 2026-12-27

### Added
- Zero-dependency Java 21 migration planner and validator (`io.schemabook`).
- Versioned (`V`), repeatable (`R`), and undo (`U`) filename parser with cross-platform LF-normalized SHA-256 digests.
- Ordering, duplicate, gap, empty-file, and rollback pairing checks (`SB001`, `SB101`–`SB107`).
- Comment- and string-literal-aware SQL safety linter (`SB201`–`SB211`).
- Minimal strict JSON codec and `schemabook.lock.json` drift auditor (`SB301`–`SB304`).
- `text`, `json`, `markdown`, and SARIF 2.1.0 report formatters.
- Deterministic CLI commands: `plan`, `validate`, `lint`, `lock`, and `report`.
- JUnit 5 test suite and GitHub Actions CI/maintenance workflows.

### Verification Note
- Local execution was skipped because JDK/Maven were unavailable on the authoring host (`NOT EXECUTED LOCALLY — CI-pending`).
