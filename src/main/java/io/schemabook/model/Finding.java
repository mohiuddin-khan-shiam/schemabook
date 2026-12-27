package io.schemabook.model;

import java.util.Objects;

/**
 * Single validation, checksum drift, or SQL safety finding.
 */
public record Finding(
        String ruleId,
        Severity severity,
        String message,
        String fileName,
        int line,
        String snippet
) {
    public Finding {
        Objects.requireNonNull(ruleId, "ruleId must not be null");
        Objects.requireNonNull(severity, "severity must not be null");
        Objects.requireNonNull(message, "message must not be null");
        fileName = fileName == null ? "" : fileName;
        line = Math.max(0, line);
        snippet = snippet == null ? "" : snippet;
    }
}
