package com.example.ex4.dto;

/**
 * Request payload cho API kiểm toán bưu cục tự động.
 */
public record AuditRequest(
        String postOfficeCode
) {
    public AuditRequest {
        if (postOfficeCode == null || postOfficeCode.trim().isEmpty()) {
            throw new IllegalArgumentException("postOfficeCode không được để trống!");
        }
    }
}
