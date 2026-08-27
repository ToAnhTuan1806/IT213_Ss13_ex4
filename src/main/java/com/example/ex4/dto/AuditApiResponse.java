package com.example.ex4.dto;

/**
 * Record kết quả kiểm toán bưu cục trả về từ AI Agent.
 *
 * @param postOfficeCode       Mã bưu cục được kiểm toán (ví dụ: HN-01)
 * @param totalDelayedOrders   Tổng số đơn hàng bị trễ được phát hiện
 * @param reportFilePath       Đường dẫn tuyệt đối file báo cáo đã xuất
 * @param archiveStatus        Trạng thái nén và dọn dẹp log
 * @param executionTimeMs      Thời gian thực thi chu trình Agent (ms)
 * @param aiSummary            Nội dung tóm tắt kiểm toán do AI Agent tổng hợp
 */
public record AuditApiResponse(
        String postOfficeCode,
        int totalDelayedOrders,
        String reportFilePath,
        String archiveStatus,
        long executionTimeMs,
        String aiSummary
) {}
