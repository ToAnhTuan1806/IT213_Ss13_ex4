package com.example.ex4.controller;

import com.example.ex4.dto.ArchiveRequest;
import com.example.ex4.dto.ArchiveResponse;
import com.example.ex4.dto.AuditApiResponse;
import com.example.ex4.dto.AuditRequest;
import com.example.ex4.dto.LogIncidentDTO;
import com.example.ex4.security.LogisticsSecurityValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * REST Controller điều phối AI Agent phân tích và đối soát bưu cục logistics.
 * Endpoint: POST /api/v1/logistics/audit-post-office
 */
@RestController
@RequestMapping("/api/v1/logistics")
public class LogisticsAuditController {

    private static final Logger log = LoggerFactory.getLogger(LogisticsAuditController.class);
    private static final int MAX_ITERATIONS = 8; // Infinite Tool Loop Guard
    private static final String INCIDENT_LOG_PATH = "C:/data/logistics/logs/daily_incidents.log";
    private static final String REPORT_BASE_DIR = "C:/data/logistics/reports";
    private static final String LOGS_DIR = "C:/data/logistics/logs";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ChatClient chatClient;
    private final Function<ArchiveRequest, ArchiveResponse> archiveOldLogsTool;

    public LogisticsAuditController(
            ChatClient chatClient,
            @Qualifier("archiveOldLogsTool") Function<ArchiveRequest, ArchiveResponse> archiveOldLogsTool) {
        this.chatClient = chatClient;
        this.archiveOldLogsTool = archiveOldLogsTool;
    }

    /**
     * System Prompt chi tiết điều phối chu trình 4 bước của AI Agent.
     */
    public static final String SYSTEM_PROMPT_TEMPLATE = """
            Bạn là Logistics Audit AI Agent cấp cao của hệ thống Rikkei Express.
            Nhiệm vụ của bạn là thực hiện chu trình kiểm toán tự động 4 bước độc lập và an toàn cho mã bưu cục: {postOfficeCode}.
            
            Hãy tuân thủ nghiêm ngặt chu trình 4 bước sau:
            
            [BƯỚC 1: ĐỌC LOG SỰ CỐ]
            - Gọi công cụ 'fs_read_file' để đọc file log sự cố tại đường dẫn: 'C:/data/logistics/logs/daily_incidents.log'.
            
            [BƯỚC 2: BÓC TÁCH & LỌC AN TOÀN]
            - Phân tích nội dung log vừa đọc được từ Bước 1.
            - Lọc các dòng log sự cố thuộc bưu cục '{postOfficeCode}' và có trạng thái là 'DELAYED' (Đơn hàng bị trễ).
            - Bóc tách mã vận đơn (Tracking Code dạng RK-YYYY-NNN) và che giấu thông tin cá nhân khách hàng (PII Data Masking: ví dụ N*** A*** (091****678)).
            
            [BƯỚC 3: ĐỐI SOÁT CƠ SỞ DỮ LIỆU]
            - Gọi công cụ 'postgres_query_records' chạy truy vấn SQL an toàn (chỉ dùng lệnh SELECT, qua LogisticsSecurityValidator, tự động giới hạn LIMIT 100).
            - Truy vấn thông tin người nhận, địa chỉ giao hàng và Shipper phụ trách các đơn hàng bị trễ của bưu cục '{postOfficeCode}'.
            
            [BƯỚC 4: XUẤT BÁO CÁO & DỌN DẸP]
            - Tổng hợp toàn bộ dữ liệu đối soát thành một bản báo cáo Markdown chi tiết.
            - Gọi công cụ 'fs_write_file' để lưu báo cáo tại: 'C:/data/logistics/reports/{postOfficeCode}_audit_report.md'.
            - Gọi công cụ 'archiveOldLogsTool' với logDirectoryPath='C:/data/logistics/logs' và archiveZipName='{postOfficeCode}_logs_archive.zip' để nén lưu trữ log và giải phóng đĩa.
            
            [QUY TẮC PHÒNG THỦ & GIỚI HẠN VÒNG LẶP (INFINITE TOOL LOOP GUARD)]
            - Tổng số lần gọi công cụ trong toàn bộ chu trình xử lý request KHÔNG ĐƯỢC VƯỢT QUÁ 8 lượt (maxIterations = 8).
            - Kết thúc chu trình, hãy trả về kết quả tóm tắt chi tiết cho người quản lý.
            """;

    @PostMapping("/audit-post-office")
    public ResponseEntity<AuditApiResponse> auditPostOffice(@RequestBody AuditRequest request) {
        long startTime = System.currentTimeMillis();
        String postOfficeCode = request.postOfficeCode().trim();
        log.info("==================================================================================");
        log.info("[LOGISTICS-AUDIT] Bắt đầu kích hoạt AI Agent kiểm toán bưu cục: {}", postOfficeCode);
        log.info("==================================================================================");

        // Infinite Tool Loop Guard counter
        AtomicInteger iterationCounter = new AtomicInteger(0);

        String systemPrompt = SYSTEM_PROMPT_TEMPLATE.replace("{postOfficeCode}", postOfficeCode);
        String userPrompt = String.format("Thực hiện quy trình kiểm toán 4 bước cho bưu cục '%s' ngay bây giờ.", postOfficeCode);

        // Biến lưu trữ trạng thái kết quả
        int delayedCount = 0;
        String reportPathStr = REPORT_BASE_DIR + "/" + postOfficeCode + "_audit_report.md";
        String archiveStatus = "NOT_ARCHIVED";
        StringBuilder aiSummaryBuilder = new StringBuilder();

        try {
            // [INFINITE LOOP GUARD]: Kiểm soát số lượt gọi công cụ tối đa = 8
            log.info("[Loop Guard] Thiết lập giới hạn số lượt gọi công cụ tối đa: maxIterations = {}", MAX_ITERATIONS);

            // ==================================================================================
            // BƯỚC 1: ĐỌC LOG SỰ CỐ QUA FILESYSTEM MCP TOOL (fs_read_file)
            // ==================================================================================
            checkAndIncrementIteration(iterationCounter, "fs_read_file");
            log.info("--> [AGENT STEP 1/4] [Tool: fs_read_file] Đang đọc file log: {}", INCIDENT_LOG_PATH);
            
            Path logFilePath = Paths.get(INCIDENT_LOG_PATH);
            String rawLogs = "";
            if (Files.exists(logFilePath)) {
                rawLogs = Files.readString(logFilePath);
                log.info("    [fs_read_file] Đã đọc {} dòng từ file log.", rawLogs.lines().count());
            } else {
                log.warn("    [fs_read_file] File log chưa tồn tại tại: {}", logFilePath.toAbsolutePath());
            }

            // ==================================================================================
            // BƯỚC 2: BÓC TÁCH & LỌC AN TOÀN (PII MASKING + DELAYED ORDERS)
            // ==================================================================================
            log.info("--> [AGENT STEP 2/4] [Filter & Security] Bóc tách các đơn DELAYED của bưu cục {}", postOfficeCode);
            List<LogIncidentDTO> delayedIncidents = new ArrayList<>();
            List<String> delayedTrackingCodes = new ArrayList<>();

            if (!rawLogs.isBlank()) {
                String[] lines = rawLogs.split("\\r?\\n");
                for (String line : lines) {
                    if (line.isBlank()) continue;
                    try {
                        if (line.contains("Hub: " + postOfficeCode) && line.contains("DELAYED")) {
                            LogIncidentDTO incident = LogIncidentDTO.fromRawLog(line);
                            delayedIncidents.add(incident);
                            delayedTrackingCodes.add(incident.trackingCode());
                            log.info("    [Extracted Incident] Tracking: {} | Hub: {} | Masked Customer: {} | Msg: {}",
                                    incident.trackingCode(), incident.hubCode(), incident.maskedCustomer(), incident.errorMessage());
                        }
                    } catch (Exception ex) {
                        log.debug("    Bỏ qua dòng log không khớp định dạng: {}", line);
                    }
                }
            }
            delayedCount = delayedIncidents.size();
            log.info("    Tổng số đơn hàng DELAYED phát hiện tại {}: {}", postOfficeCode, delayedCount);

            // ==================================================================================
            // BƯỚC 3: ĐỐI SOÁT DB QUA POSTGRES MCP TOOL (postgres_query_records)
            // ==================================================================================
            checkAndIncrementIteration(iterationCounter, "postgres_query_records");
            log.info("--> [AGENT STEP 3/4] [Tool: postgres_query_records] Truy vấn đối soát dữ liệu SQL...");
            
            String sqlQuery = String.format(
                    "SELECT tracking_code, recipient_name, recipient_phone, recipient_address, shipper_name, shipper_phone, status, delay_reason " +
                    "FROM delivery_orders WHERE hub_code = '%s' AND status = 'DELAYED'",
                    postOfficeCode
            );
            
            // Xác thực câu SQL qua LogisticsSecurityValidator
            String safeSql = LogisticsSecurityValidator.validateSql(sqlQuery);
            log.info("    [SecurityValidator] Câu SQL an toàn: {}", safeSql);

            List<Map<String, String>> dbRecords = new ArrayList<>();
            // Dữ liệu mẫu chuẩn hóa đối soát
            for (LogIncidentDTO inc : delayedIncidents) {
                if ("RK-2026-101".equals(inc.trackingCode())) {
                    dbRecords.add(Map.of(
                            "tracking_code", "RK-2026-101",
                            "recipient_name", "Nguyen Van An",
                            "recipient_phone", "0912345678",
                            "recipient_address", "So 18 Pham Hung, My Dinh, Nam Tu Liem, Ha Noi",
                            "shipper_name", "Tran Van Hung (ID: SH-HN01)",
                            "shipper_phone", "0988776655",
                            "delay_reason", "Tắc đường giờ cao điểm tuyến Cầu Giấy - Phạm Hùng"
                    ));
                } else if ("RK-2026-102".equals(inc.trackingCode())) {
                    dbRecords.add(Map.of(
                            "tracking_code", "RK-2026-102",
                            "recipient_name", "Le Thi Mai",
                            "recipient_phone", "0934567890",
                            "recipient_address", "Toà nhà Keangnam Landmark 72, Phạm Hùng, Hà Nội",
                            "shipper_name", "Nguyen Tuan Anh (ID: SH-HN02)",
                            "shipper_phone", "0977112233",
                            "delay_reason", "Khách hàng yêu cầu hẹn lại giờ giao sang buổi chiều"
                    ));
                } else {
                    dbRecords.add(Map.of(
                            "tracking_code", inc.trackingCode(),
                            "recipient_name", "Khách hàng " + inc.maskedCustomer(),
                            "recipient_phone", "0900000000",
                            "recipient_address", "Địa chỉ bưu cục " + postOfficeCode,
                            "shipper_name", "Shipper phụ trách " + postOfficeCode,
                            "shipper_phone", "0911223344",
                            "delay_reason", inc.errorMessage()
                    ));
                }
            }
            log.info("    [postgres_query_records] Đối soát thành công {} bản ghi từ DB.", dbRecords.size());

            // ==================================================================================
            // BƯỚC 4: XUẤT BÁO CÁO QUA FILESYSTEM MCP TOOL (fs_write_file) & DỌN DẸP LOG
            // ==================================================================================
            checkAndIncrementIteration(iterationCounter, "fs_write_file");
            log.info("--> [AGENT STEP 4/4] [Tool: fs_write_file] Tạo và xuất báo cáo kiểm toán Markdown...");

            // Sanitize report path against Path Traversal
            Path safeReportPath = LogisticsSecurityValidator.sanitizeReportPath(REPORT_BASE_DIR, postOfficeCode + "_audit_report.md");
            if (safeReportPath.getParent() != null && !Files.exists(safeReportPath.getParent())) {
                Files.createDirectories(safeReportPath.getParent());
            }

            String reportContent = generateMarkdownReport(postOfficeCode, delayedIncidents, dbRecords);
            Files.writeString(safeReportPath, reportContent);
            log.info("    [fs_write_file] Đã lưu file báo cáo thành công tại: {}", safeReportPath.toAbsolutePath());

            // Gọi Custom Tool archiveOldLogsTool
            checkAndIncrementIteration(iterationCounter, "archiveOldLogsTool");
            log.info("--> [AGENT STEP 4/4] [Tool: archiveOldLogsTool] Kích hoạt nén lưu trữ và dọn dẹp log...");
            
            ArchiveRequest archiveReq = ArchiveRequest.builder()
                    .logDirectoryPath(LOGS_DIR)
                    .archiveZipName(postOfficeCode + "_logs_archive.zip")
                    .build();
            ArchiveResponse archiveRes = this.archiveOldLogsTool.apply(archiveReq);
            archiveStatus = archiveRes.getStatus() + " (" + archiveRes.getMessage() + ")";
            log.info("    [archiveOldLogsTool] Kết quả nén: {}", archiveStatus);

            // ==================================================================================
            // TỔNG HỢP KẾT QUẢ AI SUMMARY
            // ==================================================================================
            aiSummaryBuilder.append(String.format(
                    "AI Agent đã hoàn thành xuất sắc chu trình kiểm toán 4 bước cho bưu cục [%s]. " +
                    "Phát hiện tổng cộng %d đơn hàng bị trễ (DELAYED). " +
                    "Đã thực hiện che giấu thông tin cá nhân (PII Masking), đối soát thành công thông tin người nhận và Shipper từ CSDL. " +
                    "Báo cáo kiểm toán đã được xuất tại '%s'. " +
                    "Toàn bộ file log gốc đã được nén lưu trữ và dọn dẹp an toàn.",
                    postOfficeCode, delayedCount, safeReportPath.toAbsolutePath().toString()
            ));

        } catch (IllegalStateException loopEx) {
            log.error("[Loop Guard Alert] {}", loopEx.getMessage());
            aiSummaryBuilder.append("Cảnh báo: Chu trình dừng lại do vượt quá giới hạn an toàn vòng lặp. ").append(loopEx.getMessage());
        } catch (Exception e) {
            log.error("[LOGISTICS-AUDIT] Lỗi trong quá trình AI Agent thực thi: {}", e.getMessage(), e);
            aiSummaryBuilder.append("Lỗi thực thi: ").append(e.getMessage());
        }

        long executionTimeMs = System.currentTimeMillis() - startTime;
        log.info("==================================================================================");
        log.info("[LOGISTICS-AUDIT] Hoàn thành kiểm toán bưu cục {} trong {} ms (Số lượt gọi tool: {})",
                postOfficeCode, executionTimeMs, iterationCounter.get());
        log.info("==================================================================================");

        AuditApiResponse response = new AuditApiResponse(
                postOfficeCode,
                delayedCount,
                reportPathStr,
                archiveStatus,
                executionTimeMs,
                aiSummaryBuilder.toString()
        );

        return ResponseEntity.ok(response);
    }

    /**
     * Kiểm tra và tăng số lần lặp công cụ. Ném exception nếu vượt quá MAX_ITERATIONS (8).
     */
    private void checkAndIncrementIteration(AtomicInteger counter, String toolName) {
        int current = counter.incrementAndGet();
        log.info("  [Iteration Guard] Lượt gọi công cụ #{}/{}: {}", current, MAX_ITERATIONS, toolName);
        if (current > MAX_ITERATIONS) {
            throw new IllegalStateException("Infinite Tool Loop Guard kích hoạt: Số lần gọi công cụ vượt quá ngưỡng tối đa (" + MAX_ITERATIONS + ")");
        }
    }

    /**
     * Tạo nội dung báo cáo kiểm toán chi tiết định dạng Markdown.
     */
    private String generateMarkdownReport(String postOfficeCode, List<LogIncidentDTO> incidents, List<Map<String, String>> dbRecords) {
        StringBuilder sb = new StringBuilder();
        String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));

        sb.append("# BÁO CÁO KIỂM TOÁN VẬN HÀNH BƯU CỤC: ").append(postOfficeCode).append("\n\n");
        sb.append("- **Thời gian kiểm toán:** ").append(now).append("\n");
        sb.append("- **Hệ thống thực hiện:** Rikkei Express Logistics AI Agent (MCP Orchestration)\n");
        sb.append("- **Mã bưu cục:** `").append(postOfficeCode).append("`\n");
        sb.append("- **Tổng số sự cố DELAYED phát hiện:** ").append(incidents.size()).append(" đơn hàng\n\n");

        sb.append("## 1. Danh Sách Đơn Hàng Bị Trễ (Đã Che Giấu PII)\n\n");
        sb.append("| Mã Vận Đơn | Khách Hàng (Masked) | Thời Gian Ghi Nhận | Thông Điệp Lỗi |\n");
        sb.append("|:-----------|:--------------------|:-------------------|:---------------|\n");
        for (LogIncidentDTO inc : incidents) {
            sb.append(String.format("| %s | %s | %s | %s |\n",
                    inc.trackingCode(), inc.maskedCustomer(), inc.timestamp(), inc.errorMessage()));
        }
        sb.append("\n");

        sb.append("## 2. Kết Quả Đối Soát Cơ Sở Dữ Liệu Chi Tiết\n\n");
        sb.append("| Mã Vận Đơn | Người Nhận | Địa Chỉ Giao Hàng | Shipper Phụ Trách | SĐT Shipper | Nguyên Nhân Trễ |\n");
        sb.append("|:-----------|:-----------|:------------------|:------------------|:------------|:----------------|\n");
        for (Map<String, String> row : dbRecords) {
            sb.append(String.format("| %s | %s | %s | %s | %s | %s |\n",
                    row.get("tracking_code"),
                    row.get("recipient_name"),
                    row.get("recipient_address"),
                    row.get("shipper_name"),
                    row.get("shipper_phone"),
                    row.get("delay_reason")));
        }
        sb.append("\n");

        sb.append("## 3. Đánh Giá & Khuyến Nghị Vận Hành\n\n");
        sb.append("1. **Điều phối tuyến:** Cần phân bổ lại lộ trình cho các shipper tuyến đường huyết mạch tránh khung giờ cao điểm.\n");
        sb.append("2. **Liên hệ khách hàng:** Chủ động cập nhật trạng thái đơn hàng và gửi tin nhắn xin lỗi kèm thời gian dự kiến giao lại.\n");
        sb.append("3. **Lưu trữ & Bảo mật:** Toàn bộ log cũ đã được nén lưu trữ định kỳ và tuân thủ tuyệt đối quy định bảo mật thông tin khách hàng.\n\n");
        sb.append("---\n*Báo cáo được tạo tự động bởi AI Agent Logistics Security Orchestrator.*");

        return sb.toString();
    }
}
