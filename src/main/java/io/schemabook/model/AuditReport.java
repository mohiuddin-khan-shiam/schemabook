package io.schemabook.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Aggregated result for a schemabook command run.
 */
public record AuditReport(
        String command,
        Path migrationsDir,
        List<MigrationFile> migrations,
        List<Finding> findings,
        Map<String, String> lockStatus,
        int exitCode
) {
    public AuditReport {
        Objects.requireNonNull(command, "command must not be null");
        Objects.requireNonNull(migrationsDir, "migrationsDir must not be null");
        migrations = migrations == null ? List.of() : List.copyOf(migrations);
        findings = findings == null ? List.of() : List.copyOf(findings);
        lockStatus = lockStatus == null ? Map.of() : Map.copyOf(lockStatus);
    }

    public long countByType(MigrationType type) {
        return migrations.stream().filter(m -> m.type() == type).count();
    }

    public long countBySeverity(Severity severity) {
        return findings.stream().filter(f -> f.severity() == severity).count();
    }

    public long errorCount() {
        return countBySeverity(Severity.ERROR);
    }

    public long warningCount() {
        return countBySeverity(Severity.WARNING);
    }

    public long infoCount() {
        return countBySeverity(Severity.INFO);
    }
}
