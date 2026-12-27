package io.schemabook.model;

/**
 * Severity classification for validation, drift, and SQL lint findings.
 */
public enum Severity {
    INFO("note"),
    WARNING("warning"),
    ERROR("error");

    private final String sarifLevel;

    Severity(String sarifLevel) {
        this.sarifLevel = sarifLevel;
    }

    public String sarifLevel() {
        return sarifLevel;
    }
}
