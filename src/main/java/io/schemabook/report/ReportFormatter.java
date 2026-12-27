package io.schemabook.report;

import io.schemabook.lock.JsonCodec;
import io.schemabook.model.AuditReport;
import io.schemabook.model.Finding;
import io.schemabook.model.MigrationFile;
import io.schemabook.model.MigrationType;
import io.schemabook.model.Severity;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Renders {@link AuditReport} instances as text, JSON, GitHub-flavored Markdown, or SARIF 2.1.0.
 */
public final class ReportFormatter {

    public static final String TOOL_NAME = "schemabook";
    public static final String TOOL_VERSION = "0.1.0";

    private ReportFormatter() {
    }

    public static String format(AuditReport report, String formatName) {
        String key = formatName == null ? "text" : formatName.trim().toLowerCase();
        return switch (key) {
            case "text" -> toText(report);
            case "json" -> toJson(report);
            case "markdown", "md" -> toMarkdown(report);
            case "sarif" -> toSarif(report);
            default -> throw new IllegalArgumentException("Unsupported format '" + formatName + "' (expected text|json|markdown|sarif)");
        };
    }

    public static String toText(AuditReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append(TOOL_NAME).append(' ').append(report.command())
                .append(" [").append(report.exitCode() == 0 ? "PASS" : "FAIL").append("]\n");
        sb.append("Directory : ").append(report.migrationsDir()).append('\n');
        sb.append("Migrations: ").append(report.migrations().size())
                .append(" (V=").append(report.countByType(MigrationType.VERSIONED))
                .append(", R=").append(report.countByType(MigrationType.REPEATABLE))
                .append(", U=").append(report.countByType(MigrationType.UNDO)).append(")\n");

        if (!report.migrations().isEmpty() && ("plan".equals(report.command()) || "report".equals(report.command()))) {
            sb.append("\nExecution Plan:\n");
            for (MigrationFile m : report.migrations()) {
                String state = report.lockStatus().getOrDefault(m.fileName(), "UNCHECKED");
                String shortSha = m.sha256().length() >= 12 ? m.sha256().substring(0, 12) : m.sha256();
                sb.append(String.format("  %-10s %-10s %s  %s%n", m.type().name(), state, shortSha, m.fileName()));
            }
        }

        if (!report.findings().isEmpty()) {
            sb.append("\nFindings:\n");
            for (Finding f : report.findings()) {
                String loc = f.line() > 0 ? f.fileName() + ":" + f.line() : f.fileName();
                sb.append(String.format("  [%s] %-7s %s — %s%n",
                        f.ruleId(), f.severity().name(), loc, f.message()));
            }
        }

        sb.append(String.format("%nSummary: %d error(s), %d warning(s), %d info%n",
                report.errorCount(), report.warningCount(), report.infoCount()));
        return sb.toString();
    }

    public static String toJson(AuditReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"tool\": ").append(JsonCodec.quote(TOOL_NAME)).append(",\n");
        sb.append("  \"version\": ").append(JsonCodec.quote(TOOL_VERSION)).append(",\n");
        sb.append("  \"command\": ").append(JsonCodec.quote(report.command())).append(",\n");
        sb.append("  \"migrationsDir\": ").append(JsonCodec.quote(report.migrationsDir().toString())).append(",\n");
        sb.append("  \"status\": ").append(JsonCodec.quote(report.exitCode() == 0 ? "PASS" : "FAIL")).append(",\n");
        sb.append("  \"exitCode\": ").append(report.exitCode()).append(",\n");
        sb.append("  \"summary\": {\n");
        sb.append("    \"totalMigrations\": ").append(report.migrations().size()).append(",\n");
        sb.append("    \"versioned\": ").append(report.countByType(MigrationType.VERSIONED)).append(",\n");
        sb.append("    \"repeatable\": ").append(report.countByType(MigrationType.REPEATABLE)).append(",\n");
        sb.append("    \"undo\": ").append(report.countByType(MigrationType.UNDO)).append(",\n");
        sb.append("    \"errors\": ").append(report.errorCount()).append(",\n");
        sb.append("    \"warnings\": ").append(report.warningCount()).append(",\n");
        sb.append("    \"info\": ").append(report.infoCount()).append('\n');
        sb.append("  },\n");

        sb.append("  \"migrations\": [");
        if (!report.migrations().isEmpty()) {
            sb.append('\n');
            for (int i = 0; i < report.migrations().size(); i++) {
                MigrationFile m = report.migrations().get(i);
                String state = report.lockStatus().getOrDefault(m.fileName(), "UNCHECKED");
                sb.append("    {\n");
                sb.append("      \"fileName\": ").append(JsonCodec.quote(m.fileName())).append(",\n");
                sb.append("      \"type\": ").append(JsonCodec.quote(m.type().name())).append(",\n");
                sb.append("      \"version\": ").append(JsonCodec.quote(m.version())).append(",\n");
                sb.append("      \"description\": ").append(JsonCodec.quote(m.description())).append(",\n");
                sb.append("      \"sha256\": ").append(JsonCodec.quote(m.sha256())).append(",\n");
                sb.append("      \"lockStatus\": ").append(JsonCodec.quote(state)).append('\n');
                sb.append("    }");
                if (i + 1 < report.migrations().size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append("  ");
        }
        sb.append("],\n");

        sb.append("  \"findings\": [");
        if (!report.findings().isEmpty()) {
            sb.append('\n');
            for (int i = 0; i < report.findings().size(); i++) {
                Finding f = report.findings().get(i);
                sb.append("    {\n");
                sb.append("      \"ruleId\": ").append(JsonCodec.quote(f.ruleId())).append(",\n");
                sb.append("      \"severity\": ").append(JsonCodec.quote(f.severity().name())).append(",\n");
                sb.append("      \"fileName\": ").append(JsonCodec.quote(f.fileName())).append(",\n");
                sb.append("      \"line\": ").append(f.line()).append(",\n");
                sb.append("      \"message\": ").append(JsonCodec.quote(f.message())).append(",\n");
                sb.append("      \"snippet\": ").append(JsonCodec.quote(f.snippet())).append('\n');
                sb.append("    }");
                if (i + 1 < report.findings().size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append("  ");
        }
        sb.append("]\n");
        sb.append("}\n");
        return sb.toString();
    }

    public static String toMarkdown(AuditReport report) {
        StringBuilder sb = new StringBuilder();
        String status = report.exitCode() == 0 ? "PASS" : "FAIL";
        sb.append("# schemabook Report (`").append(report.command()).append("` — ").append(status).append(")\n\n");
        sb.append("- **Directory:** `").append(escapeMd(report.migrationsDir().toString())).append("`\n");
        sb.append("- **Migrations:** ").append(report.migrations().size())
                .append(" (V=").append(report.countByType(MigrationType.VERSIONED))
                .append(", R=").append(report.countByType(MigrationType.REPEATABLE))
                .append(", U=").append(report.countByType(MigrationType.UNDO)).append(")\n");
        sb.append("- **Findings:** ").append(report.errorCount()).append(" error(s), ")
                .append(report.warningCount()).append(" warning(s), ")
                .append(report.infoCount()).append(" info\n\n");

        if (!report.migrations().isEmpty()) {
            sb.append("## Migrations\n\n");
            sb.append("| File | Type | Version | Status | SHA-256 |\n");
            sb.append("| --- | --- | --- | --- | --- |\n");
            for (MigrationFile m : report.migrations()) {
                String state = report.lockStatus().getOrDefault(m.fileName(), "UNCHECKED");
                String shortSha = m.sha256().length() >= 12 ? m.sha256().substring(0, 12) : m.sha256();
                sb.append("| `").append(escapeMd(m.fileName())).append("` | ")
                        .append(m.type().name()).append(" | ")
                        .append(m.version().isEmpty() ? "-" : "`" + escapeMd(m.version()) + "`").append(" | ")
                        .append(state).append(" | `")
                        .append(shortSha).append("` |\n");
            }
            sb.append('\n');
        }

        if (!report.findings().isEmpty()) {
            sb.append("## Findings\n\n");
            sb.append("| Rule | Severity | Location | Message |\n");
            sb.append("| --- | --- | --- | --- |\n");
            for (Finding f : report.findings()) {
                String loc = f.line() > 0 ? f.fileName() + ":" + f.line() : f.fileName();
                sb.append("| `").append(f.ruleId()).append("` | ")
                        .append(f.severity().name()).append(" | `")
                        .append(escapeMd(loc)).append("` | ")
                        .append(escapeMd(f.message())).append(" |\n");
            }
        } else {
            sb.append("## Findings\n\nNo findings reported.\n");
        }

        return sb.toString();
    }

    public static String toSarif(AuditReport report) {
        Map<String, Finding> rules = new TreeMap<>();
        for (Finding f : report.findings()) {
            rules.putIfAbsent(f.ruleId(), f);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"$schema\": \"https://json.schemastore.org/sarif-2.1.0.json\",\n");
        sb.append("  \"version\": \"2.1.0\",\n");
        sb.append("  \"runs\": [\n");
        sb.append("    {\n");
        sb.append("      \"tool\": {\n");
        sb.append("        \"driver\": {\n");
        sb.append("          \"name\": ").append(JsonCodec.quote(TOOL_NAME)).append(",\n");
        sb.append("          \"version\": ").append(JsonCodec.quote(TOOL_VERSION)).append(",\n");
        sb.append("          \"informationUri\": \"https://github.com/mohiuddinkhanshiam/schemabook\",\n");
        sb.append("          \"rules\": [");
        if (!rules.isEmpty()) {
            sb.append('\n');
            int ri = 0;
            for (Map.Entry<String, Finding> entry : rules.entrySet()) {
                Finding sample = entry.getValue();
                sb.append("            {\n");
                sb.append("              \"id\": ").append(JsonCodec.quote(entry.getKey())).append(",\n");
                sb.append("              \"shortDescription\": { \"text\": ")
                        .append(JsonCodec.quote(ruleSummary(entry.getKey()))).append(" },\n");
                sb.append("              \"defaultConfiguration\": { \"level\": ")
                        .append(JsonCodec.quote(sample.severity().sarifLevel())).append(" }\n");
                sb.append("            }");
                if (++ri < rules.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append("          ");
        }
        sb.append("]\n");
        sb.append("        }\n");
        sb.append("      },\n");
        sb.append("      \"results\": [");
        if (!report.findings().isEmpty()) {
            sb.append('\n');
            for (int i = 0; i < report.findings().size(); i++) {
                Finding f = report.findings().get(i);
                int startLine = Math.max(1, f.line());
                sb.append("        {\n");
                sb.append("          \"ruleId\": ").append(JsonCodec.quote(f.ruleId())).append(",\n");
                sb.append("          \"level\": ").append(JsonCodec.quote(f.severity().sarifLevel())).append(",\n");
                sb.append("          \"message\": { \"text\": ").append(JsonCodec.quote(f.message())).append(" },\n");
                sb.append("          \"locations\": [\n");
                sb.append("            {\n");
                sb.append("              \"physicalLocation\": {\n");
                sb.append("                \"artifactLocation\": { \"uri\": ").append(JsonCodec.quote(f.fileName())).append(" },\n");
                sb.append("                \"region\": { \"startLine\": ").append(startLine).append(" }\n");
                sb.append("              }\n");
                sb.append("            }\n");
                sb.append("          ]\n");
                sb.append("        }");
                if (i + 1 < report.findings().size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append("      ");
        }
        sb.append("]\n");
        sb.append("    }\n");
        sb.append("  ]\n");
        sb.append("}\n");
        return sb.toString();
    }

    private static String escapeMd(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }

    private static String ruleSummary(String ruleId) {
        Map<String, String> descriptions = new LinkedHashMap<>();
        descriptions.put("SB001", "Unrecognized migration filename convention");
        descriptions.put("SB101", "Duplicate migration version");
        descriptions.put("SB102", "Duplicate repeatable migration description");
        descriptions.put("SB103", "Version numbering sequence gap");
        descriptions.put("SB104", "Mixed versioning scheme");
        descriptions.put("SB105", "Missing paired undo migration");
        descriptions.put("SB106", "Orphan undo migration without versioned pair");
        descriptions.put("SB107", "Empty migration file");
        descriptions.put("SB201", "Destructive DROP TABLE without IF EXISTS");
        descriptions.put("SB202", "Destructive DROP TABLE IF EXISTS");
        descriptions.put("SB203", "DROP COLUMN without IF EXISTS");
        descriptions.put("SB204", "Destructive DROP COLUMN IF EXISTS");
        descriptions.put("SB205", "TRUNCATE table statement");
        descriptions.put("SB206", "Risky ALTER COLUMN TYPE / MODIFY COLUMN");
        descriptions.put("SB207", "DELETE without WHERE clause");
        descriptions.put("SB208", "UPDATE without WHERE clause");
        descriptions.put("SB209", "DROP object without IF EXISTS");
        descriptions.put("SB210", "CREATE TABLE without IF NOT EXISTS");
        descriptions.put("SB211", "ALTER TABLE ADD NOT NULL without DEFAULT");
        descriptions.put("SB301", "Checksum drift against lockfile");
        descriptions.put("SB302", "Locked migration missing from disk");
        descriptions.put("SB303", "New unlocked migration");
        descriptions.put("SB304", "Out-of-order migration inserted before locked head");
        return descriptions.getOrDefault(ruleId, "schemabook rule " + ruleId);
    }

    public static boolean shouldFail(AuditReport report, boolean strict) {
        if (report.errorCount() > 0) {
            return true;
        }
        return strict && report.warningCount() > 0;
    }

    public static int computeExitCode(java.util.List<Finding> findings, boolean strict) {
        boolean hasError = findings.stream().anyMatch(f -> f.severity() == Severity.ERROR);
        if (hasError) {
            return 1;
        }
        if (strict && findings.stream().anyMatch(f -> f.severity() == Severity.WARNING)) {
            return 1;
        }
        return 0;
    }
}
