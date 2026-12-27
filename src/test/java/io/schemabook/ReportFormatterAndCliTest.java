package io.schemabook;

import io.schemabook.cli.Cli;
import io.schemabook.lock.JsonCodec;
import io.schemabook.model.AuditReport;
import io.schemabook.model.Finding;
import io.schemabook.model.MigrationFile;
import io.schemabook.model.MigrationType;
import io.schemabook.model.Severity;
import io.schemabook.parser.MigrationParser;
import io.schemabook.report.ReportFormatter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportFormatterAndCliTest {

    private record CliOutput(int exitCode, String stdout, String stderr) {
    }

    private static CliOutput runCli(String... args) {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int code = Cli.execute(
                args,
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8)
        );
        return new CliOutput(
                code,
                outBuf.toString(StandardCharsets.UTF_8),
                errBuf.toString(StandardCharsets.UTF_8)
        );
    }

    @Test
    void formatsJsonMarkdownAndSarif210() {
        MigrationFile m = new MigrationFile(
                Path.of("V001__drop.sql"),
                "V001__drop.sql",
                MigrationType.VERSIONED,
                "001",
                List.of(1),
                "drop",
                "DROP TABLE users;",
                MigrationParser.sha256Hex("DROP TABLE users;")
        );
        Finding f = new Finding("SB201", Severity.ERROR, "Destructive DROP TABLE without IF EXISTS guard.", "V001__drop.sql", 1, "DROP TABLE users");
        AuditReport report = new AuditReport("report", Path.of("migrations"), List.of(m), List.of(f), Map.of("V001__drop.sql", "LOCKED"), 1);

        String json = ReportFormatter.format(report, "json");
        Map<String, Object> parsedJson = JsonCodec.parseObject(json);
        assertEquals("FAIL", parsedJson.get("status"));
        assertEquals(1L, parsedJson.get("exitCode"));

        String markdown = ReportFormatter.format(report, "markdown");
        assertTrue(markdown.contains("# schemabook Report"));
        assertTrue(markdown.contains("SB201"));

        String sarif = ReportFormatter.format(report, "sarif");
        Map<String, Object> parsedSarif = JsonCodec.parseObject(sarif);
        assertEquals("2.1.0", parsedSarif.get("version"));
        assertTrue(sarif.contains("sarif-2.1.0.json"));
        assertTrue(sarif.contains("V001__drop.sql"));
    }

    @Test
    void cliLockValidateAndDriftWorkflow(@TempDir Path tempDir) throws IOException {
        Path v1 = tempDir.resolve("V001__init.sql");
        Files.writeString(v1, "CREATE TABLE IF NOT EXISTS users (id INT PRIMARY KEY);\n", StandardCharsets.UTF_8);
        Files.writeString(tempDir.resolve("U001__undo_init.sql"), "DROP TABLE IF EXISTS users;\n", StandardCharsets.UTF_8);

        CliOutput lockRes = runCli("lock", tempDir.toString());
        assertEquals(0, lockRes.exitCode(), lockRes.stderr());
        assertTrue(Files.exists(tempDir.resolve("schemabook.lock.json")));

        CliOutput valRes = runCli("validate", tempDir.toString(), "--format", "json");
        assertEquals(0, valRes.exitCode(), valRes.stderr());
        assertEquals("PASS", JsonCodec.parseObject(valRes.stdout()).get("status"));

        // Introduce checksum drift.
        Files.writeString(v1, "CREATE TABLE IF NOT EXISTS users (id BIGINT PRIMARY KEY);\n", StandardCharsets.UTF_8);
        CliOutput driftRes = runCli("validate", tempDir.toString(), "--format", "sarif");
        assertEquals(1, driftRes.exitCode());
        assertTrue(driftRes.stdout().contains("SB301"));

        // Refusing to overwrite drifted lockfile without --force.
        CliOutput refuseOverwrite = runCli("lock", tempDir.toString());
        assertEquals(1, refuseOverwrite.exitCode());
        assertTrue(refuseOverwrite.stderr().contains("--force"));
    }

    @Test
    void cliExitCodesForVersionHelpAndInvalidArgs(@TempDir Path tempDir) {
        CliOutput ver = runCli("--version");
        assertEquals(0, ver.exitCode());
        assertTrue(ver.stdout().contains("schemabook"));

        CliOutput help = runCli("--help");
        assertEquals(0, help.exitCode());
        assertTrue(help.stdout().contains("Commands:"));

        CliOutput badCmd = runCli("bogus");
        assertEquals(2, badCmd.exitCode());

        CliOutput missingDir = runCli("plan", tempDir.resolve("does-not-exist").toString());
        assertEquals(2, missingDir.exitCode());
    }
}
