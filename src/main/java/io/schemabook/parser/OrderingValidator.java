package io.schemabook.parser;

import io.schemabook.model.Finding;
import io.schemabook.model.MigrationFile;
import io.schemabook.model.Severity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Validates migration version uniqueness, sequential gaps, repeatable naming, empty files, and undo pairing.
 */
public final class OrderingValidator {

    private OrderingValidator() {
    }

    public static List<Finding> validate(List<MigrationFile> migrations, boolean requireUndo) {
        List<Finding> findings = new ArrayList<>();

        Map<String, MigrationFile> versionedByKey = new HashMap<>();
        Map<String, MigrationFile> undoByKey = new HashMap<>();
        Map<String, MigrationFile> repeatableByKey = new HashMap<>();
        List<MigrationFile> uniqueVersioned = new ArrayList<>();

        for (MigrationFile migration : migrations) {
            if (migration.sql().isBlank()) {
                findings.add(new Finding(
                        "SB107",
                        Severity.WARNING,
                        "Migration file is empty or contains only whitespace.",
                        migration.fileName(),
                        1,
                        ""
                ));
            }

            switch (migration.type()) {
                case VERSIONED -> {
                    String key = migration.canonicalVersion();
                    MigrationFile existing = versionedByKey.putIfAbsent(key, migration);
                    if (existing != null) {
                        findings.add(new Finding(
                                "SB101",
                                Severity.ERROR,
                                "Duplicate versioned migration version '" + key + "' (conflicts with " + existing.fileName() + ").",
                                migration.fileName(),
                                0,
                                migration.version()
                        ));
                    } else {
                        uniqueVersioned.add(migration);
                    }
                }
                case UNDO -> {
                    String key = migration.canonicalVersion();
                    MigrationFile existing = undoByKey.putIfAbsent(key, migration);
                    if (existing != null) {
                        findings.add(new Finding(
                                "SB101",
                                Severity.ERROR,
                                "Duplicate undo migration version '" + key + "' (conflicts with " + existing.fileName() + ").",
                                migration.fileName(),
                                0,
                                migration.version()
                        ));
                    }
                }
                case REPEATABLE -> {
                    String key = migration.description().toLowerCase(Locale.ROOT);
                    MigrationFile existing = repeatableByKey.putIfAbsent(key, migration);
                    if (existing != null) {
                        findings.add(new Finding(
                                "SB102",
                                Severity.ERROR,
                                "Duplicate repeatable migration description '" + migration.description() + "' (conflicts with " + existing.fileName() + ").",
                                migration.fileName(),
                                0,
                                migration.fileName()
                        ));
                    }
                }
            }
        }

        // Check sequential numbering gaps for single-component integer versions.
        uniqueVersioned.sort(Comparator.comparing(MigrationFile::versionParts, MigrationFile::compareParts));
        for (int i = 1; i < uniqueVersioned.size(); i++) {
            MigrationFile prev = uniqueVersioned.get(i - 1);
            MigrationFile curr = uniqueVersioned.get(i);
            if (prev.versionParts().size() == 1 && curr.versionParts().size() == 1) {
                int p = prev.versionParts().get(0);
                int c = curr.versionParts().get(0);
                if (c - p > 1) {
                    findings.add(new Finding(
                            "SB103",
                            Severity.WARNING,
                            "Version sequence gap detected between " + prev.fileName() + " (v" + p + ") and " + curr.fileName() + " (v" + c + ").",
                            curr.fileName(),
                            0,
                            prev.version() + " -> " + curr.version()
                    ));
                }
            } else if (prev.versionParts().size() != curr.versionParts().size()) {
                findings.add(new Finding(
                        "SB104",
                        Severity.INFO,
                        "Mixed versioning scheme detected between " + prev.fileName() + " and " + curr.fileName() + ".",
                        curr.fileName(),
                        0,
                        prev.version() + " -> " + curr.version()
                ));
            }
        }

        // Check undo rollback pairing coverage.
        for (MigrationFile versioned : uniqueVersioned) {
            String key = versioned.canonicalVersion();
            if (!undoByKey.containsKey(key)) {
                Severity severity = requireUndo ? Severity.WARNING : Severity.INFO;
                findings.add(new Finding(
                        "SB105",
                        severity,
                        "Missing paired undo migration for version '" + key + "' (expected U" + versioned.version() + "__*.sql).",
                        versioned.fileName(),
                        0,
                        versioned.fileName()
                ));
            }
        }

        for (Map.Entry<String, MigrationFile> entry : undoByKey.entrySet()) {
            if (!versionedByKey.containsKey(entry.getKey())) {
                MigrationFile undo = entry.getValue();
                findings.add(new Finding(
                        "SB106",
                        Severity.WARNING,
                        "Orphan undo migration '" + undo.fileName() + "' has no matching versioned migration V" + undo.version() + "__*.sql.",
                        undo.fileName(),
                        0,
                        undo.fileName()
                ));
            }
        }

        return findings;
    }
}
