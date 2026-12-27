# schemabook

Enterprise database migration planner, SQL ordering validator, SHA-256 checksum drift auditor, and destructive-change safety linter — written in pure **Java 21** with **zero runtime dependencies**.

> **Local verification status:** `NOT EXECUTED LOCALLY (JDK/build tool unavailable — CI-pending)`. Neither JDK (`java`/`javac`) nor Maven (`mvn`) was installed on the authoring Windows machine. All source files, imports, types, brace balance, and Maven coordinates were statically audited, and full `mvn -B test package` verification is wired in `.github/workflows/ci.yml` on `ubuntu-latest` (Temurin Java 21).

## Features

- **Migration Filename Parsing (`V`, `R`, `U`):** Parses versioned (`V001__init.sql`, `V1.2_10__add_index.sql`), repeatable (`R__views.sql`), and undo (`U002__undo_add_users.sql`) filenames into deterministic execution order.
- **Ordering & Rollback Validation:** Flags unrecognized SQL files (`SB001`), duplicate versions (`SB101`), duplicate repeatable names (`SB102`), sequence gaps (`SB103`), mixed version schemes (`SB104`), missing undo pairs (`SB105`), orphan undo files (`SB106`), and empty migrations (`SB107`).
- **SHA-256 Checksum Lockfile (`schemabook.lock.json`):** Normalizes CRLF/LF line endings for cross-platform determinism and audits modified migrations (`SB301`), missing locked files (`SB302`), newly added migrations (`SB303`), and out-of-order inserts (`SB304`). Refuses to overwrite a drifted lockfile without `--force`.
- **SQL Safety Linter:** Strips `--` / `/* ... */` comments and masks single-quoted string literals while preserving accurate line numbers. Flags `DROP TABLE` without/with `IF EXISTS` (`SB201`/`SB202`), `DROP COLUMN` (`SB203`/`SB204`), `TRUNCATE` (`SB205`), `ALTER COLUMN TYPE` / `MODIFY COLUMN` (`SB206`), `DELETE` without `WHERE` (`SB207`), `UPDATE` without `WHERE` (`SB208`), `DROP INDEX/VIEW/SCHEMA/DATABASE` without `IF EXISTS` (`SB209`), `CREATE TABLE` without `IF NOT EXISTS` (`SB210`), and `ADD ... NOT NULL` without `DEFAULT` (`SB211`).
- **Report Formats:** `text`, `json`, `markdown`, and **SARIF 2.1.0** (ready for GitHub Code Scanning).
- **Deterministic Exit Codes:** `0` pass, `1` blocking finding (error, or warning with `--strict`), `2` CLI usage / format / I/O error.

## Quick Start (requires JDK 21 + Maven)

```bash
mvn -B test package

# Inspect deterministic execution plan
java -jar target/schemabook-0.1.0.jar plan examples/migrations

# Validate ordering, undo coverage, and SHA-256 lockfile drift
java -jar target/schemabook-0.1.0.jar validate examples/migrations --format json

# Create or refresh lockfile
java -jar target/schemabook-0.1.0.jar lock examples/migrations

# Lint risky migrations and export SARIF 2.1.0
java -jar target/schemabook-0.1.0.jar lint examples/risky --format sarif --out findings.sarif

# Full combined report (ordering + drift + lint)
java -jar target/schemabook-0.1.0.jar report examples/migrations --format markdown --strict
```

## CLI Reference

| Command | Description |
| --- | --- |
| `plan [dir]` | Show execution order and lockfile state |
| `validate [dir]` | Validate filenames, ordering, gaps, undo pairing, and lockfile drift |
| `lint [dir]` | Scan SQL files for destructive DDL and unguarded DML |
| `lock [dir]` | Write `schemabook.lock.json` (refuses drift overwrite without `--force`) |
| `report [dir]` | Run full validation, drift audit, and SQL lint |

Common flags: `--format text|json|markdown|sarif`, `--lock <file>`, `--out <file>`, `--strict`, `--require-undo`, `--force`, `--version`, `--help`.

## Rule Catalogue

| Rule | Default Severity | Description |
| --- | --- | --- |
| `SB001` | WARNING | Unrecognized migration filename convention |
| `SB101` | ERROR | Duplicate versioned/undo migration version |
| `SB102` | ERROR | Duplicate repeatable migration description |
| `SB103` | WARNING | Version sequence gap in single-part integer versions |
| `SB104` | INFO | Mixed versioning scheme |
| `SB105` | INFO / WARNING | Missing paired undo migration (`WARNING` with `--require-undo`) |
| `SB106` | WARNING | Orphan undo migration with no matching versioned file |
| `SB107` | WARNING | Empty migration file |
| `SB201` | ERROR | `DROP TABLE` without `IF EXISTS` |
| `SB202` | WARNING | `DROP TABLE IF EXISTS` |
| `SB203` | WARNING | `DROP COLUMN` without `IF EXISTS` |
| `SB204` | WARNING | `DROP COLUMN IF EXISTS` |
| `SB205` | ERROR | `TRUNCATE` table statement |
| `SB206` | WARNING | `ALTER COLUMN TYPE` / `MODIFY COLUMN` |
| `SB207` | ERROR | `DELETE FROM` without `WHERE` |
| `SB208` | ERROR | `UPDATE ... SET` without `WHERE` |
| `SB209` | WARNING | `DROP INDEX/VIEW/SCHEMA/DATABASE/TRIGGER/FUNCTION` without `IF EXISTS` |
| `SB210` | INFO | `CREATE TABLE` without `IF NOT EXISTS` |
| `SB211` | WARNING | `ALTER TABLE ADD ... NOT NULL` without `DEFAULT` |
| `SB301` | ERROR | SHA-256 checksum drift against lockfile |
| `SB302` | ERROR | Locked migration missing from disk |
| `SB303` | INFO | New unlocked migration pending lock update |
| `SB304` | WARNING | Out-of-order migration inserted before highest locked version |

## Project Structure

```text
src/main/java/io/schemabook/
├── Main.java
├── cli/Cli.java
├── model/{AuditReport,Finding,MigrationFile,MigrationType,Severity}.java
├── parser/{MigrationParser,OrderingValidator}.java
├── lint/SqlLinter.java
├── lock/{JsonCodec,LockfileManager}.java
└── report/ReportFormatter.java
src/test/java/io/schemabook/
├── MigrationParserTest.java
├── OrderingValidatorTest.java
├── SqlLinterTest.java
├── LockfileManagerTest.java
└── ReportFormatterAndCliTest.java
examples/
├── migrations/   # Clean example with precomputed schemabook.lock.json
└── risky/        # Intentional destructive DDL & gap demo
```

## License

MIT License — Copyright (c) 2026 S. M. Mohiuddin Khan Shiam. See [LICENSE](LICENSE).
