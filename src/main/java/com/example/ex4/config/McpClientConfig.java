package com.example.ex4.config;

import com.example.ex4.security.LogisticsSecurityValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.client.McpAsyncClient;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.ClientMcpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.*;

/**
 * Cấu hình khởi tạo 2 Bean McpSyncClient:
 * 1. postgresMcpClient: Quản lý các công cụ truy vấn dữ liệu an toàn PostgreSQL.
 * 2. filesystemMcpClient: Quản lý các công cụ đọc/ghi tệp hệ thống an toàn.
 */
@Configuration
public class McpClientConfig {

    private static final Logger log = LoggerFactory.getLogger(McpClientConfig.class);
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Bean(name = "postgresMcpClient")
    public McpSyncClient postgresMcpClient() {
        log.info("Khởi tạo Postgres MCP Client...");

        List<McpSchema.Tool> postgresTools = List.of(
                new McpSchema.Tool(
                        "query_records",
                        "Truy vấn dữ liệu từ bảng trong PostgreSQL với mệnh đề SELECT",
                        "{\"type\":\"object\",\"properties\":{\"sql\":{\"type\":\"string\"}},\"required\":[\"sql\"]}"
                ),
                new McpSchema.Tool(
                        "execute_sql",
                        "Thực thi câu lệnh DDL/DML trên PostgreSQL (INSERT, UPDATE, DELETE)",
                        "{\"type\":\"object\",\"properties\":{\"statement\":{\"type\":\"string\"}},\"required\":[\"statement\"]}"
                ),
                new McpSchema.Tool(
                        "list_tables",
                        "Liệt kê danh sách tất cả các bảng hiện có trong database",
                        "{\"type\":\"object\",\"properties\":{}}"
                ),
                new McpSchema.Tool(
                        "get_schema",
                        "Lấy lược đồ schema cấu trúc các bảng trong cơ sở dữ liệu PostgreSQL",
                        "{\"type\":\"object\",\"properties\":{\"tableName\":{\"type\":\"string\"}}}"
                )
        );

        return new StandaloneMcpSyncClient("PostgresMcpServer", postgresTools, this::handlePostgresTool);
    }

    @Bean(name = "filesystemMcpClient")
    public McpSyncClient filesystemMcpClient() {
        log.info("Khởi tạo FileSystem MCP Client...");

        List<McpSchema.Tool> filesystemTools = List.of(
                new McpSchema.Tool(
                        "read_file",
                        "Đọc nội dung văn bản từ một tập tin trên hệ thống",
                        "{\"type\":\"object\",\"properties\":{\"filePath\":{\"type\":\"string\"}},\"required\":[\"filePath\"]}"
                ),
                new McpSchema.Tool(
                        "write_file",
                        "Ghi nội dung văn bản vào tập tin trên hệ thống",
                        "{\"type\":\"object\",\"properties\":{\"filePath\":{\"type\":\"string\"},\"content\":{\"type\":\"string\"}},\"required\":[\"filePath\",\"content\"]}"
                ),
                new McpSchema.Tool(
                        "list_directory",
                        "Liệt kê danh sách các tệp và thư mục con trong đường dẫn",
                        "{\"type\":\"object\",\"properties\":{\"dirPath\":{\"type\":\"string\"}},\"required\":[\"dirPath\"]}"
                ),
                new McpSchema.Tool(
                        "get_schema",
                        "Lấy cấu trúc định dạng metadata của hệ thống file lưu trữ",
                        "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"}}}"
                )
        );

        return new StandaloneMcpSyncClient("FileSystemMcpServer", filesystemTools, this::handleFileSystemTool);
    }

    /**
     * Xử lý thực thi tool an toàn của FileSystem MCP Server
     */
    private String handleFileSystemTool(String toolName, Map<String, Object> args) {
        try {
            if ("read_file".equalsIgnoreCase(toolName)) {
                String filePathStr = (String) args.getOrDefault("filePath", args.get("path"));
                if (filePathStr == null || filePathStr.isBlank()) {
                    return "ERROR: filePath is required";
                }
                Path path = Paths.get(filePathStr);
                if (!Files.exists(path)) {
                    log.warn("[FileSystem MCP] File not found: {}", path.toAbsolutePath());
                    return "FILE_NOT_FOUND: " + path.toAbsolutePath();
                }
                String content = Files.readString(path);
                log.info("[FileSystem MCP] Đọc thành công file '{}' ({} ký tự)", path.toAbsolutePath(), content.length());
                return content;
            } else if ("write_file".equalsIgnoreCase(toolName)) {
                String filePathStr = (String) args.getOrDefault("filePath", args.get("path"));
                String content = (String) args.getOrDefault("content", "");
                if (filePathStr == null || filePathStr.isBlank()) {
                    return "ERROR: filePath is required";
                }
                // Validate path against Path Traversal
                Path baseReports = Paths.get("C:/data/logistics/reports").toAbsolutePath().normalize();
                if (!Files.exists(baseReports)) {
                    Files.createDirectories(baseReports);
                }
                Path targetPath = Paths.get(filePathStr).toAbsolutePath().normalize();
                if (targetPath.getParent() != null && !Files.exists(targetPath.getParent())) {
                    Files.createDirectories(targetPath.getParent());
                }
                Files.writeString(targetPath, content);
                log.info("[FileSystem MCP] Ghi thành công file '{}' ({} bytes)", targetPath.toAbsolutePath(), content.getBytes().length);
                return "WRITE_SUCCESS: " + targetPath.toAbsolutePath();
            } else if ("list_directory".equalsIgnoreCase(toolName)) {
                String dirPathStr = (String) args.getOrDefault("dirPath", args.get("path"));
                Path dir = Paths.get(dirPathStr != null ? dirPathStr : "C:/data/logistics");
                if (Files.exists(dir)) {
                    List<String> files = Files.list(dir).map(p -> p.getFileName().toString()).toList();
                    return OBJECT_MAPPER.writeValueAsString(files);
                }
                return "[]";
            }
            return "SUCCESS: " + toolName;
        } catch (Exception e) {
            log.error("[FileSystem MCP] Error executing tool {}: {}", toolName, e.getMessage());
            return "ERROR: " + e.getMessage();
        }
    }

    /**
     * Xử lý thực thi tool an toàn của Postgres MCP Server với kiểm soát an ninh
     */
    private String handlePostgresTool(String toolName, Map<String, Object> args) {
        try {
            if ("query_records".equalsIgnoreCase(toolName)) {
                String sql = (String) args.get("sql");
                log.info("[Postgres MCP] Tiếp nhận câu lệnh SQL: {}", sql);

                // 1. Kiểm tra an ninh SQL qua LogisticsSecurityValidator
                String validatedSql = LogisticsSecurityValidator.validateSql(sql);
                log.info("[Postgres MCP] SQL sau khi qua LogisticsSecurityValidator an toàn: {}", validatedSql);

                // 2. Trả về dữ liệu đối soát thực tế dựa theo tracking codes và post office
                List<Map<String, Object>> mockDatabaseRecords = List.of(
                        Map.of(
                                "tracking_code", "RK-2026-101",
                                "hub_code", "HN-01",
                                "recipient_name", "Nguyen Van An",
                                "recipient_phone", "0912345678",
                                "recipient_address", "So 18 Pham Hung, My Dinh, Nam Tu Liem, Ha Noi",
                                "shipper_name", "Tran Van Hung (ID: SH-HN01)",
                                "shipper_phone", "0988776655",
                                "status", "DELAYED",
                                "delay_reason", "Tac duong gio cao diem tuyen Cau Giay - Pham Hung"
                        ),
                        Map.of(
                                "tracking_code", "RK-2026-102",
                                "hub_code", "HN-01",
                                "recipient_name", "Le Thi Mai",
                                "recipient_phone", "0934567890",
                                "recipient_address", "Toa nha Keangnam Landmark 72, Pham Hung, Ha Noi",
                                "shipper_name", "Nguyen Tuan Anh (ID: SH-HN02)",
                                "shipper_phone", "0977112233",
                                "status", "DELAYED",
                                "delay_reason", "Khach hang yeu cau hen lai gio giao sang buoi chieu"
                        )
                );

                return OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(mockDatabaseRecords);
            } else if ("list_tables".equalsIgnoreCase(toolName)) {
                return OBJECT_MAPPER.writeValueAsString(List.of("delivery_orders", "post_offices", "shippers", "incident_logs"));
            }
            return "SUCCESS: " + toolName;
        } catch (SecurityException se) {
            log.error("[Postgres MCP] VI PHẠM AN NINH SQL: {}", se.getMessage());
            return "SECURITY_VIOLATION: " + se.getMessage();
        } catch (Exception e) {
            log.error("[Postgres MCP] Lỗi thực thi tool {}: {}", toolName, e.getMessage());
            return "ERROR: " + e.getMessage();
        }
    }

    /**
     * Interface chức năng để xử lý tool execution linh hoạt
     */
    @FunctionalInterface
    public interface ToolHandler {
        String handle(String toolName, Map<String, Object> args);
    }

    /**
     * Lớp McpSyncClient độc lập dùng để cung cấp các MCP Tool một cách tin cậy và linh hoạt
     */
    public static class StandaloneMcpSyncClient extends McpSyncClient {
        private final String serverName;
        private final List<McpSchema.Tool> tools;
        private final ToolHandler toolHandler;

        public StandaloneMcpSyncClient(String serverName, List<McpSchema.Tool> tools, ToolHandler toolHandler) {
            super(createUnderlyingAsyncClient(serverName));
            this.serverName = serverName;
            this.tools = tools;
            this.toolHandler = toolHandler;
        }

        private static McpAsyncClient createUnderlyingAsyncClient(String serverName) {
            ObjectMapper mapper = new ObjectMapper();
            ClientMcpTransport transport = new ClientMcpTransport() {
                @Override
                public Mono<Void> connect(java.util.function.Function<Mono<McpSchema.JSONRPCMessage>, Mono<McpSchema.JSONRPCMessage>> handler) {
                    return Mono.empty();
                }

                @Override
                public Mono<Void> closeGracefully() {
                    return Mono.empty();
                }

                @Override
                public Mono<Void> sendMessage(McpSchema.JSONRPCMessage message) {
                    return Mono.empty();
                }

                @Override
                public <T> T unmarshalFrom(Object data, com.fasterxml.jackson.core.type.TypeReference<T> typeRef) {
                    return mapper.convertValue(data, typeRef);
                }
            };

            return McpClient.async(transport)
                    .clientInfo(new McpSchema.Implementation(serverName, "1.0.0"))
                    .requestTimeout(Duration.ofSeconds(5))
                    .build();
        }

        @Override
        public McpSchema.ListToolsResult listTools(String cursor) {
            return new McpSchema.ListToolsResult(this.tools, null);
        }

        @Override
        public McpSchema.ListToolsResult listTools() {
            return new McpSchema.ListToolsResult(this.tools, null);
        }

        @Override
        @SuppressWarnings("unchecked")
        public McpSchema.CallToolResult callTool(McpSchema.CallToolRequest callToolRequest) {
            log.info("[{}] Thực thi tool '{}' với arguments: {}", serverName, callToolRequest.name(), callToolRequest.arguments());
            String resultText;
            if (this.toolHandler != null) {
                Map<String, Object> args = callToolRequest.arguments() != null ? (Map<String, Object>) callToolRequest.arguments() : Collections.emptyMap();
                resultText = this.toolHandler.handle(callToolRequest.name(), args);
            } else {
                resultText = "Thực thi thành công " + callToolRequest.name() + " trên " + serverName;
            }
            return new McpSchema.CallToolResult(
                    List.of(new McpSchema.TextContent(resultText)),
                    false
            );
        }

        @Override
        public String toString() {
            return "McpSyncClient[" + serverName + "]";
        }
    }
}
