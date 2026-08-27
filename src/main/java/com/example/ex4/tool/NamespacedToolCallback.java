package com.example.ex4.tool;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * Wrapper cho ToolCallback để giải quyết Tool Name Collision
 * bằng cách gắn thêm tiền tố namespace (ví dụ: postgres_*, fs_*).
 */
public class NamespacedToolCallback implements ToolCallback {

    private final ToolCallback delegate;
    private final ToolDefinition toolDefinition;

    public NamespacedToolCallback(ToolCallback delegate, String prefix) {
        this.delegate = delegate;
        ToolDefinition original = delegate.getToolDefinition();
        String namespacedName = (prefix != null && !prefix.isBlank()) ? prefix + original.name() : original.name();

        this.toolDefinition = ToolDefinition.builder()
                .name(namespacedName)
                .description(original.description())
                .inputSchema(original.inputSchema())
                .build();
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return this.toolDefinition;
    }

    @Override
    public String call(String toolInput) {
        return this.delegate.call(toolInput);
    }
}
