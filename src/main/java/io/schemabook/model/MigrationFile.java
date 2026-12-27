package io.schemabook.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Parsed migration file along with its normalized SHA-256 content digest.
 */
public record MigrationFile(
        Path path,
        String fileName,
        MigrationType type,
        String version,
        List<Integer> versionParts,
        String description,
        String sql,
        String sha256
) {
    public MigrationFile {
        Objects.requireNonNull(path, "path must not be null");
        Objects.requireNonNull(fileName, "fileName must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(description, "description must not be null");
        Objects.requireNonNull(sql, "sql must not be null");
        Objects.requireNonNull(sha256, "sha256 must not be null");
        version = version == null ? "" : version;
        versionParts = versionParts == null ? List.of() : List.copyOf(versionParts);
    }

    /**
     * Canonical normalized version key (e.g., {@code 1.2} for both {@code 01.02} and {@code 1_2}).
     */
    public String canonicalVersion() {
        if (versionParts.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < versionParts.size(); i++) {
            if (i > 0) {
                sb.append('.');
            }
            sb.append(versionParts.get(i));
        }
        return sb.toString();
    }

    /**
     * Numeric comparison of version components.
     */
    public int compareVersionParts(List<Integer> other) {
        int max = Math.max(this.versionParts.size(), other.size());
        for (int i = 0; i < max; i++) {
            int a = i < this.versionParts.size() ? this.versionParts.get(i) : 0;
            int b = i < other.size() ? other.get(i) : 0;
            int cmp = Integer.compare(a, b);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }

    public static int compareParts(List<Integer> left, List<Integer> right) {
        int max = Math.max(left.size(), right.size());
        for (int i = 0; i < max; i++) {
            int a = i < left.size() ? left.get(i) : 0;
            int b = i < right.size() ? right.get(i) : 0;
            int cmp = Integer.compare(a, b);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }
}
