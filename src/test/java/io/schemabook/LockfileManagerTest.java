package io.schemabook;

import io.schemabook.lock.JsonCodec;
import io.schemabook.lock.LockfileManager;
import io.schemabook.model.Finding;
import io.schemabook.model.MigrationFile;
import io.schemabook.model.MigrationType;
import io.schemabook.parser.MigrationParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LockfileManagerTest {

    private static MigrationFile mig(String name, String version, List<Integer> parts, String desc, String sql) {
        return new MigrationFile(
                Path.of(name),
                name,
                MigrationType.VERSIONED,
                version,
                parts,
                desc,
                sql,
                MigrationParser.sha256Hex(sql)
        );
    }

    @Test
    void roundTripsLockfileWithEscapedStrings(@TempDir Path tempDir) throws IOException {
        MigrationFile m1 = mig("V001__init.sql", "001", List.of(1), "init \"core\" \\ v1", "CREATE TABLE IF NOT EXISTS t (id INT);\n");
        LockfileManager.Lockfile lockfile = LockfileManager.create(List.of(m1));
        Path lockPath = tempDir.resolve(LockfileManager.DEFAULT_LOCKFILE_NAME);
        LockfileManager.write(lockPath, lockfile);

        LockfileManager.Lockfile loaded = LockfileManager.read(lockPath);
        assertEquals(1, loaded.schemaVersion());
        assertEquals("schemabook", loaded.tool());
        assertEquals(m1.sha256(), loaded.migrations().get("V001__init.sql").sha256());
        assertEquals("init \"core\" \\ v1", loaded.migrations().get("V001__init.sql").description());
    }

    @Test
    void detectsDriftMissingNewAndOutOfOrderMigrations() {
        MigrationFile v1 = mig("V001__init.sql", "001", List.of(1), "init", "CREATE TABLE IF NOT EXISTS a (id INT);");
        MigrationFile v3 = mig("V003__orders.sql", "003", List.of(3), "orders", "CREATE TABLE IF NOT EXISTS o (id INT);");
        LockfileManager.Lockfile locked = LockfileManager.create(List.of(v1, v3));

        MigrationFile v1Modified = mig("V001__init.sql", "001", List.of(1), "init", "CREATE TABLE IF NOT EXISTS a (id BIGINT);");
        MigrationFile v2Late = mig("V002__users.sql", "002", List.of(2), "users", "CREATE TABLE IF NOT EXISTS u (id INT);");

        LockfileManager.DriftResult drift = LockfileManager.verify(List.of(v1Modified, v2Late), locked);
        List<String> ids = drift.findings().stream().map(Finding::ruleId).toList();
        assertTrue(ids.contains("SB301"));
        assertTrue(ids.contains("SB302"));
        assertTrue(ids.contains("SB303"));
        assertTrue(ids.contains("SB304"));
        assertEquals("DRIFTED", drift.statusByFile().get("V001__init.sql"));
        assertEquals("MISSING", drift.statusByFile().get("V003__orders.sql"));
        assertEquals("NEW", drift.statusByFile().get("V002__users.sql"));
    }

    @Test
    void jsonCodecRejectsMalformedInput() {
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.parseObject("{bad json}"));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.parseObject("[]"));
        Map<String, Object> parsed = JsonCodec.parseObject("{\"ok\":true,\"n\":42,\"arr\":[1,2]}");
        assertEquals(Boolean.TRUE, parsed.get("ok"));
        assertEquals(42L, parsed.get("n"));
    }
}
