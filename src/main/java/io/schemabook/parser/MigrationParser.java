package io.schemabook.parser;

import io.schemabook.model.Finding;
import io.schemabook.model.MigrationFile;
import io.schemabook.model.MigrationType;
import io.schemabook.model.Severity;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Parses Flyway-style versioned, repeatable, and undo migration filenames and computes SHA-256 checksums.
 */
public final class MigrationParser {

    private static final Pattern VERSIONED_OR_UNDO_PATTERN =
            Pattern.compile("^([VU])([0-9]+(?:[._][0-9]+)*)__([A-Za-z0-9._-]+)\\.sql$");

    private static final Pattern REPEATABLE_PATTERN =
            Pattern.compile("^R__([A-Za-z0-9._-]+)\\.sql$");

    private MigrationParser() {
    }

    /**
     * Parsed filename metadata prior to reading file content.
     */
    public record ParsedName(
            MigrationType type,
            String version,
            List<Integer> versionParts,
            String description
    ) {
        public ParsedName {
            version = version == null ? "" : version;
            versionParts = versionParts == null ? List.of() : List.copyOf(versionParts);
        }
    }

    /**
     * Result of scanning a migrations directory.
     */
    public record ScanResult(
            List<MigrationFile> migrations,
            List<Finding> findings
    ) {
        public ScanResult {
            migrations = List.copyOf(migrations);
            findings = List.copyOf(findings);
        }
    }

    /**
     * Parses a migration filename (basename only, without directory path).
     */
    public static Optional<ParsedName> parseFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return Optional.empty();
        }
        Matcher vuMatcher = VERSIONED_OR_UNDO_PATTERN.matcher(fileName);
        if (vuMatcher.matches()) {
            String prefix = vuMatcher.group(1);
            String rawVersion = vuMatcher.group(2);
            String rawDescription = vuMatcher.group(3);
            List<Integer> parts = parseVersionParts(rawVersion);
            if (parts.isEmpty()) {
                return Optional.empty();
            }
            MigrationType type = "V".equals(prefix) ? MigrationType.VERSIONED : MigrationType.UNDO;
            return Optional.of(new ParsedName(type, rawVersion, parts, normalizeDescription(rawDescription)));
        }

        Matcher rMatcher = REPEATABLE_PATTERN.matcher(fileName);
        if (rMatcher.matches()) {
            String rawDescription = rMatcher.group(1);
            return Optional.of(new ParsedName(
                    MigrationType.REPEATABLE,
                    "",
                    List.of(),
                    normalizeDescription(rawDescription)
            ));
        }

        return Optional.empty();
    }

    private static List<Integer> parseVersionParts(String rawVersion) {
        String[] tokens = rawVersion.split("[._]");
        List<Integer> parts = new ArrayList<>(tokens.length);
        for (String token : tokens) {
            if (token.isEmpty()) {
                return List.of();
            }
            try {
                parts.add(Integer.parseInt(token));
            } catch (NumberFormatException ex) {
                return List.of();
            }
        }
        return parts;
    }

    private static String normalizeDescription(String rawDescription) {
        return rawDescription.replace('_', ' ').trim();
    }

    /**
     * Computes a deterministic SHA-256 hex digest over line-ending-normalized UTF-8 SQL content.
     */
    public static String sha256Hex(String sql) {
        String normalized = normalizeLineEndings(sql == null ? "" : sql);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest is unavailable in this JVM", ex);
        }
    }

    /**
     * Converts CRLF and lone CR line endings to LF for cross-platform checksum consistency.
     */
    public static String normalizeLineEndings(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * Scans a directory for {@code *.sql} migration files in deterministic execution order.
     */
    public static ScanResult scanDirectory(Path dir) throws IOException {
        if (!Files.exists(dir) || !Files.isDirectory(dir)) {
            throw new IOException("Migrations directory does not exist or is not a directory: " + dir);
        }

        List<Path> sqlFiles;
        try (Stream<Path> stream = Files.list(dir)) {
            sqlFiles = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".sql"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .toList();
        }

        List<MigrationFile> migrations = new ArrayList<>();
        List<Finding> findings = new ArrayList<>();

        for (Path file : sqlFiles) {
            String name = file.getFileName().toString();
            Optional<ParsedName> parsed = parseFileName(name);
            if (parsed.isEmpty()) {
                findings.add(new Finding(
                        "SB001",
                        Severity.WARNING,
                        "Unrecognized migration filename convention (expected V<ver>__<desc>.sql, U<ver>__<desc>.sql, or R__<desc>.sql).",
                        name,
                        0,
                        name
                ));
                continue;
            }
            String content = normalizeLineEndings(Files.readString(file, StandardCharsets.UTF_8));
            String checksum = sha256Hex(content);
            ParsedName meta = parsed.get();
            migrations.add(new MigrationFile(
                    file,
                    name,
                    meta.type(),
                    meta.version(),
                    meta.versionParts(),
                    meta.description(),
                    content,
                    checksum
            ));
        }

        migrations.sort(executionOrderComparator());
        return new ScanResult(migrations, findings);
    }

    /**
     * Deterministic ordering: VERSIONED (by numeric version, then filename),
     * REPEATABLE (alphabetically), UNDO (by numeric version, then filename).
     */
    public static Comparator<MigrationFile> executionOrderComparator() {
        return (a, b) -> {
            int typeCmp = Integer.compare(typeRank(a.type()), typeRank(b.type()));
            if (typeCmp != 0) {
                return typeCmp;
            }
            if (a.type() == MigrationType.VERSIONED || a.type() == MigrationType.UNDO) {
                int verCmp = MigrationFile.compareParts(a.versionParts(), b.versionParts());
                if (verCmp != 0) {
                    return verCmp;
                }
            }
            return a.fileName().compareTo(b.fileName());
        };
    }

    private static int typeRank(MigrationType type) {
        return switch (type) {
            case VERSIONED -> 0;
            case REPEATABLE -> 1;
            case UNDO -> 2;
        };
    }
}
