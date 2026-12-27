package io.schemabook.lock;

import io.schemabook.model.Finding;
import io.schemabook.model.MigrationFile;
import io.schemabook.model.MigrationType;
import io.schemabook.model.Severity;
import io.schemabook.parser.MigrationParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Manages {@code schemabook.lock.json} persistence and SHA-256 checksum drift auditing.
 */
public final class LockfileManager {

    public static final int SCHEMA_VERSION = 1;
    public static final String DEFAULT_LOCKFILE_NAME = "schemabook.lock.json";

    private LockfileManager() {
    }

    public record LockEntry(
            String type,
            String version,
            String sha256,
            String description
    ) {
    }

    public record Lockfile(
            int schemaVersion,
            String tool,
            Map<String, LockEntry> migrations
    ) {
        public Lockfile {
            migrations = Map.copyOf(new TreeMap<>(migrations));
        }
    }

    public record DriftResult(
            List<Finding> findings,
            Map<String, String> statusByFile
    ) {
        public DriftResult {
            findings = List.copyOf(findings);
            statusByFile = Map.copyOf(new TreeMap<>(statusByFile));
        }
    }

    public static Lockfile create(List<MigrationFile> migrations) {
        Map<String, LockEntry> entries = new TreeMap<>();
        for (MigrationFile m : migrations) {
            entries.put(m.fileName(), new LockEntry(
                    m.type().name(),
                    m.version(),
                    m.sha256(),
                    m.description()
            ));
        }
        return new Lockfile(SCHEMA_VERSION, "schemabook", entries);
    }

    public static void write(Path lockPath, Lockfile lockfile) throws IOException {
        Path parent = lockPath.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(lockPath, serialize(lockfile), StandardCharsets.UTF_8);
    }

    public static Lockfile read(Path lockPath) throws IOException {
        String content = Files.readString(lockPath, StandardCharsets.UTF_8);
        return deserialize(content);
    }

    public static String serialize(Lockfile lockfile) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"schemaVersion\": ").append(lockfile.schemaVersion()).append(",\n");
        sb.append("  \"tool\": ").append(JsonCodec.quote(lockfile.tool())).append(",\n");
        sb.append("  \"migrations\": {");
        Map<String, LockEntry> sorted = new TreeMap<>(lockfile.migrations());
        if (!sorted.isEmpty()) {
            sb.append('\n');
            int index = 0;
            for (Map.Entry<String, LockEntry> e : sorted.entrySet()) {
                LockEntry val = e.getValue();
                sb.append("    ").append(JsonCodec.quote(e.getKey())).append(": {\n");
                sb.append("      \"type\": ").append(JsonCodec.quote(val.type())).append(",\n");
                sb.append("      \"version\": ").append(JsonCodec.quote(val.version())).append(",\n");
                sb.append("      \"sha256\": ").append(JsonCodec.quote(val.sha256())).append(",\n");
                sb.append("      \"description\": ").append(JsonCodec.quote(val.description())).append('\n');
                sb.append("    }");
                if (++index < sorted.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append("  ");
        }
        sb.append("}\n}\n");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public static Lockfile deserialize(String json) {
        Map<String, Object> root = JsonCodec.parseObject(json);
        int schemaVersion = SCHEMA_VERSION;
        Object rawSchema = root.get("schemaVersion");
        if (rawSchema instanceof Number num) {
            schemaVersion = num.intValue();
        }
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported lockfile schemaVersion: " + schemaVersion);
        }
        String tool = root.get("tool") instanceof String s ? s : "schemabook";
        Object rawMigrations = root.get("migrations");
        if (!(rawMigrations instanceof Map<?, ?> migrationsMap)) {
            throw new IllegalArgumentException("Lockfile must contain a 'migrations' object");
        }
        Map<String, LockEntry> entries = new TreeMap<>();
        for (Map.Entry<?, ?> entry : migrationsMap.entrySet()) {
            String fileName = String.valueOf(entry.getKey());
            if (!(entry.getValue() instanceof Map<?, ?> rawDetails)) {
                throw new IllegalArgumentException("Lock entry for '" + fileName + "' must be an object");
            }
            Map<String, Object> details = (Map<String, Object>) rawDetails;
            String type = requiredString(details, "type", fileName);
            String version = details.get("version") instanceof String v ? v : "";
            String sha256 = requiredString(details, "sha256", fileName);
            String description = details.get("description") instanceof String d ? d : "";
            entries.put(fileName, new LockEntry(type, version, sha256, description));
        }
        return new Lockfile(schemaVersion, tool, entries);
    }

    private static String requiredString(Map<String, Object> map, String key, String fileName) {
        Object value = map.get(key);
        if (value instanceof String s && !s.isBlank()) {
            return s;
        }
        throw new IllegalArgumentException("Missing required string field '" + key + "' for lock entry '" + fileName + "'");
    }

    /**
     * Audits current migrations against a previously recorded lockfile.
     */
    public static DriftResult verify(List<MigrationFile> current, Lockfile locked) {
        List<Finding> findings = new ArrayList<>();
        Map<String, String> status = new LinkedHashMap<>();
        Map<String, MigrationFile> currentByName = new TreeMap<>();

        for (MigrationFile m : current) {
            currentByName.put(m.fileName(), m);
        }

        // Determine highest locked versioned migration for out-of-order detection.
        List<Integer> maxLockedVersion = List.of();
        String maxLockedName = "";
        for (Map.Entry<String, LockEntry> entry : locked.migrations().entrySet()) {
            if (MigrationType.VERSIONED.name().equals(entry.getValue().type())) {
                Optional<MigrationParser.ParsedName> parsed = MigrationParser.parseFileName(entry.getKey());
                if (parsed.isPresent()) {
                    List<Integer> parts = parsed.get().versionParts();
                    if (maxLockedVersion.isEmpty() || MigrationFile.compareParts(parts, maxLockedVersion) > 0) {
                        maxLockedVersion = parts;
                        maxLockedName = entry.getKey();
                    }
                }
            }
        }

        // Check locked migrations for modification or deletion.
        for (Map.Entry<String, LockEntry> entry : locked.migrations().entrySet()) {
            String fileName = entry.getKey();
            LockEntry expected = entry.getValue();
            MigrationFile actual = currentByName.get(fileName);
            if (actual == null) {
                status.put(fileName, "MISSING");
                findings.add(new Finding(
                        "SB302",
                        Severity.ERROR,
                        "Locked migration is missing from disk.",
                        fileName,
                        0,
                        "expected sha256=" + shortHash(expected.sha256())
                ));
            } else if (!actual.sha256().equalsIgnoreCase(expected.sha256())) {
                status.put(fileName, "DRIFTED");
                findings.add(new Finding(
                        "SB301",
                        Severity.ERROR,
                        "Checksum drift detected: locked=" + shortHash(expected.sha256())
                                + " actual=" + shortHash(actual.sha256()) + ".",
                        fileName,
                        0,
                        actual.sha256()
                ));
            } else {
                status.put(fileName, "LOCKED");
            }
        }

        // Check newly added migrations not present in lockfile.
        for (MigrationFile actual : current) {
            if (!locked.migrations().containsKey(actual.fileName())) {
                status.put(actual.fileName(), "NEW");
                findings.add(new Finding(
                        "SB303",
                        Severity.INFO,
                        "New unlocked migration pending lock update.",
                        actual.fileName(),
                        0,
                        "sha256=" + shortHash(actual.sha256())
                ));
                if (actual.type() == MigrationType.VERSIONED
                        && !maxLockedVersion.isEmpty()
                        && MigrationFile.compareParts(actual.versionParts(), maxLockedVersion) < 0) {
                    findings.add(new Finding(
                            "SB304",
                            Severity.WARNING,
                            "Out-of-order migration inserted before highest locked version (" + maxLockedName + ").",
                            actual.fileName(),
                            0,
                            actual.version() + " < " + maxLockedName
                    ));
                }
            }
        }

        return new DriftResult(findings, status);
    }

    private static String shortHash(String hash) {
        if (hash == null || hash.length() <= 12) {
            return hash == null ? "" : hash;
        }
        return hash.substring(0, 12);
    }
}
