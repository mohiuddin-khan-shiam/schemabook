package io.schemabook.model;

/**
 * Supported database migration filename categories.
 */
public enum MigrationType {
    VERSIONED("V"),
    REPEATABLE("R"),
    UNDO("U");

    private final String prefix;

    MigrationType(String prefix) {
        this.prefix = prefix;
    }

    public String prefix() {
        return prefix;
    }
}
