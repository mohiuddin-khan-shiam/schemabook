package io.schemabook.lint;

import io.schemabook.model.Finding;
import io.schemabook.model.MigrationFile;
import io.schemabook.model.Severity;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Static SQL safety linter for detecting destructive DDL, unguarded DML, and risky schema changes.
 * Strips SQL comments and masks single-quoted string literals while preserving line numbers.
 */
public final class SqlLinter {

    private static final Pattern DROP_TABLE_PATTERN =
            Pattern.compile("\\bDROP\\s+TABLE\\b(\\s+IF\\s+EXISTS\\b)?", Pattern.CASE_INSENSITIVE);

    private static final Pattern DROP_OTHER_PATTERN =
            Pattern.compile("\\bDROP\\s+(INDEX|VIEW|SCHEMA|DATABASE|TRIGGER|FUNCTION)\\b(\\s+IF\\s+EXISTS\\b)?", Pattern.CASE_INSENSITIVE);

    private static final Pattern DROP_COLUMN_PATTERN =
            Pattern.compile("\\bDROP\\s+COLUMN\\b(\\s+IF\\s+EXISTS\\b)?", Pattern.CASE_INSENSITIVE);

    private static final Pattern TRUNCATE_PATTERN =
            Pattern.compile("\\bTRUNCATE\\s+(TABLE\\s+)?\\w+", Pattern.CASE_INSENSITIVE);

    private static final Pattern ALTER_TYPE_PATTERN =
            Pattern.compile("\\bALTER\\s+TABLE\\b[\\s\\S]*?\\b(?:ALTER\\s+(?:COLUMN\\s+)?\\S+\\s+(?:SET\\s+DATA\\s+)?TYPE|MODIFY\\s+(?:COLUMN\\s+)?\\S+)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern DELETE_FROM_PATTERN =
            Pattern.compile("\\bDELETE\\s+FROM\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern UPDATE_SET_PATTERN =
            Pattern.compile("\\bUPDATE\\s+\\S+[\\s\\S]*?\\bSET\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern WHERE_PATTERN =
            Pattern.compile("\\bWHERE\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern CREATE_TABLE_PATTERN =
            Pattern.compile("\\bCREATE\\s+(?:TEMP(?:ORARY)?\\s+)?TABLE\\b(\\s+IF\\s+NOT\\s+EXISTS\\b)?", Pattern.CASE_INSENSITIVE);

    private static final Pattern ADD_NOT_NULL_NO_DEFAULT_PATTERN =
            Pattern.compile("\\bALTER\\s+TABLE\\b[\\s\\S]*?\\bADD\\s+(?:COLUMN\\s+)?\\S+[^;,]*?\\bNOT\\s+NULL\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern DEFAULT_PATTERN =
            Pattern.compile("\\bDEFAULT\\b", Pattern.CASE_INSENSITIVE);

    private record SqlStatement(int startLine, String raw, String sanitized) {
    }

    private SqlLinter() {
    }

    /**
     * Lints all provided migration files and returns ordered findings.
     */
    public static List<Finding> lintAll(List<MigrationFile> migrations) {
        List<Finding> findings = new ArrayList<>();
        for (MigrationFile migration : migrations) {
            findings.addAll(lint(migration));
        }
        return findings;
    }

    /**
     * Lints a single migration file.
     */
    public static List<Finding> lint(MigrationFile migration) {
        List<Finding> findings = new ArrayList<>();
        List<SqlStatement> statements = splitStatements(migration.sql());
        String file = migration.fileName();

        for (SqlStatement stmt : statements) {
            String sanitized = stmt.sanitized().trim();
            if (sanitized.isEmpty()) {
                continue;
            }
            String snippet = compactSnippet(stmt.raw());

            Matcher dropTable = DROP_TABLE_PATTERN.matcher(sanitized);
            if (dropTable.find()) {
                int line = stmt.startLine() + countNewlines(stmt.sanitized(), dropTable.start());
                if (dropTable.group(1) == null) {
                    findings.add(new Finding(
                            "SB201",
                            Severity.ERROR,
                            "Destructive DROP TABLE without IF EXISTS guard.",
                            file,
                            line,
                            snippet
                    ));
                } else {
                    findings.add(new Finding(
                            "SB202",
                            Severity.WARNING,
                            "Destructive DROP TABLE IF EXISTS statement; confirm backup/rollback plan.",
                            file,
                            line,
                            snippet
                    ));
                }
            }

            Matcher dropColumn = DROP_COLUMN_PATTERN.matcher(sanitized);
            while (dropColumn.find()) {
                int line = stmt.startLine() + countNewlines(stmt.sanitized(), dropColumn.start());
                if (dropColumn.group(1) == null) {
                    findings.add(new Finding(
                            "SB203",
                            Severity.WARNING,
                            "DROP COLUMN without IF EXISTS may break running application versions or cause irreversible data loss.",
                            file,
                            line,
                            snippet
                    ));
                } else {
                    findings.add(new Finding(
                            "SB204",
                            Severity.WARNING,
                            "DROP COLUMN IF EXISTS is destructive; verify expand-and-contract rollout.",
                            file,
                            line,
                            snippet
                    ));
                }
            }

            Matcher dropOther = DROP_OTHER_PATTERN.matcher(sanitized);
            while (dropOther.find()) {
                if (dropOther.group(2) == null) {
                    int line = stmt.startLine() + countNewlines(stmt.sanitized(), dropOther.start());
                    String objectType = dropOther.group(1).toUpperCase();
                    findings.add(new Finding(
                            "SB209",
                            Severity.WARNING,
                            "DROP " + objectType + " without IF EXISTS guard.",
                            file,
                            line,
                            snippet
                    ));
                }
            }

            Matcher truncate = TRUNCATE_PATTERN.matcher(sanitized);
            if (truncate.find()) {
                int line = stmt.startLine() + countNewlines(stmt.sanitized(), truncate.start());
                findings.add(new Finding(
                        "SB205",
                        Severity.ERROR,
                        "TRUNCATE permanently removes all rows from a table.",
                        file,
                        line,
                        snippet
                ));
            }

            Matcher alterType = ALTER_TYPE_PATTERN.matcher(sanitized);
            if (alterType.find()) {
                int line = stmt.startLine() + countNewlines(stmt.sanitized(), alterType.start());
                findings.add(new Finding(
                        "SB206",
                        Severity.WARNING,
                        "ALTER COLUMN TYPE / MODIFY COLUMN may lock tables or fail on existing data.",
                        file,
                        line,
                        snippet
                ));
            }

            Matcher deleteFrom = DELETE_FROM_PATTERN.matcher(sanitized);
            if (deleteFrom.find() && !WHERE_PATTERN.matcher(sanitized).find()) {
                int line = stmt.startLine() + countNewlines(stmt.sanitized(), deleteFrom.start());
                findings.add(new Finding(
                        "SB207",
                        Severity.ERROR,
                        "DELETE statement without WHERE clause deletes every row in the table.",
                        file,
                        line,
                        snippet
                ));
            }

            Matcher updateSet = UPDATE_SET_PATTERN.matcher(sanitized);
            if (updateSet.find() && !WHERE_PATTERN.matcher(sanitized).find()) {
                int line = stmt.startLine() + countNewlines(stmt.sanitized(), updateSet.start());
                findings.add(new Finding(
                        "SB208",
                        Severity.ERROR,
                        "UPDATE statement without WHERE clause modifies every row in the table.",
                        file,
                        line,
                        snippet
                ));
            }

            Matcher createTable = CREATE_TABLE_PATTERN.matcher(sanitized);
            if (createTable.find() && createTable.group(1) == null) {
                int line = stmt.startLine() + countNewlines(stmt.sanitized(), createTable.start());
                findings.add(new Finding(
                        "SB210",
                        Severity.INFO,
                        "CREATE TABLE without IF NOT EXISTS guard.",
                        file,
                        line,
                        snippet
                ));
            }

            Matcher addNotNull = ADD_NOT_NULL_NO_DEFAULT_PATTERN.matcher(sanitized);
            if (addNotNull.find() && !DEFAULT_PATTERN.matcher(sanitized).find()) {
                int line = stmt.startLine() + countNewlines(stmt.sanitized(), addNotNull.start());
                findings.add(new Finding(
                        "SB211",
                        Severity.WARNING,
                        "ALTER TABLE ADD NOT NULL column without DEFAULT fails on non-empty tables.",
                        file,
                        line,
                        snippet
                ));
            }
        }

        return findings;
    }

    /**
     * Splits SQL into individual statements while stripping comments and blanking single-quoted strings.
     */
    private static List<SqlStatement> splitStatements(String sql) {
        String normalized = sql == null ? "" : sql.replace("\r\n", "\n").replace('\r', '\n');
        List<SqlStatement> statements = new ArrayList<>();
        StringBuilder rawBuf = new StringBuilder();
        StringBuilder cleanBuf = new StringBuilder();

        int line = 1;
        int stmtStartLine = 1;
        boolean started = false;

        int i = 0;
        int len = normalized.length();
        while (i < len) {
            char c = normalized.charAt(i);
            char next = i + 1 < len ? normalized.charAt(i + 1) : '\0';

            // Line comment: -- ... \n
            if (c == '-' && next == '-') {
                while (i < len && normalized.charAt(i) != '\n') {
                    rawBuf.append(normalized.charAt(i));
                    cleanBuf.append(' ');
                    i++;
                }
                continue;
            }

            // Block comment: /* ... */
            if (c == '/' && next == '*') {
                rawBuf.append("/*");
                cleanBuf.append("  ");
                i += 2;
                while (i < len) {
                    char bc = normalized.charAt(i);
                    char bnext = i + 1 < len ? normalized.charAt(i + 1) : '\0';
                    rawBuf.append(bc);
                    if (bc == '\n') {
                        cleanBuf.append('\n');
                        line++;
                    } else {
                        cleanBuf.append(' ');
                    }
                    if (bc == '*' && bnext == '/') {
                        rawBuf.append('/');
                        cleanBuf.append(' ');
                        i += 2;
                        break;
                    }
                    i++;
                }
                continue;
            }

            // Single-quoted string literal (handles '' escapes)
            if (c == '\'') {
                if (!started) {
                    stmtStartLine = line;
                    started = true;
                }
                rawBuf.append(c);
                cleanBuf.append(' ');
                i++;
                while (i < len) {
                    char sc = normalized.charAt(i);
                    rawBuf.append(sc);
                    if (sc == '\n') {
                        cleanBuf.append('\n');
                        line++;
                    } else {
                        cleanBuf.append(' ');
                    }
                    if (sc == '\'') {
                        if (i + 1 < len && normalized.charAt(i + 1) == '\'') {
                            rawBuf.append('\'');
                            cleanBuf.append(' ');
                            i += 2;
                            continue;
                        }
                        i++;
                        break;
                    }
                    i++;
                }
                continue;
            }

            // Statement terminator
            if (c == ';') {
                String cleanText = cleanBuf.toString();
                if (!cleanText.isBlank()) {
                    statements.add(new SqlStatement(stmtStartLine, rawBuf.toString().trim(), cleanText));
                }
                rawBuf.setLength(0);
                cleanBuf.setLength(0);
                started = false;
                i++;
                continue;
            }

            if (!started && !Character.isWhitespace(c)) {
                stmtStartLine = line;
                started = true;
            }
            rawBuf.append(c);
            cleanBuf.append(c);
            if (c == '\n') {
                line++;
            }
            i++;
        }

        String trailing = cleanBuf.toString();
        if (!trailing.isBlank()) {
            statements.add(new SqlStatement(stmtStartLine, rawBuf.toString().trim(), trailing));
        }

        return statements;
    }

    private static int countNewlines(String text, int upToIndex) {
        int count = 0;
        int limit = Math.min(upToIndex, text.length());
        for (int i = 0; i < limit; i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }

    private static String compactSnippet(String raw) {
        String singleLine = raw.replaceAll("\\s+", " ").trim();
        if (singleLine.length() <= 100) {
            return singleLine;
        }
        return singleLine.substring(0, 97) + "...";
    }
}
