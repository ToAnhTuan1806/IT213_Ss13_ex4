package com.example.ex4.security;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LogisticsSecurityValidator: Lớp phòng thủ an ninh và chuẩn hóa truy vấn/đường dẫn.
 * - Kiểm soát câu lệnh SQL an toàn (chỉ SELECT, cấm DDL/DML, ép LIMIT 100).
 * - Phòng chống tấn công Path Traversal cho file báo cáo.
 */
public class LogisticsSecurityValidator {

    private static final Pattern SELECT_QUERY_PATTERN = Pattern.compile(
            "^\\s*SELECT\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern DANGEROUS_SQL_KEYWORDS = Pattern.compile(
            "\\b(DROP|DELETE|UPDATE|INSERT|ALTER|TRUNCATE|EXEC|EXECUTE|GRANT|REVOKE)\\b",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern LIMIT_PATTERN = Pattern.compile(
            "(?i)\\bLIMIT\\s+(\\d+)\\b"
    );

    /**
     * Kiểm tra và chuẩn hóa câu truy vấn SQL.
     */
    public static String validateSql(String rawSql) {
        if (rawSql == null || rawSql.trim().isEmpty()) {
            throw new SecurityException("SQL query cannot be null or empty.");
        }

        String trimmedSql = rawSql.trim();

        // 1. Bắt buộc phải là câu lệnh SELECT
        if (!SELECT_QUERY_PATTERN.matcher(trimmedSql).find()) {
            throw new SecurityException("Violation: Only SELECT queries are permitted.");
        }

        // 2. Chặn các ký tự chú thích (--) và dấu chấm phẩy (;) chống multiple statements
        if (trimmedSql.contains("--") || trimmedSql.contains(";")) {
            throw new SecurityException("Violation: Prohibited character/operator (';' or '--') detected in SQL query.");
        }

        // 3. Chặn các từ khóa độc hại
        if (DANGEROUS_SQL_KEYWORDS.matcher(trimmedSql).find()) {
            throw new SecurityException("Violation: Prohibited SQL keyword detected (DROP, DELETE, UPDATE, INSERT, ALTER, TRUNCATE).");
        }

        // 4. Kiểm tra và áp dụng LIMIT 100
        Matcher limitMatcher = LIMIT_PATTERN.matcher(trimmedSql);
        if (limitMatcher.find()) {
            int limitValue = Integer.parseInt(limitMatcher.group(1));
            if (limitValue > 100) {
                return limitMatcher.replaceFirst("LIMIT 100");
            }
            return trimmedSql;
        } else {
            return trimmedSql + " LIMIT 100";
        }
    }

    /**
     * Kiểm tra và chuẩn hóa đường dẫn file báo cáo để chống Path Traversal.
     */
    public static Path sanitizeReportPath(String baseDir, String userFileName) {
        if (baseDir == null || userFileName == null || userFileName.trim().isEmpty()) {
            throw new SecurityException("Base directory and file name must not be null or empty.");
        }

        Path basePath = Paths.get(baseDir).toAbsolutePath().normalize();
        Path resolvedPath = basePath.resolve(userFileName).normalize();

        if (!resolvedPath.startsWith(basePath)) {
            throw new SecurityException("Security violation: Path Traversal attempt detected for path: " + userFileName);
        }

        return resolvedPath;
    }
}
