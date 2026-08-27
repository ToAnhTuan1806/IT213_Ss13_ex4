package com.example.ex4.dto;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Record chứa thông tin log sự cố đã được bóc tách và che giấu PII (Data Masking).
 */
public record LogIncidentDTO(
        String timestamp,
        String serviceName,
        String hubCode,
        String trackingCode,
        String maskedCustomer,
        String errorMessage
) {
    private static final String TRACKING_CODE_REGEX = "^RK-\\d{4}-\\d{3}$";
    private static final Pattern PHONE_PATTERN = Pattern.compile("(\\d{3})\\d{4}(\\d{3})");

    public LogIncidentDTO {
        if (trackingCode == null || !trackingCode.matches(TRACKING_CODE_REGEX)) {
            throw new IllegalArgumentException("Invalid tracking code format (expected RK-YYYY-NNN): " + trackingCode);
        }
    }

    /**
     * Logic che giấu thông tin cá nhân (PII Masking)
     */
    public static String maskCustomer(String rawCustomer) {
        if (rawCustomer == null || rawCustomer.trim().isEmpty()) {
            return "";
        }

        String input = rawCustomer.trim();

        Matcher phoneMatcher = PHONE_PATTERN.matcher(input);
        String maskedPhone = "";
        if (phoneMatcher.find()) {
            maskedPhone = phoneMatcher.group(1) + "****" + phoneMatcher.group(2);
        }

        String namePart = input;
        int parenIndex = input.indexOf('(');
        if (parenIndex != -1) {
            namePart = input.substring(0, parenIndex).trim();
        } else {
            namePart = input.replaceAll("\\d+", "").trim();
        }

        String[] nameTokens = namePart.split("\\s+");
        String maskedName;
        if (nameTokens.length == 0 || nameTokens[0].isEmpty()) {
            maskedName = "";
        } else if (nameTokens.length == 1) {
            maskedName = nameTokens[0].charAt(0) + "***";
        } else {
            maskedName = nameTokens[0].charAt(0) + "*** " + nameTokens[nameTokens.length - 1].charAt(0) + "***";
        }

        if (!maskedPhone.isEmpty()) {
            return maskedName + " (" + maskedPhone + ")";
        }
        return maskedName;
    }

    public static LogIncidentDTO fromRawLog(String rawLog) {
        if (rawLog == null || rawLog.isBlank()) {
            throw new IllegalArgumentException("Log line cannot be null or empty.");
        }

        Pattern logPattern = Pattern.compile(
                "\\[(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2})\\]\\s+[A-Z]+\\s+\\[([^\\]]+)\\]\\s+-\\s+(.*?)(?:,\\s*Customer:\\s*([^\\r\\n]+))?$"
        );
        Matcher matcher = logPattern.matcher(rawLog.trim());

        if (!matcher.find()) {
            throw new IllegalArgumentException("Cannot parse log format: " + rawLog);
        }

        String timestamp = matcher.group(1);
        String serviceName = matcher.group(2);
        String detailsPart = matcher.group(3);
        String rawCustomer = matcher.group(4);

        Matcher trackingMatcher = Pattern.compile("Tracking:\\s*([A-Za-z0-9-]+)").matcher(detailsPart);
        String trackingCode = trackingMatcher.find() ? trackingMatcher.group(1) : "";

        Matcher hubMatcher = Pattern.compile("Hub:\\s*([A-Za-z0-9-]+)").matcher(detailsPart);
        String hubCode = hubMatcher.find() ? hubMatcher.group(1) : "";

        int trackingIdx = detailsPart.indexOf("Tracking:");
        String errorMessage = (trackingIdx != -1) ? detailsPart.substring(0, trackingIdx).replaceAll("[,\\s-]+$", "").trim() : detailsPart.trim();

        String maskedCustomer = maskCustomer(rawCustomer);

        return new LogIncidentDTO(timestamp, serviceName, hubCode, trackingCode, maskedCustomer, errorMessage);
    }
}
