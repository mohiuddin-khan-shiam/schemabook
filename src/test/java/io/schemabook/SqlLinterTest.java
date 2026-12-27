package io.schemabook;

import io.schemabook.lint.SqlLinter;
import io.schemabook.model.Finding;
import io.schemabook.model.MigrationFile;
import io.schemabook.model.MigrationType;
import io.schemabook.model.Severity;
import io.schemabook.parser.MigrationParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlLinterTest {

    private static MigrationFile sqlFile(String name, String sql) {
        return new MigrationFile(
                Path.of(name),
                name,
                MigrationType.VERSIONED,
                "001",
                List.of(1),
                "test",
                sql,
                MigrationParser.sha256Hex(sql)
        );
    }

    @Test
    void flagsDestructiveDdlAndUnguardedDml() {
        String sql = """
                DROP TABLE legacy_users;
                DROP TABLE IF EXISTS temp_cache;
                ALTER TABLE users DROP COLUMN phone;
                TRUNCATE TABLE audit_logs;
                ALTER TABLE orders ALTER COLUMN amount TYPE NUMERIC(12, 2);
                DELETE FROM sessions;
                UPDATE users SET active = false;
                ALTER TABLE accounts ADD COLUMN tenant_id INT NOT NULL;
                """;
        List<Finding> findings = SqlLinter.lint(sqlFile("V005__risky.sql", sql));
        List<String> ids = findings.stream().map(Finding::ruleId).toList();
        assertTrue(ids.contains("SB201"));
        assertTrue(ids.contains("SB202"));
        assertTrue(ids.contains("SB203"));
        assertTrue(ids.contains("SB205"));
        assertTrue(ids.contains("SB206"));
        assertTrue(ids.contains("SB207"));
        assertTrue(ids.contains("SB208"));
        assertTrue(ids.contains("SB211"));
    }

    @Test
    void ignoresCommentsAndStringLiterals() {
        String sql = """
                -- DROP TABLE users;
                /* TRUNCATE TABLE audit_logs; */
                CREATE TABLE IF NOT EXISTS notes (
                    id INT PRIMARY KEY,
                    body TEXT DEFAULT 'Do not run DELETE FROM users without WHERE'
                );
                DELETE FROM notes WHERE id = 1;
                UPDATE notes SET body = 'ok' WHERE id = 2;
                """;
        List<Finding> findings = SqlLinter.lint(sqlFile("V001__clean.sql", sql));
        assertEquals(0L, findings.stream().filter(f -> f.severity() == Severity.ERROR).count());
        assertEquals(0L, findings.stream().filter(f -> f.severity() == Severity.WARNING).count());
    }

    @Test
    void preservesAccurateLineNumbers() {
        String sql = "\n\n-- comment line 3\nDROP TABLE old_table;\n";
        List<Finding> findings = SqlLinter.lint(sqlFile("V002__drop.sql", sql));
        assertEquals(1, findings.size());
        assertEquals("SB201", findings.get(0).ruleId());
        assertEquals(4, findings.get(0).line());
    }
}
