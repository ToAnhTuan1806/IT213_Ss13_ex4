package com.example.ex4.config;

import com.example.ex4.dto.ArchiveRequest;
import com.example.ex4.dto.ArchiveResponse;
import com.example.ex4.tool.NamespacedToolCallback;
import io.modelcontextprotocol.client.McpSyncClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.model.function.FunctionCallback;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Lớp cấu hình McpToolRegistryConfig:
 * 1. Tiêm 2 Bean postgresMcpClient và filesystemMcpClient cùng Custom Tool archiveOldLogsTool.
 * 2. Tự động chuyển đổi MCP Tools thành ToolCallback/FunctionCallback của Spring AI.
 * 3. Đề xuất & triển khai giải pháp xử lý xung đột tên công cụ (Tool Name Collision) bằng Namespace Prefix.
 * 4. Khởi tạo ChatClient.Builder và đăng ký toàn bộ các tools vào defaultTools().
 */
@Configuration
public class McpToolRegistryConfig {

    private static final Logger log = LoggerFactory.getLogger(McpToolRegistryConfig.class);

    private final McpSyncClient postgresMcpClient;
    private final McpSyncClient filesystemMcpClient;
    private final Function<ArchiveRequest, ArchiveResponse> archiveOldLogsTool;

    public McpToolRegistryConfig(
            @Qualifier("postgresMcpClient") McpSyncClient postgresMcpClient,
            @Qualifier("filesystemMcpClient") McpSyncClient filesystemMcpClient,
            @Qualifier("archiveOldLogsTool") Function<ArchiveRequest, ArchiveResponse> archiveOldLogsTool) {
        this.postgresMcpClient = postgresMcpClient;
        this.filesystemMcpClient = filesystemMcpClient;
        this.archiveOldLogsTool = archiveOldLogsTool;
    }

    /**
     * Chuyển đổi các công cụ từ McpSyncClient thành danh sách ToolCallback của Spring AI.
     * Hỗ trợ giải quyết Tool Name Collision qua tiền tố namespacePrefix (ví dụ: postgres_, fs_).
     */
    public List<ToolCallback> toFunctionCallbacks(McpSyncClient client, String namespacePrefix) {
        if (client == null) {
            log.warn("McpSyncClient là null, bỏ qua chuyển đổi.");
            return Collections.emptyList();
        }
        try {
            SyncMcpToolCallbackProvider provider = new SyncMcpToolCallbackProvider(client);
            ToolCallback[] callbacks = provider.getToolCallbacks();

            if (callbacks == null || callbacks.length == 0) {
                log.info("Không tìm thấy tool nào từ MCP Client: {}", client);
                return Collections.emptyList();
            }

            if (namespacePrefix == null || namespacePrefix.isBlank()) {
                return Arrays.asList(callbacks);
            }

            return Arrays.stream(callbacks)
                    .map(cb -> (ToolCallback) new NamespacedToolCallback(cb, namespacePrefix))
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("Lỗi xảy ra trong quá trình chuyển đổi MCP Tools từ client {}: {}", client, e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    /**
     * Khởi tạo ChatClient.Builder và đăng ký tất cả các tools từ postgresMcpClient, filesystemMcpClient
     * và Custom Tool archiveOldLogsTool vào defaultTools().
     */
    @Bean
    public ChatClient.Builder chatClientBuilder(ChatModel chatModel) {
        ChatClient.Builder builder = ChatClient.builder(chatModel);
        List<ToolCallback> allToolCallbacks = new ArrayList<>();

        // 1. Chuyển đổi công cụ từ postgresMcpClient và gắn namespace 'postgres_'
        List<ToolCallback> postgresCallbacks = toFunctionCallbacks(this.postgresMcpClient, "postgres_");
        allToolCallbacks.addAll(postgresCallbacks);

        // 2. Chuyển đổi công cụ từ filesystemMcpClient và gắn namespace 'fs_'
        List<ToolCallback> filesystemCallbacks = toFunctionCallbacks(this.filesystemMcpClient, "fs_");
        allToolCallbacks.addAll(filesystemCallbacks);

        // 3. Đóng gói Custom Tool nội bộ archiveOldLogsTool thành FunctionCallback của Spring AI
        FunctionCallback customArchiveCallback = FunctionCallback.builder()
                .function("archiveOldLogsTool", this.archiveOldLogsTool)
                .description("Nén toàn bộ các file .log từ thư mục chỉ định thành 1 file .zip đặt tại C:/data/logistics/archives/ và xóa file log gốc để giải phóng ổ cứng.")
                .inputType(ArchiveRequest.class)
                .build();

        // 4. Đăng ký tất cả các công cụ vào ChatClient.Builder qua defaultTools()
        builder.defaultTools(allToolCallbacks.toArray(new ToolCallback[0]))
               .defaultTools(customArchiveCallback);

        log.info("==================================================================================");
        log.info("[McpToolRegistryConfig] Tổng số công cụ nạp vào ChatClient: {}", allToolCallbacks.size() + 1);
        for (ToolCallback tc : allToolCallbacks) {
            log.info("  -> [MCP Tool]    Tên: {} | Mô tả: {}",
                    String.format("%-25s", tc.getToolDefinition().name()),
                    tc.getToolDefinition().description());
        }
        log.info("  -> [Custom Tool] Tên: {} | Mô tả: {}",
                String.format("%-25s", customArchiveCallback.getName()),
                customArchiveCallback.getDescription());
        log.info("==================================================================================");

        return builder;
    }

    /**
     * Khởi tạo ChatClient Bean từ ChatClient.Builder đã cấu hình đầy đủ tools.
     */
    @Bean
    public ChatClient chatClient(ChatClient.Builder chatClientBuilder) {
        return chatClientBuilder.build();
    }
}
