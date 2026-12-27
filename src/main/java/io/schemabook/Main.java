package io.schemabook;

import io.schemabook.cli.Cli;

/**
 * CLI entry point for schemabook.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        int exitCode = Cli.execute(args, System.out, System.err);
        System.exit(exitCode);
    }
}
