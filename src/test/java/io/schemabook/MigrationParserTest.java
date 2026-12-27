package io.schemabook;

import io.schemabook.model.MigrationFile;
import io.schemabook.model.MigrationType;
import io.schemabook.parser.MigrationParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationParserTest {

    @Test
    void parsesVersionedRepeatableAndUndoFilenames() {
        Optional<MigrationParser.ParsedName> v = MigrationParser.parseFileName("V001__init_schema.sql");
        assertTrue(v.isPresent());
        assertEquals(MigrationType.VERSIONED, v.get().type());
        assertEquals("001", v.get().version());
        assertEquals(List.of(1), v.get().versionParts());
        assertEquals("init schema", v.get().description());

        Optional<MigrationParser.ParsedName> multi = MigrationParser.parseFileName("V1.2_10__add_index.sql");
        assertTrue(multi.isPresent());
        assertEquals(List.of(1, 2, 10), multi.get().versionParts());

        Optional<MigrationParser.ParsedName> r = MigrationParser.parseFileName("R__active_users_view.sql");
        assertTrue(r.isPresent());
        assertEquals(MigrationType.REPEATABLE, r.get().type());
        assertEquals("", r.get().version());
        assertEquals("active users view", r.get().description());

        Optional<MigrationParser.ParsedName> u = MigrationParser.parseFileName("U002__undo_add_users.sql");
        assertTrue(u.isPresent());
        assertEquals(MigrationType.UNDO, u.get().type());
        assertEquals("002", u.get().version());
    }

    @Test
    void rejectsInvalidFilenames() {
        assertTrue(MigrationParser.parseFileName("001__missing_prefix.sql").isEmpty());
        assertTrue(MigrationParser.parseFileName("V001_single_underscore.sql").isEmpty());
        assertTrue(MigrationParser.parseFileName("V001__no_extension.txt").isEmpty());
        assertTrue(MigrationParser.parseFileName("X001__unknown_type.sql").isEmpty());
        assertTrue(MigrationParser.parseFileName("").isEmpty());
        assertTrue(MigrationParser.parseFileName(null).isEmpty());
    }

    @Test
    void computesDeterministicChecksumAcrossLineEndings() {
        String lf = "CREATE TABLE IF NOT EXISTS users (\n  id INT PRIMARY KEY\n);\n";
        String crlf = "CREATE TABLE IF NOT EXISTS users (\r\n  id INT PRIMARY KEY\r\n);\r\n";
        String hashLf = MigrationParser.sha256Hex(lf);
        String hashCrlf = MigrationParser.sha256Hex(crlf);
        assertEquals(64, hashLf.length());
        assertEquals(hashLf, hashCrlf);
    }

    @Test
    void scansDirectoryInDeterministicExecutionOrder(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("U002__undo_users.sql"), "DROP TABLE IF EXISTS users;\n", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("V010__orders.sql"), "CREATE TABLE IF NOT EXISTS orders (id INT);\n", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("V002__users.sql"), "CREATE TABLE IF NOT EXISTS users (id INT);\n", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("R__views.sql"), "CREATE OR REPLACE VIEW v AS SELECT 1;\n", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("notes.sql"), "-- ignored pattern\n", StandardCharsets.UTF_8);

        MigrationParser.ScanResult result = MigrationParser.scanDirectory(tempDir);
        List<String> order = result.migrations().stream().map(MigrationFile::fileName).toList();
        assertEquals(List.of("V002__users.sql", "V010__orders.sql", "R__views.sql", "U002__undo_users.sql"), order);
        assertFalse(result.findings().isEmpty());
        assertEquals("SB001", result.findings().get(0).ruleId());
    }
}
