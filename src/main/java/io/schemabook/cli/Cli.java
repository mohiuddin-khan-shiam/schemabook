package io.schemabook.cli;

import io.schemabook.lint.SqlLinter;
import io.schemabook.lock.LockfileManager;
import io.schemabook.model.AuditReport;
import io.schemabook.model.Finding;
import io.schemabook.model.Severity;
import io.schemabook.parser.MigrationParser;
import io.schemabook.parser.OrderingValidator;
import io.schemabook.report.ReportFormatter;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Command-line interface for schemabook.
 *
 * <p>Exit codes:
 * <ul>
 *   <li>{@code 0}: success (no blocking findings)</li>
 *   <li>{@code 1}: validation, checksum drift, or SQL safety error (or warning with {@code --strict})</li>
 *   <li>{@code 2}: CLI usage, format, or I/O error</li>
 * </ul>
 */
public final class Cli {

    private Cli() {
    }

    public static int execute(String[] args, PrintStream out, PrintStream err) {
        if (args == null || args.length == 0) {
            out.print(usageText());
            return 0;
        }

        String command = args[0];
        if ("--help".equals(command) || "-h".equals(command) || "help".equals(command)) {
            out.print(usageText());
            return 0;
        }
        if ("--version".equals(command) || "-v".equals(command) || "version".equals(command)) {
            out.println(ReportFormatter.TOOL_NAME + " " + ReportFormatter.TOOL_VERSION);
            return 0;
        }

        String format = "text";
        boolean strict = false;
        boolean requireUndo = false;
        boolean force = false;
        Path lockPath = null;
        Path outPath = null;
        Path dirPath = null;

        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--format", "-f" -> {
                    if (i + 1 >= args.length) {
                        err.println("error: missing value for " + arg);
                        return 2;
                    }
                    format = args[++i];
                }
                case "--lock", "-l" -> {
                    if (i + 1 >= args.length) {
                        err.println("error: missing value for " + arg);
                        return 2;
                    }
                    lockPath = Path.of(args[++i]);
                }
                case "--out", "-o" -> {
                    if (i + 1 >= args.length) {
                        err.println("error: missing value for " + arg);
                        return 2;
                    }
                    outPath = Path.of(args[++i]);
                }
                case "--strict" -> strict = true;
                case "--require-undo" -> requireUndo = true;
                case "--force" -> force = true;
                case "--help", "-h" -> {
                    out.print(usageText());
                    return 0;
                }
                default -> {
                    if (arg.startsWith("-")) {
                        err.println("error: unknown option: " + arg);
                        return 2;
                    }
                    if (dirPath != null) {
                        err.println("error: unexpected extra argument: " + arg);
                        return 2;
                    }
                    dirPath = Path.of(arg);
                }
            }
        }

        if (dirPath == null) {
            dirPath = Path.of("migrations");
        }
        Path resolvedLock = lockPath != null ? lockPath : dirPath.resolve(LockfileManager.DEFAULT_LOCKFILE_NAME);

        try {
            return switch (command) {
                case "plan" -> runPlan(dirPath, resolvedLock, format, strict, requireUndo, outPath, out);
                case "validate" -> runValidate(dirPath, resolvedLock, format, strict, requireUndo, outPath, out);
                case "lint" -> runLint(dirPath, format, strict, outPath, out);
                case "lock" -> runLock(dirPath, resolvedLock, format, force, outPath, out, err);
                case "report" -> runReport(dirPath, resolvedLock, format, strict, requireUndo, outPath, out);
                default -> {
                    err.println("error: unknown command '" + command + "'. Run with --help for usage.");
                    yield 2;
                }
            };
        } catch (IllegalArgumentException | IOException ex) {
            err.println("error: " + ex.getMessage());
            return 2;
        }
    }

    private static int runPlan(
            Path dir,
            Path lockPath,
            String format,
            boolean strict,
            boolean requireUndo,
            Path outPath,
            PrintStream out
    ) throws IOException {
        MigrationParser.ScanResult scan = MigrationParser.scanDirectory(dir);
        List<Finding> findings = new ArrayList<>(scan.findings());
        findings.addAll(OrderingValidator.validate(scan.migrations(), requireUndo));
        Map<String, String> lockStatus = new TreeMap<>();
        if (Files.exists(lockPath)) {
            LockfileManager.Lockfile lockfile = LockfileManager.read(lockPath);
            LockfileManager.DriftResult drift = LockfileManager.verify(scan.migrations(), lockfile);
            findings.addAll(drift.findings());
            lockStatus.putAll(drift.statusByFile());
        }
        int code = ReportFormatter.computeExitCode(findings, strict);
        AuditReport report = new AuditReport("plan", dir, scan.migrations(), findings, lockStatus, code);
        emit(report, format, outPath, out);
        return code;
    }

    private static int runValidate(
            Path dir,
            Path lockPath,
            String format,
            boolean strict,
            boolean requireUndo,
            Path outPath,
            PrintStream out
    ) throws IOException {
        MigrationParser.ScanResult scan = MigrationParser.scanDirectory(dir);
        List<Finding> findings = new ArrayList<>(scan.findings());
        findings.addAll(OrderingValidator.validate(scan.migrations(), requireUndo));
        Map<String, String> lockStatus = new TreeMap<>();
        if (Files.exists(lockPath)) {
            LockfileManager.Lockfile lockfile = LockfileManager.read(lockPath);
            LockfileManager.DriftResult drift = LockfileManager.verify(scan.migrations(), lockfile);
            findings.addAll(drift.findings());
            lockStatus.putAll(drift.statusByFile());
        }
        int code = ReportFormatter.computeExitCode(findings, strict);
        AuditReport report = new AuditReport("validate", dir, scan.migrations(), findings, lockStatus, code);
        emit(report, format, outPath, out);
        return code;
    }

    private static int runLint(
            Path dir,
            String format,
            boolean strict,
            Path outPath,
            PrintStream out
    ) throws IOException {
        MigrationParser.ScanResult scan = MigrationParser.scanDirectory(dir);
        List<Finding> findings = new ArrayList<>(scan.findings());
        findings.addAll(SqlLinter.lintAll(scan.migrations()));
        int code = ReportFormatter.computeExitCode(findings, strict);
        AuditReport report = new AuditReport("lint", dir, scan.migrations(), findings, Map.of(), code);
        emit(report, format, outPath, out);
        return code;
    }

    private static int runLock(
            Path dir,
            Path lockPath,
            String format,
            boolean force,
            Path outPath,
            PrintStream out,
            PrintStream err
    ) throws IOException {
        MigrationParser.ScanResult scan = MigrationParser.scanDirectory(dir);
        List<Finding> findings = new ArrayList<>(scan.findings());
        findings.addAll(OrderingValidator.validate(scan.migrations(), false));

        boolean hasOrderingError = findings.stream().anyMatch(f -> f.severity() == Severity.ERROR);
        if (hasOrderingError) {
            AuditReport report = new AuditReport("lock", dir, scan.migrations(), findings, Map.of(), 1);
            emit(report, format, outPath, out);
            return 1;
        }

        if (Files.exists(lockPath) && !force) {
            LockfileManager.Lockfile existing = LockfileManager.read(lockPath);
            LockfileManager.DriftResult drift = LockfileManager.verify(scan.migrations(), existing);
            boolean hasDrift = drift.findings().stream().anyMatch(f -> f.severity() == Severity.ERROR);
            if (hasDrift) {
                findings.addAll(drift.findings());
                AuditReport report = new AuditReport("lock", dir, scan.migrations(), findings, drift.statusByFile(), 1);
                emit(report, format, outPath, out);
                err.println("error: refusing to overwrite drifted lockfile without --force: " + lockPath);
                return 1;
            }
        }

        Path targetLock = outPath != null ? outPath : lockPath;
        LockfileManager.Lockfile next = LockfileManager.create(scan.migrations());
        LockfileManager.write(targetLock, next);

        Map<String, String> lockStatus = new TreeMap<>();
        next.migrations().keySet().forEach(name -> lockStatus.put(name, "LOCKED"));
        AuditReport report = new AuditReport("lock", dir, scan.migrations(), findings, lockStatus, 0);
        out.print(ReportFormatter.format(report, format));
        return 0;
    }

    private static int runReport(
            Path dir,
            Path lockPath,
            String format,
            boolean strict,
            boolean requireUndo,
            Path outPath,
            PrintStream out
    ) throws IOException {
        MigrationParser.ScanResult scan = MigrationParser.scanDirectory(dir);
        List<Finding> findings = new ArrayList<>(scan.findings());
        findings.addAll(OrderingValidator.validate(scan.migrations(), requireUndo));
        findings.addAll(SqlLinter.lintAll(scan.migrations()));
        Map<String, String> lockStatus = new TreeMap<>();
        if (Files.exists(lockPath)) {
            LockfileManager.Lockfile lockfile = LockfileManager.read(lockPath);
            LockfileManager.DriftResult drift = LockfileManager.verify(scan.migrations(), lockfile);
            findings.addAll(drift.findings());
            lockStatus.putAll(drift.statusByFile());
        }
        int code = ReportFormatter.computeExitCode(findings, strict);
        AuditReport report = new AuditReport("report", dir, scan.migrations(), findings, lockStatus, code);
        emit(report, format, outPath, out);
        return code;
    }

    private static void emit(AuditReport report, String format, Path outPath, PrintStream out) throws IOException {
        String rendered = ReportFormatter.format(report, format);
        if (outPath != null) {
            Path parent = outPath.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(outPath, rendered, StandardCharsets.UTF_8);
        } else {
            out.print(rendered);
        }
    }

    public static String usageText() {
        return """
                schemabook %s — database migration planner, drift auditor & SQL safety linter

                Usage:
                  schemabook <command> [migrationsDir] [options]

                Commands:
                  plan       Show deterministic execution order and lock status
                  validate   Check filenames, ordering, gaps, undo pairing, and lockfile drift
                  lint       Scan SQL files for destructive DDL and unguarded DML
                  lock       Write or update schemabook.lock.json with SHA-256 checksums
                  report     Run full validation, lockfile drift audit, and SQL lint

                Options:
                  --format, -f <fmt>   Output format: text | json | markdown | sarif (default: text)
                  --lock, -l <file>    Path to lockfile (default: <migrationsDir>/schemabook.lock.json)
                  --out, -o <file>     Write output (or lockfile for `lock`) to file
                  --strict             Treat WARNING findings as failures (exit 1)
                  --require-undo       Report missing U<ver> rollback files as WARNING
                  --force              Allow `lock` to overwrite a drifted lockfile
                  --version, -v        Print version
                  --help, -h           Show this help text

                Exit codes:
                  0  Success (no blocking findings)
                  1  Validation, checksum drift, or SQL safety failure
                  2  CLI usage, format, or I/O error
                """.formatted(ReportFormatter.TOOL_VERSION);
    }
}
