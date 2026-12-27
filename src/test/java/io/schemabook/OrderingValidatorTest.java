package io.schemabook;

import io.schemabook.model.Finding;
import io.schemabook.model.MigrationFile;
import io.schemabook.model.MigrationType;
import io.schemabook.model.Severity;
import io.schemabook.parser.MigrationParser;
import io.schemabook.parser.OrderingValidator;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderingValidatorTest {

    private static MigrationFile file(String name, MigrationType type, String version, List<Integer> parts, String desc, String sql) {
        return new MigrationFile(
                Path.of(name),
                name,
                type,
                version,
                parts,
                desc,
                sql,
                MigrationParser.sha256Hex(sql)
        );
    }

    @Test
    void acceptsSequentialMigrationsWithPairedUndo() {
        List<MigrationFile> list = List.of(
                file("V001__init.sql", MigrationType.VERSIONED, "001", List.of(1), "init", "CREATE TABLE IF NOT EXISTS a (id INT);"),
                file("V002__users.sql", MigrationType.VERSIONED, "002", List.of(2), "users", "CREATE TABLE IF NOT EXISTS u (id INT);"),
                file("U001__undo_init.sql", MigrationType.UNDO, "001", List.of(1), "undo init", "DROP TABLE IF EXISTS a;"),
                file("U002__undo_users.sql", MigrationType.UNDO, "002", List.of(2), "undo users", "DROP TABLE IF EXISTS u;")
        );
        List<Finding> findings = OrderingValidator.validate(list, true);
        assertTrue(findings.isEmpty(), () -> "Expected no findings, got: " + findings);
    }

    @Test
    void detectsDuplicateVersionsAndRepeatableNames() {
        List<MigrationFile> list = List.of(
                file("V001__init.sql", MigrationType.VERSIONED, "001", List.of(1), "init", "SELECT 1;"),
                file("V1__duplicate.sql", MigrationType.VERSIONED, "1", List.of(1), "duplicate", "SELECT 2;"),
                file("R__views.sql", MigrationType.REPEATABLE, "", List.of(), "views", "SELECT 3;"),
                file("R__Views.sql", MigrationType.REPEATABLE, "", List.of(), "Views", "SELECT 4;")
        );
        List<Finding> findings = OrderingValidator.validate(list, false);
        assertTrue(findings.stream().anyMatch(f -> "SB101".equals(f.ruleId()) && f.severity() == Severity.ERROR));
        assertTrue(findings.stream().anyMatch(f -> "SB102".equals(f.ruleId()) && f.severity() == Severity.ERROR));
    }

    @Test
    void detectsVersionGapOrphanUndoMissingUndoAndEmptyFile() {
        List<MigrationFile> list = List.of(
                file("V001__init.sql", MigrationType.VERSIONED, "001", List.of(1), "init", "SELECT 1;"),
                file("V003__skip.sql", MigrationType.VERSIONED, "003", List.of(3), "skip", "   "),
                file("U002__orphan.sql", MigrationType.UNDO, "002", List.of(2), "orphan", "SELECT 1;")
        );
        List<Finding> findings = OrderingValidator.validate(list, true);
        assertTrue(findings.stream().anyMatch(f -> "SB103".equals(f.ruleId())));
        assertTrue(findings.stream().anyMatch(f -> "SB106".equals(f.ruleId())));
        assertTrue(findings.stream().anyMatch(f -> "SB107".equals(f.ruleId())));
        long missingUndoWarnings = findings.stream()
                .filter(f -> "SB105".equals(f.ruleId()) && f.severity() == Severity.WARNING)
                .count();
        assertEquals(2L, missingUndoWarnings);
    }
}
